import Foundation

enum Net {
    /// No cookies and no disk cache: requests carry nothing that identifies the user.
    static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 15; c.httpShouldSetCookies = false; c.httpCookieAcceptPolicy = .never
        return URLSession(configuration: c)
    }()

    static func data(_ request: URLRequest, max: Int = 8_000_000) async throws -> Data {
        let (data, response) = try await session.data(for: request)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(code) else { throw LiyueError("HTTP \(code)") }
        guard data.count <= max else { throw LiyueError(tr("返回内容过大", "The answer is too large")) }
        return data
    }

    static func url(_ base: String, _ query: [String: String]) -> URL {
        var c = URLComponents(string: base)!
        c.queryItems = query.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) }
        // URLComponents leaves "+" as it is, which servers read as a space.
        c.percentEncodedQuery = c.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        return c.url!
    }
}

public enum Search {
    /// The video id in a pasted YouTube link, if the text is one.
    public static func videoID(in text: String) -> String? {
        guard let c = URLComponents(string: text.trimmed), let host = c.host?.lowercased() else { return nil }
        var id: String?
        if host == "youtu.be" { id = c.path.split(separator: "/").first.map(String.init) }
        else if host == "youtube.com" || host.hasSuffix(".youtube.com") {
            let parts = c.path.split(separator: "/").map(String.init)
            id = c.queryItems?.first { $0.name == "v" }?.value
                ?? (parts.count == 2 && ["shorts", "embed", "live"].contains(parts[0]) ? parts[1] : nil)
        }
        return id.flatMap { Rx("[A-Za-z0-9_-]{11}").matchesAll($0) ? $0 : nil }
    }

    /// What a query or a pasted link leads to: songs, or a list of a music service with its name.
    public static func found(_ text: String) async throws -> Found {
        let query = text.trimmed
        if let chart = Catalogues.charts().first(where: { $0.name == query }) { return try await Catalogues.found(chart.link) ?? Found(tracks: []) }
        if query.contains("://") || query.contains("spotify:"), let found = try await Catalogues.found(query) { return found }
        return Found(tracks: try await songs(query))
    }

    /// Songs for a query, best first; or the one video a pasted link names.
    public static func songs(_ text: String) async throws -> [Track] {
        let query = text.trimmed
        guard !query.isEmpty else { throw LiyueError(tr("请输入歌名或粘贴链接", "Enter a song or paste a link")) }
        if let id = videoID(in: query) {
            YouTubeSound.prepare(id)
            return [parse(try await ask(id)).first { $0.id == id } ?? Track(id: id, title: id, artist: "YouTube", seconds: 0)]
        }
        let refusing = await SecondSource.refusing
        let found = try await everywhere(query, refusing: refusing)
        if let first = found.first(where: { $0.site == nil }), !refusing { YouTubeSound.prepare(first.id) }
        return found
    }

    /// Asks all sites at once, and does not wait long for the two that matter less.
    static func everywhere(_ query: String, refusing: Bool, grace: TimeInterval = 0.7,
                           sites: [@Sendable (String) async throws -> [Track]] = [{ parse(try await ask($0)) }, { try await SecondSource.tracks($0) }, { try await SoundCloud.search($0).map(\.track) }]) async throws -> [Track] {
        let asked = sites.map { site in Task { try await site(query) } }
        return try await withTaskCancellationHandler {
            // While YouTube refuses, what can be heard at once matters more than its own list.
            _ = await asked[refusing ? 1 : 0].result
            let late = Task { try await Task.sleep(nanoseconds: UInt64(grace * 1_000_000_000)); asked.forEach { $0.cancel() } }
            var lists: [[Track]] = [], failure: Error?
            for a in asked { do { lists.append(try await a.value) } catch { failure = failure ?? error; lists.append([]) } }
            late.cancel()
            try Task.checkCancellation()
            let meant = SecondSource.isTalk(query)
            for i in 1..<lists.count { lists[i] = Array(ranked(lists[i].filter { (45...1_800).contains($0.seconds) && fits(query, $0) && (meant || !SecondSource.isTalk($0.title)) }, for: query).prefix(8)) }
            let all = mixed(lists, refusing ? [1, 2, 1] : [2, 1, 1])
            if all.isEmpty, let failure { throw failure }
            // Anyone puts up anything on SoundCloud; and what YouTube does not play now is no use at the top.
            return ranked(all, for: query) { $0.onSoundCloud || refusing && $0.site == nil }
        } onCancel: { asked.forEach { $0.cancel() } }
    }

    /// Takes so many songs from each list in turn, so that every site shows up near the top.
    static func mixed(_ lists: [[Track]], _ shares: [Int]) -> [Track] {
        var rest = lists.map { $0[...] }, out: [Track] = []
        while rest.contains(where: { !$0.isEmpty }) { for i in rest.indices { out += rest[i].prefix(shares[i]); rest[i] = rest[i].dropFirst(shares[i]) } }
        return out
    }

    /// What YouTube's own search shows, for looking up a song by its name.
    static func onYouTube(_ words: String) async throws -> [Track] { parse(try await ask(words)) }

    /// One page of about twenty results, unranked, and what asks for the page after it.
    static func page(_ query: String, after token: String?) async throws -> (rows: [Track], next: String?) {
        let data = try await ask(query, after: token)
        return (parse(data), next(in: data))
    }

    private static func ask(_ query: String, after token: String? = nil) async throws -> Data {
        var r = URLRequest(url: URL(string: "https://www.youtube.com/youtubei/v1/search?prettyPrint=false")!)
        r.httpMethod = "POST"
        r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        // "params" limits the answer to videos.
        var body: [String: Any] = token.map { ["continuation": $0] } ?? ["query": query, "params": "EgIQAQ=="]
        body["context"] = ["client": ["clientName": "WEB", "clientVersion": "2.20261201.00.00", "hl": "zh-CN", "gl": "US"]]
        r.httpBody = try JSONSerialization.data(withJSONObject: body)
        return try await Net.data(r)
    }

