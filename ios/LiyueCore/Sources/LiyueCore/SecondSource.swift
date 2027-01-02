import Foundation
import Network

// The same song on Bilibili, or else on SoundCloud, for when YouTube turns this network away or has nothing to play.
// The rules match the Android app's SecondSource.kt.

/// The names in a video title: who sings and what, each in every spelling the title gives.
struct SongNames: Equatable { var singers: [String]; var songs: [String] }

private let brackets = Rx("[(（\\[【]([^()（）\\[\\]【】]*)[)）\\]】]")
private let decoration = Rx("official|\\bm/?v\\b|music video|audio|lyrics?|visuali[sz]er|performance|\\bver\\.?\\b|version|remaster(ed)?|\\bhd\\b|\\b4k\\b|\\d{3,4}p|hi-?res|\\bfeat\\b|\\bft\\b|\\bprod\\b|color coded|eng sub|歌词|动态|完整版|官方|无损|音质|高清|修复|自制|字幕|中字", ignoreCase: true)
private let label = Rx("\\b(labels?|records|entertainment|music|official|channel|topic|vevo|tv)\\b|频道|唱片|娱乐", ignoreCase: true)
// An apostrophe inside a word ("You’re") is no quotation mark: one opens after a space and closes before one.
private let quoted = Rx("(?:^|[\\s)）\\]】|｜-])['‘’\"“”](.{2,80}?)['‘’\"“”](?=$|[\\s(（\\[【|｜,.!-])|《([^《》]{1,40})》|「([^「」]{1,40})」|『([^『』]{1,40})』")
private let dash = Rx("\\s[-–—~～_]\\s|\\s*[|｜]\\s*")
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
    let (song, singer) = songAndSinger(title: title, artist: topic.replacing(in: artist, with: ""))
    return SongNames(singers: distinct([singer].filter { !$0.trimmed.isEmpty } + channel), songs: spellings(song))
}

/// Whether YouTube refuses the network in use, for the screens.
public enum YouTubeAccess {
    /// Posted with a `Bool` as its object whenever that may have changed: true while it refuses.
    public static let changed = Notification.Name("YouTubeAccess.changed")
    static func tell(_ refused: Bool) { NotificationCenter.default.post(name: changed, object: refused) }
    public static var isRefused: Bool { get async { await SecondSource.refusing } }
    /// Asks once. Returns whether YouTube still refuses.
    public static func check() async -> Bool { await SecondSource.askYouTube() ? false : await isRefused }
}

enum SecondSource {
    struct Candidate { let title, uploader: String; let seconds: Int; let id: String }
    private static let sameLength = 25

    // MARK: What is known about YouTube and the songs

    private actor Memory {
        private let store = UserDefaults.standard
        private var triedAt = Date.distantPast
        /// How long to leave YouTube alone after the next refusal: asking again and again only makes it last longer.
        private var patience = Memory.firstPause
        private static let firstPause: TimeInterval = 10 * 60, longestPause: TimeInterval = 6 * 60 * 60
        /// The network in use, by a name that only means something on this device. YouTube refuses networks, not phones.
        private var place = ""
        private var key: String { place.isEmpty ? "refused" : "refused@" + place }
        private var found: [String: String] = [:]
        private var missed: [String: Date] = [:]
        private var unwilling = Set<String>()

        /// Whether YouTube's last answer here was a refusal, also one from before the app was last closed.
        var refusing: Bool { store.bool(forKey: key) }
        func refused(_ id: String? = nil) {
            defer { YouTubeAccess.tell(true) }
            if let id { lastRefused = id }
            if refusing { patience = min(patience * 2, Memory.longestPause) }
            triedAt = Date(); store.set(true, forKey: key)
        }
        func welcome() {
            patience = Memory.firstPause
            if refusing { store.removeObject(forKey: key); YouTubeAccess.tell(false) }
        }
        /// What was refused last; else something that is always there, a film under a Creative Commons licence.
        private(set) var lastRefused = "aqz-KE-bpKQ"
        private var checkedAt = Date.distantPast
        /// The connection is a new one: a router that was restarted often has another address, which is worth one question.
        func reconnected() -> Bool {
            guard refusing, checkedAt.timeIntervalSinceNow < -60 else { return false }
            checkedAt = Date(); triedAt = Date(); patience = Memory.firstPause
            return true
        }
        /// The network in use is `to`: what YouTube answered on another one says nothing about this one.
        func moved(_ to: String) {
            guard to != place else { return }
            place = to; triedAt = .distantPast; patience = Memory.firstPause
            let old = store.dictionaryRepresentation().keys.filter { $0.hasPrefix("refused@") && $0 != key }
            if old.count > 30 { old.forEach(store.removeObject) }
            YouTubeAccess.tell(refusing)
        }
        /// True now and then, less often with each refusal.
        func timeToTry() -> Bool {
            guard triedAt.timeIntervalSinceNow < -patience else { return false }
            triedAt = Date(); return true
        }

        /// Where songs play that are only named.
        private var places: [String: Track] = [:]
        func place(_ id: String) -> Track? { places[id] }
        func keep(_ id: String, _ place: Track) { if places.count > 2_000 { places = [:] }; places[id] = place }

        func known(_ id: String) -> String? { found[id] }
        func keep(_ id: String, _ page: String) { found[id] = page }
        /// A song that is not there is not looked up again at once.
        func isMissing(_ id: String) -> Bool { missed[id].map { $0.timeIntervalSinceNow > -5 * 60 } ?? false }
        func miss(_ id: String) { missed[id] = Date() }

        /// Servers that refused; the addresses on them are tried last. Some of the site's mirrors refuse whole countries.
        func avoid(_ host: String) { unwilling.insert(host) }
        var avoided: Set<String> { unwilling }
    }
    private static let memory: Memory = { networks.start(queue: .global(qos: .utility)); return Memory() }()

