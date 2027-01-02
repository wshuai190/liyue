import Foundation

// What a video title says about the recording. The rules match the Android app's.

/// English words with ASCII boundaries: in "晴天cover周杰伦" the word sits directly against Chinese text.
private func en(_ words: String) -> String { "(?<![a-z0-9])(?:\(words))(?![a-z0-9])" }

/// A version other than the song as released.
public enum Version: String, Codable, CaseIterable, Sendable {
    case karaoke, cover, live, compilation, remix, lyrics, mv

    public var label: String {
        switch self {
        case .karaoke: return tr("伴奏", "Karaoke")
        case .cover: return tr("翻唱", "Cover")
        case .live: return tr("现场", "Live")
        case .compilation: return tr("合集", "Compilation")
        case .remix: return tr("改编", "Remix")
        case .lyrics: return tr("歌词", "Lyrics")
        case .mv: return "MV"
        }
    }

    /// Lyric videos and MVs are the song itself; the others are different recordings.
    var isDifferentRecording: Bool { self != .lyrics && self != .mv }
}

private let versions: [(Version, Rx)] = [
    (.karaoke, Rx("伴奏|\(en("instrumental|karaoke|inst"))")),
    (.cover, Rx("翻唱|翻自|\(en("cover|covered by"))")),
    (.live, Rx("演唱会|现场|音乐节|\(en("live"))")),
    (.compilation, Rx("合集|串烧|完整歌单|\\d+\\s?首|\\d+\\s?小时|循环|\(en("collection|playlist|mix|loop"))")),
    (.remix, Rx("\(en("remix|dj|sped up|speed up|slowed|reverb|nightcore|8d|bass ?boosted|mashup|acoustic"))|dj版|混音|加速|降调|升调|慢速|[男女]声版|童声版|钢琴版|吉他版|古筝版|弹唱|铃声|片段|试听版")),
    (.lyrics, Rx("歌词|\(en("lyrics?"))")),
    (.mv, Rx("\(en("mv"))|music video")),
]

public func versionOf(_ title: String) -> Version? {
    let key = searchKey(title)
    return versions.first { $0.1.found(in: key) }?.0
}

private let episode = Rx("\\bep\\.?\\s?\\d{1,4}\\b|第\\s?\\d{1,4}\\s?[集话]|multisub|#animation|#donghua|#动漫|全集|正片")
private let chatter = Rx("第\\s?\\d{1,4}\\s?期|排行|歌曲榜|榜单|全专辑|连播|\\btop\\s?\\d{2,3}\\b|采访|访谈|专访|花絮|综艺|大赏|颁奖|发布会|直播|vlog|reaction|饭拍|直拍|预告|名场面|爆笑|搞笑|幕后|解说|教学|教程|盘点|混剪|\\bcut\\b|问答|路透|只要不|太好笑|笑死")
private let musical = Rx("《[^《》]{1,30}》|主题曲|片尾曲|片头曲|插曲|推广曲|角色曲|原声|\\bost\\b|\\bmv\\b|music video|official audio|歌词|lyrics?\\b|纯音乐|伴奏|演唱|\\bop\\b|\\bed\\b")
private let storyClip = Rx("re一下|名场面|剧情|高能|集锦|可爱|解析|解读|吐槽|速看|一口气|看完|合辑|特辑|番外|第\\s?\\d+\\s?季\\s?第")

/// A whole episode of a show rather than a piece of music.
public func looksEpisode(_ title: String) -> Bool { episode.found(in: searchKey(title)) }
/// A talk, variety or fan clip about a singer rather than a song.
public func looksChatter(_ title: String) -> Bool { chatter.found(in: searchKey(title)) }
/// A title that reads like a song rather than a scene or review of a show.
public func looksMusical(_ title: String) -> Bool {
    let key = searchKey(title)
    return musical.found(in: key) && !storyClip.found(in: key)
}

// MARK: - Shows and singers

