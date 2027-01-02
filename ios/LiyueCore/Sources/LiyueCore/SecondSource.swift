import Foundation

// The same song on Bilibili, for when YouTube turns this network away or has nothing to play.
// The rules match the Android app's SecondSource.kt.

/// The names in a video title: who sings and what, each in every spelling the title gives.
struct SongNames: Equatable { var singers: [String]; var songs: [String] }

private let brackets = Rx("[(（\\[【]([^()（）\\[\\]【】]*)[)）\\]】]")
private let decoration = Rx("official|\\bm/?v\\b|music video|audio|lyrics?|visuali[sz]er|performance|\\bver\\.?\\b|version|remaster(ed)?|\\bhd\\b|\\b4k\\b|\\d{3,4}p|hi-?res|\\bfeat\\b|\\bft\\b|\\bprod\\b|color coded|eng sub|歌词|动态|完整版|官方|无损|音质|高清|修复|自制|字幕|中字", ignoreCase: true)
private let label = Rx("\\b(labels?|records|entertainment|music|official|channel|topic|vevo|tv)\\b|频道|唱片|娱乐", ignoreCase: true)
// An apostrophe inside a word ("You’re") is no quotation mark: one opens after a space and closes before one.
private let quoted = Rx("(?:^|[\\s)）\\]】|｜-])['‘’\"“”](.{2,80}?)['‘’\"“”](?=$|[\\s(（\\[【|｜,.!-])|《([^《》]{1,40})》|「([^「」]{1,40})」|『([^『』]{1,40})』")
private let dash = Rx("\\s[-–—~～]\\s|\\s*[|｜]\\s*")
/// "Singer: Song" counts as well when nothing else divides the title.
private let colon = Rx(":\\s+|：\\s*")
private let guests = Rx("\\s(feat\\.?|ft\\.?|prod\\.?)\\s.*$", ignoreCase: true)
private let topic = Rx("\\s+-\\s+topic$", ignoreCase: true)
private let edge = CharacterSet(charactersIn: " -–—|｜·,，:：")

private func distinct(_ s: [String]) -> [String] { var seen = Set<String>(); return s.filter { seen.insert($0).inserted } }

/// "체포하겠어 (You’re Under Arrest)" is two names of one song, unless the brackets only hold decoration.
private func spellings(_ text: String) -> [String] {
    ([brackets.replacing(in: text, with: " ")] + brackets.all(in: text).map { $0.groups[1] }.filter { !decoration.found(in: $0) })
        .map { guests.replacing(in: $0, with: "").trimmingCharacters(in: edge) }
        .filter { !$0.trimmed.isEmpty && (squash($0).count >= 2 || $0.unicodeScalars.contains { $0.value > 0x2E80 }) }
}

func songNames(_ title: String, _ artist: String) -> SongNames {
    let channel = [topic.replacing(in: artist, with: "")].filter { !$0.trimmed.isEmpty && !label.found(in: $0) }
    let text = title as NSString
    func parts(_ s: String, _ by: Rx) -> [String] { by.split(s).map(\.trimmed).filter { !$0.isEmpty } }
    if let q = quoted.first(in: title) {
        let song = spellings(q.groups.dropFirst().first { !$0.isEmpty } ?? "")
        let before = dash.split(text.substring(to: q.range.location)).last ?? ""
        let after = parts(text.substring(from: q.range.location + q.range.length), dash)
        let named = spellings(before)
        let singers = (named.isEmpty ? after.flatMap(spellings) : named).filter { !decoration.found(in: $0) }
        if !song.isEmpty { return SongNames(singers: distinct(singers + channel), songs: song) }
    }
    var halves = parts(title, dash)
    if halves.count < 2, let c = colon.first(in: title) {
        halves = [text.substring(to: c.range.location), text.substring(from: c.range.location + c.range.length)].map(\.trimmed).filter { !$0.isEmpty }
    }
    if halves.count >= 2 {
        let song = spellings(halves[1]).filter { !squash(decoration.replacing(in: $0, with: "")).isEmpty }
        if !song.isEmpty { return SongNames(singers: distinct(spellings(halves[0]) + channel), songs: song) }
    }
    let (song, singer) = songAndSinger(title: title, artist: artist)
    return SongNames(singers: distinct([singer].filter { !$0.trimmed.isEmpty } + channel), songs: spellings(song))
}