    static let networks: NWPathMonitor = {
        let m = NWPathMonitor()
        // Only used in the handler, which runs for one change at a time.
        var last = "", down = false
        m.pathUpdateHandler = { path in
            guard path.status == .satisfied else { down = true; return }
            // Each connection to a mobile network comes with a new address; Wi-Fi is known by its router.
            let mobile = path.usesInterfaceType(.cellular)
            let name = !mobile ? path.gateways.map(\.debugDescription).sorted().joined(separator: " ") : !down && last.hasPrefix("mobile") ? last : "mobile \(Int(Date().timeIntervalSince1970))"
            let again = !last.isEmpty && (down || name != last)
            last = name; down = false
            Task { await moved(name); if again, await memory.reconnected() { await askYouTube(await memory.lastRefused) } }
        }
        return m
    }()
    static func moved(_ to: String) async { await memory.moved(to) }

    static var refusing: Bool { get async { await memory.refusing } }
    static func refused(_ id: String? = nil) async { await memory.refused(id) }
    /// YouTube has answered: from now on it is asked first again.
    static func welcome() async { await memory.welcome() }
    static func avoid(_ url: URL) async { if let host = url.host { await memory.avoid(host) } }

    /// Sees now and then whether YouTube still refuses, for example after a change of network.
    static func askYouTubeAgain(_ id: String) async {
        guard await memory.timeToTry() else { return }
        Task.detached(priority: .utility) { await askYouTube(id) }
    }
    /// Asks YouTube itself and remembers the answer, if there is one. True when it lets this network in.
    @discardableResult static func askYouTube(_ id: String? = nil) async -> Bool {
        let about: String
        if let id { about = id } else { about = await memory.lastRefused }
        do { if try await YouTubeSound.quick(about) != nil { await welcome(); return true } } catch is YouTubeSound.Refused { await refused(about) } catch {}
        return false
    }

    // MARK: Songs that are only named

    /// Where a song that a music service only names can be heard: on YouTube, or on the other sites while that refuses.
    static func place(_ track: Track, youTube: (String) async throws -> [Track] = { try await Search.onYouTube($0) },
                      bilibili: (String) async throws -> [Candidate] = search, soundCloud: (String) async throws -> [SoundCloud.Song] = { try await SoundCloud.search($0) }) async throws -> Track {
        let refused = await refusing
        if let known = await memory.place(track.id), known.site != nil || !refused { return known }
        // "光年之外 - 电影《…》主题曲": here the first part is the song, not its singer.
        let names = SongNames(singers: track.artist.components(separatedBy: ", ").filter { !$0.isEmpty }, songs: distinct(([track.title] + dash.split(track.title).prefix(1)).flatMap(spellings)))
        let seconds = track.seconds > 0 ? track.seconds : nil
        var there: Track?
        if !refused, let rows = try? await youTube(((names.singers.first ?? "") + " " + track.title).trimmed) {
            let page = pick(rows.map { Candidate(title: $0.title, uploader: $0.artist, seconds: $0.seconds, id: $0.id) }, title: track.title, artist: "", seconds: seconds, names: names)
            there = rows.first { $0.id == page }
        }
        try Task.checkCancellation()
        if there == nil, let id = await find(track, names: names, search: bilibili) { there = Track(id: id, title: track.title, artist: track.artist, seconds: track.seconds, picture: track.picture) }
        if there == nil { there = await spare(track, names: names, search: soundCloud)?.track }
        try Task.checkCancellation()
        guard let there else {
            throw LiyueError(refused ? tr("YouTube 暂时不让当前网络播放，别处也没找到这首歌。换个网络（比如手机流量）再试试。", "YouTube refuses this network for now, and the song was not found elsewhere. Try another network, such as mobile data.")
                                     : tr("能放的平台上都没找到这首歌", "None of the sites that play songs has this one"))
        }
        await memory.keep(track.id, there)
        return there
    }

