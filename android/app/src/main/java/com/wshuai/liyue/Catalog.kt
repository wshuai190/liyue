package com.wshuai.liyue

import com.wshuai.liyue.player.SPACES
import com.wshuai.liyue.player.localSearchKey
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.*

data class SongRef(val title:String,val artist:String,val origin:String,val durationMs:Long=0) {
    val query get() = "$artist $title".trim().take(200)
    val key get() = songKey(title,artist)
}
internal fun songKey(title:String, artist:String) =
    listOf(title,artist).joinToString("|"){localSearchKey(it).trim().replace(SPACES," ")}

// Apple's public iTunes Search API (no key): song metadata for a free-text query.
internal fun catalogUrl(query:String) = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
    .addQueryParameter("term",query).addQueryParameter("media","music")
    .addQueryParameter("entity","song").addQueryParameter("country","tw")
    .addQueryParameter("limit","15").build()

private fun JSONObject.field(k:String)=(opt(k) as? String)?.trim()?.take(160).orEmpty()
private fun JSONArray.objects()=(0 until length()).asSequence().mapNotNull{optJSONObject(it)}

internal fun catalogPages(json:JSONObject) = json.optJSONArray("results")?.objects()?.mapNotNull { r ->
    val title=r.field("trackName")
    val artist=r.field("artistName")
    if(title.isBlank() || artist.isBlank()) return@mapNotNull null
    val page=musicPage("$title · $artist", r.optString("trackViewUrl")) ?: return@mapNotNull null
    if(!page.identity.startsWith("music.apple.com:song/")) return@mapNotNull null
    page.copy(song=SongRef(title,artist,"Apple Music",r.optLong("trackTimeMillis")),album=r.field("collectionName"))
}?.distinctBy{it.identity}?.take(15)?.toList().orEmpty()

// Only read metadata. Never execute backup plugins, read their settings, or follow embedded URLs.
internal fun importSongs(raw:String):List<SongRef>{
    val rows=mutableListOf<SongRef>()
    fun add(r:JSONObject, source:String){
        val dl=r.has("song_name")
        val title=r.field(if(dl)"song_name" else "title")
        val artist=if(dl) r.field("singers") else r.optJSONArray("artists")?.objects()
            ?.map{it.field("name")}?.filter{it.isNotBlank()}?.joinToString(", ")?.take(160) ?: r.field("artist")
        if(title.isNotBlank() && artist.isNotBlank()){
            require(rows.size<3000)
            val duration=when{
                dl -> r.optLong("duration_s").takeIf{it in 1..86400}?.times(1000)?:0L
                source=="Nuclear" -> r.optLong("durationMs")
                source=="MusicLake" -> r.optLong("duration")
                else -> 0L
            }
            rows+=SongRef(title,artist,if(dl)"musicdl" else source,duration)
        }
    }
    val doc=JSONTokener(raw.removePrefix("\uFEFF")).nextValue()
    if(doc is JSONArray) doc.objects().forEach{add(it,"MusicLake")}
    if(doc is JSONObject) when{
        doc.has("playlist")->doc.getJSONObject("playlist").getJSONArray("items").objects()
            .mapNotNull{it.optJSONObject("track")}.forEach{add(it,"Nuclear")}
        doc.has("sections") || doc.has("musicSheets")->(doc.optJSONObject("sections")?:doc)
            .getJSONArray("musicSheets").objects().forEach{ sheet->
                sheet.optJSONArray("musicList")?.objects()?.forEach{add(it,"MusicFree")}
            }
        else->add(doc,"MusicLake")
    }
    require(rows.isNotEmpty())
    return rows.distinctBy{it.key}
}
internal fun saveRefs(rows:List<SongRef>)=JSONArray().apply{
    rows.forEach{put(JSONArray(listOf(it.title,it.artist,it.origin,it.durationMs)))}
}.toString()
internal fun readRefs(raw:String):List<SongRef> {
    val list=JSONArray(raw)
    return (0 until list.length()).map{list.getJSONArray(it)}.map{
        SongRef(it.getString(0),it.getString(1),it.getString(2),it.optLong(3))
    }
}

// Version and duration checks for matching an imported song to a local file; local metadata only.
private val versions=Regex("""(?i)\b(?:live|cover|remix|karaoke|instrumental|acoustic|sped up|slowed)\b|現場|现场|翻唱|伴奏|混音|演唱會|演唱会""")
private val credit=Regex("""[（(][^()（）]{0,100}(?:主题曲|主題曲|片尾曲|插曲|片头曲|片頭曲)[）)]$""")
private fun titleCore(s:String):String{
    val title=localSearchKey(s)
    return if(versions.containsMatchIn(title)) title else title.replace(credit,"").trim()
}
internal fun recordingKey(title:String,artist:String)=songKey(titleCore(title),artist)
internal fun SongRef.matchesLocal(localTitle:String,localArtist:String,ms:Long):Boolean =
    recordingKey(title,artist)==recordingKey(localTitle,localArtist) &&
        (durationMs<=0 || ms<=0 || kotlin.math.abs(durationMs-ms)<=10000)

private val joints=Regex("[\\s\\p{P}·]+")
internal fun aggregate(catalog:List<MusicPage>,web:List<MusicPage>):List<List<MusicPage>>{
    val groups=linkedMapOf<String,MutableList<MusicPage>>()
    val lookup=mutableMapOf<String,MutableSet<String>>()
    fun norm(s:String)=localSearchKey(s).replace("電視劇","电视剧").replace(joints,"")
    for(row in (catalog+web).distinctBy{it.identity}){
        val song=row.song
        val id=if(song!=null){
            val key=song.key
            listOf(song.artist+song.title,song.title+song.artist,song.title).forEach{
                lookup.getOrPut(norm(it)){mutableSetOf()}.add(key)
            }
            key
        }else lookup[norm(row.title)]?.singleOrNull() ?: row.identity
        groups.getOrPut(id){mutableListOf()}.add(row)
    }
    return groups.values.toList()
}
