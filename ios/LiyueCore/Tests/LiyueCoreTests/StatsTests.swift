import XCTest
@testable import LiyueCore

final class StatsTests: XCTestCase {
    private let zone = TimeZone(identifier: "Asia/Shanghai")!
    private let song = Track(id: "a", title: "晴\n天", artist: "周杰伦", seconds: 200)

    private func at(_ local: String) -> Date {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.timeZone = zone; f.dateFormat = "yyyy-MM-dd HH:mm"
        return f.date(from: local)!
    }
    private func play(_ title: String, _ local: String, _ seconds: Double = 60, finished: Bool = true, artist: String = "Queen", id: String? = nil) -> Play {
        Play(track: Track(id: id ?? title, title: title, artist: artist, seconds: 200), at: at(local), seconds: seconds, finished: finished)
    }
    /// A Wednesday evening.
    private func sum(_ plays: [Play], _ period: StatsPeriod = .all, library: [Track] = []) -> Stats { Stats(plays, period, library: library, now: at("2026-07-15 20:00"), zone: zone) }
    private func temporary() -> URL { FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".jsonl") }

    // MARK: Tracker

    func testPausesAreNotCounted() {
        var t = PlayTracker()
        t.playing(song, now: 0, date: at("2026-07-15 10:00")); t.paused(now: 10)
        t.playing(song, now: 60); t.playing(song, now: 65)
        XCTAssertEqual(t.soFar(now: 70, length: 200)?.seconds, 20)
        XCTAssertEqual(t.finish(now: 80, length: 200, ended: false), Play(track: song, at: at("2026-07-15 10:00"), seconds: 30, finished: false))
        XCTAssertNil(t.finish(now: 90, length: 200, ended: true))
    }

    func testMostOfASongIsFinishedAndAGlimpseIsNothing() {
        var t = PlayTracker()
        t.playing(song, now: 0); XCTAssertEqual(t.finish(now: 160, length: 200, ended: false)?.finished, true)
        t.playing(song, now: 0); XCTAssertEqual(t.finish(now: 50, length: 0, ended: false)?.finished, false)
        t.playing(song, now: 0); XCTAssertNil(t.finish(now: 0.5, length: 200, ended: false))
    }

    func testEachRepeatIsItsOwnListen() {
        var t = PlayTracker()
        t.playing(song, now: 0); XCTAssertEqual(t.finish(now: 50, length: 200, ended: true)?.heard, true)
        t.playing(song, now: 50); XCTAssertEqual(t.finish(now: 52, length: 200, ended: false)?.heard, false)
    }

    func testAListenGoesOnAfterTheAppWasClosed() {
        var t = PlayTracker(resuming: Play(track: song, at: at("2026-07-14 23:00"), seconds: 100, finished: false))
        t.playing(song, now: 5); t.paused(now: 75)
        XCTAssertEqual(t.finish(now: 99, length: 200, ended: false), Play(track: song, at: at("2026-07-14 23:00"), seconds: 170, finished: true))
    }

    // MARK: File

    func testFileSurvivesAHalfWrittenLine() throws {
        let one = play("一", "2026-07-15 10:00"), two = Play(track: song, at: at("2026-07-15 11:00"), seconds: 5, finished: false)
        let whole = try PlayHistory.encode([one])
        // Also cut in the middle of a Chinese character.
        for cut in 1..<whole.count - 1 { XCTAssertEqual(PlayHistory.decode(whole + whole.prefix(cut) + (try PlayHistory.encode([two]))), [one, two]) }
        XCTAssertFalse(try PlayHistory.encode([two]).dropFirst().contains(10))
    }

    func testHistoryIsKeptAndLimited() async throws {
        let file = temporary(); defer { try? FileManager.default.removeItem(at: file) }
        let first = PlayHistory(file: file)
        let none = await first.load(); XCTAssertEqual(none, [])
        first.add(play("a", "2026-07-15 10:00")); first.add(play("b", "2026-07-15 10:05"))
        let own = await first.load(), later = await PlayHistory(file: file).load()
        XCTAssertEqual(own.map(\.track.title), ["a", "b"]); XCTAssertEqual(later, own)

        let many = (0..<PlayHistory.limit - 1).map { Play(track: song, at: Date(timeIntervalSince1970: Double($0)), seconds: 40, finished: true) }
        try PlayHistory.encode(many).write(to: file)
        let full = PlayHistory(file: file)
        full.add(Play(track: song, at: Date(timeIntervalSince1970: 1e6), seconds: 1, finished: false))
        var now = await full.load(); XCTAssertEqual(now.count, PlayHistory.limit)
        full.add(Play(track: song, at: Date(timeIntervalSince1970: 2e6), seconds: 2, finished: false))
        now = await full.load()
        XCTAssertEqual(now.count, PlayHistory.limit - PlayHistory.slack + 1)
        XCTAssertEqual(now.suffix(2).map(\.seconds), [1, 2])
        // Deleted behind the app's back: it starts again instead of failing for good.
        try FileManager.default.removeItem(at: file)
        full.add(play("new", "2026-07-15 10:00"))
        now = await full.load(); XCTAssertEqual(now.map(\.track.title), ["new"])
    }

    // MARK: Summary

    func testNothingPlayedYet() {
        let s = sum([])
        XCTAssertEqual([s.plays, s.songs, s.streak], [0, 0, 0]); XCTAssertEqual(s.seconds, 0); XCTAssertEqual(s.topSongs, [])
    }

    func testPeriodsStartAtLocalMidnight() {
        let plays = [play("a", "2025-12-31 23:59"), play("b", "2026-01-01 00:00"), play("c", "2026-06-15 23:59"),
                     play("d", "2026-06-16 00:00"), play("e", "2026-07-08 23:59"), play("f", "2026-07-09 00:00")]
        XCTAssertEqual(StatsPeriod.allCases.map { sum(plays, $0).plays }, [1, 3, 5, 6])
    }

    func testShortSkipsAddTimeButAreNotPlays() {
        let s = sum([play("a", "2026-07-15 10:00"), play("b", "2026-07-15 10:05", 5, finished: false)])
        XCTAssertEqual(s.seconds, 65); XCTAssertEqual(s.plays, 1); XCTAssertEqual(s.songs, 1)
    }

    func testSongsRankByFinishedPlaysThenTime() {
        let s = sum([play("long", "2026-07-15 08:00", 900, finished: false), play("twice", "2026-07-15 09:00"), play("Twice", "2026-07-15 09:10"),
                     play("once", "2026-07-15 10:00", 70), play("once short", "2026-07-15 11:00")])
        XCTAssertEqual(s.topSongs.map(\.track.title), ["Twice", "once", "once short", "long"])
        XCTAssertEqual(s.topSongs[0].plays, 2); XCTAssertEqual(s.topSongs[0].seconds, 120)
    }

    func testArtists() {
        let s = sum([play("周杰倫 晴天", "2026-07-15 08:00", artist: "uploader"), play("稻香", "2026-07-15 09:00", artist: "周杰伦"),
                     play("不凡", "2026-07-15 10:00", artist: "Someone - Topic"), play("x", "2026-07-15 11:00", artist: "")])
        XCTAssertEqual(s.topArtists.map(\.name), ["周杰伦", "Someone"]); XCTAssertEqual(s.topArtists.map(\.plays), [2, 1])
        XCTAssertEqual(artistOf("某歌手《某首歌》官方MV", "某某音乐官方频道"), "某歌手")
        XCTAssertEqual(artistOf("《某首歌》", "某某音乐官方频道"), "某某音乐官方频道")
    }

    func testStreakLastsUntilTheEndOfToday() {
        let before = [play("a", "2026-07-11 10:00"), play("a", "2026-07-13 10:00"), play("a", "2026-07-14 10:00")]
        XCTAssertEqual(sum(before).streak, 2)
        XCTAssertEqual(sum(before + [play("a", "2026-07-15 10:00")], .week).streak, 3)
        XCTAssertEqual(sum(before + [play("a", "2026-07-15 10:00", 5, finished: false)]).streak, 2)
        XCTAssertEqual(sum(Array(before.prefix(2))).streak, 0)
    }

    func testStreakAcrossAClockChange() {
        // On 8 March 2026 New York skips an hour.
        let new = TimeZone(identifier: "America/New_York")!
        var c = Calendar(identifier: .gregorian); c.timeZone = new
        let days = (6...10).map { Play(track: song, at: c.date(from: DateComponents(year: 2026, month: 3, day: $0, hour: 0, minute: 30))!, seconds: 60, finished: true) }
        XCTAssertEqual(Stats(days, .all, now: days[4].at, zone: new).streak, 5)
    }

    func testRenamedSongsCountTogether() {
        let plays = [play("晴天 官方MV", "2026-07-14 10:00", artist: "uploader", id: "1"), play("晴天", "2026-07-15 10:00", artist: "周杰伦", id: "1"), play("gone", "2026-07-15 11:00")]
        let s = sum(plays, library: [Track(id: "1", title: "晴天", artist: "周杰伦", seconds: 200)])
        XCTAssertEqual(s.topSongs.map(\.track.title), ["晴天", "gone"]); XCTAssertEqual(s.topSongs[0].finished, 2)
    }

    func testFullHistoryIsQuick() {
        let plays = (0..<PlayHistory.limit).map { i in
            Play(track: Track(id: "\(i % 800)", title: "歌手\(i % 800 % 90)《歌曲\(i % 800)》官方MV", artist: "频道\(i % 800)", seconds: 200), at: at("2026-07-15 10:00") - Double(i) * 900, seconds: 180, finished: true)
        }
        let start = Date(); let s = sum(plays)
        XCTAssertEqual(s.songs, 800); XCTAssertLessThan(Date().timeIntervalSince(start), 3)
    }

    func testSpan() {
        let was = Language.english; defer { Language.english = was }
        Language.english = true
        XCTAssertEqual([0, 20, 150, 3600, 7500].map(span), ["0 min", "1 min", "3 min", "1 h 0 min", "2 h 5 min"])
        Language.english = false
        XCTAssertEqual(span(7500), "2 小时 5 分")
    }
}