private let knownWorks = [
    "凡人修仙传", "仙逆", "牧神记", "剑来", "斗破苍穹", "完美世界", "吞噬星空", "斗罗大陆", "一念永恒", "遮天",
    "诛仙", "神墓", "眷思量", "天官赐福", "魔道祖师", "紫川", "大主宰", "武动乾坤", "沧元图", "长生界",
    "莲花楼", "庆余年", "琅琊榜", "陈情令", "长相思", "苍兰诀", "一念关山", "与凤行", "墨雨云间", "折腰",
    "仙剑奇侠传", "甄嬛传", "三生三世十里桃花", "香蜜沉沉烬如霜", "原神", "黑神话悟空",
]
private let knownSingers = [
    "周杰伦", "林俊杰", "刘宇宁", "王铮亮", "周深", "毛不易", "薛之谦", "邓紫棋", "陈奕迅", "张杰", "张靓颖",
    "李荣浩", "许嵩", "汪苏泷", "华晨宇", "王菲", "张学友", "刘德华", "五月天", "孙燕姿", "蔡依林", "王力宏",
    "陶喆", "张惠妹", "梁静茹", "田馥甄", "林宥嘉", "萧敬腾", "李宇春", "谭维维", "张碧晨", "单依纯", "郁可唯",
    "胡彦斌", "霍尊", "银临", "河图", "音频怪物", "双笙", "陈粒", "赵雷", "朴树", "李健", "那英", "韩红",
    "腾格尔", "刀郎", "凤凰传奇", "伍佰", "任贤齐", "张信哲", "段奥娟", "张远", "井胧", "叶炫清", "阿云嘎",
    "郑云龙", "摩登兄弟", "告五人", "逃跑计划", "苏打绿", "吴青峰", "方大同", "陈楚生", "王源", "易烊千玺",
    "王俊凯", "张艺兴", "鹿晗", "蔡徐坤", "檀健次", "肖战", "王一博", "任嘉伦", "成毅", "许冠杰", "张国荣",
    "邓丽君", "费玉清", "罗大佑", "李宗盛", "齐秦", "于文文", "黄霄云", "张申骋", "等什么君", "李玉刚", "萨顶顶",
]
private let showBefore = Rx("(电视剧|电影|动画|动漫|国漫|网剧|影视剧|游戏)\\s*$")
private let showAfter = Rx("^\\s*(的)?(情感|电视剧|影视剧|动画|电影|网剧)?(主题曲|片尾曲|片头曲|插曲|推广曲|原声|ost)")
private let workAfter = Rx("^\\s*(的)?(电视剧|电影|动画|动漫|国漫|主题曲|片尾曲|片头曲|插曲|推广曲|原声|ost|游戏)")
private let titled = Rx("《([^《》]{1,30})》")

private func before(_ m: Rx.Match, in s: String) -> String { (s as NSString).substring(to: m.range.location) }
private func after(_ m: Rx.Match, in s: String) -> String { (s as NSString).substring(from: m.range.location + m.range.length) }

/// The show, game or drama a song belongs to: a known name, or a 《》 title that names one.
public func workOf(_ title: String) -> String? {
    let text = searchKey(title)
    if let known = knownWorks.first(where: text.contains) { return known }
    // 《X》 followed by words such as 主题曲 names the show; a bare 《X》 is usually the song itself.
    return titled.all(in: text).first {
        (2...12).contains($0.groups[1].count) && (workAfter.found(in: after($0, in: text)) || showBefore.found(in: before($0, in: text)))
    }?.groups[1].trimmed
}

/// A singer known to the app, named in the title or the artist field.
public func singerOf(_ title: String, _ artist: String) -> String? {
    let text = searchKey(artist + " " + title)
    return knownSingers.first(where: text.contains)
}

// MARK: - Song and singer

private let brackets = Rx("[\\[(（【][^\\])）】]{0,60}[\\])）】]")
private let round = Rx("[(（]([^()（）]{0,60})[)）]")
private let corner = Rx("[【「『\\[]([^】」』\\]]{1,40})[】」』\\]]")
private let quoted = Rx("[“\"]([^”\"]{2,40})[”\"]")
private let noise = Rx("official|music video|\\bmv\\b|\\bhd\\b|\\b4k\\b|lyrics?|歌词版?|高清|完整版|官方|无损|hi-res|动态歌词|纯享版?|现场版?|live", ignoreCase: true)
private let styleWords = Rx("主题曲|片尾曲|片头曲|插曲|推广曲|角色曲|印象曲|原声带?|\\bost\\b|动画|动漫|国漫|电视剧|电影|网剧|影视剧?|音源|回顾版|录音棚|试听|演唱|\\b唱\\b")
private let han = Rx("\\p{Han}")
private let hanHead = Rx("^[\\p{Han}\\p{N}·、，,\\s]+")
private let hanRun = Rx("\\p{Han}{2,}")
private let notHan = Rx("[^\\p{Han}]+")
private let edges = Rx("^[\\s\\p{P}\\p{S}]+|[\\s\\p{P}\\p{S}]+$")
private let hashTags = Rx("#\\S+")
private let segments = Rx("\\s[-–—]+\\s|[-–—]{2,}|[|｜/]")
private let dashed = Rx("^(.{1,40}?)\\s[-–—]+\\s(.{1,60})$")
private let cleanTitle = Rx("[^《》【】\\[\\]()（）|｜#/]{1,30}")
private let latinWord = Rx("[a-z]{3,}")
private let clause = Rx("[。，,！!？?｜|丨•·】」』\\])）]")

