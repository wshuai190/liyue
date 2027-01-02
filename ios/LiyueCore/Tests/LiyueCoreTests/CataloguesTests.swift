import XCTest
@testable import LiyueCore

/// The music services' lists, with made-up answers in the form of the real ones.
final class CataloguesTests: XCTestCase {
    private func o(_ json: String) -> Catalogues.Object { .init(try! JSONSerialization.jsonObject(with: Data(json.utf8)) as! [String: Any]) }

    func testSongsOfEveryService() {
        func check(_ t: Track?, _ id: String, _ title: String, _ artist: String, _ seconds: Int, _ page: String, _ picture: String?, line: UInt = #line) {
            XCTAssertEqual(t?.id, id, line: line); XCTAssertEqual(t?.title, title, line: line); XCTAssertEqual(t?.artist, artist, line: line); XCTAssertEqual(t?.seconds, seconds, line: line)
            XCTAssertEqual(t?.page.absoluteString, page, line: line); XCTAssertEqual(t?.artwork?.absoluteString, picture, line: line); XCTAssertEqual(t?.isNamed, true, line: line)
            XCTAssertNotNil(t?.site, line: line); XCTAssertFalse(id.contains("/") || id.contains(":"), line: line)
        }
        check(Catalogues.netEase(o(#"{"id":186016,"name":"晴天","dt":269500,"ar":[{"name":"A"},{"name":"B"}],"al":{"name":"X","picUrl":"http://p1.music.126.net/x/1.jpg"}}"#)),
              "ne~186016", "晴天", "A, B", 269, "https://music.163.com/song?id=186016", "https://p1.music.126.net/x/1.jpg?param=300y300")
        let qq = "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV", art = "https://y.gtimg.cn/music/photo_new/T002R300x300M000000MkMni19ClKG.jpg"
        check(Catalogues.qq(o(#"{"songname":"晴天","songmid":"0039MnYb0qxYhV","singer":[{"name":"周杰伦"}],"interval":269,"albummid":"000MkMni19ClKG"}"#)), "qq~0039MnYb0qxYhV", "晴天", "周杰伦", 269, qq, art)
        check(Catalogues.qq(o(#"{"name":"晴天","mid":"0039MnYb0qxYhV","singer":[{"name":"周杰伦"}],"interval":269,"album":{"mid":"000MkMni19ClKG"}}"#)), "qq~0039MnYb0qxYhV", "晴天", "周杰伦", 269, qq, art)
        let hash = "33CF606474990BF9EE93CAA41157C912"
        check(Catalogues.kugou(o(#"{"name":"A、B - Song - Live","timelen":247066,"hash":"33cf606474990bf9ee93caa41157c912","cover":"http://imge.kugou.com/stdmusic/{size}/1.jpg"}"#)),
              "kg~" + hash, "Song - Live", "A, B", 247, "https://www.kugou.com/song/#hash=" + hash, "https://imge.kugou.com/stdmusic/240/1.jpg")
        check(Catalogues.kugou(o(#"{"FileName":"Song","timeLen":237.5,"Hash":"33CF606474990BF9EE93CAA41157C912"}"#)), "kg~" + hash, "Song", "", 237, "https://www.kugou.com/song/#hash=" + hash, nil)
        check(Catalogues.kuwo(o(#"{"id":"228908","name":"晴天&nbsp;(Live)","artist":"A&B","song_duration":"189","duration":"49","albumpic":"http://img1.kuwo.cn/1.jpg"}"#)),
              "kw~228908", "晴天 (Live)", "A, B", 189, "https://www.kuwo.cn/play_detail/228908", "https://img1.kuwo.cn/1.jpg")
        check(Catalogues.migu(o(#"{"copyrightId":"69088700034","songName":"同桌的你","singer":"A|B","length":"00:03:39","albumImgs":[{"img":"https://d.musicapp.migu.cn/1.webp"}]}"#)),
              "mg~69088700034", "同桌的你", "A, B", 219, "https://music.migu.cn/v3/music/song/69088700034", "https://d.musicapp.migu.cn/1.webp")
        check(Catalogues.qishui(o(#"{"id":"6732580534901278722","name":"Hora","artists":[{"name":"红色公园"}],"duration":218000,"album":{"url_cover":{"uri":"tos/x","urls":["https://p3-luna.douyinpic.com/img/"]}}}"#)),
              "qs~6732580534901278722", "Hora", "红色公园", 218, "https://music.douyin.com/qishui/share/track?track_id=6732580534901278722", "https://p3-luna.douyinpic.com/img/tos/x~c5_300x300.jpg")
        check(Catalogues.deezer(o(#"{"id":3135556,"title":"Song","duration":226,"artist":{"name":"A"}}"#), o(#"{"cover_medium":"https://cdn-images.dzcdn.net/1.jpg"}"#)),
              "dz~3135556", "Song", "A", 226, "https://www.deezer.com/track/3135556", "https://cdn-images.dzcdn.net/1.jpg")
        XCTAssertNil(Catalogues.netEase(o("{}"))); XCTAssertNil(Catalogues.kugou(o(#"{"name":"A - B","hash":"../x"}"#)), "no id that could leave the folder")
    }

    func testListsInPages() {
        let apple = Catalogues.apple(#"<title>‎Album &amp; more - Album by A - Apple Music</title><script type="application/json" id="serialized-server-data">[{"data":{"sections":[{"items":[{"title":"Song","artistName":"A","duration":274403,"contentDescriptor":{"url":"https://music.apple.com/us/album/x/1?i=617154353"},"artwork":{"dictionary":{"url":"https://is1-ssl.mzstatic.com/x/{w}x{h}{c}.{f}"}}},{"title":"Not a song"}]}]}}]</script>"#)
        XCTAssertEqual(apple?.list, "Album & more"); XCTAssertEqual(apple?.tracks.map(\.id), ["am~617154353"]); XCTAssertEqual(apple?.tracks.first?.seconds, 274)
        XCTAssertEqual(apple?.tracks.first?.artwork?.absoluteString, "https://is1-ssl.mzstatic.com/x/300x300bb.jpg")
        let spotify = #"<script id="__NEXT_DATA__" type="application/json">{"props":{"state":{"entity":{"name":"Mix","coverArt":{"sources":[{"url":"https://i.scdn.co/s","width":64},{"url":"https://i.scdn.co/m","width":300}]},"trackList":[{"uri":"spotify:track:2Foc5Q5nqNiosCNqttzHof","title":"Song","subtitle":"A,\u00a0B","duration":369000},{"uri":"spotify:episode:1","title":"Talk"}]}}}}</script>"#
        let mix = Catalogues.spotify(spotify, "playlist", "x")
        XCTAssertEqual(mix?.list, "Mix"); XCTAssertEqual(mix?.tracks, [Track(id: "sp~2Foc5Q5nqNiosCNqttzHof", title: "Song", artist: "A, B", seconds: 369, picture: URL(string: "https://i.scdn.co/m"), link: URL(string: "https://open.spotify.com/track/2Foc5Q5nqNiosCNqttzHof"))])
        XCTAssertNil(Catalogues.spotify("<html>", "playlist", "x"))

        let page = #"<script>window.$output = {"info":{"name":"a } \" ] b","songs":[1]}};var x = {"y":1}</script>"#
        XCTAssertEqual(((Catalogues.inside(page, "window.$output") as? [String: Any])?["info"] as? [String: Any])?["name"] as? String, "a } \" ] b")
        XCTAssertEqual((Catalogues.inside("global.features = [{\"a\":1}];", "global.features", "[") as? [Any])?.count, 1)
        XCTAssertNil(Catalogues.inside("window.$output = {\"a\":", "window.$output")); XCTAssertNil(Catalogues.inside(page, "nothing"))
    }

    func testKugouSaysWhenItShowsOnlyTheFirstSongs() {
        let rows = (0..<2).map { o(#"{"name":"A - Song","hash":"33CF606474990BF9EE93CAA41157C91\#($0)"}"#) }
        XCTAssertEqual(Catalogues.kugou("Mine", of: 2, rows)?.list, "Mine")
        XCTAssertTrue(Catalogues.kugou("Mine", of: 504, rows)!.list!.contains("504")); XCTAssertEqual(Catalogues.kugou("Mine", of: 504, rows + rows)?.tracks.count, 2, "each song once")
    }

    func testOtherTextIsNoLink() async throws {
        for text in ["周杰伦 晴天", "https://example.org/playlist?id=5", "https://www.youtube.com/watch?v=abcdefghijk", "https://evil.example/music.163.com/playlist?id=1", "https://www.bilibili.com/video/BV1imnd6gEHz"] {
            let found = try await Catalogues.found(text); XCTAssertNil(found, text)
        }
        XCTAssertFalse(Track(id: "abcdefghijk", title: "", artist: "", seconds: 1).isNamed); XCTAssertFalse(Track(id: "sc~7", title: "", artist: "", seconds: 1).isNamed)
        XCTAssertNil(Track(id: "xx~7", title: "", artist: "", seconds: 1).site)
    }

    private func c(_ title: String, _ by: String, _ seconds: Int, _ id: String) -> SecondSource.Candidate { .init(title: title, uploader: by, seconds: seconds, id: id) }

    /// A song that is only named is looked for on YouTube first, and elsewhere while that refuses.
    func testNamedSongsAreFoundWhereTheyPlay() async throws {
        _ = await SecondSource.refusing; SecondSource.networks.cancel(); try await Task.sleep(nanoseconds: 300_000_000)
        await SecondSource.welcome()
        func song(_ n: Int) -> Track { Track(id: "qq~test\(n)", title: "光年之外 - 电影《太空旅客》主题曲", artist: "G.E.M.邓紫棋, 别人", seconds: 235) }
        let tube: (String) async throws -> [Track] = { words in
            XCTAssertEqual(words, "G.E.M.邓紫棋 光年之外 - 电影《太空旅客》主题曲")
            return [Track(id: "coverversio", title: "G.E.M.【光年之外】cover", artist: "x", seconds: 236), Track(id: "therightone", title: "G.E.M.【光年之外 LIGHT YEARS AWAY】MV 鄧紫棋", artist: "GEM", seconds: 236)]
        }
        let other: (String) async throws -> [SecondSource.Candidate] = { _ in [self.c("邓紫棋《光年之外》无损", "x", 235, "BV1imnd6gEHz")] }
        let first = try await SecondSource.place(song(1), youTube: tube, bilibili: other, soundCloud: { _ in [] })
        XCTAssertEqual(first.id, "therightone")
        let again = try await SecondSource.place(song(1), youTube: { _ in XCTFail("known already"); return [] }, bilibili: { _ in [] }, soundCloud: { _ in [] })
        XCTAssertEqual(again.id, "therightone")
        await SecondSource.refused()
        let now = try await SecondSource.place(song(1), youTube: { _ in XCTFail("not asked while it refuses"); return [] }, bilibili: other, soundCloud: { _ in [] })
        XCTAssertEqual(now.id, "BV1imnd6gEHz"); XCTAssertEqual(now.page.absoluteString, "https://www.bilibili.com/video/BV1imnd6gEHz")
        do { _ = try await SecondSource.place(song(2), youTube: tube, bilibili: { _ in [] }, soundCloud: { _ in [] }); XCTFail("nothing has it") } catch { XCTAssertTrue(error.localizedDescription.contains("YouTube")) }
        await SecondSource.welcome()
        do { _ = try await SecondSource.place(song(3), youTube: { _ in [] }, bilibili: { _ in [] }, soundCloud: { _ in throw LiyueError("down") }); XCTFail("nothing has it") } catch { XCTAssertFalse(error.localizedDescription.contains("YouTube")) }
    }

    func testLongDownloadsSlowDown() async {
        let pace = Pace(); var now = Date(timeIntervalSince1970: 1_000_000)
        var wait = await pace.turn(at: now); XCTAssertEqual(wait, 0)
        wait = await pace.turn(at: now); XCTAssertEqual(wait, 3, accuracy: 0.01)
        now += 60; wait = await pace.turn(at: now); XCTAssertEqual(wait, 0, "after a break the next one goes at once")
        for _ in 0..<300 { now += await pace.turn(at: now) }
        let began = now
        for _ in 0..<100 { now += await pace.turn(at: now) }
        XCTAssertGreaterThanOrEqual(now.timeIntervalSince(began) / 100, 12, "no more than some 300 an hour")
    }

    func testTidalKKBOXAndMelon() {
        let page = "<h1 class=\"media-album\" title=\"Album: Discovery\"><a href=\"https://tidal.com/artist/8847\" target=\"_blank\">Daft Punk</a></h1><img src=\"https://resources.tidal.com/images/7d3b9810/5634/80x80.jpg\"><list-item product-id=\"1550546\" product-type=\"track\" > <span slot=\"title\">One More Time</span> <span slot=\"artist\"></span> <time slot=\"duration\">5:20</time> </list-item>\n<list-item product-id=\"2\" product-type=\"track\" ><span slot=\"title\">Rock &amp; Roll</span> <span slot=\"artist\"><a href=\"https://tidal.com/artist/1\">KAROL G</a><a href=\"https://tidal.com/artist/2\">Judeline</a></span> <time slot=\"duration\">1:00</time> </list-item>"
        let songs = Catalogues.tidal(page)
        XCTAssertEqual(songs.map(\.title), ["One More Time", "Rock & Roll"]); XCTAssertEqual(songs.map(\.artist), ["Daft Punk", "KAROL G, Judeline"]); XCTAssertEqual(songs.map(\.seconds), [320, 60])
        XCTAssertEqual(songs[0].id, "td~1550546"); XCTAssertEqual(songs[0].picture?.absoluteString, "https://resources.tidal.com/images/7d3b9810/5634/320x320.jpg")
        let kk = Catalogues.kkbox(.init(["song_id": "GptIJ2y--IKc1ewMvC", "song_name": "甲乙丙丁Strangers", "artist_name": "李佳薇 (Jess Lee)", "song_url": "https://www.kkbox.com/tw/tc/song/GptIJ2y--IKc1ewMvC", "cover_image": ["normal": "https://i.kfs.io/a.jpg"]]))
        XCTAssertEqual(kk?.id, "kk~GptIJ2y--IKc1ewMvC"); XCTAssertEqual(kk?.site, "KKBOX"); XCTAssertEqual(kk?.seconds, 0)
        let melon = Catalogues.melon("<tr class=\"lst50\" data-song-no=\"602290711\"><img src=\"https://cdnimg.melon.co.kr/a_500.jpg?x\"/><div class=\"ellipsis rank01\"><span><a href=\"x\">Song</a></span></div><div class=\"ellipsis rank02\"><a href=\"y\">머무르</a></div></tr>")
        XCTAssertEqual(melon.map(\.title), ["Song"]); XCTAssertEqual(melon.first?.artist, "머무르"); XCTAssertEqual(melon.first?.picture?.absoluteString, "https://cdnimg.melon.co.kr/a_500.jpg")
    }
}
