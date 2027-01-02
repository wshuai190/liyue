import XCTest
@testable import LiyueCore

/// The same cases as in the Android app's and the desktop app's tests.
final class SecondSourceTests: XCTestCase {
    func testNamesInTitlesOfAnyLanguage() {
        let korean = songNames("ILLIT (아일릿) '체포하겠어 (You’re Under Arrest)’ Official MV", "HYBE LABELS and ILLIT")
        XCTAssertEqual(korean, SongNames(singers: ["ILLIT", "아일릿"], songs: ["체포하겠어", "You’re Under Arrest"]))
        XCTAssertEqual(SecondSource.searches(korean, "").first, "ILLIT You’re Under Arrest")
        XCTAssertEqual(songNames("ILLIT 'You’re Under Arrest' | PRESS START", "").songs, ["You’re Under Arrest"])
        XCTAssertEqual(songNames("Alan Walker - Faded (Official Video)", "Alan Walker"), SongNames(singers: ["Alan Walker"], songs: ["Faded"]))
        XCTAssertEqual(songNames("YOASOBI「アイドル」 Official Music Video", ""), SongNames(singers: ["YOASOBI"], songs: ["アイドル"]))
        XCTAssertEqual(songNames("米津玄師 - Lemon", ""), SongNames(singers: ["米津玄師"], songs: ["Lemon"]))
        XCTAssertEqual(songNames("周杰倫 Jay Chou【晴天 Sunny Day】-Official Music Video", "周杰倫 Jay Chou").songs.first, "晴天")
        XCTAssertEqual(songNames("Luis Fonsi - Despacito ft. Daddy Yankee", "").songs, ["Despacito"])
        XCTAssertEqual(songNames("Kevin Macleod: Carefree", "Kevin MacLeod Archive"), SongNames(singers: ["Kevin Macleod", "Kevin MacLeod Archive"], songs: ["Carefree"]))
        let weasel = songNames("Kevin MacLeod ~ Scheming Weasel (faster version)", "EricArchive")
        XCTAssertEqual(weasel.singers, ["Kevin MacLeod", "EricArchive"]); XCTAssertEqual(weasel.songs.first, "Scheming Weasel")
    }

    private func c(_ title: String, _ seconds: Int, _ id: String, _ by: String = "") -> SecondSource.Candidate { .init(title: title, uploader: by, seconds: seconds, id: id) }

    func testItMustBeTheSameSong() {
        let rows = [c("周杰伦《晴天》翻唱 小明", 269, "cover"), c("周杰伦 - 稻香", 269, "other"), c("周杰伦《晴天》一小时循环", 3600, "loop"), c("周杰伦《晴天》演唱会现场", 270, "live"),
                    c("周杰伦 - 晴天 完整版", 268, "right"), c("周杰伦《晴天》吉他教学", 270, "lesson"), c("别人 - 晴天", 270, "namesake")]
        XCTAssertEqual(SecondSource.pick(rows, title: "晴天 周杰伦 (歌词版)", artist: "", seconds: 270), "right")
        XCTAssertNil(SecondSource.pick(rows, title: "晴天 周杰伦", artist: "", seconds: 120))
        XCTAssertNil(SecondSource.pick([c("Pink Floyd Wish You Were Here 动态鼓谱", 346, "drums")], title: "Pink Floyd - Wish You Were Here (Lyrics)", artist: "", seconds: nil), "sheet music for drums is no song")
        let korean = [c("ILLIT - You're Under Arrest 翻跳", 190, "dance"), c("IVE - You're Under Arrest 挑战", 190, "challenge"), c("ILLIT 'You're Under Arrest' Official MV", 190, "own", "ILLIT")]
        XCTAssertEqual(SecondSource.pick(korean, title: "ILLIT (아일릿) '체포하겠어 (You’re Under Arrest)’ Official MV", artist: "HYBE LABELS", seconds: 190), "own")
        XCTAssertEqual(SecondSource.pick([c("NewJeans - Ditto 无损", 186, "song")], title: "NewJeans (뉴진스) 'Ditto' Official MV (side A)", artist: "HYBE LABELS", seconds: 331), "song", "a long film of a short song")
    }

