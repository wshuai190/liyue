package com.wshuai.liyue

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// The big music services, as far as they show themselves to a visitor who has not signed in: the names in playlists,
// albums and charts. NetEase also lets a visitor hear some songs in full; those are played from there. Everything
// else, above all what the services sell to members, is looked up by its name on the sites that play it.

private class Service(val zh: String, val en: String, val host: String, song: String) { val song = Regex(song) }
private val services = listOf(
    Service("网易云音乐", "NetEase", "music.163.com", "https://music\\.163\\.com/song\\?id=\\d+"),
    Service("QQ 音乐", "QQ Music", "y.qq.com", "https://y\\.qq\\.com/n/ryqq/songDetail/\\w+"),
    Service("酷狗音乐", "Kugou", "kugou.com", "https://www\\.kugou\\.com/song/#hash=\\w+"),
    Service("酷我音乐", "Kuwo", "kuwo.cn", "https://www\\.kuwo\\.cn/play_detail/\\d+"),
    Service("咪咕音乐", "Migu", "migu.cn", "https://music\\.migu\\.cn/v3/music/song/\\w+"),
    Service("汽水音乐", "Qishui", "douyin.com", "https://music\\.douyin\\.com/qishui/share/track\\?track_id=\\d+"),
    Service("Apple Music", "Apple Music", "music.apple.com", "https://music\\.apple\\.com/\\S+[?&]i=\\d+\\S*"),
    Service("Deezer", "Deezer", "deezer.com", "https://www\\.deezer\\.com/track/\\d+"),
    Service("TIDAL", "TIDAL", "tidal.com", "https://tidal\\.com/track/\\d+"),
    Service("KKBOX", "KKBOX", "kkbox.com", "https://www\\.kkbox\\.com/\\w\\w/\\w\\w/song/[\\w-]+"),
    Service("Melon", "Melon", "melon.com", "https://www\\.melon\\.com/song/detail\\.htm\\?songId=\\d+"),
    Service("Spotify", "Spotify", "spotify.com", "https://open\\.spotify\\.com/track/[A-Za-z0-9]{10,}"),
)

/** Pages that only name a song, see [SecondSource.place]. */
internal fun isNamed(page: String): Boolean = services.any { page.contains(it.host) && it.song.matches(page) }
/** The name of the service a page belongs to. */
internal fun serviceOf(host: String): String? = services.firstOrNull { host == it.host || host.endsWith("." + it.host) }?.let { tr(it.zh, it.en) }

/** One song of a catalogue. Its names are right as they are, unlike those in video titles. */
private fun named(title: String, artists: List<String>, seconds: Int, page: String, picture: String?, album: String?): Track =
    Track(title, artists.filter { it.isNotBlank() }.joinToString(", "), seconds.takeIf { it > 0 }, page, picture, album?.ifBlank { null }, Source.NAMED)

private fun JSONArray?.objects(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this!!.optJSONObject(it) }
private fun names(o: JSONObject, key: String) = o.optJSONArray(key).objects().map { it.str("name") }

