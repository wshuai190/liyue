package com.wshuai.liyue

import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.toTraditional

// Query planning, ranking and file selection for open audio on the Internet Archive.
// Everything here is pure so it can be unit tested without the network.

private val ccCodes = setOf("by", "by-sa", "by-nc", "by-nd", "by-nc-sa", "by-nc-nd")
private val ccVersion = Regex("[1-4]\\.[05]")
private val ccRegion = Regex("[a-z]{2,6}")

/**
 * Short label for a licence that permits downloading a personal copy: CC0, the public domain
 * mark, or one of the six standard Creative Commons licences. Anything else is null.
 * Saved with downloads, so it stays the same in every interface language; show it with [label].
 */
internal fun openLicense(raw: String): String? {
    val u = raw.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
    if (!u.startsWith("creativecommons.org/")) return null
    var p = u.removePrefix("creativecommons.org/").trimEnd('/').split('/')
    if (p.size > 1 && (p.last().startsWith("deed") || p.last().startsWith("legalcode"))) p = p.dropLast(1)
    return when {
        p == listOf("publicdomain", "zero", "1.0") -> "CC0"
        p == listOf("publicdomain", "mark", "1.0") || p == listOf("licenses", "publicdomain") -> "公有领域"
        p.size in 3..4 && p[0] == "licenses" && p[1] in ccCodes && ccVersion.matches(p[2]) &&
            (p.size == 3 || ccRegion.matches(p[3])) -> "CC " + p[1].uppercase() + " " + p[2]
        else -> null
    }
}

/** One search word with every spelling the catalogue may use for it. */
internal data class OpenTerm(val word: String, val forms: List<String>) {
    /** The word as typed, in simplified and traditional form; the rest of [forms] are aliases. */
    val native get() = forms.take(if (forms.size > 1 && forms[1] == toTraditional(word)) 2 else 1)
    /** Describes a kind of release rather than naming one. */
    val style get() = word in styleWords
}
private val styleWords = setOf("ost", "原声", "配乐", "动画", "电影", "电视剧", "主题曲", "插曲", "片尾曲", "片头曲",
    "纯音乐", "轻音乐", "live", "现场", "伴奏", "翻唱", "专辑", "合集", "soundtrack", "instrumental")

// The archive's metadata is mostly English, so common Chinese music words also search their
// English names (and the reverse).
private val aliases: Map<String, List<String>> = run {
    val pairs = listOf(
        "古琴" to "guqin", "古筝" to "guzheng", "琵琶" to "pipa", "二胡" to "erhu", "笛子" to "dizi",
        "竹笛" to "dizi", "洞箫" to "xiao", "唢呐" to "suona", "扬琴" to "yangqin", "葫芦丝" to "hulusi",
        "钢琴" to "piano", "吉他" to "guitar", "小提琴" to "violin", "大提琴" to "cello", "口琴" to "harmonica",
        "京剧" to "peking opera", "昆曲" to "kunqu", "粤剧" to "cantonese opera",
        "古风" to "chinese traditional", "国风" to "chinese traditional", "中国风" to "chinese traditional",
        "民乐" to "chinese folk", "民歌" to "folk song", "古典" to "classical", "纯音乐" to "instrumental",
        "轻音乐" to "easy listening", "原声" to "soundtrack", "ost" to "soundtrack", "配乐" to "soundtrack",
        "雷雨" to "thunderstorm", "雨声" to "rain", "白噪音" to "white noise", "海浪" to "ocean waves",
        "冥想" to "meditation", "禅" to "zen", "春节" to "chinese new year", "摇篮曲" to "lullaby",
    )
    val map = linkedMapOf<String, MutableList<String>>()
    for ((zh, en) in pairs) {
        map.getOrPut(zh) { mutableListOf() }.add(en)
        if (' ' !in en) map.getOrPut(en) { mutableListOf() }.add(zh)
    }
    map["古风"]!!.add("chinese folk")
    map
}
// Words that describe "music" in general. They narrow nothing, so they are not required.
private val generic = setOf("音乐", "歌曲", "歌", "曲", "曲子", "music", "song", "songs", "mp3", "新歌", "下载", "免费", "的")
private val wordPattern = Regex("[\\p{L}\\p{N}]+")

internal fun openKey(text: String) = localSearchKey(text)

