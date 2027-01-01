package com.wshuai.liyue

import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal fun selectBody(query:String,sites:String=CATALOG_SITES):JSONObject {
    val term=query.replace(Regex("[^\\p{L}\\p{N} ]")," ").trim()
    require(term.isNotBlank())
    val sql="SELECT DISTINCT hex(title) || ':' || hex(url) AS hit FROM WEB_SEARCH('$term $sites') LIMIT 20"
    val args=JSONObject().put("query",sql).put("show_preview",false)
    return JSONObject().put("jsonrpc","2.0").put("id",1).put("method","tools/call")
        .put("params",JSONObject().put("name","select").put("arguments",args))
}

internal fun parseHits(text:String):List<MusicPage>{
    fun unpack(s:String)=String(ByteArray(s.length/2){i->s.substring(i*2,i*2+2).toInt(16).toByte()},Charsets.UTF_8)
    return Regex("""(?i)\b([0-9a-f]{2,4096}):(6874747073[0-9a-f]{2,8192})\b""").findAll(text).take(20).mapNotNull{
        val (title,link)=it.destructured
        if(title.length%2!=0||link.length%2!=0)null else musicPage(unpack(title),unpack(link))
    }.distinctBy{it.identity}.toList()
}

internal fun selectResult(raw:String):DiscoveryResult{
    val data=raw.lineSequence().filter{it.startsWith("data:")}.map{it.drop(5).trim()}.lastOrNull{it.startsWith("{")} ?: raw
    val res=JSONObject(data).optJSONObject("result")
    if(res==null||res.optBoolean("isError"))return DiscoveryResult(emptyList(),tr("SELECT 查询失败，请检查权限或稍后再试", "SELECT query failed, check your access or try again later"))
    val text=res.getJSONArray("content").getJSONObject(0).getString("text")
    val hits=parseHits(text)
    return DiscoveryResult(hits,tr("SELECT · ${hits.size} 条目录结果 · 费用以控制台为准", "SELECT · ${hits.size} catalogue results · see the console for cost"))
}

internal const val MAX_AUDIO_REDIRECTS=4
private val mp3Types=setOf("audio/mpeg","audio/mp3","audio/mpeg3","audio/x-mpeg","audio/x-mp3")
private val genericTypes=setOf("application/octet-stream","binary/octet-stream")

internal enum class AudioStep {
    /** Declared MP3 of acceptable size. */
    ACCEPT,
    /** GET with a missing or generic type: accept only if the first bytes are MP3. */
    SNIFF,
    /** HEAD was inconclusive (405/501, or no usable type): ask once with GET. */
    USE_GET,
    /** Follow Location, after re-validating the target. */
    REDIRECT
}

/**
 * Decides what to do with one response from the open-audio source. Anything that is not an
 * acceptable file, an inconclusive HEAD or a redirect throws, including 401/403/451: access
 * refusals are final and are never retried or worked around.
 */
internal fun audioStep(head:Boolean,code:Int,contentType:String?,contentLength:String?):AudioStep{
    if(code==200){
        val sizeOk=contentLength==null||(contentLength.trim().toLongOrNull() ?: 0L) in 1..MAX_OPEN_BYTES
        val type=contentType?.substringBefore(';')?.trim()?.lowercase()
        check(sizeOk){tr("来源文件类型或大小不符合要求", "The source file has the wrong type or size")}
        return when{
            type in mp3Types->AudioStep.ACCEPT
            type.isNullOrEmpty()||type in genericTypes->if(head) AudioStep.USE_GET else AudioStep.SNIFF
            else->error(tr("来源文件类型或大小不符合要求", "The source file has the wrong type or size"))
        }
    }
    if(head&&(code==405||code==501))return AudioStep.USE_GET
    check(code in setOf(300,301,302,303,307,308)){"HTTP $code"}
    return AudioStep.REDIRECT
}

/** Resolves a redirect and requires the target to still be an https archive.org MP3 path. */
internal fun nextAudioUrl(current:HttpUrl,location:String?):HttpUrl{
    val next=checkNotNull(location?.let{current.resolve(it)}){tr("音频地址已失效", "The audio address has expired")}
    check(DiscoveryLinks.archiveUrl(next)){tr("音频地址已失效", "The audio address has expired")}
    return next
}

/** True if the first bytes are an ID3v2 tag or a valid MPEG audio frame header start. */
internal fun looksLikeMp3(head:ByteArray):Boolean{
    if(head.size<3)return false
    if(head[0]=='I'.code.toByte()&&head[1]=='D'.code.toByte()&&head[2]=='3'.code.toByte())return true
    val b=head[1].toInt() and 0xFF
    // 11 sync bits, then a defined MPEG version and layer.
    return head[0]==0xFF.toByte()&&(b and 0xE0)==0xE0&&((b shr 3) and 3)!=1&&((b shr 1) and 3)!=0
}