    // MARK: The third source

    /// The song on SoundCloud, where anyone puts up songs under any name: only the same length counts.
    static func spare(_ track: Track, names: SongNames? = nil, search: (String) async throws -> [SoundCloud.Song] = { try await SoundCloud.search($0) }) async -> SoundCloud.Song? {
        for words in searches(names ?? songNames(track.title, track.artist), track.title) {
            guard let songs = try? await search(words) else { return nil }
            let rows = songs.map { s in
                Candidate(title: s.artist.isEmpty || s.title.contains(s.artist) ? s.title : s.title + " " + s.artist, uploader: s.uploader, seconds: s.seconds, id: s.page)
            }
            if let page = pick(rows, title: track.title, artist: track.artist, seconds: track.seconds > 0 ? track.seconds : nil, exact: true, names: names) { return songs.first { $0.page == page } }
        }
        return nil
    }

    // MARK: Finding the song

    /// Addresses of the song's best sound there, the most promising first; none when nothing there is clearly the same song.
    static func sounds(for track: Track) async -> [URL] {
        guard let id = track.onBilibili ? track.id : await find(track), let list = try? await ask("player/pagelist", ["bvid": id]),
              let part = ((list["data"] as? [[String: Any]])?.first?["cid"] as? NSNumber)?.int64Value, part > 0,
              let answer = try? await ask("player/playurl", ["bvid": id, "cid": "\(part)", "fnval": "16"]) else { return [] }
        return parseSounds(answer, avoiding: await memory.avoided)
    }

