import AVFoundation
import XCTest
@testable import LiyueCore

final class CoreTests: XCTestCase {
    /// The same titles as in the Android app's tests.
    func testRealWorldTitles() {
        let rows: [(String, String, String)] = [
            ("不凡 - 王铮亮 #凡人修仙传 主题曲 动态歌词 Lyrics #古风歌曲 #中国风 #抖音歌曲", "不凡", "王铮亮"),
            ("【黄霄雲】新OST《式微》动画《牧神记》片尾曲", "式微", "黄霄云"),
            ("陈楚生《天外的天》歌词版 2024-10-22发行【牧神记】动画主题曲", "天外的天", "陈楚生"),
            ("【OST】《万里游》• 毛不易 以声为引，入此山河，此心无畏，浊酒问道。12月25日等你来赴这场约！ 《剑来 第二季》主题曲 腾讯视频 - 动漫", "万里游", "毛不易"),
            ("《剑来 第二季》插曲《纵马踏歌行》 锈剑映风雪，长歌贯星河。纵马踏山海，明月照锋瘦！ The Swords S2 腾讯视频 - 动漫", "纵马踏歌行", ""),
            ("世间有我陈平安，尔等休想跨过半步。 剑来片尾曲《知我》 #剑来 #知我 #国漫", "知我", ""),
            ("追 (《仙逆剧场版 神临之战》主题曲)", "追", ""),
            ("張申騁 《何惜一戰》 仙逆Renegade Immortal EP121初入問鼎 ED #renegadeimmortal #王林", "何惜一战", "张申骋"),
            ("仙逆丨新年番片头曲《追》正式上线！【仙逆】Renegade Immortal", "追", ""),
            ("《烽月》劉宇寧（電視劇《折腰》情感主題曲片尾曲） 官方MV [4K 60HZ超高清畫質]｜騰訊音樂發行頻道", "烽月", "刘宇宁"),
            ("刘宇宁《一诺》（《花开锦绣》电视剧主题曲片尾曲）官方MV", "一诺", "刘宇宁"),
            ("劉宇寧《追風》 (《冰湖重生》影視劇主題曲) 官方MV｜騰訊音樂發行頻道", "追风", "刘宇宁"),
            ("周杰倫Jay Chou X aMEI【不該 Shouldn't Be】Official MV", "不该", "周杰伦"),
            ("周杰倫 Jay Chou【大笨鐘 Big Ben】Official MV", "大笨钟", "周杰伦"),
            ("周杰倫 Jay Chou【退後 A Step Back】-Official Music Video", "退后", "周杰伦"),
            ("林俊傑 JJ Lin《江南 River South》（王者榮耀特別版｜Honor of Kings Special Version）Official MV", "江南", "林俊杰"),
            ("林俊傑 JJ Lin “Rise Without A Sound” Official Music Video", "rise without a sound", "林俊杰"),
            ("林俊傑 JJ Lin《願與愁 Dust and Ashes》Official Music Video", "愿与愁", "林俊杰"),
            ("于文文Kelly Yu《体面 Decency》Official Music Video", "体面", "于文文"),
            ("林俊傑 JJ Lin - 修煉愛情 Practice Love (華納official 高畫質HD官方完整版MV)", "修炼爱情", "林俊杰"),
            ("林俊傑 JJ Lin - 可惜沒如果 If Only (華納 Official 高畫質 HD 官方完整版 MV)", "可惜没如果", "林俊杰"),
            ("ABC Song (華納official 高畫質HD官方完整版MV)", "abc song", ""),
        ]
        for (title, song, singer) in rows {
            let found = songAndSinger(title: title, artist: "")
            XCTAssertEqual(found.song, song, title)
            XCTAssertEqual(found.singer, singer, title)
        }
    }

    func testSearchKey() {
        XCTAssertEqual(searchKey("劉宇寧《讓酒》"), "刘宇宁《让酒》")
        XCTAssertEqual(searchKey("ＡＢＣ"), "abc")
    }