internal object DiscoveryLinks {
    private val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(7,TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
    // The search deadline is too short for a whole file. Limit stalls separately.
    private val transfer=http.newBuilder().callTimeout(10,TimeUnit.MINUTES)
        .readTimeout(30,TimeUnit.SECONDS).build()
    private val idPattern=Regex("[a-zA-Z0-9_.-]{1,110}")
    fun archiveUrl(url: HttpUrl)=url.isHttps && url.port==443 && url.username.isEmpty() && url.password.isEmpty() &&
        (url.host=="archive.org" || url.host.endsWith(".archive.org")) &&
        (url.encodedPath.startsWith("/download/")||url.encodedPath.contains("/items/")) && url.encodedPath.endsWith(".mp3",true)

    private fun json(url:HttpUrl):JSONObject = http.newCall(Request.Builder().url(url).build()).execute().use{
        check(it.isSuccessful){"HTTP ${it.code}"}
        val source=requireNotNull(it.body).source()
        check(!source.request(2000001))
        JSONObject(source.readUtf8())
    }

    fun catalog(query:String)=catalogPages(json(catalogUrl(query)))

    fun checkPage(link:String):String{
        val u=link.toHttpUrl()
        require(musicPage("test",link)!=null)
        return http.newCall(Request.Builder().url(u).head().build()).execute().use {
            when(it.code){in 200..299->tr("页面可达", "Page reachable");404,410->tr("页面已失效", "Page is gone");else->tr("暂无法核验", "Could not check")}
        }
    }
    /**
     * Opens a verified, openly licensed archive.org MP3. With head=true this is a probe: the caller only
     * closes the result, so a server that cannot answer HEAD (405/501) or omits the type is
     * re-probed once with GET and judged by its first bytes. 401/403/451, 429 and every other
     * status are terminal here: no retry, no alternate headers, no other host.
     */
    fun audio(link:String,head:Boolean):Response{
        var url=link.toHttpUrl()
        require(archiveUrl(url))
        var probe=head
        var redirects=0
        while(true){
            val builder=Request.Builder().url(url)
            if(probe) builder.head()
            val response=(if(head) http else transfer).newCall(builder.build()).execute()
            var keep=false
            try{
                when(audioStep(probe,response.code,response.header("Content-Type"),response.header("Content-Length"))){
                    AudioStep.ACCEPT->{ keep=true; return response }
                    AudioStep.SNIFF->{
                        val source=requireNotNull(response.body).source()
                        // peek() leaves the body untouched for the caller.
                        check(source.request(3)&&looksLikeMp3(source.peek().readByteArray(3))){tr("来源文件类型或大小不符合要求", "The source file has the wrong type or size")}
                        keep=true; return response
                    }
                    AudioStep.USE_GET->probe=false
                    AudioStep.REDIRECT->{
                        check(++redirects<=MAX_AUDIO_REDIRECTS){tr("音频地址已失效", "The audio address has expired")}
                        url=nextAudioUrl(url,response.header("Location"))
                    }
                }
            }finally{ if(!keep) response.close() }
        }
    }
    private fun strings(v:Any?):List<String> = when(v){
        is org.json.JSONArray->(0 until v.length()).map{v.optString(it)}
        null,JSONObject.NULL->emptyList()
        else->listOf(v.toString())
    }.filter{it.isNotBlank()}

    private fun search(query:String):List<OpenDoc>{
        val url="https://archive.org/advancedsearch.php".toHttpUrl().newBuilder().addQueryParameter("q",query)
            .apply{ for(f in listOf("identifier","title","creator","subject","collection","downloads")) addQueryParameter("fl[]",f) }
            .addQueryParameter("rows","24").addQueryParameter("output","json").build()
        val docs=json(url).getJSONObject("response").getJSONArray("docs")
        return (0 until docs.length()).mapNotNull{ i->
            val d=docs.optJSONObject(i) ?: return@mapNotNull null
            val id=d.optString("identifier")
            if(!idPattern.matches(id)||id=="."||id=="..") null
            else OpenDoc(id,strings(d.opt("title")).joinToString(" "),strings(d.opt("creator")).joinToString(" "),
                strings(d.opt("subject")).joinToString(" "),strings(d.opt("collection")),d.optLong("downloads"))
        }
    }

    private val commercial=java.util.concurrent.ConcurrentHashMap<String,List<CatalogSong>>()
    private fun commercialSongs(term:String):List<CatalogSong> = commercial[term] ?: run{
        val rows=json(catalogUrl(term)).optJSONArray("results")
        val list=(0 until (rows?.length()?:0)).mapNotNull{rows?.optJSONObject(it)}.map{
            CatalogSong(it.optString("artistName"),it.optString("trackName"),it.optString("collectionName"))
        }
        if(commercial.size>200) commercial.clear()
        commercial[term]=list
        list
    }

    /** Candidate files of one item, not yet probed, or null when the item was hidden as mislabelled. */
    private fun tracks(id:String, terms:List<OpenTerm>):List<Track>?{
        val data=json("https://archive.org/metadata/$id".toHttpUrl())
        val meta=data.optJSONObject("metadata") ?: return emptyList()
        val license=openLicense(meta.optString("licenseurl"))
        val collections=strings(meta.opt("collection"))
        if(meta.optString("mediatype")!="audio" || license==null || "stream_only" in collections
            ||meta.optBoolean("access-restricted-item")||meta.optBoolean("nodownload"))return emptyList()
        val files=data.optJSONArray("files") ?: return emptyList()
        val creator=strings(meta.opt("creator")).joinToString(", ")
        val album=strings(meta.opt("title")).firstOrNull().orEmpty()
        val picked=pickFiles((0 until files.length()).mapNotNull{ i->
            val f=files.optJSONObject(i) ?: return@mapNotNull null
            OpenFile(f.optString("name"),f.optString("title"),f.optString("artist"),f.optLong("size"),
                f.optString("source")!="derivative",f.optBoolean("private"))
        },terms)
        if(picked.isEmpty())return emptyList()
        // Anyone can upload here under any licence. An upload that matches a commercial release, or
        // calls itself a rip, is still offered but labelled as doubtful instead of repeating the
        // uploader's licence claim. If the catalogue cannot be consulted the claim is doubted too.
        val label=if(curatedOpen(collections)) license else {
            val who=creator.ifBlank{picked.first().artist}
            val term=catalogTerm(who,album.ifBlank{picked.first().display})
            val doubtful=looksRipped(album,creator,strings(meta.opt("subject")).joinToString(" ")) ||
                term.isBlank() || runCatching{looksCommercial(who,listOf(album)+picked.map{it.display},commercialSongs(term))}.getOrDefault(true)
            if(doubtful) DOUBTFUL_LICENSE else license
        }
        return picked.map{ f->
            val link="https://archive.org/download/".toHttpUrl().newBuilder().addPathSegment(id).addPathSegment(f.name).build().toString()
            Track(f.display.take(100),f.artist.ifBlank{creator}.take(80),url=link,album=album.take(100).ifBlank{null},
                source=Source.ARCHIVE,expectedBytes=f.size,license=label)
        }
    }

    /**
     * Searches from the strictest tier outwards and stops as soon as enough files are found.
     * A refused or failed search request ends the lookup; nothing is retried elsewhere.
     */
    suspend fun lookup(input:String):OpenFound = withContext(Dispatchers.IO){
        val terms=openTerms(input)
        if(terms.isEmpty())return@withContext OpenFound(emptyList())
        val failure=java.util.concurrent.atomic.AtomicReference<Exception>()
        val hidden=java.util.concurrent.atomic.AtomicInteger()
        val gate=kotlinx.coroutines.sync.Semaphore(8)
        suspend fun <T> limited(fallback:T,block:()->T):T{
            gate.acquire()
            return try {block()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){failure.compareAndSet(null,e);fallback}
            finally{gate.release()}
        }
        val seen=hashSetOf<String>()
        val rows=mutableListOf<Track>()
        var used=OpenTier.STRICT
        for(tier in openTiers(terms)){
            val docs=rankOpen(search(openQuery(terms,tier)),terms)
                .filter{it.id !in seen&&(tier!=OpenTier.ANY||keepLoose(it,terms))}.take(8)
            seen+=docs.map{it.id}
            val candidates=docs.map{ doc->async{ limited(emptyList<Track>()){
                tracks(doc.id,terms) ?: emptyList<Track>().also{hidden.incrementAndGet()}
            }}}.awaitAll().flatten()
            // Every file is probed before it is offered; probes run side by side.
            val found=candidates.map{ t->async{ limited<Track?>(null){
                audio(requireNotNull(t.url),true).close();t
            }}}.awaitAll().filterNotNull()
            if(found.isNotEmpty()) used=tier
            rows+=found
            if(rows.size>=3) break
        }
        val out=rows.distinctBy{it.url}.take(12)
        if(out.isEmpty()&&hidden.get()==0) failure.get()?.let{throw it}
        OpenFound(out,used,hidden.get())
    }
}