enum SecondSource {
    struct Candidate { let title, uploader: String; let seconds: Int; let id: String }
    private static let sameLength = 25

    // MARK: What is known about YouTube and the songs

    private actor Memory {
        private let store = UserDefaults.standard
        private var triedAt = Date.distantPast
        private var found: [String: String] = [:]
        private var missed: [String: Date] = [:]
        private var unwilling = Set<String>()

        /// Whether YouTube's last answer here was a refusal, also one from before the app was last closed.
        var refusing: Bool { store.bool(forKey: "refused") }
        func refused() { triedAt = Date(); store.set(true, forKey: "refused") }
        func welcome() { if refusing { store.removeObject(forKey: "refused") } }
        /// True every ten minutes at most.
        func timeToTry() -> Bool {
            guard triedAt.timeIntervalSinceNow < -10 * 60 else { return false }
            triedAt = Date(); return true
        }

        func known(_ id: String) -> String? { found[id] }
        func keep(_ id: String, _ page: String) { found[id] = page }
        /// A song that is not there is not looked up again at once.
        func isMissing(_ id: String) -> Bool { missed[id].map { $0.timeIntervalSinceNow > -5 * 60 } ?? false }
        func miss(_ id: String) { missed[id] = Date() }

        /// Servers that refused; the addresses on them are tried last. Some of the site's mirrors refuse whole countries.
        func avoid(_ host: String) { unwilling.insert(host) }
        var avoided: Set<String> { unwilling }
    }
    private static let memory = Memory()

    static var refusing: Bool { get async { await memory.refusing } }
    static func refused() async { await memory.refused() }
    /// YouTube has answered: from now on it is asked first again.
    static func welcome() async { await memory.welcome() }
    static func avoid(_ url: URL) async { if let host = url.host { await memory.avoid(host) } }

    /// Sees now and then whether YouTube still refuses, for example after a change of network.
    static func askYouTubeAgain(_ id: String) async {
        guard await memory.timeToTry() else { return }
        Task.detached(priority: .utility) { if (try? await YouTubeSound.quick(id)) != nil { await welcome() } }
    }

    // MARK: Finding the song

    /// Addresses of the song's best sound there, the most promising first; none when nothing there is clearly the same song.
    static func sounds(for track: Track) async -> [URL] {
        guard let id = await find(track), let list = try? await ask("player/pagelist", ["bvid": id]),
              let part = ((list["data"] as? [[String: Any]])?.first?["cid"] as? NSNumber)?.int64Value, part > 0,
              let answer = try? await ask("player/playurl", ["bvid": id, "cid": "\(part)", "fnval": "16"]) else { return [] }
        return parseSounds(answer, avoiding: await memory.avoided)
    }

    /// The video with the same song.
    static func find(_ track: Track, search: (String) async throws -> [Candidate] = search) async -> String? {
        if let known = await memory.known(track.id) { return known }
        if await memory.isMissing(track.id) { return nil }
        for words in searches(songNames(track.title, track.artist), track.title) {
            // Without an answer nothing is known about the song.
            guard let rows = try? await search(words) else { return nil }
            if let chosen = pick(rows, title: track.title, artist: track.artist, seconds: track.seconds > 0 ? track.seconds : nil) {
                await memory.keep(track.id, chosen); return chosen
            }
        }
        await memory.miss(track.id)
        return nil
    }

    /// The first `count` of these songs; while YouTube refuses, of those that are here.
    static func playable(_ songs: [Track], _ count: Int) async -> [Track] {
        guard await refusing else { return Array(songs.prefix(count)) }
        let some = songs.prefix(count * 2)
        let here = await withTaskGroup(of: String?.self) { group -> Set<String> in
            for t in some { group.addTask { await find(t) == nil ? nil : t.id } }
            return await group.reduce(into: []) { if let id = $1 { $0.insert(id) } }
        }
        return Array(some.filter { here.contains($0.id) }.prefix(count))
    }

