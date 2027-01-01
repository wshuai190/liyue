package com.wshuai.liyue.player

import com.wshuai.liyue.tr
import java.text.Normalizer

// The library arranged by show, for the works page. Pure, so it can be unit-tested.

/** What a song is in its show, in the order the works page lists them. */
internal enum class SongRole(private val zh: String, private val en: String, val pattern: Regex?) {
    THEME("主题曲", "Theme songs", Regex("主题曲|主题歌|theme song")),
    OPENING("片头曲", "Openings", Regex("片头|opening|(?<![a-z])op\\d*(?![a-z])")),
    ENDING("片尾曲", "Endings", Regex("片尾|ending|(?<![a-z])ed\\d*(?![a-z])")),
    INSERT("插曲", "Insert songs", Regex("插曲|insert song")),
    CHARACTER("角色曲", "Character songs", Regex("角色曲|人物曲|印象曲|character song")),
    SCORE("原声/纯音乐", "Score", Regex("原声|(?<![a-z])ost(?![a-z])|纯音乐|配乐|伴奏|(?<![a-z])bgm(?![a-z])|instrumental|soundtrack")),
    OTHER("其他", "Other", null);

    val label get() = tr(zh, en)
}

// "片尾主题曲" is an ending song and "OST 插曲" an insert song, so the vaguer words come last.
private val roleOrder = listOf(SongRole.OPENING, SongRole.ENDING, SongRole.INSERT, SongRole.CHARACTER, SongRole.THEME, SongRole.SCORE)

/** The part of a library track that says which show it belongs to. */
internal data class WorkTrack(
    val title: String, val artist: String, val album: String?, val folder: String?, val fileName: String, val durationMs: Long,
)

/** [index] is the track's position in the list given to [groupWorks]. */
internal data class WorkMember(val index: Int, val role: SongRole)

/** One show. [members] are ordered by role; [songs] are the different song names among them. */
internal data class WorkGroup(val name: String, val members: List<WorkMember>, val durationMs: Long, val songs: List<String>)

/** The original video title and the title tag decide; an album such as "… 原声带" only when they say nothing. */
internal fun roleOf(title: String, fileName: String, album: String?): SongRole {
    fun find(text: String): SongRole? =
        localSearchKey(text).let { key -> roleOrder.firstOrNull { it.pattern!!.containsMatchIn(key) } }
    return find("$fileName $title") ?: album?.let(::find) ?: SongRole.OTHER
}

/** Shows in the library, the one with the most tracks first. Tracks of no known show are left out. */
internal fun groupWorks(tracks: List<WorkTrack>): List<WorkGroup> {
    val named = tracks.map { workOf(it.title, it.album) ?: workOf(it.fileName) }
    val names = named.filterNotNull().toSet()
    // A folder or album that is exactly a show's name also counts, including shows that only
    // another track's 《》 title revealed.
    fun exact(text: String?): String? = text?.let { localSearchKey(it).trim() }
        ?.takeIf { it.isNotEmpty() && (it in names || workOf(it) == it) }
    val byWork = linkedMapOf<String, MutableList<Int>>()
    tracks.forEachIndexed { i, t ->
        val work = named[i] ?: exact(t.album) ?: exact(t.folder) ?: return@forEachIndexed
        byWork.getOrPut(work) { mutableListOf() } += i
    }
    return byWork.map { (work, positions) ->
        val members = positions.map { WorkMember(it, roleOf(tracks[it].title, tracks[it].fileName, tracks[it].album)) }
            .sortedBy { it.role.ordinal }
        val songs = members.map { lyricQuery(tracks[it.index].title, tracks[it.index].artist).first }
            .filter { it.isNotBlank() && it != work }.distinctBy(::songNameKey)
        WorkGroup(work, members, positions.sumOf { tracks[it].durationMs.coerceAtLeast(0) }, songs)
    }.sortedByDescending { it.members.size }
}

/** "45 分钟", "1 小时 5 分", or "" when unknown. */
internal fun workLength(ms: Long): String {
    if (ms <= 0) return ""
    val minutes = ((ms + 30_000) / 60_000).coerceAtLeast(1)
    return if (minutes < 60) tr("$minutes 分钟", "$minutes min")
        else tr("${minutes / 60} 小时 ${minutes % 60} 分", "${minutes / 60} h ${minutes % 60} min")
}

// ---- What is missing ----

/** A song in the online catalogue. */
internal data class WorkSong(val title: String, val artist: String, val album: String)

private val bracketSuffix = Regex("\\s*[(\\[【〔][^)\\]】〕]*[)\\]】〕]\\s*$")
private const val CREDIT = "(主[题題]曲|片[头頭]曲|片尾曲|插曲|角色曲|印象曲|推[广廣]曲|原[声聲]|(?<![a-z])ost(?![a-z])|伴奏|instrumental)"
private val dashSuffix = Regex("(?i)\\s+[-–—]\\s+[^-–—()]*$CREDIT[^-–—()]*$")
private val showSuffix = Regex("(?i)(?<=\\S)\\s*《[^《》]*》[^《》()]*$CREDIT[^\\s()]*$")
private val notInName = Regex("[\\s\\p{P}\\p{S}]+")

/** A catalogue title without what follows the name: "不凡 (動畫《…》主題曲)" becomes "不凡". */
internal fun plainSongName(title: String): String {
    var name = Normalizer.normalize(title, Normalizer.Form.NFKC).trim()
    while (true) {
        val shorter = listOf(bracketSuffix, dashSuffix, showSuffix).fold(name) { text, suffix ->
            text.replace(suffix, "").trim().ifEmpty { text }
        }
        if (shorter == name) return name
        name = shorter
    }
}

private fun songNameKey(title: String): String = localSearchKey(plainSongName(title)).replace(notInName, "")

/** Catalogue rows that really name [work]; the search also returns loosely related songs. */
internal fun songsOfWork(work: String, rows: List<WorkSong>): List<WorkSong> {
    val key = localSearchKey(work).trim()
    return if (key.isEmpty()) emptyList() else rows.filter { key in localSearchKey("${it.title} ${it.album}") }
}

/**
 * The titles in [catalogue] whose song is not in [present], each song once, in catalogue order.
 * [libraryTitles] are whole track titles without the show's name: a catalogue song named inside
 * one counts as present, because the song name cannot be read out of every video title.
 */
internal fun missingSongs(present: List<String>, catalogue: List<String>, libraryTitles: List<String> = emptyList()): List<String> {
    val have = present.map(::songNameKey).toSet()
    val whole = libraryTitles.map { localSearchKey(it).replace(notInName, "") }
    return catalogue.map { it to songNameKey(it) }
        .filter { (_, key) -> key.isNotEmpty() && key !in have && (key.length < 2 || whole.none { key in it }) }
        .distinctBy { it.second }.map { it.first }
}

/** Search words for a song of [work], without naming the show twice. */
internal fun workSearch(work: String, title: String): String {
    val name = plainSongName(title)
    return if (localSearchKey(work) in localSearchKey(name)) name else "$work $name"
}