internal fun openTerms(input: String): List<OpenTerm> {
    val words = wordPattern.findAll(openKey(input)).map { it.value }.distinct().toList()
    val useful = words.filterNot { it in generic }.ifEmpty { words }
    return useful.take(5).map { w ->
        OpenTerm(w, (listOf(w, toTraditional(w)) + aliases[w].orEmpty()).distinct())
    }
}

internal enum class OpenTier {
    /** Every word in the title, creator or subject. */
    STRICT,
    /** Every word anywhere in the item, including its description. */
    WIDE,
    /** Any of the words in the title, creator or subject. */
    ANY;

    /** What to tell the listener about looser matches; empty for [STRICT]. */
    val note: String get() = when (this) {
        STRICT -> ""
        WIDE -> tr("含简介匹配", "includes description matches")
        ANY -> tr("含部分关键词匹配", "includes partial matches")
    }
}

internal fun openTiers(terms: List<OpenTerm>) =
    if (terms.size > 1 && terms.any { !it.style }) listOf(OpenTier.STRICT, OpenTier.WIDE, OpenTier.ANY)
    else listOf(OpenTier.STRICT, OpenTier.WIDE)

// Collections that are not music a listener can keep: stream-only items, sermons and podcasts.
private const val OPEN_BASE = "mediatype:audio AND licenseurl:*creativecommons.org* AND format:MP3 AND " +
    "NOT collection:(stream_only OR audio_sermons OR audio_religion OR podcasts OR radioprograms)"

internal fun openQuery(terms: List<OpenTerm>, tier: OpenTier): String {
    require(terms.isNotEmpty())
    fun any(t: OpenTerm) = t.forms.joinToString(" OR ", "(", ")") { "\"$it\"" }
    fun fields(t: OpenTerm) = any(t).let { "(title:$it OR creator:$it OR subject:$it)" }
    val body = when (tier) {
        OpenTier.STRICT -> terms.joinToString(" AND ", transform = ::fields)
        OpenTier.WIDE -> terms.joinToString(" AND ", transform = ::any)
        OpenTier.ANY -> terms.filterNot { it.style }.also { require(it.isNotEmpty()) }
            .joinToString(" OR ", "(", ")", transform = ::fields)
    }
    return "$OPEN_BASE AND $body"
}

internal data class OpenDoc(
    val id: String, val title: String = "", val creator: String = "", val subject: String = "",
    val collections: List<String> = emptyList(), val downloads: Long = 0,
)

// Collections whose licences come from the publishing platform rather than an anonymous upload.
private val curated = setOf("jamendo-albums", "netlabels", "freemusicarchive", "radio-aporee-maps", "librivoxaudio")
internal fun curatedOpen(collections: List<String>) = collections.any { it in curated }

private fun hits(text: String, t: OpenTerm, forms: List<String> = t.forms): Boolean {
    val key = openKey(text)
    return forms.any { openKey(it) in key }
}

// A hit on the word itself counts double a hit on an alias: "pipa" is also Spanish for a pipe.
internal fun openScore(doc: OpenDoc, terms: List<OpenTerm>): Int = terms.sumOf { t ->
    when {
        hits(doc.title, t, t.native) -> 16
        hits(doc.creator, t, t.native) -> 10
        hits(doc.subject, t, t.native) -> 6
        hits(doc.title, t) -> 8
        hits(doc.creator, t) -> 5
        hits(doc.subject, t) -> 3
        else -> 0
    }.toInt()
} + if (curatedOpen(doc.collections)) 2 else 0

/**
 * Whether a partial match is still about the search: at least half of the words are in the
 * title, creator or subject, and one of them names something rather than a kind of release.
 */
internal fun keepLoose(doc: OpenDoc, terms: List<OpenTerm>): Boolean {
    val text = doc.title + " " + doc.creator + " " + doc.subject
    val found = terms.filter { hits(text, it) }
    return found.size * 2 >= terms.size && found.any { !it.style }
}

/** Best matches first: title over creator over subject, then curated sources, then popularity. */
internal fun rankOpen(docs: List<OpenDoc>, terms: List<OpenTerm>): List<OpenDoc> =
    docs.distinctBy { it.id }.sortedWith(
        compareByDescending<OpenDoc> { openScore(it, terms) }.thenByDescending { it.downloads }
    )

internal data class OpenFile(
    val name: String, val title: String = "", val artist: String = "", val size: Long = 0,
    val original: Boolean = true, val restricted: Boolean = false,
) {
    val display get() = title.takeUnless { it.isBlank() || garbled(it) } ?: name.substringBeforeLast('.')
}

