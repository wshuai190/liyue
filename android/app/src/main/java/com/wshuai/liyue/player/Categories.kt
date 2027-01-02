package com.wshuai.liyue.player

// Automatic library categories. A track can be in several; rules read only its tags and folder.

private val rules: List<Pair<String, Regex>> = listOf(
    "影视原声" to Regex("ost|原声|主题曲|片尾曲|片头曲|插曲|电视剧|电影|动画|国漫|soundtrack|角色曲|印象曲"),
    "古风国乐" to Regex("古风|国风|中国风|古琴|古筝|琵琶|二胡|笛子|竹笛|洞箫|戏腔|仙侠|江湖|guqin|guzheng|erhu|pipa"),
    "戏曲" to Regex("京剧|昆曲|越剧|粤剧|黄梅戏|豫剧|评剧|peking opera"),
    "现场" to Regex("演唱会|现场|\\blive\\b|音乐节|晚会"),
    "翻唱" to Regex("翻唱|\\bcover\\b"),
    "纯音乐" to Regex("纯音乐|伴奏|instrumental|钢琴曲|bgm|配乐|轻音乐|\\bpiano\\b"),
    "自然白噪" to Regex("雷雨|雨声|白噪音|海浪|thunderstorm|\\brain\\b|white noise|ambient|field recording"),
)

/** Category names for one track, most specific first. Never empty. */
internal fun categoriesOf(title: String, artist: String, album: String?, folder: String?): List<String> {
    val text = localSearchKey(listOfNotNull(title, artist, album, folder).joinToString(" "))
    val found = rules.filter { it.second.containsMatchIn(text) }.map { it.first }.toMutableList()
    // A cleaned title no longer says 主题曲; the show named in the album or folder still counts.
    if ("影视原声" !in found && (workOf(title, album) != null || (folder != null && folder in knownWorks))) found.add(0, "影视原声")
    if (folder == "Open") found += "开放音频"
    return found.ifEmpty { listOf("其他") }
}

// Shows and singers recognised in a title even when the file's artist tag is only the uploader.
private val knownWorks = listOf(
    "凡人修仙传", "仙逆", "牧神记", "剑来", "斗破苍穹", "完美世界", "吞噬星空", "斗罗大陆", "一念永恒", "遮天",
    "诛仙", "神墓", "眷思量", "天官赐福", "魔道祖师", "紫川", "大主宰", "武动乾坤", "沧元图", "长生界",
    "莲花楼", "庆余年", "琅琊榜", "陈情令", "长相思", "苍兰诀", "一念关山", "与凤行", "墨雨云间", "折腰",
    "仙剑奇侠传", "甄嬛传", "三生三世十里桃花", "香蜜沉沉烬如霜", "原神", "黑神话悟空",
)
private val knownSingers = listOf(
    "周杰伦", "林俊杰", "刘宇宁", "王铮亮", "周深", "毛不易", "薛之谦", "邓紫棋", "陈奕迅", "张杰", "张靓颖",
    "李荣浩", "许嵩", "汪苏泷", "华晨宇", "王菲", "张学友", "刘德华", "五月天", "孙燕姿", "蔡依林", "王力宏",
    "陶喆", "张惠妹", "梁静茹", "田馥甄", "林宥嘉", "萧敬腾", "李宇春", "谭维维", "张碧晨", "单依纯", "郁可唯",
    "胡彦斌", "霍尊", "银临", "河图", "音频怪物", "双笙", "陈粒", "赵雷", "朴树", "李健", "那英", "韩红",
    "腾格尔", "刀郎", "凤凰传奇", "伍佰", "任贤齐", "张信哲", "段奥娟", "张远", "井胧", "叶炫清", "阿云嘎",
    "郑云龙", "摩登兄弟", "告五人", "逃跑计划", "苏打绿", "吴青峰", "方大同", "陈楚生", "王源", "易烊千玺",
    "王俊凯", "张艺兴", "鹿晗", "蔡徐坤", "檀健次", "肖战", "王一博", "任嘉伦", "成毅", "许冠杰", "张国荣",
    "邓丽君", "费玉清", "罗大佑", "李宗盛", "齐秦", "于文文", "黄霄云", "张申骋", "等什么君", "李玉刚", "萨顶顶",
)
private val bookTitle = Regex("《([^《》]{2,12})》")
private val showFollows = Regex("\\s*(的)?(电视剧|电影|动画|动漫|国漫|主题曲|片尾曲|片头曲|插曲|推广曲|原声|ost|游戏)")
private val showPrecedes = Regex("(电视剧|电影|动画|动漫|国漫|游戏|网剧)\\s*$")

/** The show, game or drama a track belongs to, from a known name or a 《》 title that names one. */
internal fun workOf(title: String, album: String? = null): String? {
    val text = localSearchKey(title + " " + album.orEmpty())
    knownWorks.firstOrNull { it in text }?.let { return it }
    // 《X》 followed by words such as 主题曲 names the show; a bare 《X》 is usually the song itself.
    if ('《' !in text) return null
    val all = bookTitle.findAll(text).toList()
    fun namesShow(m: MatchResult) = showFollows.matchesAt(text, m.range.last + 1) || showPrecedes.containsMatchIn(text.substring(0, m.range.first))
    return all.map { it.groupValues[1].trim() }.firstOrNull { name -> all.any { it.groupValues[1] == name && namesShow(it) } }
}

/** The singer of a track: a known name in its title or tags, else null. */
internal fun singerOf(title: String, artist: String): String? {
    val text = localSearchKey("$artist $title")
    return knownSingers.firstOrNull { it in text }
}

/**
 * Chips to offer for a library: kinds of music, then shows, then singers, each with its count.
 * Shows and singers need at least [minArtist] tracks so one-off names do not flood the row.
 */
internal fun libraryGroups(
    tracks: List<LocalTrack>, minArtist: Int = 2, maxArtists: Int = 12,
): List<Pair<String, Int>> {
    val cats = tracks.flatMap { categoriesOf(it.title, it.artist, it.album, it.folder) }
        .groupingBy { it }.eachCount().toList().sortedWith(compareBy({ it.first == "其他" }, { -it.second }))
    fun top(prefix: String, names: List<String?>) = names.filterNotNull().groupingBy { it }.eachCount()
        .filter { it.value >= minArtist }.toList().sortedByDescending { it.second }.take(maxArtists)
        .map { prefix + it.first to it.second }
    val works = top(WORK, tracks.map { workOf(it.title, it.album) })
    val singers = top(SINGER, tracks.map { groupSinger(it) })
    return cats + works + singers
}

private const val WORK = "作品 · "
private const val SINGER = "歌手 · "
private fun groupSinger(t: LocalTrack): String? = singerOf(t.title, t.artist)
    ?: t.artist.trim().takeIf { it.isNotBlank() && it != "<unknown>" }

/** Folder a new download is filed under: its show, else its singer, else its kind of music. */
internal fun archiveFolderFor(title: String, artist: String, album: String?): String? =
    workOf(title, album) ?: singerOf(title, artist)
        ?: categoriesOf(title, artist, album, null).first().takeIf { it != "其他" }

internal fun inGroup(t: LocalTrack, group: String): Boolean = when {
    group.startsWith(WORK) -> workOf(t.title, t.album) == group.removePrefix(WORK)
    group.startsWith(SINGER) -> groupSinger(t) == group.removePrefix(SINGER)
    else -> group in categoriesOf(t.title, t.artist, t.album, t.folder)
}