    /// What to ask for: singer and song, in the spelling most likely to be used there first.
    static func searches(_ names: SongNames, _ title: String) -> [String] {
        // Korean songs are mostly listed under their English or Chinese name.
        func ordered(_ s: [String]) -> [String] {
            func korean(_ s: String) -> Bool { s.unicodeScalars.contains { (0xAC00...0xD7A3).contains($0.value) } }
            return s.filter { !korean($0) } + s.filter(korean)
        }
        let singer = ordered(names.singers).first ?? ""
        let out = ordered(names.songs).prefix(2).map { (singer + " " + $0).trimmed }
        return out.isEmpty ? [String(brackets.replacing(in: title, with: " ").trimmed.prefix(60))] : distinct(out)
    }

    private static let different: Set<Version> = [.karaoke, .cover, .remix, .compilation]
    private static func otherVersion(_ title: String) -> Version? { versionOf(title).flatMap { different.contains($0) ? $0 : nil } }
    private static let stage = Rx("直拍|翻跳|练习室|镜面|舞蹈|编舞|打歌|舞台|人气歌谣|音银|音乐中心|现场|演唱会|fan\\s?cam|dance|choreo|mirror|practice|encore|\\bstage\\b|music ?(bank|core)|inkigayo|countdown|choom|fitness|\\blive\\b", ignoreCase: true)
    private static let talk = Rx("reaction|反应|教学|教程|解析|盘点|混剪|[他琴鼓斯简乐态]谱|架子鼓|铃声|片段|试听|预告|teaser|联名|开箱|挑战|challenge|倍速|sped ?up|slowed|8d", ignoreCase: true)
    private static let filler: Set<String> = ["the", "and", "background", "music", "song", "copyright", "free", "best", "new"]
    private static let good = Rx("无损|hi-?res|flac|官方|official|完整|\\bmv\\b|音源", ignoreCase: true)
    private static let film = Rx("\\bm/?v\\b|music video|official video", ignoreCase: true)
    private static let gaps = Rx("[\\s\\p{P}\\p{S}]+")

    /// The best one that is this song in this version and about as long.
    static func pick(_ rows: [Candidate], title: String, artist: String, seconds: Int?) -> String? {
        let names = songNames(title, artist)
        let singers = names.singers.map(squash).filter { $0.count >= 2 }
        let wanted = names.songs.map(squash).filter { !$0.isEmpty }
        let version = otherVersion(title), onStage = stage.found(in: title), isFilm = film.found(in: title)
        func score(_ c: Candidate) -> Int? {
            let off: Int
            if let seconds { off = abs(c.seconds - seconds) } else if (60...600).contains(c.seconds) { off = 10 } else { return nil }
            guard otherVersion(c.title) == version, !talk.found(in: c.title) else { return nil }
            let text = squash(c.title + " " + c.uploader)
            guard wanted.contains(where: text.contains) else { return nil }
            // Songs share names: without a singer to go by, only the very same length counts.
            let allowed: Int
            if singers.isEmpty { allowed = 5 } else if singers.contains(where: text.contains) { allowed = sameLength } else { return nil }
            // A music video can tell a story around the song and be far longer than the song itself.
            let shorter = isFilm && allowed == sameLength && good.found(in: c.title) && c.seconds >= 120 && c.seconds <= seconds ?? 0
            guard off <= allowed || shorter else { return nil }
            return -off + (stage.found(in: c.title) == onStage ? 30 : 0) + (good.found(in: c.title) ? 12 : 0)
                + (singers.contains(squash(c.uploader)) ? 20 : 0)   // the singer's own account
        }
        var best: (score: Int, id: String)?
        for c in rows { if let s = score(c), s > best?.score ?? .min { best = (s, c.id) } }
        if let best { return best.id }
        // Titles that say who sings in an unusual way: nearly all of their words and the same length will do.
        guard let seconds else { return nil }
        let words = Set(gaps.split(decoration.replacing(in: searchKey(title), with: " ")).filter { w in
            w.count >= 3 && w.unicodeScalars.allSatisfy { $0.value < 128 } && !filler.contains(w)
        })
        guard words.count >= 3 else { return nil }
        return rows.filter { c in
            let text = squash(c.title + " " + c.uploader)
            return abs(c.seconds - seconds) <= 2 && otherVersion(c.title) == version && !talk.found(in: c.title)
                && words.filter(text.contains).count * 5 >= words.count * 4
        }.min { abs($0.seconds - seconds) < abs($1.seconds - seconds) }?.id
    }