private const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
private val web by lazy { Http.base.newBuilder().callTimeout(12, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build() }
private const val PHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
private fun request(url: String, from: String, browser: String = BROWSER) = Request.Builder().url(url).header("User-Agent", browser).header("Referer", from).build()
private fun text(url: String, from: String, browser: String = BROWSER): String = web.newCall(request(url, from, browser)).execute().use { r ->
    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
    r.body!!.string()
}
private fun ask(url: String, from: String): JSONObject = readable(text(url, from))
private fun readable(json: String) = try { JSONObject(json) } catch (e: JSONException) { throw IOException("unreadable answer", e) }
private fun web(url: String, vararg query: Pair<String, String>) = url.toHttpUrl().newBuilder().apply { query.forEach { addQueryParameter(it.first, it.second) } }.build().toString()
private fun secure(picture: String?) = picture?.replace("http://", "https://")?.takeIf { it.startsWith("https://") }
/** Where a shortened link leads; the link itself when it is none. On the way some pass through addresses without encryption, which Android refuses. */
private fun unfold(link: String, from: String): String {
    var at = link.replace("http://", "https://")
    repeat(4) { at = web.newCall(request(at, from)).execute().use { r -> r.header("Location")?.let { r.request.url.resolve(it)?.toString() } }?.replace("http://", "https://") ?: return at }
    return at
}

internal object NetEase {
    private const val HOME = "https://music.163.com/"
    private val song = Regex("https://music\\.163\\.com/song\\?id=(\\d+)")
    fun owns(page: String) = song.matches(page)
    fun page(id: Long) = "${HOME}song?id=$id"

    /** Songs for some words, of those a visitor hears in full. Blocking. */
    fun search(words: String, most: Int): List<Track> {
        val url = "${HOME}api/cloudsearch/pc".toHttpUrl().newBuilder().addQueryParameter("s", words).addQueryParameter("type", "1").addQueryParameter("limit", "$most").build()
        return found(ask(url.toString(), HOME))
    }
    internal fun found(answer: JSONObject): List<Track> = answer.optJSONObject("result")?.optJSONArray("songs").objects()
        .filter { o -> o.optJSONObject("privilege")?.let { it.optInt("pl") > 0 && it.optInt("st") >= 0 } == true }.mapNotNull(::track)

    private fun track(o: JSONObject): Track? {
        val id = o.optLong("id")
        val album = o.optJSONObject("al")
        // Pictures are only ever loaded from the site's own servers.
        val picture = album?.str("picUrl")?.replace("http://", "https://")?.takeIf { Regex("https://p\\d+\\.music\\.126\\.net/.+").matches(it) }
        return if (id <= 0 || o.str("name").isBlank()) null
        else named(o.str("name"), names(o, "ar"), (o.optLong("dt") / 1000).toInt(), page(id), picture?.let { "$it?param=300y300" }, album?.str("name"))
    }

    private class Sound(val at: Long, val url: String?)
    private val sounds = ConcurrentHashMap<String, Sound>()

    /**
     * The address of a song that a visitor hears in full, by the link the site itself offers for other people's
     * pages. Null for songs it keeps to members or to some countries: for those it leads nowhere. Blocking.
     */
    fun sound(page: String): String? {
        val id = song.matchEntire(page)?.groupValues?.get(1) ?: return null
        sounds[page]?.takeIf { System.currentTimeMillis() - it.at < 10 * 60_000L }?.let { return it.url }
        val to = web.newCall(request("${HOME}song/media/outer/url?id=$id.mp3", HOME)).execute().use { it.header("Location").orEmpty() }
        val url = to.replace("http://", "https://").takeIf { Regex("https://[\\w.-]+\\.music\\.126\\.net/.+").matches(it) }
        if (sounds.size > 500) sounds.clear()
        sounds[page] = Sound(System.currentTimeMillis(), url)
        return url
    }
    fun forget(page: String) { sounds.remove(page) }

    /** Title, singers and picture with the sound, for a file of its own. Blocking. */
    fun details(page: String): SecondSource.Details? {
        val url = sound(page) ?: return null
        val id = song.matchEntire(page)!!.groupValues[1].toLong()
        val t = songs(listOf(id)).firstOrNull() ?: return null
        return SecondSource.Details(t.title, t.artist, t.thumbnail?.replace("300y300", "600y600"), { listOf(url) }, { emptyList() })
    }

    private fun songs(ids: List<Long>): List<Track> = ids.chunked(200).flatMap { some ->
        val url = "${HOME}api/v3/song/detail".toHttpUrl().newBuilder().addQueryParameter("c", JSONArray(some.map { JSONObject().put("id", it) }).toString()).build()
        val byId = ask(url.toString(), HOME).optJSONArray("songs").objects().associateBy { it.optLong("id") }
        some.mapNotNull { byId[it]?.let(::track) }
    }

    private val link = Regex("https?://(?:[\\w-]+\\.)?music\\.163\\.com/.*?\\b(song|playlist|album|toplist)(?:/|\\?(?:[^#]*&)?id=)(\\d+)")
    private val short = Regex("https?://163cn\\.(?:tv|link)/\\w+")

    /** What is behind a link: a song, or the songs of a playlist, an album or a chart. Null for other links. Blocking. */
    fun listed(text: String): SearchResult? {
        val (kind, number) = link.find(if (short.containsMatchIn(text)) unfold(text, HOME) else text)?.destructured ?: return null
        val id = number.toLongOrNull() ?: return null
        return when (kind) {
            "song" -> songs(listOf(id)).firstOrNull()?.let { SearchResult(it.title, listOf(it)) }
            "album" -> ask("${HOME}api/v1/album/$id", HOME).let { o -> list(o.optJSONObject("album")?.str("name").orEmpty(), o.optJSONArray("songs").objects().mapNotNull(::track)) }
            else -> ask("${HOME}api/v6/playlist/detail?id=$id&n=0", HOME).optJSONObject("playlist")?.let { o ->
                list(o.str("name"), songs(o.optJSONArray("trackIds").objects().map { it.optLong("id") }.take(MOST)))
            }
        } ?: throw unreadable(tr("网易云", "NetEase"))
    }
}

internal object QQMusic {
    private const val HOME = "https://y.qq.com/"
    private const val API = "https://c.y.qq.com/v8/fcg-bin/"
    private val song = Regex("https://y\\.qq\\.com/n/ryqq/songDetail/(\\w+)")
    fun owns(page: String) = song.matches(page)

    private fun track(o: JSONObject): Track? {
        // Older lists and newer ones call the same things by different names.
        fun one(vararg keys: String) = keys.firstNotNullOfOrNull { o.str(it).ifBlank { null } }.orEmpty()
        val mid = one("songmid", "mid").takeIf { Regex("\\w{5,40}").matches(it) } ?: return null
        val title = one("songname", "name").ifBlank { return null }
        val album = o.optJSONObject("album")
        val picture = (one("albummid").ifBlank { album?.str("mid").orEmpty() }).takeIf { Regex("\\w{5,40}").matches(it) }
        return named(title, names(o, "singer"), o.optInt("interval"), "${HOME}n/ryqq/songDetail/$mid",
            picture?.let { "https://y.gtimg.cn/music/photo_new/T002R300x300M000$it.jpg" }, one("albumname").ifBlank { album?.str("name").orEmpty() })
    }

    private val link = Regex("https?://(?:[\\w-]+\\.)?y\\.qq\\.com/.*?\\b(songDetail|playsong\\.html|playlist(?:\\.html)?|taoge\\.html|albumDetail|album\\.html|toplist)(?:/(\\w+)|\\?(\\S+))")
    private val short = Regex("https?://c\\d*\\.y\\.qq\\.com/base/fcgi-bin/u\\?\\S+")

    /** What is behind a link, as with NetEase. Blocking. */
    fun listed(text: String): SearchResult? {
        val m = link.find(if (short.containsMatchIn(text)) unfold(short.find(text)!!.value, HOME) else text) ?: return null
        fun asked(vararg keys: String) = keys.firstNotNullOfOrNull { k -> Regex("(?:^|&)$k=(\\w+)").find(m.groupValues[3])?.groupValues?.get(1) }
        fun id(vararg keys: String) = m.groupValues[2].ifEmpty { asked(*keys).orEmpty() }
        val kind = m.groupValues[1]
        return when {
            kind.startsWith("song") || kind.startsWith("playsong") -> id("songmid").ifEmpty { null }?.let { mid ->
                ask("${API}fcg_play_single_song.fcg?songmid=$mid&format=json", HOME).optJSONArray("data").objects().firstOrNull()?.let(::track)?.let { SearchResult(it.title, listOf(it)) }
            }
            kind.startsWith("album") -> ask("${API}fcg_v8_album_info_cp.fcg?albummid=${id("albummid", "albumMid")}&format=json", HOME).optJSONObject("data")
                ?.let { o -> list(o.str("name"), o.optJSONArray("list").objects().mapNotNull(::track)) }
            kind == "toplist" -> ask("${API}fcg_v8_toplist_cp.fcg?topid=${id("topid", "id")}&format=json&page=detail&type=top&song_num=100", HOME)
                .let { o -> list(o.optJSONObject("topinfo")?.str("ListName").orEmpty(), o.optJSONArray("songlist").objects().mapNotNull { it.optJSONObject("data")?.let(::track) }) }
            else -> ask("https://i.y.qq.com/qzone-music/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&format=json&platform=yqq&disstid=${id("id", "disstid")}", HOME)
                .optJSONArray("cdlist").objects().firstOrNull()?.let { o -> list(o.str("dissname"), o.optJSONArray("songlist").objects().mapNotNull(::track).take(MOST)) }
        } ?: throw unreadable(tr(" QQ 音乐", "QQ Music"))
    }
}

private fun unreadable(service: String) = IOException(tr("打不开这个${service}链接，歌单是公开的吗？", "Could not open this $service link. Is the playlist public?"))

/** The other services. Each answers null for a link that is not its own. Blocking. */
internal object Catalogues {
    fun listed(link: String): SearchResult? {
        NetEase.listed(link)?.let { return it }
        QQMusic.listed(link)?.let { return it }
        val own = shorts.find(link)?.let { unfold(it.value, "https://www.kugou.com/") } ?: link
        for ((pattern, load) in loaders) pattern.find(own)?.let { m ->
            val name = serviceOf(own.substringAfter("://").substringBefore('/').substringBefore('?')).orEmpty()
            return try { load(m) } catch (e: JSONException) { null } ?: throw unreadable(name)
        }
        return null
    }

    private val shorts = Regex("https?://(?:t\\d*\\.kugou\\.com|qishui\\.douyin\\.com/s|c\\.migu\\.cn|(?:link\\.|dzr\\.page\\.link|deezer\\.page\\.link)(?:deezer\\.com)?(?:/s)?)/[\\w?=&%./-]+")
    private val loaders: List<Pair<Regex, (MatchResult) -> SearchResult?>> = listOf(
        // ---- Kugou: a list shared from the app, a public list, a chart, a song. Its site shows a visitor only the first songs of a list.
        Regex("kugou\\.com/share/zlist\\.html\\?(\\S+)") to { m ->
            val o = ask("https://m3ws.kugou.com/zlist/list?${m.groupValues[1]}&json=&pagesize=300&page=1&token=", KUGOU)
            val about = o.optJSONArray("info").objects().firstOrNull()
            kugouList(about?.str("name").orEmpty(), 0, o.optJSONObject("list")?.optJSONArray("info"))
        },
        Regex("kugou\\.com/songlist/(gcid_\\w+)") to { m ->
            inside(text("https://m.kugou.com/songlist/${m.groupValues[1]}/", KUGOU, PHONE), "window.\$output")?.optJSONObject("info")?.let { o ->
                val about = o.optJSONObject("listinfo")
                kugouList(about?.str("name").orEmpty(), about?.optInt("count") ?: 0, o.optJSONArray("songs"))
            }
        },
        Regex("kugou\\.com/yy/rank/home/\\d+-(\\d+)") to { m ->
            val pages = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                (1..5).map { async { text("https://www.kugou.com/yy/rank/home/$it-${m.groupValues[1]}.html", KUGOU) } }.awaitAll()
            }
            list(pages[0].substringAfter("<title>", "").substringBefore('_'), pages.flatMap { page ->
                val at = page.indexOf("global.features").let { if (it < 0) -1 else page.indexOf('[', it) }
                if (at < 0) emptyList() else (org.json.JSONTokener(page.substring(at)).nextValue() as? JSONArray).objects()
            }.mapNotNull(::kugou).distinctBy { it.url })
        },
        Regex("kugou\\.com/\\S*hash=(\\w{32})") to { m ->
            ask("https://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=${m.groupValues[1]}", KUGOU).takeIf { it.str("songName").isNotBlank() }?.let { o ->
                one(named(o.str("songName"), o.str("singerName").split('、'), o.optInt("timeLength"), "https://www.kugou.com/song/#hash=${m.groupValues[1].uppercase()}", secure(o.str("album_img").replace("{size}", "240").ifBlank { o.str("imgUrl").replace("{size}", "240") }), null))
            }
        },
        // ---- Kuwo
        Regex("kuwo\\.cn/(?:playlist_detail|newh5app/playlist_detail|h5app/playlist)/(\\d+)") to { m ->
            val o = ask(web("https://nplserver.kuwo.cn/pl.svc", "op" to "getlistinfo", "pid" to m.groupValues[1], "pn" to "0", "rn" to "1000", "encode" to "utf8", "keyset" to "pl2012", "identity" to "kuwo", "pcmp4" to "1", "vipver" to "MUSIC_9.0.5.0_W1", "newver" to "1"), KUWO)
            list(o.str("title"), o.optJSONArray("musiclist").objects().mapNotNull(::kuwo))
        },
        Regex("kuwo\\.cn/rankList\\D*(\\d+)") to { m ->
            val o = ask(web("https://kbangserver.kuwo.cn/ksong.s", "from" to "pc", "fmt" to "json", "pn" to "0", "rn" to "300", "type" to "bang", "data" to "content", "id" to m.groupValues[1], "show_copyright_off" to "0", "pcmp4" to "1", "isbang" to "1"), KUWO)
            list(o.str("name"), o.optJSONArray("musiclist").objects().mapNotNull(::kuwo))
        },
        Regex("kuwo\\.cn/(?:play_detail|newh5app/play_detail|yinyue)/(\\d+)") to { m ->
            ask("https://musicpay.kuwo.cn/music.pay?ver=MUSIC_9.1.1.2_BCS2&src=mbox&op=query&signver=new&action=play&ids=${m.groupValues[1]}", KUWO).optJSONArray("songs").objects().firstOrNull()?.let(::kuwo)?.let(::one)
        },
        // ---- Migu
        Regex("migu\\.cn/\\S*?(?:playlist/|playlist\\?id=|playlistId=|musicListId=|[?&]id=)(\\d+)") to { m ->
            val id = m.groupValues[1]
            val name = ask("https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/v2.0?playlistId=$id", MIGU).optJSONObject("data")?.str("title").orEmpty()
            val songs = (1..20).asSequence().map { page -> ask("https://app.c.nf.migu.cn/MIGUM2.0/v1.0/user/queryMusicListSongs.do?musicListId=$id&pageNo=$page&pageSize=50", MIGU).optJSONArray("list").objects() }
                .takeWhile { it.isNotEmpty() }.flatten().mapNotNull(::migu).distinctBy { it.url }.toList()
            list(name, songs)
        },
        // ---- Qishui
        Regex("douyin\\.com/qishui/share/playlist\\?\\S*?playlist_id=(\\d+)") to { m ->
            inside(text("https://music.douyin.com/qishui/share/playlist?playlist_id=${m.groupValues[1]}", QISHUI), "_ROUTER_DATA")?.optJSONObject("loaderData")?.optJSONObject("playlist_page")?.let { o ->
                list(o.optJSONObject("playlistInfo")?.str("title").orEmpty(), o.optJSONArray("medias").objects().mapNotNull { it.optJSONObject("entity")?.optJSONObject("track") }.mapNotNull(::qishui))
            }
        },
        Regex("douyin\\.com/qishui/share/track\\?\\S*?track_id=(\\d+)") to { m ->
            inside(text("https://music.douyin.com/qishui/share/track?track_id=${m.groupValues[1]}", QISHUI), "_ROUTER_DATA")?.optJSONObject("loaderData")?.optJSONObject("track_page")?.optJSONObject("audioWithLyricsOption")?.let { o ->
                one(named(o.str("trackName"), listOf(o.str("artistName")), o.optDouble("duration", 0.0).toInt(), qishuiPage(m.groupValues[1]), secure(o.str("coverURL")), null))
            }
        },
        // ---- Apple Music: a song of an album, then albums and playlists
        Regex("music\\.apple\\.com/(\\w\\w)/(?:album/\\S*[?&]i=|song/(?:[^/\\s]+/)?)(\\d+)") to { m ->
            ask("https://itunes.apple.com/lookup?id=${m.groupValues[2]}&country=${m.groupValues[1]}", APPLE).optJSONArray("results").objects().firstOrNull()?.let { o ->
                one(named(o.str("trackName"), listOf(o.str("artistName")), (o.optLong("trackTimeMillis") / 1000).toInt(), o.str("trackViewUrl"), secure(o.str("artworkUrl100").replace("100x100", "300x300")), o.str("collectionName")))
            }
        },
        Regex("https?://music\\.apple\\.com/\\w\\w/(?:album|playlist)/[^\\s?#]+") to { m ->
            val page = text(unfold(m.value.replace("http://", "https://"), APPLE), APPLE)
            val data = page.substringAfter("id=\"serialized-server-data\">", "").substringBefore("</script>")
            // The songs of an album have no pictures of their own.
            val cover = page.substringAfter("property=\"og:image\" content=\"", "").substringBefore('"').takeIf { "mzstatic.com/" in it }?.replaceAfterLast('/', "300x300bb.jpg")
            val songs = mutableListOf<Track>()
            fun look(x: Any?) { when (x) {
                is JSONArray -> for (i in 0 until x.length()) look(x.opt(i))
                is JSONObject -> if (x.has("duration") && x.has("artistName") && x.has("title")) apple(x, cover)?.let(songs::add) else for (k in x.keys()) look(x.opt(k))
            } }
            look(if (data.startsWith("[")) JSONArray(data) else readable(data))
            val title = page.substringAfter("<title>", "").substringBefore("</title>").trim('\u200e', ' ').replace("&amp;", "&").split(" - ").first()
            list(title, songs.distinctBy { it.url })
        },
        // ---- TIDAL, from the player it offers for other people's pages
        Regex("tidal\\.com/(?:browse/)?(track|album|playlist)/([\\w-]+)") to { m ->
            val page = text("https://embed.tidal.com/${m.groupValues[1]}s/${m.groupValues[2]}", TIDAL)
            val name = Regex("<h1 class=\"media-\\w+\" title=\"\\w+: ([^\"]*)\"").find(page)?.let { plain(it.groupValues[1]) }.orEmpty()
            if (m.groupValues[1] == "track") one(named(name, tidalSingers(page), 0, "https://tidal.com/track/${m.groupValues[2]}", tidalPicture(page), null))
            else list(name, tidal(page))
        },
        // ---- Charts of KKBOX (Taiwan) and Melon (Korea). Neither says how long a song is.
        Regex("kma\\.kkbox\\.com/charts/\\S*?cate(?:gory)?=(\\d+)") to { m ->
            val o = ask(web("https://kma.kkbox.com/charts/api/v1/daily", "category" to m.groupValues[1], "lang" to "tc", "limit" to "50", "terr" to "tw", "type" to "song"), "https://kma.kkbox.com/")
            list(tr("KKBOX 日榜", "KKBOX daily chart"), o.optJSONObject("data")?.optJSONObject("charts")?.optJSONArray("song").objects().mapNotNull(::kkbox))
        },
        Regex("https?://www\\.melon\\.com/chart/\\S*") to { m -> list(tr("Melon 榜单", "Melon chart"), melon(text(m.value.replace("http://", "https://"), "https://www.melon.com/"))) },
        // ---- Deezer
        Regex("deezer\\.com/(?:\\w\\w/)?(track|album|playlist)/(\\d+)") to { m ->
            val o = ask("https://api.deezer.com/${m.groupValues[1]}/${m.groupValues[2]}", DEEZER)
            if (m.groupValues[1] == "track") deezer(o, null)?.let(::one)
            else list(o.str("title"), (if (m.groupValues[1] == "album") o.optJSONObject("tracks")?.optJSONArray("data") else ask("https://api.deezer.com/playlist/${m.groupValues[2]}/tracks?limit=$MOST", DEEZER).optJSONArray("data"))
                .objects().mapNotNull { deezer(it, if (m.groupValues[1] == "album") o else null) })
        },
    )

    private const val KUGOU = "https://www.kugou.com/"
    private const val KUWO = "https://www.kuwo.cn/"
    private const val MIGU = "https://music.migu.cn/"
    private const val QISHUI = "https://music.douyin.com/"
    private const val APPLE = "https://music.apple.com/"
    private const val TIDAL = "https://tidal.com/"
    private const val DEEZER = "https://www.deezer.com/"
    private fun kuwoPage(id: String) = "https://www.kuwo.cn/play_detail/$id"
    private fun qishuiPage(id: String) = "https://music.douyin.com/qishui/share/track?track_id=$id"

    private fun one(t: Track) = t.takeIf { it.title.isNotBlank() && isNamed(it.url!!) }?.let { SearchResult(it.title, listOf(it)) }

    private val mark = Regex("<[^>]*>")
    private fun plain(html: String) = html.replace(mark, "").replace("&#39;", "'").replace("&#x27;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&").trim()

    private val tidalRow = Regex("<list-item[^>]*product-id=\"(\\d+)\"[^>]*product-type=\"track\".*?</list-item>", RegexOption.DOT_MATCHES_ALL)
    private fun tidalSingers(page: String) = Regex("<a href=\"https://tidal\\.com/(?:browse/)?artist/\\d+\"[^>]*>(.*?)</a>").findAll(page.substringBefore("<list-item")).map { plain(it.groupValues[1]) }.distinct().toList()
    private fun tidalPicture(page: String) = Regex("https://resources\\.tidal\\.com/images/[\\w/-]+/\\d+x\\d+\\.jpg").find(page)?.value?.replaceAfterLast('/', "320x320.jpg")
    internal fun tidal(page: String): List<Track> {
        fun part(row: String, name: String) = plain(Regex("slot=\"$name\"[^>]*>(.*?)</(?:span|time)>", RegexOption.DOT_MATCHES_ALL).find(row)?.groupValues?.get(1).orEmpty().replace("</a>", ", </a>")).trim(',', ' ')
        // In an album only the album itself names its singer.
        val singers = tidalSingers(page)
        val picture = tidalPicture(page)
        return tidalRow.findAll(page).mapNotNull { m ->
            val title = part(m.value, "title").ifBlank { return@mapNotNull null }
            named(title, part(m.value, "artist").split(", ").filter { it.isNotBlank() }.ifEmpty { singers }, part(m.value, "duration").split(':').fold(0) { sum, n -> sum * 60 + (n.toIntOrNull() ?: 0) }, "https://tidal.com/track/${m.groupValues[1]}", picture, null)
        }.toList()
    }
    internal fun kkbox(o: JSONObject): Track? {
        val page = o.str("song_url").substringBefore('?')
        return if (!isNamed(page)) null else named(o.str("song_name").ifBlank { return null }, listOf(o.str("artist_name")), 0, page, secure(o.optJSONObject("cover_image")?.str("small")?.ifBlank { null } ?: o.optJSONObject("cover_image")?.str("normal")), o.str("album_name"))
    }
    private val melonRow = Regex("<tr[^>]*data-song-no=\"(\\d+)\".*?</tr>", RegexOption.DOT_MATCHES_ALL)
    internal fun melon(page: String): List<Track> = melonRow.findAll(page).mapNotNull { m ->
        fun part(rank: String) = plain(Regex("class=\"ellipsis rank$rank\">.*?<a [^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(m.value)?.groupValues?.get(1).orEmpty())
        named(part("01").ifBlank { return@mapNotNull null }, listOf(part("02")), 0, "https://www.melon.com/song/detail.htm?songId=${m.groupValues[1]}", Regex("https://cdnimg\\.melon\\.co\\.kr/[^\"?]+").find(m.value)?.value, part("03"))
    }.distinctBy { it.url }.toList()

    /** The object that a page's script gives to [name]. */
    internal fun inside(page: String, name: String): JSONObject? {
        val at = page.indexOf(name).takeIf { it >= 0 } ?: return null
        val from = page.indexOf('{', at).takeIf { it >= 0 } ?: return null
        return org.json.JSONTokener(page.substring(from)).nextValue() as? JSONObject
    }

    private fun kugouList(name: String, count: Int, rows: JSONArray?): SearchResult? {
        val songs = rows.objects().mapNotNull(::kugou)
        val title = name.ifBlank { tr("酷狗歌单", "Kugou playlist") }
        // A shared list does not even say how many songs there are; ten is all that is shown of it.
        return list(if (count == 0 && songs.size == 10) tr("$title（酷狗网页最多公开 10 首）", "$title (Kugou's site shows no more than 10 songs)") else if (count > songs.size) tr("$title（共 $count 首，酷狗网页只公开前 ${songs.size} 首）", "$title (Kugou's site shows only the first ${songs.size} of $count)") else title, songs)?.copy(collection = title)
    }
    /** Kugou writes singers and song into one name: "A、B - Song". */
    internal fun kugou(o: JSONObject): Track? {
        val name = listOf("name", "filename", "FileName").firstNotNullOfOrNull { k -> o.str(k).ifBlank { null } }.orEmpty().removeSuffix(".mp3")
        val hash = o.str("hash").ifBlank { o.str("Hash") }.uppercase().takeIf { Regex("\\w{32}").matches(it) } ?: return null
        val title = name.substringAfter(" - ").ifBlank { return null }
        val seconds = o.optInt("timeLen").takeIf { it > 0 } ?: (o.optLong("timelen") / 1000).toInt()
        val picture = (o.str("cover").ifBlank { o.optJSONObject("trans_param")?.str("union_cover").orEmpty() }).replace("{size}", "240").ifBlank { null }
        return named(title, if (" - " in name) name.substringBefore(" - ").split('、') else emptyList(), seconds, "https://www.kugou.com/song/#hash=$hash", secure(picture), o.optJSONObject("albuminfo")?.str("name"))
    }
    internal fun kuwo(o: JSONObject): Track? {
        val id = o.str("id").ifBlank { o.str("rid") }.takeIf { Regex("\\d+").matches(it) } ?: return null
        fun plain(key: String) = o.str(key).replace("&nbsp;", " ").replace("&amp;", "&").trim()
        return named(plain("name").ifBlank { return null }, plain("artist").split('&'), (o.str("song_duration").ifBlank { o.str("duration") }).toIntOrNull() ?: 0, kuwoPage(id), secure(o.str("albumpic").ifBlank { o.str("albumPic") }.ifBlank { null }), plain("album"))
    }
    internal fun migu(o: JSONObject): Track? {
        val id = o.str("copyrightId").takeIf { Regex("\\w+").matches(it) } ?: return null
        val length = o.str("length").split(':').fold(0) { sum, n -> sum * 60 + (n.toIntOrNull() ?: 0) }
        return named(o.str("songName").ifBlank { return null }, o.str("singer").split('|', '、'), length, "https://music.migu.cn/v3/music/song/$id", secure(o.optJSONArray("albumImgs").objects().firstOrNull()?.str("img")), o.str("album"))
    }
    internal fun qishui(o: JSONObject): Track? {
        val cover = o.optJSONObject("album")?.optJSONObject("url_cover")
        val picture = cover?.optJSONArray("urls")?.optString(0)?.takeIf { it.startsWith("https://") }?.let { "$it${cover.str("uri")}~c5_300x300.jpg" }
        return named(o.str("name").ifBlank { return null }, names(o, "artists"), (o.optLong("duration") / 1000).toInt(), qishuiPage(o.str("id").ifBlank { return null }), picture, o.optJSONObject("album")?.str("name"))
    }
    internal fun apple(o: JSONObject, cover: String? = null): Track? {
        val page = o.optJSONObject("contentDescriptor")?.str("url").orEmpty()
        val art = o.optJSONObject("artwork")?.optJSONObject("dictionary")?.str("url")?.replace("{w}", "300")?.replace("{h}", "300")?.replace("{c}", "bb")?.replace("{f}", "jpg")
        return if (!isNamed(page)) null else named(o.str("title"), listOf(o.str("artistName")), (o.optLong("duration") / 1000).toInt(), page, secure(art ?: cover), null)
    }
    internal fun deezer(o: JSONObject, album: JSONObject?): Track? {
        val from = album ?: o.optJSONObject("album")
        return named(o.str("title").ifBlank { return null }, listOf(o.optJSONObject("artist")?.str("name").orEmpty()), o.optInt("duration"), "https://www.deezer.com/track/${o.optLong("id")}", secure(from?.str("cover_medium")), from?.str("title"))
    }
}

/** Charts that the services keep for everybody: name and link. */
internal fun publicLists(): List<Pair<String, String>> = listOf(
    tr("网易云热歌榜", "NetEase hot songs") to "https://music.163.com/playlist?id=3778678",
    tr("网易云新歌榜", "NetEase new songs") to "https://music.163.com/playlist?id=3779629",
    tr("网易云飙升榜", "NetEase rising songs") to "https://music.163.com/playlist?id=19723756",
    tr("QQ 热歌榜", "QQ hot songs") to "https://y.qq.com/n/ryqq/toplist/26",
    tr("QQ 新歌榜", "QQ new songs") to "https://y.qq.com/n/ryqq/toplist/27",
    tr("KKBOX 华语日榜", "KKBOX Mandarin") to "https://kma.kkbox.com/charts/daily/song?lang=tc&terr=tw&cate=297",
    tr("Melon 韩国榜", "Melon top 100") to "https://www.melon.com/chart/index.htm",
    tr("Spotify 全球榜", "Spotify global top 50") to "https://open.spotify.com/playlist/37i9dQZEVXbMDoHDwVN2tF",
    tr("酷狗 TOP500", "Kugou top 500") to "https://www.kugou.com/yy/rank/home/1-8888.html",
    tr("酷我热歌榜", "Kuwo hot songs") to "https://www.kuwo.cn/rankList/16",
)

private const val MOST = 1_000
private fun list(name: String, songs: List<Track>): SearchResult? {
    val title = name.ifBlank { tr("歌单", "Playlist") }
    return if (songs.isEmpty()) null else SearchResult(title, songs, collection = title)
}
