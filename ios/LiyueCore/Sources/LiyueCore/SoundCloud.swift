import Foundation

/// Songs on SoundCloud, asked the way its own web page asks for a visitor who has not signed in. Only what such a
/// visitor hears in full is used: previews of thirty seconds and protected songs are left out.
/// The rules match the Android app's SoundCloud.kt.
enum SoundCloud {
    /// One sound of a song, and where to ask for its current address.
    struct Sound: Equatable { let ask: URL; let kbps: Int; let mp3: Bool }
    struct Song {
        let number: Int, title, artist, uploader: String, seconds: Int, page: String, picture: URL?, sounds: [Sound], pass: String
        var track: Track { Track(id: "sc~\(number)", title: title, artist: artist.isEmpty ? uploader : artist, seconds: seconds, picture: picture, link: URL(string: page)) }
    }

    private static let site = "https://soundcloud.com/", api = "https://api-v2.soundcloud.com/"
    private static let headers = ["User-Agent": SecondSource.headers["User-Agent"]!]

    // MARK: Asking

    private struct Unwelcome: Error {}

    /// The number the site gives its own page to ask with; it changes now and then.
    private actor Visitor {
        private let store = UserDefaults.standard
        private var asking: Task<String, Error>?

        func number(notThis old: String?) async throws -> String {
            if let known = store.string(forKey: "soundcloud"), known != old { return known }
            if let asking { return try await asking.value }
            let task = Task { try await SoundCloud.visitorNow() }
            asking = task
            defer { asking = nil }
            let found = try await task.value
            store.set(found, forKey: "soundcloud")
            return found
        }
    }
    private static let visitor = Visitor()

    private static func get(_ url: URL, max: Int = 8_000_000) async throws -> Data {
        var r = URLRequest(url: url, timeoutInterval: 10)
        for (name, value) in headers { r.setValue(value, forHTTPHeaderField: name) }
        let (data, response) = try await Net.session.data(for: r)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        if code == 401 || code == 403 { throw Unwelcome() }
        guard (200..<300).contains(code) else { throw LiyueError("HTTP \(code)") }
        guard data.count <= max else { throw LiyueError("too large") }
        return data
    }

    private static func visitorNow() async throws -> String {
        let page = String(decoding: try await get(URL(string: site)!), as: UTF8.self)
        let scripts = Rx("<script[^>]+src=\"(https://[^\"]+\\.js)\"").all(in: page).compactMap { URL(string: $0.groups[1]) }
        for script in scripts.reversed() {
            if let data = try? await get(script), let found = visitor(in: data) { return found }
        }
        throw LiyueError("SoundCloud has changed")
    }

    /// Looks through the bytes: the script has three megabytes, and turning it into text takes its time.
    static func visitor(in script: Data) -> String? {
        for mark in ["client_id:\"", "client_id=\"", "client_id: \""] {
            var from = script.startIndex
            while let at = script.range(of: Data(mark.utf8), in: from..<script.endIndex) {
                let rest = script[at.upperBound...].prefix(33)
                if rest.count == 33, rest.last == UInt8(ascii: "\""), rest.dropLast().allSatisfy({ (48...57).contains($0) || (65...90).contains($0) || (97...122).contains($0) }) {
                    return String(decoding: rest.dropLast(), as: UTF8.self)
                }
                from = at.upperBound
            }
        }
        return nil
    }

    private static func ask(_ url: URL, _ query: [String: String]) async throws -> Data {
        func once(_ id: String) async throws -> Data { try await get(Net.url(url.absoluteString, query.merging(["client_id": id]) { $1 })) }
        let id = try await visitor.number(notThis: nil)
        do { return try await once(id) } catch is Unwelcome { return try await once(try await visitor.number(notThis: id)) }
    }

    // MARK: Songs

    static func search(_ words: String, most: Int = 20) async throws -> [Song] {
        try read(try await ask(URL(string: api + "search/tracks")!, ["q": words, "limit": "\(most)"]))
    }

    /// The song of a track found there; nil when it cannot be heard in full any more.
    static func song(_ track: Track) async throws -> Song? {
        guard let number = Int(track.id.dropFirst(3)) else { return nil }
        return try read(try await ask(URL(string: api + "tracks/\(number)")!, [:])).first
    }

    static func read(_ data: Data) throws -> [Song] {
        guard let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { throw LiyueError("unreadable answer") }
        return ((root["collection"] as? [[String: Any]]) ?? [root]).compactMap(song)
    }

    private static let address = Rx("https://soundcloud\\.com/[\\w-]+/[\\w-]+")

