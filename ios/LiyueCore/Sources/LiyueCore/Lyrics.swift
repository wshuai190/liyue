import Foundation

/// One lyric line; `time` is nil for lyrics without timing.
public struct LyricLine: Hashable, Codable, Sendable {
    public let time: Double?
    public let text: String
    public var translation: String?
}

public struct LyricSheet: Codable, Sendable, Equatable {
    public let source: String
    public let lines: [LyricLine]
    public var isSynced: Bool { lines.first?.time != nil }

    /// The line being sung at `position`, or nil before the first one.
    public func line(at position: Double) -> Int? {
        guard isSynced else { return nil }
        return lines.lastIndex { ($0.time ?? 0) <= position }
    }
}

private let stamp = Rx("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")
private let wordStamp = Rx("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")
private let creditWord = Rx("作词|填词|作曲|谱曲|词曲|编曲|改编|制作|监制|出品|发行|混音|母带|录音|配唱|和声|和音|合声|吉他|贝斯|鼓|钢琴|键盘|弦乐|二胡|古筝|琵琶|笛子|原唱|演唱|歌手|版权|企划|统筹|策划|词|曲")
private let creditFiller = Rx("工程师|工作室|人员|公司|助理|指导|执行|编写|演奏|设计|音乐|总|师|人|室|手|者|棚|方")
private let englishCredit = Rx("(lyrics?|lyricist|music|compos(er|ed)|written|produc(er|ed)|arrang(er|ed|ement)|mix(ed|ing)|master(ed|ing)|vocals?|artist|singer|op|sp|isrc)( by)?")
private let hanChar = Rx("\\p{Han}")

/// "作词 : 某某", "Produced by: X": who made the song, not something that is sung.
func isCredit(_ text: String) -> Bool {
    let t = text.replacingOccurrences(of: "：", with: ":")
    guard let colon = t.firstIndex(of: ":") else { return false }
    let key = searchKey(String(t[..<colon])).trimmed
    guard (1...40).contains(key.count) else { return false }
    if englishCredit.matchesAll(key) { return true }
    return creditWord.found(in: key) && !hanChar.found(in: creditFiller.replacing(in: creditWord.replacing(in: key, with: ""), with: ""))
}

/// Parses LRC text: several stamps per line, word stamps removed, credits at the start dropped.
func parseLRC(_ raw: String) -> [LyricLine] {
    var timed: [LyricLine] = [], plain: [LyricLine] = []
    for line in raw.components(separatedBy: .newlines) {
        let stamps = stamp.all(in: line)
        let text = wordStamp.replacing(in: stamp.replacing(in: line, with: ""), with: "").trimmed
        if text.isEmpty { continue }
        if stamps.isEmpty { if !text.hasPrefix("[") { plain.append(LyricLine(time: nil, text: text)) }; continue }
        for m in stamps {
            let fraction = Double("0." + (m.groups[3].nonEmpty ?? "0")) ?? 0
            timed.append(LyricLine(time: (Double(m.groups[1]) ?? 0) * 60 + (Double(m.groups[2]) ?? 0) + fraction, text: text))
        }
    }
    let lines = timed.isEmpty ? plain : timed.sorted { $0.time! < $1.time! }
    let title = lines.count > 1 && lines[0].text.contains(" - ") && isCredit(lines[1].text) ? 1 : 0
    return Array(lines.dropFirst(title).drop { isCredit($0.text) })
}

func merge(_ lines: [LyricLine], translated: [LyricLine]) -> [LyricLine] {
    lines.map { line in
        guard let t = line.time, let near = translated.filter({ $0.time != nil }).min(by: { abs($0.time! - t) < abs($1.time! - t) }),
              abs(near.time! - t) <= 0.3, near.text != "//", near.text != line.text else { return line }
        var out = line; out.translation = near.text; return out
    }
}

public enum Lyrics {
    struct Hit: Equatable { let id: Int; let name, artist: String; let seconds: Double; var text = "" }

    private static let suffix = Rx("[(（\\[【].*$")
    /// A catalogue name without its bracketed suffix: "讓酒 (電視劇…插曲)" -> "让酒".
    static func flat(_ s: String) -> String { squash(suffix.replacing(in: searchKey(s), with: "")) }

