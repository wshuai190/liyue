import Foundation
import os

// What was listened to, and what the statistics make of it. The rules match the Android app's.

/// One listen. `finished` is false when the song was left early.
public struct Play: Codable, Hashable, Sendable {
    public var track: Track
    public let at: Date
    public let seconds: Double
    public let finished: Bool

    public init(track: Track, at: Date, seconds: Double, finished: Bool) { self.track = track; self.at = at; self.seconds = seconds; self.finished = finished }
    /// Skipping past a song after a few seconds does not count as hearing it.
    public var heard: Bool { finished || seconds >= 30 }
}

/// Turns play, pause and next into listens. `now` is a clock in seconds that never jumps.
public struct PlayTracker {
    private var track: Track?
    private var began = Date.distantPast
    private var listened = 0.0
    private var since: Double?

    /// `play` is a listen that was cut short by leaving the app; the same song goes on with it.
    public init(resuming play: Play? = nil) {
        if let play { track = play.track; began = play.at; listened = play.seconds }
    }

    public mutating func playing(_ t: Track, now: Double, date: Date = Date()) {
        if track == nil { track = t; began = date; listened = 0 }
        if since == nil { since = now }
    }
    public mutating func paused(now: Double) { listened = total(now); since = nil }
    private func total(_ now: Double) -> Double { listened + max(0, now - (since ?? now)) }

    /// The listen as it stands. `ended`: the song ran to its end by itself.
    public func soFar(now: Double, length: Double, ended: Bool = false) -> Play? {
        guard let track, total(now) >= 1 else { return nil }
        return Play(track: track, at: began, seconds: total(now), finished: ended || length > 0 && total(now) >= length * 0.8)
    }
    public mutating func finish(now: Double, length: Double, ended: Bool) -> Play? {
        defer { self = PlayTracker() }
        return soFar(now: now, length: length, ended: ended)
    }
}

/// The listening history: a text file with one listen per line. Work on it happens in order, off the main thread.
public final class PlayHistory: @unchecked Sendable {
    public static let limit = 5000
    /// When the file is full this many go at once, so that it is not rewritten after every song.
    static let slack = 250
    private let file: URL
    private let queue = DispatchQueue(label: "plays", qos: .utility)
    private var count: Int?

    public init(file: URL) { self.file = file }

    public func add(_ play: Play) {
        queue.async { [self] in
            do { try append(play) } catch { Logger().error("Could not save a play: \(error.localizedDescription)") }
        }
    }
    /// Oldest first.
    public func load() async -> [Play] { await withCheckedContinuation { done in queue.async { done.resume(returning: (try? self.read()) ?? []) } } }

    /// Each listen comes after a line break, so one that was only half written does not spoil the next.
    static func encode(_ plays: [Play]) throws -> Data { try plays.reduce(into: Data()) { $0 += Data("\n".utf8) + (try JSONEncoder().encode($1)) } }
    static func decode(_ raw: Data) -> [Play] { raw.split(separator: UInt8(ascii: "\n")).compactMap { try? JSONDecoder().decode(Play.self, from: $0) } }

    private var exists: Bool { FileManager.default.fileExists(atPath: file.path) }
    private func read() throws -> [Play] { exists ? Self.decode(try Data(contentsOf: file)) : [] }
    private func append(_ play: Play) throws {
        // A file that cannot be read right now throws here; it must not be taken for an empty one.
        let known = try exists ? count ?? read().count : 0
        if !exists || known >= Self.limit {
            let kept = try read().suffix(Self.limit - Self.slack) + [play]
            try Self.encode(Array(kept)).write(to: file, options: .atomic)
            count = kept.count
        } else {
            let handle = try FileHandle(forWritingTo: file)
            defer { try? handle.close() }
            try handle.seekToEnd(); try handle.write(contentsOf: Self.encode([play]))
            count = known + 1
        }
    }
}

// MARK: - Summary

/// Whole calendar days: "7 days" is today and the six days before it.
public enum StatsPeriod: String, CaseIterable, Identifiable, Sendable {
    case week, month, year, all
    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .week: return tr("最近 7 天", "7 days")
        case .month: return tr("最近 30 天", "30 days")
        case .year: return tr("今年", "This year")
        case .all: return tr("全部", "All")
        }
    }
    func start(_ now: Date, _ calendar: Calendar) -> Date {
        let today = calendar.startOfDay(for: now)
        switch self {
        case .week: return calendar.date(byAdding: .day, value: -6, to: today)!
        case .month: return calendar.date(byAdding: .day, value: -29, to: today)!
        case .year: return calendar.dateInterval(of: .year, for: now)!.start
        case .all: return .distantPast
        }
    }
}