    func testAnUnusualTitleNeedsItsWordsAndTheSameLength() {
        func pick(_ found: String, _ length: Int) -> String? {
            SecondSource.pick([c(found, length, "it", "someone")], title: "Scheming Weasel Faster (Kevin Macleod) - Background Music (HD)", artist: "Some Channel", seconds: 90)
        }
        XCTAssertEqual(pick("Kevin MacLeod《Scheming Weasel (faster version)》", 90), "it")
        XCTAssertNil(pick("Kevin MacLeod《Scheming Weasel (faster version)》", 97), "another length")
        XCTAssertNil(pick("Kevin MacLeod《Sneaky Snitch》", 90), "another song")
        XCTAssertNil(pick("Kevin MacLeod Scheming Weasel faster 翻唱", 90), "a cover version")
    }

    func testReadsTheSearch() throws {
        let json = #"{"code":0,"data":{"result":[{"type":"video","bvid":"BV1imnd6gEHz","author":"ILLIT","duration":"3:10","title":"<em class=\"keyword\">ILLIT</em> &#x27;You&#39;re&#x27; &amp; co"},{"type":"ketang","duration":"1:00","title":"a course"}]}}"#
        let rows = try SecondSource.parseSearch(Data(json.utf8))
        XCTAssertEqual(rows.count, 1)
        XCTAssertEqual(rows[0].title, "ILLIT 'You're' & co"); XCTAssertEqual(rows[0].seconds, 190); XCTAssertEqual(rows[0].id, "BV1imnd6gEHz")
        XCTAssertThrowsError(try SecondSource.parseSearch(Data(#"{"code":-412}"#.utf8)))
        XCTAssertThrowsError(try SecondSource.parseSearch(Data("<html>".utf8)))
    }

    func testTheBestSoundComesFromARegularServer() throws {
        func row(_ rate: Int, _ url: String, _ spare: String = "", _ codec: String = "mp4a.40.2") -> String { #"{"bandwidth":\#(rate),"codecs":"\#(codec)","baseUrl":"\#(url)","backupUrl":[\#(spare)]}"# }
        func answer(_ rows: String...) -> Data { Data(#"{"code":0,"data":{"dash":{"audio":[\#(rows.joined(separator: ","))]}}}"#.utf8) }
        let good = "https://upos-sz-mirror.bilivideo.com/b.m4s", odd = "https://x.mcdn.bilivideo.cn:4483/b.m4s", abroad = "https://upos-hz-mirrorakam.akamaized.net/b.m4s"
        let all = try SecondSource.parseSounds(answer(row(67, "https://upos-sz-mirror.bilivideo.com/a.m4s"), row(255, odd, "\"\(abroad)\",\"\(good)\""), row(900, "https://a/c.m4s", "", "fLaC")))
        XCTAssertEqual(all.map(\.absoluteString), [good, abroad, odd])
        XCTAssertEqual(try SecondSource.parseSounds(Data(#"{"code":-404,"message":"gone"}"#.utf8)), [])
        XCTAssertEqual(try SecondSource.parseSounds(answer(row(1, "http://plain.example/a.m4s"))), [])
    }

    func testASongThatIsNotThereIsLookedUpOnce() async {
        actor Count { var n = 0; func up() { n += 1 } }
        let asked = Count(), missing = Track(id: "notthere001", title: "Singer - Song", artist: "", seconds: 200)
        let nothing: (String) async throws -> [SecondSource.Candidate] = { _ in await asked.up(); return [] }
        let offline = await SecondSource.find(missing, search: { _ in throw LiyueError("no network") })
        XCTAssertNil(offline)
        let first = await SecondSource.find(missing, search: nothing), once = await asked.n
        XCTAssertNil(first); XCTAssertGreaterThan(once, 0, "no answer is not remembered as a miss")
        let second = await SecondSource.find(missing, search: nothing), twice = await asked.n
        XCTAssertNil(second); XCTAssertEqual(once, twice)
        let other = await SecondSource.find(Track(id: "isthere0001", title: "Singer - Song", artist: "", seconds: 200)) { _ in [self.c("Singer - Song", 200, "BV1")] }
        XCTAssertEqual(other, "BV1")
    }

    func testARefusalIsKeptUntilYouTubeAnswers() async {
        await SecondSource.welcome()
        var refusing = await SecondSource.refusing; XCTAssertFalse(refusing)
        await SecondSource.refused(); refusing = await SecondSource.refusing; XCTAssertTrue(refusing)
        XCTAssertTrue(UserDefaults.standard.bool(forKey: "refused"), "kept for the next start")
        await SecondSource.welcome(); refusing = await SecondSource.refusing; XCTAssertFalse(refusing)
    }
}