/// "晴天 sunny day" -> "晴天": a Chinese name followed by its translation keeps the Chinese part.
private func chinesePart(_ s: String) -> String {
    let t = s.trimmed
    if let head = hanHead.first(in: t)?.groups[0].trimmed, han.found(in: head) { return head }
    return t
}

/// Song name and singer read from a (video-style) title, both normalised. The singer may be empty.
public func songAndSinger(title: String, artist: String) -> (song: String, singer: String) {
    var singer = singerOf(title, artist) ?? ""
    let work = workOf(title)
    let key = searchKey(title)
    func usable(_ n: String) -> Bool {
        (1...30).contains(n.count) && n != work && n != singer && !noise.found(in: n) && !styleWords.found(in: n)
    }
    func showLike(_ m: Rx.Match, in text: String) -> Bool {
        if let work, m.groups[1].contains(work) { return true }
        return showAfter.found(in: after(m, in: text)) || showBefore.found(in: before(m, in: text))
    }
    func named(_ text: String) -> String? {
        titled.all(in: text).filter { !showLike($0, in: text) }.map { chinesePart($0.groups[1]) }.first(where: usable)
    }
    func bare() -> String {
        var t = noise.replacing(in: titled.replacing(in: brackets.replacing(in: key, with: " "), with: " "), with: " ")
        if !singer.isEmpty { t = t.replacingOccurrences(of: singer, with: " ") }
        if let work { t = t.replacingOccurrences(of: work, with: " ") }
        t = hashTags.replacing(in: styleWords.replacing(in: t, with: " "), with: " ")
        let parts = segments.split(t).map { edges.replacing(in: $0, with: "") }.filter { !$0.trimmed.isEmpty }
        let plain: String
        // "X - Y" with an unknown singer: X sings Y, unless the artist field says it is the other way round.
        if singer.isEmpty, parts.count >= 2, dashed.found(in: t.trimmed) {
            let tag = squash(artist)
            func isTag(_ x: String) -> Bool { let f = squash(x); return !f.isEmpty && (f == tag || tag.contains(f) || f.contains(tag)) }
            let swapped = tag.count >= 2 && isTag(parts[1]) && !isTag(parts[0])
            singer = String((swapped ? parts[1] : parts[0]).prefix(30))
            plain = chinesePart(swapped ? parts[0] : parts[1])
        } else {
            plain = chinesePart(parts.first(where: han.found) ?? parts.first ?? "")
        }
        if han.found(in: plain) {
            guard latinWord.found(in: plain) else { return plain }
            return hanRun.all(in: plain).map { $0.groups[0] }.first(where: usable) ?? plain
        }
        // A Chinese name in round brackets after a romanised title, e.g. "Qing Tian (晴天)".
        return round.all(in: key).map { $0.groups[1] }.filter { !noise.found(in: $0) && !styleWords.found(in: $0) }
            .map(chinesePart).first { usable($0) && han.found(in: $0) } ?? plain
    }
    // Round brackets usually hold credits, so look outside them first.
    let raw = named(round.replacing(in: key, with: " ")) ?? named(key)
        ?? corner.all(in: key).map { chinesePart($0.groups[1]) }.first { usable($0) && han.found(in: $0) }
        ?? quoted.all(in: key).map { chinesePart($0.groups[1]) }.first(where: usable)
        ?? bare()
    let song = String(edges.replacing(in: raw, with: "").prefix(60))
    if singer.isEmpty { singer = guessSinger(key, song: song, work: work) ?? "" }
    if singer.isEmpty, cleanTitle.matchesAll(title.trimmed), !noise.found(in: key) {
        let tag = searchKey(artist).trimmed
        if (2...20).contains(tag.count), tag != song { singer = tag }
    }
    return (song, singer)
}