    func testVersions() {
        XCTAssertEqual(versionOf("晴天cover周杰伦"), .cover)
        XCTAssertEqual(versionOf("晴天 演唱會 Live"), .live)
        XCTAssertEqual(versionOf("不凡 (伴奏)"), .karaoke)
        XCTAssertNil(versionOf("Discovery Alive"))
    }

    func testChartsAndWholeAlbumsAreNoSongs() {
        for t in ["第591期·新鲜华语流行歌曲榜TOP20单曲公布：张震岳《好糟糕的派对》夺冠", "皇后乐队Queen全专辑曲目MV", "Top 100 Songs of 2026 MV"] { XCTAssertTrue(looksChatter(t), t) }
        for t in ["周杰伦《晴天》官方MV", "ZZ Top - La Grange (Official Music Video)", "Top of the World - Carpenters MV"] { XCTAssertFalse(looksChatter(t), t) }
    }

    func testSameSong() {
        let known = [SongID(title: "《不凡》王铮亮", artist: "")]
        XCTAssertTrue(sameSong(title: "不凡 - 王铮亮 #凡人修仙传 主题曲 动态歌词", artist: "x", known: known))
        XCTAssertFalse(sameSong(title: "不凡 王铮亮 伴奏", artist: "", known: known))
        XCTAssertFalse(sameSong(title: "周杰伦《晴天》", artist: "", known: known))
    }

    func testRanking() {
        let rows = [Track(id: "a", title: "晴天 翻唱", artist: "x", seconds: 200), Track(id: "b", title: "周杰伦 晴天 MV", artist: "x", seconds: 270),
                    Track(id: "c", title: "周杰伦 晴天 第3集", artist: "x", seconds: 2700), Track(id: "b", title: "again", artist: "", seconds: 1)]
        XCTAssertEqual(ranked(rows, for: "周杰伦 晴天").map(\.id), ["b", "c", "a"])
    }

    func testVideoLinks() {
        XCTAssertEqual(Search.videoID(in: "https://youtu.be/abcdefghijk?si=1"), "abcdefghijk")
        XCTAssertEqual(Search.videoID(in: "https://www.youtube.com/watch?v=abcdefghijk&list=x"), "abcdefghijk")
        XCTAssertEqual(Search.videoID(in: "https://m.youtube.com/shorts/abcdefghijk"), "abcdefghijk")
        XCTAssertNil(Search.videoID(in: "https://youtube.com.evil.example/watch?v=abcdefghijk"))
        XCTAssertNil(Search.videoID(in: "周杰伦 晴天"))
    }

    func testSearchAnswer() {
        let json = """
        {"contents":[{"videoRenderer":{"videoId":"abcdefghijk","title":{"runs":[{"text":"晴"},{"text":"天"}]},"ownerText":{"runs":[{"text":"杰威尔"}]},"lengthText":{"simpleText":"1:04:30"}}},
        {"videoRenderer":{"videoId":"livelivelive","title":{"simpleText":"直播"}}}]}
        """
        XCTAssertEqual(Search.parse(Data(json.utf8)), [Track(id: "abcdefghijk", title: "晴天", artist: "杰威尔", seconds: 3870)])
        XCTAssertEqual(Search.parse(Data("nonsense".utf8)), [])
    }

    func testChartPicturesOnlyFromApple() {
        let json = """
        {"feed":{"results":[{"name":"A","artistName":"B","artworkUrl100":"https://is1-ssl.mzstatic.com/x/100x100bb.jpg"},{"name":"C","artistName":"D","artworkUrl100":"https://evil.example/x.jpg"},{"name":""}]}}
        """
        let rows = Charts.parse(Data(json.utf8))
        XCTAssertEqual(rows.map(\.query), ["B A", "D C"])
        XCTAssertEqual(rows[0].artwork?.absoluteString, "https://is1-ssl.mzstatic.com/x/200x200bb.jpg")
        XCTAssertNil(rows[1].artwork)
    }