    /// The video with the same song.
    static func find(_ track: Track, names: SongNames? = nil, search: (String) async throws -> [Candidate] = search) async -> String? {
        if let known = await memory.known(track.id) { return known }
        if await memory.isMissing(track.id) { return nil }
        for words in searches(names ?? songNames(track.title, track.artist), track.title) {
            // Without an answer nothing is known about the song.
            guard let rows = try? await search(words) else { return nil }
            if let chosen = pick(rows, title: track.title, artist: track.artist, seconds: track.seconds > 0 ? track.seconds : nil, names: names) {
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
            for t in some { group.addTask {
                if await find(t) != nil { return t.id }
                return await spare(t) == nil ? nil : t.id
            } }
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
        // "陳奕迅 Eason Chan": there, hardly anybody writes both names.
        let singer = ordered(names.singers).first.map { chinese.first(in: $0)?.groups[0] ?? $0 } ?? ""
        let out = ordered(names.songs).prefix(2).map { (singer + " " + $0).trimmed }
        return out.isEmpty ? [String(brackets.replacing(in: title, with: " ").trimmed.prefix(60))] : distinct(out)
    }

    private static let chinese = Rx("[\\u4e00-\\u9fff]{2,}(?:[·・][\\u4e00-\\u9fff]+)*"), latin = Rx("[A-Za-z][A-Za-z .'’-]{2,}")
    /// Every singer under each name of theirs: "陳奕迅 Eason Chan" is known as either.
    private static func everyName(_ singers: [String]) -> [String] {
        distinct(singers.flatMap { s -> [String] in
            guard s.count < 60 else { return [s] }
            return [s] + chinese.all(in: s).map { $0.groups[0] } + latin.all(in: s).map { $0.groups[0] }.filter { !label.found(in: $0) && !decoration.found(in: $0) }
        })
    }

    private static let usual: Set<String> = ["original", "ost", "theme", "opening", "ending", "full", "the", "and", "with", "from", "pinyin", "eng", "han", "rom", "sub", "explicit", "clean", "single", "album", "new"]
    /// How many words of a title have nothing to do with the song that is looked for.
    private static func strangers(_ found: String, _ title: String, _ artist: String) -> Int {
        let known = squash(title + " " + artist)
        return gaps.split(decoration.replacing(in: searchKey(found), with: " ")).filter { w in
            w.count >= 3 && !usual.contains(w) && !known.contains(w) && w.allSatisfy(\.isLetter) && w.unicodeScalars.first!.value < 0x2E80
        }.count
    }

    private static let different: Set<Version> = [.karaoke, .cover, .remix, .compilation]
    private static func otherVersion(_ title: String) -> Version? { versionOf(title).flatMap { different.contains($0) ? $0 : nil } }
    private static let stage = Rx("直拍|翻跳|练习室|镜面|舞蹈|编舞|打歌|舞台|人气歌谣|音银|音乐中心|现场|演唱会|fan\\s?cam|dance|choreo|mirror|practice|encore|\\bstage\\b|music ?(bank|core)|inkigayo|countdown|choom|fitness|\\blive\\b", ignoreCase: true)
    private static let talk = Rx("reaction|反应|教学|教程|解析|盘点|混剪|[他琴鼓斯简乐态]谱|架子鼓|铃声|片段|试听|预告|teaser|联名|开箱|挑战|challenge|倍速|sped ?up|slowed|8d", ignoreCase: true)
    private static let filler: Set<String> = ["the", "and", "background", "music", "song", "copyright", "free", "best", "new"]
    private static let good = Rx("无损|hi-?res|flac|官方|official|完整|\\bmv\\b|音源", ignoreCase: true)
    private static let film = Rx("\\bm/?v\\b|music video|official video", ignoreCase: true)
    private static let gaps = Rx("[\\s\\p{P}\\p{S}]+")

    /// The best one that is this song in this version and about as long; with `exact`, of just the same length.
    /// `names` are those a music service gives, where nothing has to be read from the title of a video.
    static func pick(_ rows: [Candidate], title: String, artist: String, seconds: Int?, exact: Bool = false, names: SongNames? = nil) -> String? {
        let names = names ?? songNames(title, artist)
        let singers = distinct(everyName(names.singers).map(squash).filter { $0.count >= 2 })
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
            if singers.isEmpty { allowed = 5 } else if singers.contains(where: text.contains) { allowed = exact ? 4 : sameLength } else { return nil }
            if exact && (seconds == nil || singers.isEmpty) { return nil }
            // A music video can tell a story around the song and be far longer than the song itself.
            let shorter = isFilm && !singers.isEmpty && (exact ? singers.contains(squash(c.uploader)) : good.found(in: c.title)) && c.seconds >= 120 && c.seconds <= seconds ?? 0
            guard off <= allowed || shorter else { return nil }
            let others = exact ? strangers(c.title, title, artist + " " + names.singers.joined(separator: " ")) : 0
            // "IU - Good Day (Sungha Jung)" is played by somebody else. Chinese songs often carry translated names.
            if others >= 2 && !wanted.contains(where: { text.contains($0) && $0.unicodeScalars.contains { (0x4E00...0x9FFF).contains($0.value) } }) { return nil }
            return -off - min(others, 5) * 4 + (stage.found(in: c.title) == onStage ? 30 : 0) + (good.found(in: c.title) ? 12 : 0)
                + (singers.contains(squash(c.uploader)) ? 20 : 0)   // the singer's own account
        }
        var best: (score: Int, id: String)?
        for c in rows { if let s = score(c), s > best?.score ?? .min { best = (s, c.id) } }
        if let best { return best.id }
        // Titles that say who sings in an unusual way: nearly all of their words and the same length will do.
        guard let seconds, !exact else { return nil }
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

    static func search(_ words: String) async throws -> [Candidate] { try parseSearch(try await listing(words)) }
    private static func listing(_ words: String) async throws -> [String: Any] {
        try await ask("web-interface/search/type", ["search_type": "video", "keyword": words, "page": "1"])
    }

    /// What the site's own search shows for some words, as songs.
    static func tracks(_ words: String) async throws -> [Track] { try tracks(in: try await listing(words)) }
    static func tracks(in answer: [String: Any]) throws -> [Track] {
        var pictures: [String: URL] = [:]
        for o in (answer["data"] as? [String: Any])?["result"] as? [[String: Any]] ?? [] {
            guard let id = o["bvid"] as? String, let pic = o["pic"] as? String else { continue }
            let secure = pic.hasPrefix("//") ? "https:" + pic : pic.replacingOccurrences(of: "http://", with: "https://")
            // The picture as uploaded can be several megabytes large.
            pictures[id] = URL(string: secure + "@480w_270h_1c.jpg").flatMap { $0.scheme == "https" ? $0 : nil }
        }
        return try parseSearch(answer).map { Track(id: $0.id, title: $0.title, artist: $0.uploader, seconds: $0.seconds, picture: pictures[$0.id]) }
    }
    /// Sheet music, lessons, reactions and the like, which only bear the name of a song.
    static func isTalk(_ title: String) -> Bool { talk.found(in: title) }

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