/// `seconds` counts all listening; everything else leaves out short skips, see `Play.heard`.
public struct Stats: Equatable, Sendable {
    public struct Song: Equatable, Identifiable, Sendable { public let track: Track; public let plays, finished: Int; public let seconds: Double; public var id: String { track.id } }
    public struct Artist: Equatable, Identifiable, Sendable { public let name: String; public let plays: Int; public let seconds: Double; public var id: String { name } }

    public let seconds: Double
    public let plays, songs: Int
    /// Days in a row with a play, up to today, or up to yesterday while today has none. Ignores the period.
    public let streak: Int
    public let topSongs: [Song]
    public let topArtists: [Artist]

    /// `library` gives listens from before a song was renamed its present name.
    public init(_ plays: [Play], _ period: StatsPeriod, library: [Track] = [], now: Date = Date(), zone: TimeZone = .current, top: Int = 10) {
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = zone
        let names = Dictionary(library.map { ($0.id, $0) }) { a, _ in a }
        let start = period.start(now, calendar)
        let inPeriod = plays.filter { $0.at >= start }, heard = inPeriod.filter(\.heard)

        var keys: [Track: String] = [:]
        func key(_ t: Track) -> String {
            if let known = keys[t] { return known }
            let made = (squash(t.title).nonEmpty ?? t.title.trimmed) + "|" + squash(t.artist)
            keys[t] = made
            return made
        }
        let songs = Dictionary(grouping: heard.map { p in var p = p; p.track = names[p.track.id] ?? p.track; return p }) { key($0.track) }
            .map { name, list in
                (name, Song(track: list.max { $0.at < $1.at }!.track, plays: list.count, finished: list.filter(\.finished).count, seconds: list.reduce(0) { $0 + $1.seconds }))
            }
            .sorted { a, b in (b.1.finished, b.1.seconds, a.0) < (a.1.finished, a.1.seconds, b.0) }.map(\.1)
        let artists = Dictionary(grouping: songs.compactMap { s in artistOf(s.track.title, s.track.artist).map { (name: $0, song: s) } }) { searchKey($0.name).trimmed }.values
            .map { list in Artist(name: list[0].name, plays: list.reduce(0) { $0 + $1.song.plays }, seconds: list.reduce(0) { $0 + $1.song.seconds }) }
            .sorted { a, b in (b.plays, b.seconds, a.name) < (a.plays, a.seconds, b.name) }

        seconds = inPeriod.reduce(0) { $0 + $1.seconds }
        self.plays = heard.count
        self.songs = songs.count
        topSongs = Array(songs.prefix(top)); topArtists = Array(artists.prefix(top))

        let days = Set(plays.filter(\.heard).map { calendar.startOfDay(for: $0.at) })
        func before(_ day: Date) -> Date { calendar.startOfDay(for: calendar.date(byAdding: .day, value: -1, to: day)!) }
        var day = calendar.startOfDay(for: now), count = 0
        if !days.contains(day) { day = before(day) }
        while days.contains(day) { count += 1; day = before(day) }
        streak = count
    }
}

private let topicSuffix = Rx("\\s+-\\s+topic$", ignoreCase: true)
private let uploaderWords = Rx("频道|官方|唱片|字幕组|工作室|搬运|歌词|卫视|(音乐|娱乐|动漫)$|\\b(official|channel|records|lyrics|entertainment|studios?)\\b|vevo$|\\b(music|tv)$")

/// Who sings a track: a known singer, else the artist field, unless that reads like an uploader
/// ("XX官方频道") and the title names a singer. Nil when nothing is known.
func artistOf(_ title: String, _ artist: String) -> String? {
    if let known = singerOf(title, artist) { return known }
    let tag = topicSuffix.replacing(in: artist.trimmed, with: "").trimmed
    guard !tag.isEmpty else { return nil }
    guard uploaderWords.found(in: searchKey(tag)) else { return tag }
    let singer = songAndSinger(title: title, artist: artist).singer
    return singer.isEmpty || singer == searchKey(tag) ? tag : singer
}

/// "0 分钟", "12 分钟", "3 小时 5 分".
public func span(_ seconds: Double) -> String {
    let minutes = seconds > 0 ? max(1, Int((seconds / 60).rounded())) : 0
    return minutes < 60 ? tr("\(minutes) 分钟", "\(minutes) min") : tr("\(minutes / 60) 小时 \(minutes % 60) 分", "\(minutes / 60) h \(minutes % 60) min")
}
