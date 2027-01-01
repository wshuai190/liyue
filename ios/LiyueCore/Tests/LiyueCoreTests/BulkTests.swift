import XCTest
@testable import LiyueCore

final class BulkTests: XCTestCase {
    private func t(_ id: String, _ title: String, _ seconds: Int = 240, artist: String = "") -> Track { Track(id: id, title: title, artist: artist, seconds: seconds) }
    private func picks(_ rows: [Track], _ limit: Int = 5, known: [String] = [], ids: Set<String> = []) -> [String] {
        var k = known.map { SongID(title: $0, artist: "x") }
        return Bulk.picks(rows, limit: limit, known: &k, ids: ids).map(\.id)
    }

    /// The same cases as in the Android app's tests.
    func testKeywords() {
        XCTAssertEqual(Bulk.keywords("凡人修仙传 主题曲\n\n 刘宇宁 ，周杰伦\r\n刘宇宁\nhttps://x.y/z"), ["凡人修仙传 主题曲", "刘宇宁", "周杰伦"])
        XCTAssertEqual(Bulk.keywords(" \n "), [])
        XCTAssertEqual(Bulk.keywords((0..<99).map(String.init).joined(separator: "\n")).count, 40)
    }

    func testASingerAloneMeansTheirSongs() {
        XCTAssertEqual(["刘宇宁", "劉宇寧", "凡人修仙传 主题曲", "刘宇宁 让酒"].map(Bulk.query),
                       ["刘宇宁 歌曲 官方 MV", "劉宇寧 歌曲 官方 MV", "凡人修仙传 主题曲", "刘宇宁 让酒"])
    }

    func testOnlySingleSongsThatAreMissing() {
        let rows = [t("a", "凡人修仙传 EP206 MultiSub", 1500), t("b", "刘宇宁《讲真的》官方MV"), t("c", "刘宇宁《讲真的》歌词版", 242),
                    t("d", "刘宇宁 歌曲合集 30首", 5400), t("e", "刘宇宁《让酒》翻唱", 200), t("f", "刘宇宁《让酒》", 20), t("g", "刘宇宁《乞丐》", 200),
                    t("h", "刘宇宁《烽月》", 230), t("i", "刘宇宁《天问》", 250), t("j", "刘宇宁《让酒》演唱会现场"), t("k", "刘宇宁《让酒》伴奏"), t("l", "刘宇宁《让酒》DJ版")]
        XCTAssertEqual(picks(rows, known: ["刘宇宁《烽月》"]), ["b", "g", "i"])
        XCTAssertEqual(picks(rows, 1, known: ["刘宇宁《烽月》"]), ["b"])
        XCTAssertEqual(picks(rows, known: ["刘宇宁《烽月》"], ids: ["g"]), ["b", "i"])
    }

    func testClipsAboutASingerAreNotSongs() {
        let rows = [t("x", "《開始推理吧》| 劉宇寧 張凌赫｜2026騰訊視頻星光大賞"), t("y", "刘宇宁｜只要不開口！開口要麼垮，要麼蘇死你！"),
                    t("z", "刘宇宁 - 讲真的 (官方MV)"), t("w", "刘宇宁《烽月》动态歌词")]
        XCTAssertEqual(picks(rows, known: ["【Official MV】《烽月》 by Liu Yuning 刘宇宁"]), ["z"])
    }

    func testNamesOfOneCharacter() {
        let rows = [t("1", "追 (《仙逆剧场版 神临之战》主题曲)"), t("2", "仙逆 片头曲《追》"), t("3", "周杰伦《轨》"), t("4", "周杰伦《轨》MV"), t("5", "林俊杰《轨》")]
        XCTAssertEqual(picks(rows), ["1", "3", "5"])
        XCTAssertEqual(picks(rows, known: ["周杰伦《轨》歌词"]), ["1", "5"])
    }

    func testReadsOnUntilThereAreEnough() async throws {
        var asked: [String?] = []
        func page(_ query: String, _ token: String?) async throws -> (rows: [Track], next: String?) {
            XCTAssertEqual(query, "周杰伦 歌曲 官方 MV"); asked.append(token)
            let n = asked.count
            if n == 3 { throw URLError(.timedOut) }
            return ([self.t("s\(n)", "周杰伦《晴天》MV"), self.t("p\(n)", "周杰伦《歌曲名字\(n)》MV")], "more\(n)")
        }
        var found = try await Bulk.find("周杰伦", limit: 3, known: [], ids: [], page: page)
        XCTAssertEqual(found.map(\.id), ["s1", "p1", "p2"]); XCTAssertEqual(asked, [nil, "more1"])
        asked = []
        found = try await Bulk.find("周杰伦", limit: 9, known: [], ids: [], page: page)
        XCTAssertEqual(found.map(\.id), ["s1", "p1", "p2"], "a failing later page keeps the earlier ones"); XCTAssertEqual(asked.count, 3)
    }

    func testTokenForTheNextPage() {
        let json = """
        {"header":{"chip":{"continuationCommand":{"token":"filter"}}},"contents":[{"videoRenderer":{"menu":{"continuationCommand":{"token":"menu"}}}},
        {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}]}
        """
        XCTAssertEqual(Search.next(in: Data(json.utf8)), "next")
        XCTAssertNil(Search.next(in: Data(#"{"header":{"continuationCommand":{"token":"filter"}}}"#.utf8)))
    }

    /// Real network: only when asked for.
    func testRealKeyword() async throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["LIYUE_NETWORK"] == "1")
        let found = try await Bulk.find("周杰伦", limit: 20, known: [SongID(title: "周杰伦《晴天》", artist: "")], ids: [])
        found.forEach { print("   ", clock(Double($0.seconds)), $0.title, "|", $0.artist) }
        XCTAssertGreaterThan(found.count, 14)
    }
}