/// An unlisted singer, read from the usual "歌手《歌名》" and "【歌手】…" layouts.
private func guessSinger(_ key: String, song: String, work: String?) -> String? {
    func ok(_ n: String) -> Bool {
        guard (2...6).contains(n.count), n != song, !styleWords.found(in: n), !noise.found(in: n) else { return false }
        if let work { return !n.contains(work) && !work.contains(n) }
        return true
    }
    if let at = titled.all(in: key).first(where: { chinesePart($0.groups[1]) == song }) {
        let name = notHan.replacing(in: clause.split(before(at, in: key)).last ?? "", with: "")
        if ok(name) { return name }
    }
    return corner.all(in: key).map { notHan.replacing(in: $0.groups[1], with: "") }.first(where: ok)
}

// MARK: - Same song

/// What a recording is of, normalised: different uploads of one song compare equal, a live version does not.
public struct SongID: Hashable, Codable, Sendable {
    public let song, singer: String
    public let work: String?
    public let full: String
    public let version: Version?

    public init(title: String, artist: String) {
        let found = songAndSinger(title: title, artist: artist)
        song = squash(found.song); singer = squash(found.singer); work = workOf(title); full = squash(title)
        version = versionOf(title).flatMap { $0.isDifferentRecording ? $0 : nil }
    }
}

private func sameSinger(_ a: String, _ b: String) -> Bool {
    a == b || (a.count >= 2 && b.contains(a)) || (b.count >= 2 && a.contains(b))
}

/// Whether this is another copy of a song in `known`. A shared name alone is not enough.
public func sameSong(title: String, artist: String, known: [SongID]) -> Bool {
    let c = SongID(title: title, artist: artist)
    var text = squash(title + " " + artist)
    if let work = c.work { text = text.replacingOccurrences(of: squash(work), with: " ") }
    return known.contains { k in
        guard k.song.count >= 2, k.version == c.version else { return false }
        let agree = k.singer.isEmpty || c.singer.isEmpty || sameSinger(k.singer, c.singer)
        let sameWork = k.work != nil && k.work == c.work
        if k.song == c.song { return k.singer.isEmpty && c.singer.isEmpty ? k.full == c.full || sameWork : agree }
        return text.contains(k.song) && agree && ((!k.singer.isEmpty && text.contains(k.singer)) || sameWork)
    }
}

// MARK: - Ranking

private let wordBreaks = Rx("[\\s\\p{P}]+")
private func normal(_ s: String) -> String { wordBreaks.replacing(in: searchKey(s), with: " ").trimmed }

/// Whether a track has at least half of the words asked for; a site's own search also returns what has none of them.
func fits(_ query: String, _ track: Track) -> Bool {
    let words = normal(query).split(separator: " ").map(String.init).filter { t in !versions.contains { $0.1.matchesAll(t) } }
    let text = (normal(track.title) + normal(track.artist)).replacingOccurrences(of: " ", with: "")
    // Chinese is often written without spaces: one word may be singer and song at once, in either order.
    return words.count < 2 || words.filter(text.contains).count * 2 >= words.count
}

/// Search results with the likely songs first: matching words up, episodes, covers and long videos down. Of songs that
/// fit equally well, those `behind` come last.
public func ranked(_ tracks: [Track], for query: String, behind: (Track) -> Bool = { _ in false }) -> [Track] {
    let q = normal(query), intent = versionOf(query)
    let tokens = q.split(separator: " ").map(String.init).filter { t in !versions.contains { $0.1.matchesAll(t) } }
    func score(_ t: Track) -> Int {
        let title = normal(t.title), hint = versionOf(t.title)
        let combined = (title + normal(t.artist)).replacingOccurrences(of: " ", with: "")
        var s = tokens.isEmpty ? 0 : 100 * tokens.filter(combined.contains).count / tokens.count
        if looksEpisode(t.title) { s -= 45 }
        else if intent != .compilation, t.seconds > 20 * 60 { s -= 15 }
        else if (90...480).contains(t.seconds) { s += 6 }
        if title == q { s += 15 }
        if behind(t) { s -= 20 }
        if let intent { s += hint == intent ? 25 : 0 }
        else if let hint, hint.isDifferentRecording { s -= 12 }
        else if hint == .lyrics { s -= 5 }
        return s
    }
    var seen = Set<String>()
    let unique = tracks.filter { seen.insert($0.id).inserted }
    let scores = unique.map(score)
    // Equal scores keep the order of the source.
    let order = unique.indices.sorted { a, b in scores[a] == scores[b] ? a < b : scores[a] > scores[b] }
    return order.map { unique[$0] }
}