    // MARK: The site

    static let headers = ["User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36",
                          "Referer": "https://www.bilibili.com/"]
    private static let visitor = UUID().uuidString.lowercased() + "infoc"

    private static func ask(_ path: String, _ query: [String: String]) async throws -> [String: Any] {
        var r = URLRequest(url: Net.url("https://api.bilibili.com/x/" + path, query), timeoutInterval: 8)
        for (name, value) in headers { r.setValue(value, forHTTPHeaderField: name) }
        r.setValue("buvid3=" + visitor, forHTTPHeaderField: "Cookie")
        return try object(try await Net.data(r))
    }

    private static func object(_ data: Data) throws -> [String: Any] {
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { throw LiyueError("unreadable answer") }
        return o
    }

    static func search(_ words: String) async throws -> [Candidate] {
        try parseSearch(try await ask("web-interface/search/type", ["search_type": "video", "keyword": words, "page": "1"]))
    }

    static func parseSearch(_ data: Data) throws -> [Candidate] { try parseSearch(try object(data)) }

    /// The site's own search answer: titles with marked words, lengths as "3:18".
    private static func parseSearch(_ answer: [String: Any]) throws -> [Candidate] {
        let code = (answer["code"] as? NSNumber)?.intValue ?? 0
        guard code == 0 else { throw LiyueError("code \(code)") }
        let rows = (answer["data"] as? [String: Any])?["result"] as? [[String: Any]] ?? []
        return rows.compactMap { o in
            guard let id = o["bvid"] as? String, Rx("BV[0-9A-Za-z]{10}").matchesAll(id) else { return nil }
            let seconds = (o["duration"] as? String ?? "").split(separator: ":").reduce(0) { $0 * 60 + (Int($1) ?? 0) }
            return Candidate(title: plain(o["title"] as? String ?? ""), uploader: o["author"] as? String ?? "", seconds: seconds, id: id)
        }
    }

    private static let tags = Rx("<[^>]*>"), entity = Rx("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});")

    /// Takes the marks of the matched words and the HTML entities out of a title.
    private static func plain(_ html: String) -> String {
        var s = tags.replacing(in: html, with: "")
        for m in entity.all(in: s).reversed() {
            let code = m.groups[1].hasPrefix("x") ? UInt32(m.groups[1].dropFirst(), radix: 16) : UInt32(m.groups[1])
            s = (s as NSString).replacingCharacters(in: m.range, with: code.flatMap(Unicode.Scalar.init).map { String(Character($0)) } ?? "")
        }
        for (from, to) in [("&quot;", "\""), ("&lt;", "<"), ("&gt;", ">"), ("&amp;", "&")] { s = s.replacingOccurrences(of: from, with: to) }
        return s
    }

    static func parseSounds(_ data: Data) throws -> [URL] { parseSounds(try object(data), avoiding: []) }

    /// The addresses of the best sound in the player's answer, regular servers first.
    private static func parseSounds(_ answer: [String: Any], avoiding unwilling: Set<String>) -> [URL] {
        let rows = ((answer["data"] as? [String: Any])?["dash"] as? [String: Any])?["audio"] as? [[String: Any]] ?? []
        func rate(_ o: [String: Any]) -> Int { (o["bandwidth"] as? NSNumber)?.intValue ?? 0 }
        guard let best = rows.filter({ ($0["codecs"] as? String)?.hasPrefix("mp4a") == true }).max(by: { rate($0) < rate($1) }) else { return [] }
        let urls = ([best["baseUrl"] as? String].compactMap { $0 } + (best["backupUrl"] as? [String] ?? [])).compactMap { URL(string: $0) }.filter { $0.scheme == "https" && $0.host != nil }
        // Viewers' own devices also serve parts, on odd ports, and come and go.
        func rank(_ u: URL) -> Int {
            let host = u.host ?? ""
            return (unwilling.contains(host) ? 4 : 0) + ((u.port ?? 443) != 443 || host.contains("mcdn") ? 2 : 0) + (host.contains("akamai") ? 1 : 0)
        }
        return urls.enumerated().sorted { (rank($0.element), $0.offset) < (rank($1.element), $1.offset) }.map(\.element)
    }
}