/** Text whose bytes were read in the wrong charset shows up as runs of Latin-1 symbols. */
internal fun garbled(text: String) = text.count { it in '\u0080'..'\u00bf' } >= 2 && text.none { it > '\u00ff' }

/**
 * Chooses up to [limit] MP3 files from one item. The item already matched the search, so its files
 * do not each have to repeat the search words; files whose own title matches simply come first.
 * Lower-bitrate derivatives are skipped when the item has original MP3 files.
 */
internal fun pickFiles(files: List<OpenFile>, terms: List<OpenTerm>, limit: Int = 3): List<OpenFile> {
    val mp3 = files.filter {
        it.name.endsWith(".mp3", true) && '/' !in it.name && '\\' !in it.name && !it.restricted &&
            it.size in 1..MAX_OPEN_BYTES
    }
    val pool = mp3.filter { it.original }.ifEmpty { mp3 }
    return pool.distinctBy { openKey(it.display) }
        .map { f -> f to terms.count { hits(f.display + " " + f.artist, it) } }
        .sortedByDescending { it.second }
        .let { ranked -> ranked.take(if (ranked.firstOrNull()?.second == 0) minOf(2, limit) else limit) }
        .map { it.first }
}

/** A song in a commercial catalogue. */
internal data class CatalogSong(val artist: String, val title: String, val album: String = "")

private val squeeze = Regex("[\\s\\p{P}\\p{S}]+")
private fun flat(s: String) = openKey(s).replace(squeeze, "")
private fun ascii(s: String) = s.all { it.code < 128 }

/**
 * True when an anonymously uploaded item looks like a commercial recording: a catalogue entry
 * whose artist matches the item's creator (or, without a creator, appears in its titles) and whose
 * song or album title appears in the item's titles. Such uploads are usually mislabelled, so they
 * are hidden instead of offered for download.
 */
internal fun looksCommercial(creator: String, titles: List<String>, songs: List<CatalogSong>): Boolean {
    val who = flat(creator)
    val text = titles.map(::flat).filter { it.isNotEmpty() }
    return songs.any { song ->
        val artist = flat(song.artist)
        if (artist.length < 2) return@any false
        val sameArtist = when {
            who.isNotEmpty() -> if (ascii(artist)) who == artist else artist in who
            else -> (!ascii(artist) || artist.length >= 4) && text.any { artist in it }
        }
        sameArtist && listOf(song.title, song.album).map(::flat).any { name ->
            name.length >= 2 && text.any { name in it }
        }
    }
}

private val bracketed = Regex("[\\[(（【][^\\])）】]{0,80}[\\])）】]")
private val wordBreaks = Regex("[\\s\\-–—_:：|/]+")
private val numeric = Regex("^[\\p{N}\\p{P}]+$")

/** Catalogue search text for an item: creator and title without tags such as [192kHz] or disc numbers. */
internal fun catalogTerm(creator: String, title: String): String {
    val who = creator.trim()
    var name = title.replace(bracketed, " ")
    if (who.isNotEmpty()) name = name.replace(who, " ", ignoreCase = true)
    val words = name.split(wordBreaks).filter { it.isNotBlank() && !numeric.matches(it) }
    return (who + " " + words.joinToString(" ")).trim().take(100)
}

private val ripped = Regex("(?i)cd\\s?rip|\\bweb\\s?rip|\\bvinyl\\s?rip|\\b320\\s?kbps|\\bflac\\b|discography|\\brecords? (ltd|inc|co)\\b|polygram|polydor|sony music|universal music|warner music|\\bemi\\b|唱片公司|无损|專輯下載|专辑下载")

/** An anonymous upload that describes itself as a rip of a commercial release. */
internal fun looksRipped(vararg text: String) = text.any { ripped.containsMatchIn(it) }

internal const val DOUBTFUL_LICENSE = "许可存疑"

internal data class OpenFound(val tracks: List<Track>, val tier: OpenTier = OpenTier.STRICT, val hidden: Int = 0) {
    val info: String
        get() {
            val doubtful = tracks.count { it.license == DOUBTFUL_LICENSE }
            val hid = if (doubtful > 0) tr(" · $doubtful 条许可存疑", " · $doubtful with unverified licence") else ""
            if (tracks.isEmpty()) return tr("Internet Archive 暂无匹配的开放音频$hid", "No matching open audio on the Internet Archive$hid")
            return tr("可保存 · ${tracks.size}", "Available to save · ${tracks.size}") + (if (tier.note.isEmpty()) "" else " · ${tier.note}") + hid
        }
}