    static func parse(_ data: Data) -> [Track] {
        var out: [Track] = []
        func text(_ x: Any?) -> String {
            guard let o = x as? [String: Any] else { return "" }
            return (o["simpleText"] as? String) ?? (o["runs"] as? [[String: Any]])?.compactMap { $0["text"] as? String }.joined() ?? ""
        }
        func walk(_ x: Any) {
            if let list = x as? [Any] { list.forEach(walk); return }
            guard let o = x as? [String: Any] else { return }
            if let v = o["videoRenderer"] as? [String: Any], let id = v["videoId"] as? String {
                // Without a length it is a live stream.
                let length = text(v["lengthText"]).split(separator: ":").compactMap { Int($0) }.reduce(0) { $0 * 60 + $1 }
                let title = text(v["title"]).trimmed
                if length > 0, !title.isEmpty { out.append(Track(id: id, title: title, artist: text(v["ownerText"]).trimmed, seconds: length)) }
                return
            }
            // Dictionaries have no order, but each list of results does.
            o.keys.sorted().forEach { walk(o[$0]!) }
        }
        if let root = try? JSONSerialization.jsonObject(with: data) { walk(root) }
        return out
    }

    /// The token for more results. Filters and menus carry tokens too, so only the one at the end of the list counts.
    static func next(in data: Data) -> String? {
        func find(_ x: Any) -> String? {
            if let list = x as? [Any] { return list.lazy.compactMap(find).first }
            guard let o = x as? [String: Any] else { return nil }
            if let end = o["continuationItemRenderer"] as? [String: Any], let go = end["continuationEndpoint"] as? [String: Any],
               let token = (go["continuationCommand"] as? [String: Any])?["token"] as? String { return token }
            return o.keys.sorted().lazy.compactMap { find(o[$0]!) }.first
        }
        return (try? JSONSerialization.jsonObject(with: data)).flatMap(find)
    }
}

/// One line of Apple's public chart: a name to search for, nothing playable.
public struct ChartSong: Identifiable, Hashable, Sendable {
    public let id: Int
    public let name, artist: String
    public let artwork: URL?
    public var query: String { artist + " " + name }
}

public enum Charts {
    public static func top() async throws -> [ChartSong] {
        parse(try await Net.data(URLRequest(url: URL(string: "https://rss.marketingtools.apple.com/api/v2/tw/music/most-played/25/songs.json")!), max: 500_000))
    }

    static func parse(_ data: Data) -> [ChartSong] {
        let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
        let rows = (root?["feed"] as? [String: Any])?["results"] as? [[String: Any]] ?? []
        return rows.enumerated().compactMap { i, row in
            guard let name = (row["name"] as? String)?.trimmed.nonEmpty, let artist = (row["artistName"] as? String)?.trimmed.nonEmpty else { return nil }
            // Pictures are only loaded from Apple's own image servers.
            let art = (row["artworkUrl100"] as? String).flatMap { URL(string: $0.replacingOccurrences(of: "/100x100bb.", with: "/200x200bb.")) }
            return ChartSong(id: i + 1, name: name, artist: artist,
                             artwork: art?.scheme == "https" && art?.host?.hasSuffix(".mzstatic.com") == true ? art : nil)
        }
    }
}

/// Endless radio: songs by the singers and from the shows in the library, without repeats.
public enum Radio {
    private static let themes = ["华语 流行 新歌", "经典 老歌", "影视剧 OST 主题曲", "民谣 歌曲", "欧美 流行 热门歌曲"]

    /// Search phrases with weights: more songs by a singer, a higher chance. Favourites count four times more.
    static func seeds(library: [Track], favourites: Set<String>) -> [(phrase: String, weight: Double)] {
        var points: [String: Double] = [:]
        for t in library {
            let value = favourites.contains(t.id) ? 5.0 : 1.0
            if let s = singerOf(t.title, t.artist) { points[s + " 歌曲", default: 0] += value }
            if let w = workOf(t.title) { points[w + " 主题曲 插曲", default: 0] += value }
        }
        let general = points.isEmpty ? 1.0 : 0.3
        return points.sorted { $0.key < $1.key }.map { ($0.key, $0.value.squareRoot()) } + themes.map { ($0, general) }
    }

    /// Single songs that are not known yet.
    static func fresh(_ rows: [Track], known: [SongID], heard: Set<String>) -> [Track] {
        var known = known
        return rows.filter { t in
            let v = versionOf(t.title)
            guard (60...600).contains(t.seconds), looksMusical(t.title), !looksEpisode(t.title), !looksChatter(t.title),
                  v != .compilation, v != .cover, v != .karaoke, !heard.contains(t.id),
                  !sameSong(title: t.title, artist: t.artist, known: known) else { return false }
            known.append(SongID(title: t.title, artist: t.artist))
            return true
        }
    }

    public static func next(library: [Track], favourites: Set<String>, heard: Set<String>, count: Int = 4) async throws -> [Track] {
        let known = library.map { SongID(title: $0.title, artist: $0.artist) }
        var pool = seeds(library: library, favourites: favourites)
        for _ in 0..<3 where !pool.isEmpty {
            var at = Double.random(in: 0..<pool.reduce(0) { $0 + $1.weight })
            let i = pool.firstIndex { at -= $0.weight; return at < 0 } ?? pool.count - 1
            let found = fresh(try await Search.songs(pool.remove(at: i).phrase), known: known, heard: heard)
            let playable = await SecondSource.playable(found, count)
            if !playable.isEmpty { return playable }
        }
        return []
    }
}
