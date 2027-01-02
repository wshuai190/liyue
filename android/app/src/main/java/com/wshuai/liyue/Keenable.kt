package com.wshuai.liyue

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.KeyStore
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private class MusicVault(ctx: Context) {
    private val name = "liyue.keenable.v1"
    private val prefs = ctx.getSharedPreferences("keenable_auth",0)
    fun configured() = prefs.contains("data")
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean): SecretKey {
        (store().getKey(name,null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(name,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(value: String) {
        if (value.isBlank()) {
            store().deleteEntry(name)
            check(prefs.edit().clear().commit())
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        val data = cipher.iv + cipher.doFinal(value.toByteArray())
        check(prefs.edit().putString("data",Base64.encodeToString(data,Base64.NO_WRAP)).commit())
    }
    fun load(): String {
        val data = Base64.decode(requireNotNull(prefs.getString("data",null)),Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,data,0,12))
        return String(cipher.doFinal(data,12,data.size-12),Charsets.UTF_8)
    }
}

data class MusicPage(val title:String,val link:String,val source:String,val identity:String,val song:SongRef?=null,val album:String="",
    /** A public video page whose audio the download engine can save. */
    val media:Boolean=false)

internal const val CATALOG_SITES="site:music.apple.com OR site:music.163.com OR site:y.qq.com OR site:open.spotify.com"
internal const val MEDIA_SITES="site:bilibili.com OR site:youtube.com"
/** Where the radio looks for songs: not on YouTube while that refuses this network, as few of its songs are found elsewhere. */
internal fun radioSites()=if(SecondSource.refusing()) "site:bilibili.com" else MEDIA_SITES
private val youtubeId=Regex("[A-Za-z0-9_-]{11}")
private val biliId=Regex("BV[0-9A-Za-z]{10}|av\\d{1,12}")

/** A YouTube or Bilibili video page, with a canonical link, or null. */
internal fun mediaPage(title:String, link:String): MusicPage? {
    val u=link.toHttpUrlOrNull() ?: return null
    if (!u.isHttps || u.port!=443 || u.username.isNotEmpty() || u.password.isNotEmpty()) return null
    val name=cleanTitle(title.replace("\u200e","").trim().take(200))
    if (name.isBlank() || name.contains("youtube.com/") || name.contains("bilibili.com/")) return null
    val path=u.pathSegments
    return when(u.host.removePrefix("www.").removePrefix("m.")){
        "youtube.com","music.youtube.com" -> u.queryParameter("v")?.takeIf{u.encodedPath=="/watch" && youtubeId.matches(it)}
            ?.let{MusicPage(name,"https://www.youtube.com/watch?v=$it","YouTube","youtube:$it",media=true)}
        "youtu.be" -> path.singleOrNull()?.takeIf{youtubeId.matches(it)}
            ?.let{MusicPage(name,"https://www.youtube.com/watch?v=$it","YouTube","youtube:$it",media=true)}
        "bilibili.com" -> path.filter{it.isNotEmpty()}.takeIf{it.size==2 && it[0]=="video" && biliId.matches(it[1])}
            ?.let{MusicPage(name,"https://www.bilibili.com/video/${it[1]}","哔哩哔哩","bilibili:${it[1]}",media=true)}
        else -> null
    }
}
internal fun musicPage(title:String, link:String): MusicPage? {
    mediaPage(title,link)?.let{return it}
    val u=link.toHttpUrlOrNull() ?: return null
    if (!u.isHttps || u.port!=443 || u.username.isNotEmpty() || u.password.isNotEmpty() || title.isBlank()) return null
    val path=u.pathSegments
    val site=when(u.host){
        "music.apple.com" -> "Apple Music"
        "open.spotify.com" -> "Spotify"
        "music.163.com" -> "网易云音乐"
        "y.qq.com" -> "QQ 音乐"
        else -> return null
    }
    val id=when(u.host){
        "music.apple.com" -> u.queryParameter("i")?.let{"song/$it"} ?: path.lastOrNull()?.let { last ->
            val type=path.firstOrNull { it in listOf("song","album","playlist","artist","music-video") } ?: return null
            "$type/$last"
        }
        "open.spotify.com" -> path.takeLast(2).joinToString("/")
        else -> u.encodedPath+"?"+u.queryParameter("id").orEmpty()+u.fragment.orEmpty()
    } ?: return null
    if (u.encodedPath=="/" && u.fragment.isNullOrBlank()) return null
    return MusicPage(cleanTitle(title.replace("\u200e","").trim().take(200)),u.toString(),site,u.host+":"+id)
}

private class KeyUnreadable:Exception()

enum class DiscoveryMode {
    PRO, LIVE, PAST, SELECT;
    val label:String get()=when(this){
        PRO->"Pro"
        LIVE->tr("实时", "Live")
        PAST->tr("时光机", "Time machine")
        SELECT->"SELECT"
    }
}
data class DiscoveryResult(val rows:List<MusicPage>,val info:String)
class DiscoveryVM(app:Application): AndroidViewModel(app) {
    private val vault=MusicVault(app)
    private val prefs=app.getSharedPreferences("music_usage",0)
    val configured=MutableStateFlow(vault.configured())
    val calls=MutableStateFlow(prefs.getInt("calls",0))
    val result=MutableStateFlow<DiscoveryResult?>(null)
    val busy=MutableStateFlow(false)
    val saving=MutableStateFlow(false)
    val notice=MutableStateFlow("")
    private val cache=LruCache<String,Pair<Long,DiscoveryResult>>(16)
    private val client=Http.base.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(18,TimeUnit.SECONDS).build()
    val files=MutableStateFlow<List<Track>>(emptyList())
    val fileInfo=MutableStateFlow("")
    private var fileJob:Job?=null
    private var job: Job?=null
    private var request: Call?=null
    val catalog=MutableStateFlow<List<MusicPage>>(emptyList())
    val catalogNote=MutableStateFlow("")
    private val catalogCache=android.util.LruCache<String,Pair<Long,List<MusicPage>>>(10)
    private var catalogJob:Job?=null
    // Set while a "随便听听" search is running: its result goes to this callback instead of the list.
    private var radio:((DiscoveryResult)->Unit)?=null
    val radioSearching=MutableStateFlow(false)
    /** Searches for something to play; the result is handed to [onResult] and never listed. */
    fun searchRadio(seed:String,mode:DiscoveryMode,objective:String,onResult:(DiscoveryResult)->Unit){
        clear()
        if(saving.value){ onResult(DiscoveryResult(emptyList(),tr("正在保存 Key，请稍后再试", "Saving the key, please try again shortly"))); return }
        radio=onResult
        radioSearching.value=true
        search(seed,if(mode==DiscoveryMode.PAST) DiscoveryMode.PRO else mode,"",true,objective,keepRadio=true)
        if(result.value!=null) deliver(result.value!!)   // answered at once: cache hit or a refusal message
    }
    private fun deliver(out:DiscoveryResult){
        val cb=radio
        radio=null
        radioSearching.value=false
        if(cb!=null){ clear(); cb(out) } else result.value=out
    }
    fun clear(){
        radio=null
        radioSearching.value=false
        catalogJob?.cancel()
        catalog.value=emptyList()
        catalogNote.value=""
        fileJob?.cancel()
        files.value=emptyList()
        fileInfo.value=""
        job?.cancel()
        request?.cancel()
        busy.value=false
        result.value=null
    }
    fun save(raw:String) {
        if(saving.value) return
        val key=raw.trim()
        if(raw.isNotEmpty() && (key.length !in 12..512 || key.any { it.code !in 33..126 } || key.contains("://"))){
            notice.value=tr("请粘贴完整 Key，不含引号或网址", "Paste the whole key, without quotes or a web address"); return
        }
        clear()
        saving.value=true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO){vault.save(key)}
                cache.evictAll()
                configured.value=vault.configured()
                notice.value=if(key.isEmpty()) tr("已删除，恢复公开搜索", "Deleted, back to public search") else tr("已加密保存，首次搜索时验证", "Saved encrypted; it is checked on your first search")
            } catch(e:Exception){notice.value=tr("无法访问设备密钥库，请解锁重试", "Can't open the device keystore. Unlock the phone and try again")}
            finally {saving.value=false}
        }
    }
    fun search(input:String,mode:DiscoveryMode,date:String,openOnly:Boolean=false,objective:String?=null,keepRadio:Boolean=false){
        if(busy.value || saving.value) return
        val query=input.trim()
        val auth=configured.value
        fun message(s:String){result.value=DiscoveryResult(emptyList(),s)}
        if(query.isEmpty() || query.length>200 || query.contains("://") || query.startsWith("www.")){
            message(tr("请输入 1–200 字的音乐描述或歌名，不要粘贴网址", "Enter a song or description of 1–200 characters, not a web address"));return
        }
        val past=!openOnly && auth && mode==DiscoveryMode.PAST
        if(past && runCatching{ LocalDate.parse(date).isBefore(LocalDate.now()) }.getOrDefault(false).not()){
            message(tr("请填写过去的日期，例如 2024-12-31", "Enter a past date, such as 2024-12-31"));return
        }
        val keep=if(keepRadio) radio else null
        clear()
        if(keep!=null){ radio=keep; radioSearching.value=true }
        val select=auth && mode==DiscoveryMode.SELECT
        if(!past && !openOnly) catalogJob=viewModelScope.launch {
            val now=android.os.SystemClock.elapsedRealtime()
            catalogNote.value=tr("正在查 Apple Music…", "Checking Apple Music…")
            try {
                val data=catalogCache.get(query)?.takeIf{now-it.first<300000}?.second
                    ?: withContext(Dispatchers.IO){DiscoveryLinks.catalog(query)}.also{
                        catalogCache.put(query,now to it)
                    }
                catalog.value=data
                catalogNote.value=if(data.isEmpty()) tr("Apple Music 暂无匹配", "No matches on Apple Music") else ""
            } catch(e:CancellationException){throw e}
            catch(e:Exception){catalogNote.value=tr("Apple Music 暂不可用", "Apple Music is unavailable right now")}
        }
        if(!past && keep==null) fileJob=viewModelScope.launch {
            fileInfo.value=tr("正在核验开放音频…", "Checking open audio…")
            try {
                val found=DiscoveryLinks.lookup(query)
                files.value=found.tracks
                fileInfo.value=found.info
            } catch(e: CancellationException){throw e}
            catch(e:Exception){ fileInfo.value=mediaError(e.toString())?:tr("部分文件核验失败，请稍后重试", "Some files could not be checked, please try again later") }
        }
        val sites=if(keepRadio) radioSites() else if(openOnly) MEDIA_SITES else "$CATALOG_SITES OR $MEDIA_SITES"
        val id=listOf(auth,mode,if(past) date else "",sites,query).joinToString("|")
        val now=android.os.SystemClock.elapsedRealtime()
        cache.get(id)?.let { if(now-it.first<300000){
            result.value=it.second.copy(info=tr("目录缓存 · Keenable 0 次请求", "Cached · 0 Keenable requests"));return
        }}
        busy.value=true
        result.value=null
        job=viewModelScope.launch {
            try {
                val secret=if(auth) withContext(Dispatchers.IO){
                    // Told apart from network and parsing errors, so a bad response is never
                    // reported as a lost key. One retry: the keystore can be briefly unavailable.
                    runCatching{vault.load()}.recoverCatching{vault.load()}.getOrElse{throw KeyUnreadable()}
                } else null
                val endpoint=when {past->"time-machine/search";auth->"search";else->"search/public"}
                val body=JSONObject().put("query","$query $sites")
                    .put("max_results",20).put("snippet_max_length",200)
                if(past) body.put("as_of",date+"T23:59:59Z")
                else {
                    body.put("disable_cards",true).put("mode",if(auth && mode==DiscoveryMode.PRO)"pro" else "realtime")
                    // An objective sharpens results on every endpoint, the public one included.
                    body.put("objective",objective ?: if(openOnly)"寻找匹配描述的歌曲、主题曲或原声音乐的视频页面。优先单曲和官方音源，不要整集正片、访谈或花絮。"
                        else "寻找匹配描述的歌曲、歌手或影视原声专辑。优先准确的发行页面，区分动画和真人剧、原唱和翻唱。")
                }
                val builder=Request.Builder().url(if(select) "https://select.keenable.ai/mcp" else "https://api.keenable.ai/v1/"+endpoint).header("X-Keenable-Title","Liyue Music")
                if(secret!=null) builder.header("X-API-Key",secret)
                if(select) builder.header("Accept","application/json, text/event-stream")
                val payload=if(select)selectBody(query,sites) else body
                val call=client.newCall(builder.post(payload.toString().toRequestBody("application/json".toMediaType())).build())
                request=call
                calls.value++
                prefs.edit().putInt("calls",calls.value).apply()
                val output=withContext(Dispatchers.IO) {
                    call.execute().use { r ->
                        if(!r.isSuccessful) return@use DiscoveryResult(emptyList(),when(r.code){
                            401->tr("Key 未通过验证，请在设置里更换", "The key was not accepted. Replace it in Settings")
                            403->tr("当前账号没有该功能权限", "This account does not have access to this feature")
                            429->tr("请求频率受限，请稍后重试", "Too many requests, please try again later")
                            else->tr("搜索未成功 · HTTP ", "Search failed · HTTP ")+r.code
                        })
                        val src=requireNotNull(r.body).source()
                        check(!src.request(2000001L))
                        if(select) return@use selectResult(src.readUtf8()).let{ r->
                            if(openOnly) downloadable(r.rows,tr("SELECT · 费用以控制台为准", "SELECT · see console for cost")) else r
                        }
                        val json=JSONObject(src.readUtf8())
                        val rows=json.getJSONArray("results")
                        val pages=(0 until rows.length()).mapNotNull { i ->
                            val item=rows.optJSONObject(i) ?: return@mapNotNull null
                            musicPage(item.optString("title"),item.optString("url"))
                        }.distinctBy{it.identity}.sortedBy{looksEpisode(it.title)}
                        val total=json.optJSONObject("usage")?.optJSONObject("total")
                        val cost=if(!auth)tr("免费", "Free") else if(total?.has("amount")==true)
                            total.optString("amount")+" "+total.optString("currency") else tr("费用未提供", "cost not given")
                        if(openOnly) downloadable(pages,cost)
                        else DiscoveryResult(pages, (if(pages.isEmpty()) tr("未找到匹配的发行页", "No matching release pages") else tr("${pages.size} 条结果 · ${pages.count{it.media}} 条可下载", "${pages.size} result${if(pages.size==1)"" else "s"} · ${pages.count{it.media}} downloadable"))+" · "+cost)
                    }
                }
                if(output.rows.isNotEmpty()) cache.put(id,now to output)
                if(radio!=null) deliver(output) else result.value=output
            } catch(e:CancellationException){throw e}
            catch(e:Exception){if(isActive){
                val text=when(e){
                    is java.io.IOException->tr("连接失败，请重试", "Connection failed, please try again")
                    is KeyUnreadable->tr("已保存的 Key 读取失败，请在 Keenable 账号里重新粘贴一次", "The saved key could not be read. Paste it again under Keenable account")
                    else->tr("搜索结果格式异常，请稍后重试", "The search results could not be read, please try again later")   // not a key problem: the saved key is untouched
                }
                if(radio!=null) deliver(DiscoveryResult(emptyList(),text)) else message(text)
            }}
            finally {if(isActive) busy.value=false}
        }
    }
    override fun onCleared(){request?.cancel()}
}