    func testLRC() {
        let lines = parseLRC("[ti:x]\n[00:00.00]不凡 - 王铮亮\n[00:01.00]作词 : 某某\n[00:02.50][00:10.5]第一句\n[00:05.00]<00:05.00>第<00:05.50>二句")
        XCTAssertEqual(lines.map(\.text), ["第一句", "第二句", "第一句"])
        XCTAssertEqual(lines.map(\.time), [2.5, 5, 10.5])
        XCTAssertEqual(parseLRC("只有\n文字").map(\.time), [nil, nil])
        XCTAssertTrue(isCredit("Lyricist: X"))
        XCTAssertFalse(isCredit("他谱的曲子说：你好"))
        let sheet = LyricSheet(source: "", lines: lines)
        XCTAssertNil(sheet.line(at: 1)); XCTAssertEqual(sheet.line(at: 6), 1)
        XCTAssertEqual(merge(lines, translated: parseLRC("[00:05.10]two\n[00:02.50]//"))[1].translation, "two")
    }

    func testLyricPick() {
        let rows = [Lyrics.Hit(id: 1, name: "不凡 (伴奏)", artist: "王铮亮", seconds: 212), .init(id: 2, name: "不凡", artist: "王铮亮", seconds: 212),
                    .init(id: 3, name: "生而不凡", artist: "王铮亮", seconds: 260), .init(id: 4, name: "不凡", artist: "别人", seconds: 212)]
        XCTAssertEqual(Lyrics.pick(rows, song: "不凡", singer: "王铮亮", seconds: 600)?.id, 2)
        XCTAssertEqual(Lyrics.pick(rows, song: "不凡", singer: "别人", seconds: 0)?.id, 4)
        XCTAssertNil(Lyrics.pick(rows, song: "晴天", singer: "", seconds: 0))
    }

    func testRadio() {
        let library = [Track(id: "1", title: "周杰伦《晴天》", artist: "", seconds: 270)]
        XCTAssertEqual(Radio.seeds(library: library, favourites: ["1"]).first?.phrase, "周杰伦 歌曲")
        let rows = [Track(id: "2", title: "周杰倫【晴天】MV", artist: "", seconds: 270), Track(id: "3", title: "周杰伦《稻香》MV", artist: "", seconds: 223),
                    Track(id: "4", title: "周杰伦《稻香》歌词", artist: "", seconds: 223), Track(id: "5", title: "周杰伦 采访《x》", artist: "", seconds: 223),
                    Track(id: "6", title: "周杰伦《七里香》MV", artist: "", seconds: 299)]
        XCTAssertEqual(Radio.fresh(rows, known: library.map { SongID(title: $0.title, artist: "") }, heard: ["6"]).map(\.id), ["3"])
    }

    func testLanguageAndClock() {
        XCTAssertTrue(Language.resolve(choice: "en", system: "zh-Hans"))
        XCTAssertFalse(Language.resolve(choice: "system", system: "zh-Hant-TW"))
        XCTAssertTrue(Language.resolve(choice: "system", system: "fr"))
        XCTAssertEqual(clock(185), "3:05"); XCTAssertEqual(clock(3723), "1:02:03"); XCTAssertEqual(clock(.nan), "0:00")
    }

    /// Real network: only when asked for, since YouTube often refuses data-centre addresses.
    func testRealSong() async throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["LIYUE_NETWORK"] == "1")
        let hits = try await Search.songs("周杰伦 晴天")
        let track = try XCTUnwrap(hits.first)
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".m4a")
        defer { try? FileManager.default.removeItem(at: file) }
        try await Audio.fetch(track, to: file)
        let length = try await AVURLAsset(url: file).load(.duration).seconds
        XCTAssertEqual(length, Double(track.seconds), accuracy: 3)
    }
}