    /// The entry that is this song: same name, not a backing track, by this singer when there is one,
    /// then the closest length. Videos carry intros, so length only ranks.
    static func pick(_ rows: [Hit], song: String, singer: String, seconds: Double) -> Hit? {
        let want = flat(song), by = flat(singer)
        guard !want.isEmpty else { return nil }
        let named = rows.filter { flat($0.name) == want && versionOf($0.name) != .karaoke }
        let mine = named.filter { h in let a = flat(h.artist); return !by.isEmpty && !a.isEmpty && (a.contains(by) || by.contains(a)) }
        func distance(_ h: Hit) -> Int { seconds > 0 && h.seconds > 0 ? Int(abs(h.seconds - seconds) / 15) : 0 }
        return (mine.isEmpty ? named : mine).enumerated()
            .min { (distance($0.element), $0.offset) < (distance($1.element), $1.offset) }?.element
    }

    public static func find(title: String, artist: String, seconds: Double) async throws -> LyricSheet? {
        let (song, singer) = songAndSinger(title: title, artist: artist)
        guard !song.isEmpty else { return nil }
        let chinese = hanChar.found(in: song)
        var failure: Error?
        for first in [chinese, !chinese] {
            do {
                let found = first ? try await netease(song, singer, work: workOf(title), seconds) : try await lrclib(song, singer, seconds)
                if let found { return found }
            } catch { failure = error }
        }
        if let failure { throw failure }
        return nil
    }

    private static func object(_ r: URLRequest) async throws -> Any { try JSONSerialization.jsonObject(with: try await Net.data(r, max: 2_000_000)) }

    private static func lrclib(_ song: String, _ singer: String, _ seconds: Double) async throws -> LyricSheet? {
        for q in singer.isEmpty ? [song] : [song + " " + singer, song] {
            var r = URLRequest(url: Net.url("https://lrclib.net/api/search", ["q": q]))
            r.setValue("Liyue/1.0 (music player)", forHTTPHeaderField: "User-Agent")
            let rows = (try await object(r) as? [[String: Any]] ?? []).compactMap { o -> Hit? in
                guard let text = (o["syncedLyrics"] as? String)?.nonEmpty ?? (o["plainLyrics"] as? String)?.nonEmpty else { return nil }
                let h = Hit(id: 0, name: o["trackName"] as? String ?? "", artist: o["artistName"] as? String ?? "",
                            seconds: o["duration"] as? Double ?? 0, text: text)
                let bySinger = !singer.isEmpty && flat(h.artist).contains(flat(singer))
                return seconds > 0 && h.seconds > 0 && abs(h.seconds - seconds) > (bySinger ? 45 : 12) ? nil : h
            }
            let synced = rows.filter { stamp.found(in: $0.text) }
            if let hit = pick(synced, song: song, singer: singer, seconds: seconds) ?? pick(rows, song: song, singer: singer, seconds: seconds) {
                let lines = parseLRC(hit.text)
                if !lines.isEmpty { return LyricSheet(source: "LRCLIB", lines: lines) }
            }
        }
        return nil
    }

    private static func neteaseObject(_ path: String, _ query: [String: String]) async throws -> [String: Any] {
        var r = URLRequest(url: Net.url("https://music.163.com/api/" + path, query))
        r.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        r.setValue("https://music.163.com/", forHTTPHeaderField: "Referer")
        // Refusals also arrive as HTTP 200.
        guard let o = try await object(r) as? [String: Any], (o["code"] as? Int ?? 200) == 200, !(o["result"] is String) else {
            throw LiyueError(tr("歌词来源暂时拒绝了请求", "The lyrics source refused the request"))
        }
        return o
    }

    private static func netease(_ song: String, _ singer: String, work: String?, _ seconds: Double) async throws -> LyricSheet? {
        let extra = singer.nonEmpty ?? work ?? ""
        let found = try await neteaseObject("search/get", ["s": (song + " " + extra).trimmed, "type": "1", "limit": "8"])
        let rows = ((found["result"] as? [String: Any])?["songs"] as? [[String: Any]] ?? []).compactMap { o -> Hit? in
            guard let id = o["id"] as? Int else { return nil }
            let artists = (o["artists"] as? [[String: Any]])?.compactMap { $0["name"] as? String }.joined(separator: " ") ?? ""
            return Hit(id: id, name: o["name"] as? String ?? "", artist: artists, seconds: (o["duration"] as? Double ?? 0) / 1000)
        }
        guard let hit = pick(rows, song: song, singer: singer, seconds: seconds) else { return nil }
        let o = try await neteaseObject("song/lyric", ["id": String(hit.id), "lv": "1", "tv": "1"])
        func text(_ key: String) -> String { (o[key] as? [String: Any])?["lyric"] as? String ?? "" }
        let lines = parseLRC(text("lrc"))
        // One or two lines are notices such as "纯音乐，请欣赏".
        return lines.count < 3 ? nil : LyricSheet(source: "网易云", lines: merge(lines, translated: parseLRC(text("tlyric"))))
    }
}