/** Keeps only pages that can be saved, for the "downloadable only" filter. */
internal fun downloadable(rows:List<MusicPage>,cost:String):DiscoveryResult {
    val pages=rows.filter{it.media}.sortedBy{looksEpisode(it.title)}
    return DiscoveryResult(pages,(if(pages.isEmpty()) tr("未找到可下载的视频音源", "No downloadable audio found") else tr("${pages.size} 条可下载", "${pages.size} downloadable"))+" · "+cost)
}

internal fun cleanTitle(raw:String):String = raw.substringBefore("-千万正版音乐")
    .substringBefore("_哔哩哔哩").removeSuffix(" - YouTube").removeSuffix("-哔哩哔哩")
    .removeSuffix(" - Apple Music").removeSuffix(" | Spotify").removeSuffix(" on Apple Music")
    .removeSuffix(" - QQ音乐").removeSuffix("-QQ音乐").removePrefix("Listen to ").trim()

private val blanksAndMarks=Regex("[\\s\\p{P}]+")
internal fun titleMatches(query:String,rows:List<MusicPage>):List<MusicPage>{
    fun norm(text:String)=com.wshuai.liyue.player.localSearchKey(text)
        .replace("歸期","归期").replace("轉","转").replace("電視劇","电视剧")
        .replace(blanksAndMarks,"")
    val words=query.trim().split(com.wshuai.liyue.player.SPACES).map(::norm).filter{it.length>=2}
    if(words.isEmpty()) return emptyList()
    val titles=rows.map{norm(it.title)}
    val found=words.filter{word->titles.any{word in it}}
    if(found.isEmpty()) return emptyList()
    val distinct=found.filterNot{it in setOf("原声","ost","动画","配乐","插曲","主题曲","歌曲","专辑","新歌","歌单")}
    val main=distinct.minByOrNull { word-> titles.count { word in it } } ?: return emptyList()
    return rows.filterIndexed{i,_->main in titles[i]}
}
