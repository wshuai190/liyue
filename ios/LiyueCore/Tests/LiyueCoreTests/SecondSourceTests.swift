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

    func testARefusalBelongsToOneNetwork() async throws {
        func refusing() async -> Bool { await SecondSource.refusing }
        // This computer's own network must not come in between.
        _ = await refusing(); SecondSource.networks.cancel(); try await Task.sleep(nanoseconds: 300_000_000)
        await SecondSource.moved("home"); await SecondSource.welcome()
        var now = await refusing(); XCTAssertFalse(now)
        await SecondSource.refused(); now = await refusing(); XCTAssertTrue(now)
        XCTAssertTrue(UserDefaults.standard.bool(forKey: "refused@home"), "kept for the next start")
        await SecondSource.moved("mobile"); now = await refusing(); XCTAssertFalse(now)
        await SecondSource.moved("home"); now = await refusing(); XCTAssertTrue(now, "still known")
        // The screens hear of it, and what had failed can go on.
        let told = expectation(forNotification: YouTubeAccess.changed, object: nil) { $0.object as? Bool == false }
        await SecondSource.welcome(); now = await refusing(); XCTAssertFalse(now)
        await fulfillment(of: [told], timeout: 2)
    }

    func testTheNameOfATopicChannelIsTheSingers() {
        XCTAssertEqual(SecondSource.searches(songNames("甲乙丙丁", "Zidong Wang - Topic"), "甲乙丙丁").first?.lowercased(), "zidong wang 甲乙丙丁")
        XCTAssertEqual(SecondSource.searches(songNames("晴天", "周杰伦 - Topic"), "晴天").first, "周杰伦 晴天")
    }

    func testASingerWithTwoNamesIsKnownByEither() {
        let title = "陳奕迅 Eason Chan《十年(國) [OT : 明年今日]》[Official MV]"
        XCTAssertEqual(SecondSource.searches(songNames(title, "x"), title).first, "陳奕迅 十年")
        XCTAssertEqual(SecondSource.pick([c("在录音棚听陈奕迅《十年》【Hi-res】", 206, "it"), c("十年 - 韩红", 205, "other")], title: title, artist: "英皇娛樂 eeg music", seconds: 205), "it")
        XCTAssertEqual(SecondSource.pick([c("Ten Years 十年 Eason Chan", 206, "it")], title: title, artist: "英皇娛樂 eeg music", seconds: 205), "it")
        XCTAssertEqual(SecondSource.pick([c("《仙逆》毛亮-逆心", 256, "it")], title: "仙逆Renegade immortal BGM 毛亮&丁雪兒 《逆心》 EP119片尾古箏", artist: "EN Someday Animation", seconds: 256), "it")
    }

    func testTheThirdSourceIsOnlyBelievedForTheSameLength() {
        func pick(_ rows: SecondSource.Candidate..., seconds: Int? = 212) -> String? { SecondSource.pick(rows, title: "王铮亮 - 不凡", artist: "", seconds: seconds, exact: true) }
        XCTAssertEqual(pick(c("不凡 - 王铮亮", 230, "long"), c("不凡 - 王铮亮", 212, "it")), "it")
        XCTAssertNil(pick(c("不凡 - 王铮亮", 220, "it"))); XCTAssertNil(pick(c("不凡", 212, "it")), "another singer")
        XCTAssertNil(pick(c("不凡 - 王铮亮 (Nightcore)", 212, "it")), "another version"); XCTAssertNil(pick(c("不凡 - 王铮亮", 212, "it"), seconds: nil), "nothing to compare")
        func day(_ rows: SecondSource.Candidate...) -> String? { SecondSource.pick(rows, title: "IU (아이유) - 'Good Day (좋은 날)' Lyrics", artist: "someone", seconds: 240, exact: true) }
        XCTAssertNil(day(c("IU - Good Day (Sungha Jung)", 240, "guitar")), "played by another"); XCTAssertNil(day(c("IU - Good Day (reverb)", 240, "reverb")))
        XCTAssertEqual(day(c("IU - Good Day (Sungha Jung)", 240, "guitar"), c("Good Day - IU", 241, "it")), "it")
        XCTAssertEqual(SecondSource.pick([c("Lưu Vũ Ninh 刘宇宁 - 天问 Ask Heaven", 221, "it")], title: "刘宇宁《天问》", artist: "", seconds: 221, exact: true), "it", "translated names")
    }

    func testOnlyWhatAVisitorHearsInFullIsUsed() throws {
        func sound(_ preset: String, _ kind: String = "hls") -> String { #"{"url":"https://api-v2.soundcloud.com/media/\#(preset)","preset":"\#(preset)","snipped":false,"format":{"protocol":"\#(kind)"}}"# }
        func song(_ name: String, _ policy: String, _ duration: Int, _ full: Int, _ sounds: String...) -> String {
            #"{"id":7,"artwork_url":"https://i1.sndcdn.com/a-large.jpg","title":"\#(name)","duration":\#(duration),"full_duration":\#(full),"policy":"\#(policy)","permalink_url":"https://soundcloud.com/someone/\#(name)?in=x","track_authorization":"pass","user":{"username":"Someone"},"media":{"transcodings":[\#(sounds.joined(separator: ","))]}}"#
        }
        let rows = [song("good", "MONETIZE", 200_000, 200_000, sound("mp3_0_0"), sound("aac_96k"), sound("aac_160k"), sound("abr_sq")), song("preview", "SNIP", 30_000, 295_000, sound("aac_160k")),
                    song("short", "ALLOW", 30_000, 295_000, sound("aac_160k")), song("protected", "MONETIZE", 200_000, 200_000, sound("aac_160k", "cbc-encrypted-hls"))]
        let songs = try SoundCloud.read(Data(#"{"collection":[\#(rows.joined(separator: ","))]}"#.utf8))
        XCTAssertEqual(songs.map(\.title), ["good"]); XCTAssertEqual(songs[0].sounds.map(\.kbps), [160, 96, 128]); XCTAssertEqual(songs[0].page, "https://soundcloud.com/someone/good")
        let track = songs[0].track
        XCTAssertEqual(track.id, "sc~7"); XCTAssertEqual(track.site, "SoundCloud"); XCTAssertEqual(track.page.absoluteString, "https://soundcloud.com/someone/good")
        XCTAssertEqual(track.artwork?.absoluteString, "https://i1.sndcdn.com/a-t500x500.jpg"); XCTAssertEqual(track.artist, "Someone")
        XCTAssertThrowsError(try SoundCloud.read(Data("<html>".utf8)))
    }

    func testSongsOfOtherSites() throws {
        let old = try JSONDecoder().decode(Track.self, from: Data(#"{"id":"abcdefghijk","title":"t","artist":"a","seconds":5}"#.utf8))
        XCTAssertNil(old.site, "saved by an earlier version"); XCTAssertEqual(old.page.absoluteString, "https://www.youtube.com/watch?v=abcdefghijk")
        let answer: [String: Any] = ["code": 0, "data": ["result": [["bvid": "BV1imnd6gEHz", "author": "ILLIT", "duration": "3:10", "title": "x", "pic": "//i0.hdslb.com/a.jpg"]]]]
        let found = try SecondSource.tracks(in: answer)
        XCTAssertEqual(found.map(\.page.absoluteString), ["https://www.bilibili.com/video/BV1imnd6gEHz"])
        XCTAssertEqual(found[0].artwork?.absoluteString, "https://i0.hdslb.com/a.jpg@480w_270h_1c.jpg"); XCTAssertEqual(found[0].seconds, 190)
    }

    func testAllSitesAreAskedAtOnce() async throws {
        @Sendable func t(_ id: String, _ n: Int) -> Track { Track(id: id == "s" ? "sc~\(n)" : id == "b" ? "BV" + String(format: "%010d", n) : "youtube" + String(format: "%04d", n), title: "Singer Song \(n)", artist: "", seconds: 200) }
        typealias Site = @Sendable (String) async throws -> [Track]
        let y: Site = { _ in (1...4).map { t("y", $0) } }, b: Site = { _ in (1...12).map { t("b", $0) } }, s: Site = { _ in [t("s", 1)] }
        let slow: Site = { _ in try await Task.sleep(nanoseconds: 5_000_000_000); return [t("s", 1)] }, down: Site = { _ in throw LiyueError("down") }
        let all = try await Search.everywhere("Singer Song", refusing: false, sites: [y, b, s])
        XCTAssertEqual(all.prefix(4).map(\.onBilibili), [false, false, true, false]); XCTAssertEqual(all.filter(\.onBilibili).count, 8); XCTAssertEqual(all.last?.id, "sc~1", "of equals the last")
        let first = try await Search.everywhere("Singer Song", refusing: true, sites: [y, b, s])
        XCTAssertTrue(first.prefix(8).allSatisfy(\.onBilibili), "what can be heard now goes first")
        let began = Date(), without = try await Search.everywhere("Singer Song", refusing: false, grace: 0.2, sites: [y, b, slow])
        XCTAssertLessThan(-began.timeIntervalSinceNow, 3); XCTAssertEqual(without.count, 12)
        let some = try await Search.everywhere("Singer Song", refusing: false, sites: [down, b, down]); XCTAssertEqual(some.count, 8)
        let other: Site = { _ in [t("b", 1), Track(id: "BV0000000002", title: "Something else", artist: "", seconds: 200)] }
        let strict = try await Search.everywhere("Singer Song", refusing: false, sites: [y, other, down]); XCTAssertEqual(strict.count, 5, "a site's own search is not strict")
        do { _ = try await Search.everywhere("Singer Song", refusing: false, sites: [down, down, down]); XCTFail("nothing answered") } catch { XCTAssertEqual(error.localizedDescription, "down") }
    }

    func testReadsAListOfParts() throws {
        let from = URL(string: "https://a.example/x/playlist.m3u8?sig=1")!
        let list = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4?a=1\"\n#EXTINF:10,\nhttps://b.example/0.m4s?s\n#EXTINF:3,\n1.m4s\n#EXT-X-ENDLIST\n"
        XCTAssertEqual(try SoundCloud.parts(list, from: from).map(\.absoluteString), ["https://a.example/x/init.mp4?a=1", "https://b.example/0.m4s?s", "https://a.example/x/1.m4s"])
        XCTAssertThrowsError(try SoundCloud.parts("<html>", from: from))
        XCTAssertThrowsError(try SoundCloud.parts("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\"\n0.m4s", from: from), "protected")
        XCTAssertThrowsError(try SoundCloud.parts("#EXTM3U\nhttp://b.example/0.m4s", from: from))
        XCTAssertEqual(SoundCloud.visitor(in: Data("x,client_id:\"0123456789abcdefghijklmnopqrstuv\",env".utf8)), "0123456789abcdefghijklmnopqrstuv")
        XCTAssertNil(SoundCloud.visitor(in: Data("client_id:\"short\"".utf8)))
    }
}