    private static func song(_ o: [String: Any]) -> Song? {
        func number(_ key: String) -> Int { (o[key] as? NSNumber)?.intValue ?? 0 }
        let page = (o["permalink_url"] as? String ?? "").split(separator: "?").first.map(String.init) ?? ""
        let length = o["full_duration"] == nil ? number("duration") : number("full_duration")
        guard !["SNIP", "BLOCK"].contains(o["policy"] as? String ?? ""), length > 0, number("duration") >= length - 1_000, address.matchesAll(page),
              let title = (o["title"] as? String)?.trimmed.nonEmpty else { return nil }
        let rows = (o["media"] as? [String: Any])?["transcodings"] as? [[String: Any]] ?? []
        let sounds: [Sound] = rows.compactMap { t in
            let preset = t["preset"] as? String ?? "", mp3 = preset.hasPrefix("mp3")
            // "progressive" is only there for old songs, the others are protected.
            guard (t["format"] as? [String: Any])?["protocol"] as? String == "hls", t["snipped"] as? Bool != true, mp3 || preset.hasPrefix("aac"),
                  let url = t["url"] as? String, url.hasPrefix(api), let ask = URL(string: url) else { return nil }
            return Sound(ask: ask, kbps: Rx("(\\d+)k").first(in: preset).flatMap { Int($0.groups[1]) } ?? 128, mp3: mp3)
        }.sorted { ($0.mp3 ? 1 : 0, -$0.kbps) < ($1.mp3 ? 1 : 0, -$1.kbps) }
        guard !sounds.isEmpty else { return nil }
        // A list of parts can only be saved when it holds AAC.
        guard sounds.contains(where: { !$0.mp3 }), number("id") > 0 else { return nil }
        let picture = (o["artwork_url"] as? String).flatMap { URL(string: $0.replacingOccurrences(of: "-large.", with: "-t500x500.")) }
        return Song(number: number("id"), title: title, artist: ((o["publisher_metadata"] as? [String: Any])?["artist"] as? String ?? "").trimmed,
                    uploader: ((o["user"] as? [String: Any])?["username"] as? String ?? "").trimmed,
                    seconds: length / 1000, page: page, picture: picture?.scheme == "https" ? picture : nil, sounds: sounds, pass: o["track_authorization"] as? String ?? "")
    }

    // MARK: Parts

    /// The addresses in a list of parts, in order; joined they are one file.
    static func parts(_ list: String, from: URL) throws -> [URL] {
        guard list.hasPrefix("#EXTM3U") else { throw LiyueError("no list") }
        // A key would mean that the song is protected.
        guard !list.contains("#EXT-X-KEY"), !list.contains("#EXT-X-SESSION-KEY") else { throw LiyueError("protected") }
        return try list.split(whereSeparator: \.isNewline).compactMap { line -> URL? in
            var at = String(line).trimmed
            if at.hasPrefix("#EXT-X-MAP:") { at = Rx("URI=\"([^\"]*)\"").first(in: at)?.groups[1] ?? "" } else if at.hasPrefix("#") { return nil }
            guard !at.isEmpty else { return nil }
            guard let url = URL(string: at, relativeTo: from)?.absoluteURL, url.scheme == "https" else { throw LiyueError("unreadable list") }
            return url
        }
    }

    /// Writes the whole song to `file`, a few parts at a time.
    static func save(_ song: Song, to file: URL, progress: @escaping @Sendable (Double) -> Void) async throws {
        // An .m4a holds AAC.
        guard let sound = song.sounds.first(where: { !$0.mp3 }) else { throw LiyueError("only as MP3") }
        let answer = (try? JSONSerialization.jsonObject(with: try await ask(sound.ask, ["track_authorization": song.pass]))) as? [String: Any]
        guard let list = (answer?["url"] as? String).flatMap(URL.init(string:)), list.scheme == "https" else { throw LiyueError("no address") }
        let parts = try parts(String(decoding: try await get(list), as: UTF8.self), from: list)
        guard parts.count > 1, parts.count < 2_000 else { throw LiyueError("empty list") }
        FileManager.default.createFile(atPath: file.path, contents: nil)
        let out = try FileHandle(forWritingTo: file)
        defer { try? out.close() }
        for some in stride(from: 0, to: parts.count, by: 4).map({ $0..<min($0 + 4, parts.count) }) {
            let data = try await withThrowingTaskGroup(of: (Int, Data).self) { group -> [Data] in
                for i in some { group.addTask { (i, try await part(parts[i])) } }
                return try await group.reduce(into: [(Int, Data)]()) { $0.append($1) }.sorted { $0.0 < $1.0 }.map(\.1)
            }
            for d in data { try out.write(contentsOf: d) }
            progress(Double(some.upperBound) / Double(parts.count))
        }
    }

    private static func part(_ url: URL) async throws -> Data {
        do { return try await get(url) } catch { try Task.checkCancellation(); return try await get(url) }
    }
}
