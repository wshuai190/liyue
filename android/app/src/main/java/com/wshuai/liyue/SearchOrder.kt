package com.wshuai.liyue

import com.wshuai.liyue.player.localSearchKey

// English words are matched with ASCII boundaries, not \\b: in "晴天cover周杰伦" the word sits
// directly against Chinese characters, which \\b treats as part of the same word.
private fun en(words: String) = "(?<![a-z0-9])(?:$words)(?![a-z0-9])"
private val variants = listOf(
    "伴奏" to Regex("伴奏|纯伴奏|${en("instrumental|karaoke|inst")}"),
    "翻唱" to Regex("翻唱|翻自|${en("cover|covered by")}"),
    "现场" to Regex("演唱[会會]|[现現][场場]|音乐节|${en("live")}"),
    "合集" to Regex("合集|串[烧燒]|完整歌[单單]|\\d+\\s?首|\\d+\\s?小[时時]|循环|${en("collection|playlist|mix|loop")}"),
    // A reworked recording: not the song as released.
    "改编" to Regex("${en("remix|dj|sped up|speed up|slowed|reverb|nightcore|8d|bass ?boosted|mashup|acoustic")}|dj版|混音|加速|降调|升调|慢速|[男女]声版|童声版|钢琴版|吉他版|古筝版|弹唱|铃声|片段|试听版"),
    "歌词" to Regex("歌[词詞]|${en("lyrics?")}"),
    "MV" to Regex("${en("mv")}|music video"),
)
private val spaces = Regex("[\\s\\p{P}]+")
private fun normalize(text: String) = localSearchKey(text).replace("現場","现场")
    .replace("演唱會","演唱会").replace("歌詞","歌词").replace("翻唱版","翻唱")
    .replace(spaces," ").trim()

private val episode = Regex("\\bep\\.?\\s?\\d{1,4}\\b|第\\s?\\d{1,4}\\s?[集话話]|multisub|#animation|#donghua|#动漫|全集|正片")

/** A whole episode of a show rather than a piece of music. */
internal fun looksEpisode(title: String) = episode.containsMatchIn(localSearchKey(title))

private val chatter = Regex("第\\s?\\d{1,4}\\s?期|排行|歌曲榜|榜单|全专辑|连播|\\btop\\s?\\d{2,3}\\b|采访|访谈|专访|花絮|综艺|大赏|颁奖|发布会|直播|vlog|reaction|饭拍|直拍|预告|名场面|爆笑|搞笑|幕后|解说|教学|教程|盘点|混剪|\\bcut\\b|问答|路透|只要不|太好笑|笑死")

private val musical = Regex("《[^《》]{1,30}》|主题曲|片尾曲|片头曲|插曲|推广曲|角色曲|原声|\\bost\\b|\\bmv\\b|music video|official audio|歌词|lyrics?\\b|纯音乐|伴奏|演唱|\\bop\\b|\\bed\\b")
private val storyClip = Regex("re一下|名场面|剧情|高能|集锦|可爱|解析|解读|吐槽|速看|一口气|看完|合辑|特辑|番外|第\\s?\\d+\\s?季\\s?第")

/** A title that reads like a song rather than a scene, review or compilation of a show. */
internal fun looksMusical(title: String): Boolean {
    val key = localSearchKey(title)
    return musical.containsMatchIn(key) && !storyClip.containsMatchIn(key)
}

/** A talk, variety or fan clip about a singer rather than a song. */
internal fun looksChatter(title: String) = chatter.containsMatchIn(localSearchKey(title))

internal fun versionHint(title: String): String? {
    val s = normalize(title)
    return variants.firstOrNull { it.second.containsMatchIn(s) }?.first
}

/** Whether a track has at least half of the words asked for; a site's own search also returns what has none of them. */
internal fun fits(query: String, track: Track): Boolean {
    val words = normalize(query).split(' ').filter { it.isNotBlank() && variants.none { v -> v.second.matches(it) } }
    val text = (normalize(track.title) + normalize(track.artist)).replace(" ", "")
    // Chinese is often written without spaces: one word may be singer and song at once, in either order.
    return words.size < 2 || words.count { it in text } * 2 >= words.size
}

/** Of songs that fit equally well, those [behind] come last. */
internal fun orderResults(query: String, result: SearchResult, behind: (Track) -> Boolean = { false }): SearchResult {
    if (result.collection != null || query.contains("://") || query.contains("spotify:", true)
        || result.tracks.any { it.source == Source.SPOTIFY || it.source == Source.ARCHIVE }) return result
    val q = normalize(query)
    val intent = versionHint(query)
    val tokens = q.split(' ').filter { it.isNotBlank() && variants.none { v -> v.second.matches(it) } }
    val urls = hashSetOf<String>()
    val sorted = result.tracks.filter { it.url.isNullOrBlank() || urls.add(it.url) }
        .sortedByDescending { track ->
            val title = normalize(track.title)
            val combined = (title + " " + normalize(track.artist)).replace(" ", "")
            val hint = versionHint(title)
            val matches = tokens.count { it in combined }
            val score = if (tokens.isEmpty()) 0 else 100 * matches / tokens.size
            val length = track.durationSec ?: 0
            val shape = when {
                looksEpisode(track.title) -> -45
                intent == "合集" -> 0
                length > 20 * 60 -> -15
                length in 90..480 -> 6
                else -> 0
            }
            score + shape - (if (behind(track)) 20 else 0) + (if (title == q) 15 else 0) + when {
                intent != null && hint == intent -> 25
                intent != null -> 0
                hint in listOf("翻唱","伴奏","现场","合集","改编") -> -12
                hint == "歌词" -> -5
                else -> 0
            }
        }
    return result.copy(title = "“$query”", tracks = sorted)
}
