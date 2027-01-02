import Foundation

// The big music services, as far as they show themselves to a visitor who has not signed in: the names in playlists,
// albums and charts. The songs themselves, above all what the services sell to members, are looked up by their names on
// the sites that play them, see `SecondSource.place`. The same links as in the Android app's Catalogues.kt.
//
// NetEase also lets a visitor hear some songs in full, which the Android app plays from there. They are MP3, which an
// .m4a cannot hold without being compressed a second time, so here they come from the other sites as well.

/// What is behind a search or a link. `list` is the name of a playlist, an album or a chart.
public struct Found: Sendable, Equatable {
    public let list: String?
    public let tracks: [Track]
    public init(list: String? = nil, tracks: [Track]) { self.list = list; self.tracks = tracks }
}

public enum Catalogues {
    /// Charts that the services keep for everybody. Their names can be searched for like words.
    public static func charts() -> [(name: String, link: String)] {
        [(tr("网易云热歌榜", "NetEase hot songs"), "https://music.163.com/playlist?id=3778678"),
         (tr("网易云新歌榜", "NetEase new songs"), "https://music.163.com/playlist?id=3779629"),
         (tr("网易云飙升榜", "NetEase rising songs"), "https://music.163.com/playlist?id=19723756"),
         (tr("QQ 热歌榜", "QQ hot songs"), "https://y.qq.com/n/ryqq/toplist/26"),
         (tr("QQ 新歌榜", "QQ new songs"), "https://y.qq.com/n/ryqq/toplist/27"),
         (tr("KKBOX 华语日榜", "KKBOX Mandarin"), "https://kma.kkbox.com/charts/daily/song?lang=tc&terr=tw&cate=297"),
         (tr("Melon 韩国榜", "Melon top 100"), "https://www.melon.com/chart/index.htm"),
         (tr("Spotify 全球榜", "Spotify global top 50"), "https://open.spotify.com/playlist/37i9dQZEVXbMDoHDwVN2tF"),
         (tr("酷狗 TOP500", "Kugou top 500"), "https://www.kugou.com/yy/rank/home/1-8888.html"),
         (tr("酷我热歌榜", "Kuwo hot songs"), "https://www.kuwo.cn/rankList/16")]
    }

    /// The services by what the ids of their songs begin with. File names carry the ids, so there is no "/" or ":" in them.
    private static let services: [String: (zh: String, en: String)] = [
        "ne": ("网易云音乐", "NetEase"), "qq": ("QQ 音乐", "QQ Music"), "kg": ("酷狗音乐", "Kugou"), "kw": ("酷我音乐", "Kuwo"), "mg": ("咪咕音乐", "Migu"),
        "qs": ("汽水音乐", "Qishui"), "am": ("Apple Music", "Apple Music"), "dz": ("Deezer", "Deezer"), "sp": ("Spotify", "Spotify"),
        "td": ("TIDAL", "TIDAL"), "kk": ("KKBOX", "KKBOX"), "ml": ("Melon", "Melon"),
    ]
    /// The service that an id belongs to, if its song is only named.
    static func service(_ id: String) -> String? {
        let parts = id.split(separator: "~", maxSplits: 1)
        return parts.count == 2 ? services[String(parts[0])].map { tr($0.zh, $0.en) } : nil
    }

    // MARK: Links

    private struct Loader { let code: String, link: Rx, load: @Sendable ([String]) async throws -> Found? }
    private static let most = 1_000
    private static let address = Rx("https?://[^\\s\"<>（）]+")
    private static let short = Rx("https?://(?:163cn\\.(?:tv|link)|c\\d*\\.y\\.qq\\.com/base/fcgi-bin|t\\d*\\.kugou\\.com|qishui\\.douyin\\.com/s|c\\.migu\\.cn|link\\.deezer\\.com(?:/s)?|(?:dzr|deezer)\\.page\\.link)/.+")

    /// What is behind a link to one of the services, which may stand in the middle of a shared text. Nil for everything else.
    static func found(_ text: String) async throws -> Found? {
        if let m = spotify.first(in: text) { return try await spotify(m.groups[1], m.groups[2]) }
        guard var link = address.first(in: text)?.groups[0] else { return nil }
        if short.matchesAll(link) { link = try await unfold(link) }
        for l in loaders {
            guard let m = l.link.first(in: link) else { continue }
            if let found = try await l.load(m.groups), !found.tracks.isEmpty { return found }
            let name = services[l.code].map { tr($0.zh, $0.en) } ?? ""
            throw LiyueError(tr("打不开这个\(name)链接，歌单是公开的吗？", "Could not open this \(name) link. Is the playlist public?"))
        }
        return nil
    }

    private static let loaders: [Loader] = [
        // ---- NetEase
        Loader(code: "ne", link: Rx("^https?://(?:[\\w-]+\\.)?music\\.163\\.com/.*?\\b(song|playlist|album|toplist)(?:/|\\?(?:[^#]*&)?id=)(\\d+)")) { m in
            switch m[1] {
            case "song": return one(try await netEase([m[2]]).first)
            case "album":
                let o = try await object("https://music.163.com/api/v1/album/" + m[2], netEaseHome)
                return list(o.obj("album").str("name"), o.list("songs").compactMap(netEase))
            default:
                let o = try await object("https://music.163.com/api/v6/playlist/detail?n=0&id=" + m[2], netEaseHome).obj("playlist")
                return list(o.str("name"), try await netEase(o.list("trackIds").prefix(most).map { $0.str("id") }))
            }
        },
        // ---- QQ Music
        Loader(code: "qq", link: Rx("^https?://(?:[\\w-]+\\.)?y\\.qq\\.com/.*?\\b(songDetail|playsong\\.html|playlist(?:\\.html)?|taoge\\.html|albumDetail|album\\.html|toplist)(?:/([A-Za-z0-9]+)|\\?(\\S+))")) { m in
            func id(_ keys: String...) -> String {
                m[2].nonEmpty ?? keys.lazy.compactMap { Rx("(?:^|&)\($0)=([A-Za-z0-9]+)").first(in: m[3])?.groups[1] }.first ?? ""
            }
            let api = "https://c.y.qq.com/v8/fcg-bin/"
            if m[1].hasPrefix("song") || m[1].hasPrefix("playsong") {
                return one(try await object(api + "fcg_play_single_song.fcg?format=json&songmid=" + id("songmid"), qqHome).list("data").first.flatMap(qq))
            } else if m[1].hasPrefix("album") {
                let o = try await object(api + "fcg_v8_album_info_cp.fcg?format=json&albummid=" + id("albummid", "albumMid"), qqHome).obj("data")
                return list(o.str("name"), o.list("list").compactMap(qq))
            } else if m[1] == "toplist" {
                let o = try await object(api + "fcg_v8_toplist_cp.fcg?format=json&page=detail&type=top&song_num=100&topid=" + id("topid", "id"), qqHome)
                return list(o.obj("topinfo").str("ListName"), o.list("songlist").compactMap { qq($0.obj("data")) })
            }
            let o = try await object("https://i.y.qq.com/qzone-music/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&format=json&platform=yqq&disstid=" + id("id", "disstid"), qqHome).list("cdlist").first
            return o.flatMap { o in list(o.str("dissname"), o.list("songlist").prefix(most).compactMap(qq)) }
        },
        // ---- Kugou: a list shared from the app, a public list, a chart, a song. Its site shows a visitor only the first songs of a list.
        Loader(code: "kg", link: Rx("kugou\\.com/share/zlist\\.html\\?(\\S+)")) { m in
            let o = try await object("https://m3ws.kugou.com/zlist/list?\(m[1])&json=&pagesize=300&page=1&token=", kugouHome), about = o.list("info").first
            return kugou(about?.str("name") ?? "", of: 0, o.obj("list").list("info"))
        },
        Loader(code: "kg", link: Rx("kugou\\.com/songlist/(gcid_[A-Za-z0-9]+)")) { m in
            let page = try await text("https://m.kugou.com/songlist/\(m[1])/", kugouHome, phone)
            let o = (inside(page, "window.$output") as? [String: Any]).map(Object.init)?.obj("info") ?? Object([:]), about = o.obj("listinfo")
            return kugou(about.str("name"), of: about.int("count"), o.list("songs"))
        },
        Loader(code: "kg", link: Rx("kugou\\.com/yy/rank/home/\\d+-(\\d+)")) { m in
            let pages = try await together(1...5) { try await text("https://www.kugou.com/yy/rank/home/\($0)-\(m[1]).html", kugouHome) }
            let name = Rx("<title>([^<_]*)").first(in: pages[0])?.groups[1] ?? ""
            return list(name, pages.flatMap { ((inside($0, "global.features", "[") as? [[String: Any]]) ?? []).compactMap { kugou(Object($0)) } })
        },
        Loader(code: "kg", link: Rx("kugou\\.com/\\S*hash=([A-Za-z0-9]{32})")) { m in
            let o = try await object("https://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=" + m[1], kugouHome), hash = m[1].uppercased()
            return one(named("kg", hash, o.str("songName"), o.str("singerName").components(separatedBy: "、"), o.int("timeLength"),
                             o.first("album_img", "imgUrl").replacingOccurrences(of: "{size}", with: "240"), "https://www.kugou.com/song/#hash=" + hash))
        },
        // ---- Kuwo
        Loader(code: "kw", link: Rx("kuwo\\.cn/(?:playlist_detail|newh5app/playlist_detail|h5app/playlist)/(\\d+)")) { m in
            let o = try await object("https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pn=0&rn=1000&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1&pid=" + m[1], kuwoHome)
            return list(o.str("title"), o.list("musiclist").compactMap(kuwo))
        },
        Loader(code: "kw", link: Rx("kuwo\\.cn/rankList\\D*(\\d+)")) { m in
            let o = try await object("https://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=0&rn=300&type=bang&data=content&show_copyright_off=0&pcmp4=1&isbang=1&id=" + m[1], kuwoHome)
            return list(o.str("name"), o.list("musiclist").compactMap(kuwo))
        },
        Loader(code: "kw", link: Rx("kuwo\\.cn/(?:play_detail|newh5app/play_detail|yinyue)/(\\d+)")) { m in
            one(try await object("https://musicpay.kuwo.cn/music.pay?ver=MUSIC_9.1.1.2_BCS2&src=mbox&op=query&signver=new&action=play&ids=" + m[1], kuwoHome).list("songs").first.flatMap(kuwo))
        },
        // ---- Migu
        Loader(code: "mg", link: Rx("migu\\.cn/\\S*?(?:playlist/|playlist\\?id=|playlistId=|musicListId=|[?&]id=)(\\d+)")) { m in
            let name = try await object("https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/v2.0?playlistId=" + m[1], miguHome).obj("data").str("title")
            var songs: [Track] = []
            for page in 1...20 {
                let rows = try await object("https://app.c.nf.migu.cn/MIGUM2.0/v1.0/user/queryMusicListSongs.do?pageSize=50&pageNo=\(page)&musicListId=\(m[1])", miguHome).list("list")
                songs += rows.compactMap(migu)
                if rows.count < 50 { break }
            }
            return list(name, songs)
        },
        // ---- Qishui
        Loader(code: "qs", link: Rx("douyin\\.com/qishui/share/playlist\\?\\S*?playlist_id=(\\d+)")) { m in
            let o = try await qishui("playlist?playlist_id=" + m[1]).obj("playlist_page")
            return list(o.obj("playlistInfo").str("title"), o.list("medias").compactMap { qishui($0.obj("entity").obj("track")) })
        },
        Loader(code: "qs", link: Rx("douyin\\.com/qishui/share/track\\?\\S*?track_id=(\\d+)")) { m in
            let o = try await qishui("track?track_id=" + m[1]).obj("track_page").obj("audioWithLyricsOption")
            return one(named("qs", m[1], o.str("trackName"), [o.str("artistName")], o.int("duration"), o.str("coverURL"), qishuiHome + "share/track?track_id=" + m[1]))
        },
        // ---- Apple Music: a song of an album, then albums and playlists
        Loader(code: "am", link: Rx("music\\.apple\\.com/(\\w\\w)/(?:album/\\S*[?&]i=|song/(?:[^/\\s]+/)?)(\\d+)")) { m in
            let o = try await object("https://itunes.apple.com/lookup?id=\(m[2])&country=\(m[1])", appleHome).list("results").first
            return one(o.flatMap { named("am", m[2], $0.str("trackName"), [$0.str("artistName")], $0.int("trackTimeMillis") / 1000, $0.str("artworkUrl100").replacingOccurrences(of: "100x100", with: "300x300"), $0.str("trackViewUrl")) })
        },
        Loader(code: "am", link: Rx("music\\.apple\\.com/\\w\\w/(?:album|playlist)/[^\\s?#]+")) { m in
            apple(try await text("https://" + m[0], appleHome))
        },
        // ---- TIDAL, from the player it offers for other people's pages
        Loader(code: "td", link: Rx("tidal\\.com/(?:browse/)?(track|album|playlist)/([\\w-]+)")) { m in
            let page = try await text("https://embed.tidal.com/\(m[1])s/\(m[2])", tidalHome)
            let name = plain(Rx("<h1 class=\"media-\\w+\" title=\"\\w+: ([^\"]*)\"").first(in: page)?.groups[1] ?? "")
            guard m[1] == "track" else { return list(name, tidal(page)) }
            return one(named("td", m[2], name, tidalSingers(page), 0, tidalPicture(page), tidalHome + "track/" + m[2]))
        },
        // ---- Charts of KKBOX (Taiwan) and Melon (Korea). Neither says how long a song is.
        Loader(code: "kk", link: Rx("kma\\.kkbox\\.com/charts/\\S*?cate(?:gory)?=(\\d+)")) { m in
            let o = try await object("https://kma.kkbox.com/charts/api/v1/daily?lang=tc&limit=50&terr=tw&type=song&category=" + m[1], "https://kma.kkbox.com/")
            return list(tr("KKBOX 日榜", "KKBOX daily chart"), o.obj("data").obj("charts").list("song").compactMap(kkbox))
        },
        Loader(code: "ml", link: Rx("www\\.melon\\.com/chart/\\S*")) { m in
            list(tr("Melon 榜单", "Melon chart"), melon(try await text("https://" + m[0], "https://www.melon.com/")))
        },
        // ---- Deezer
        Loader(code: "dz", link: Rx("deezer\\.com/(?:\\w\\w/)?(track|album|playlist)/(\\d+)")) { m in
            let o = try await object("https://api.deezer.com/\(m[1])/\(m[2])", deezerHome)
            switch m[1] {
            case "track": return one(deezer(o, o.obj("album")))
            case "album": return list(o.str("title"), o.obj("tracks").list("data").compactMap { deezer($0, o) })
            default: return list(o.str("title"), try await object("https://api.deezer.com/playlist/\(m[2])/tracks?limit=\(most)", deezerHome).list("data").compactMap { deezer($0, $0.obj("album")) })
            }
        },
    ]

    private static let netEaseHome = "https://music.163.com/", qqHome = "https://y.qq.com/", kugouHome = "https://www.kugou.com/", kuwoHome = "https://www.kuwo.cn/", miguHome = "https://music.migu.cn/",
                       qishuiHome = "https://music.douyin.com/qishui/", appleHome = "https://music.apple.com/", deezerHome = "https://www.deezer.com/", tidalHome = "https://tidal.com/"

    // MARK: Songs

    /// One song of a service. Its names are right as they are, unlike those in video titles.
    private static func named(_ code: String, _ id: String, _ title: String, _ artists: [String], _ seconds: Int, _ picture: String, _ page: String) -> Track? {
        guard !title.trimmed.isEmpty, Rx("[A-Za-z0-9_-]{1,64}").matchesAll(id), let link = URL(string: page), link.scheme == "https" else { return nil }
        let art = URL(string: picture.replacingOccurrences(of: "http://", with: "https://"))
        return Track(id: code + "~" + id, title: title.trimmed, artist: artists.map(\.trimmed).filter { !$0.isEmpty }.joined(separator: ", "), seconds: max(0, seconds),
                     picture: art?.scheme == "https" ? art : nil, link: link)
    }
    private static func one(_ t: Track?) -> Found? { t.map { Found(tracks: [$0]) } }
    /// A song that is in a list twice is shown once.
    private static func list(_ name: String, _ songs: [Track]) -> Found? {
        var seen = Set<String>()
        return Found(list: name.trimmed.nonEmpty ?? tr("歌单", "Playlist"), tracks: songs.filter { seen.insert($0.id).inserted })
    }

    private static func netEase(_ ids: [String]) async throws -> [Track] {
        var out: [Track] = []
        for from in stride(from: 0, to: ids.count, by: 200) {
            let some = ids[from..<min(from + 200, ids.count)]
            let url = Net.url("https://music.163.com/api/v3/song/detail", ["c": "[" + some.map { "{\"id\":\($0)}" }.joined(separator: ",") + "]"])
            let songs = try await object(url.absoluteString, netEaseHome).list("songs")
            let byID = Dictionary(songs.map { ($0.str("id"), $0) }) { a, _ in a }
            out += some.compactMap { byID[$0].flatMap(netEase) }
        }
        return out
    }
    static func netEase(_ o: Object) -> Track? {
        let id = o.str("id"), picture = o.obj("al").str("picUrl")
        return named("ne", id, o.str("name"), o.list("ar").map { $0.str("name") }, o.int("dt") / 1000, picture.isEmpty ? "" : picture + "?param=300y300", netEaseHome + "song?id=" + id)
    }
    /// Older lists and newer ones call the same things by different names.
    static func qq(_ o: Object) -> Track? {
        let id = o.first("songmid", "mid"), album = o.str("albummid").nonEmpty ?? o.obj("album").str("mid")
        return named("qq", id, o.first("songname", "name"), o.list("singer").map { $0.str("name") }, o.int("interval"),
                     album.isEmpty ? "" : "https://y.gtimg.cn/music/photo_new/T002R300x300M000\(album).jpg", qqHome + "n/ryqq/songDetail/" + id)
    }
    /// Kugou writes singers and song into one name: "A、B - Song".
    static func kugou(_ o: Object) -> Track? {
        let hash = o.first("hash", "Hash").uppercased(), name = o.first("name", "filename", "FileName").replacingOccurrences(of: ".mp3", with: "")
        let cut = name.range(of: " - "), seconds = o.int("timeLen") > 0 ? o.int("timeLen") : o.int("timelen") / 1000
        return named("kg", hash, cut.map { String(name[$0.upperBound...]) } ?? name, cut.map { name[..<$0.lowerBound].components(separatedBy: "、") } ?? [], seconds,
                     (o.str("cover").nonEmpty ?? o.obj("trans_param").str("union_cover")).replacingOccurrences(of: "{size}", with: "240"), kugouHome + "song/#hash=" + hash)
    }
    static func kugou(_ name: String, of count: Int, _ rows: [Object]) -> Found? {
        let songs = rows.compactMap(kugou), title = name.trimmed.nonEmpty ?? tr("酷狗歌单", "Kugou playlist")
        // A shared list does not even say how many songs there are; ten is all that is shown of it.
        if count == 0, songs.count == 10 { return list(tr("\(title)（酷狗网页最多公开 10 首）", "\(title) (Kugou's site shows no more than 10 songs)"), songs) }
        return list(count > songs.count ? tr("\(title)（共 \(count) 首，酷狗网页只公开前 \(songs.count) 首）", "\(title) (Kugou's site shows only the first \(songs.count) of \(count))") : title, songs)
    }
    static func kuwo(_ o: Object) -> Track? {
        func plain(_ key: String) -> String { o.str(key).replacingOccurrences(of: "&nbsp;", with: " ").replacingOccurrences(of: "&amp;", with: "&") }
        let id = o.first("id", "rid")
        return named("kw", id, plain("name"), plain("artist").components(separatedBy: "&"), Int(o.first("song_duration", "duration")) ?? 0, o.first("albumpic", "albumPic"), kuwoHome + "play_detail/" + id)
    }
    static func migu(_ o: Object) -> Track? {
        let id = o.str("copyrightId"), length = o.str("length").split(separator: ":").reduce(0) { $0 * 60 + (Int($1) ?? 0) }
        return named("mg", id, o.str("songName"), o.str("singer").components(separatedBy: CharacterSet(charactersIn: "|、")), length, o.list("albumImgs").first?.str("img") ?? "", miguHome + "v3/music/song/" + id)
    }
    private static func qishui(_ page: String) async throws -> Object {
        let page = try await text(qishuiHome + "share/" + page, qishuiHome)
        return (inside(page, "_ROUTER_DATA") as? [String: Any]).map(Object.init)?.obj("loaderData") ?? Object([:])
    }
    static func qishui(_ o: Object) -> Track? {
        let id = o.str("id"), cover = o.obj("album").obj("url_cover"), server = (cover.o["urls"] as? [String])?.first ?? ""
        return named("qs", id, o.str("name"), o.list("artists").map { $0.str("name") }, o.int("duration") / 1000, server.isEmpty ? "" : server + cover.str("uri") + "~c5_300x300.jpg", qishuiHome + "share/track?track_id=" + id)
    }
    /// The page carries everything it shows as JSON; songs are what has a length and a singer in it.
    static func apple(_ page: String) -> Found? {
        var songs: [Track] = []
        func look(_ x: Any) {
            if let rows = x as? [Any] { rows.forEach(look); return }
            guard let dict = x as? [String: Any] else { return }
            guard dict["duration"] != nil, dict["artistName"] != nil, dict["title"] != nil else { dict.keys.sorted().forEach { look(dict[$0]!) }; return }
            let o = Object(dict), link = o.obj("contentDescriptor").str("url")
            guard let id = Rx("[?&]i=(\\d+)").first(in: link)?.groups[1] else { return }
            let art = [("{w}", "300"), ("{h}", "300"), ("{c}", "bb"), ("{f}", "jpg")].reduce(o.obj("artwork").obj("dictionary").str("url")) { $0.replacingOccurrences(of: $1.0, with: $1.1) }
            if let t = named("am", id, o.str("title"), [o.str("artistName")], o.int("duration") / 1000, art, link) { songs.append(t) }
        }
        let start = page.range(of: "id=\"serialized-server-data\">"), end = start.flatMap { page.range(of: "</script>", range: $0.upperBound..<page.endIndex) }
        if let start, let end, let data = try? JSONSerialization.jsonObject(with: Data(page[start.upperBound..<end.lowerBound].utf8)) { look(data) }
        let title = (Rx("<title>([^<]*)").first(in: page)?.groups[1] ?? "").replacingOccurrences(of: "&amp;", with: "&").replacingOccurrences(of: "\u{200e}", with: "")
        return list(title.components(separatedBy: " - ")[0], songs)
    }
    static func deezer(_ o: Object, _ album: Object) -> Track? {
        named("dz", o.str("id"), o.str("title"), [o.obj("artist").str("name")], o.int("duration"), album.str("cover_medium"), deezerHome + "track/" + o.str("id"))
    }

    private static let mark = Rx("<[^>]*>")
    private static func plain(_ html: String) -> String {
        [("&#39;", "'"), ("&#x27;", "'"), ("&quot;", "\""), ("&lt;", "<"), ("&gt;", ">"), ("&nbsp;", " "), ("&amp;", "&")]
            .reduce(mark.replacing(in: html, with: "")) { $0.replacingOccurrences(of: $1.0, with: $1.1) }.trimmed
    }
    private static let tidalRow = Rx("(?s)<list-item[^>]*product-id=\"(\\d+)\"[^>]*product-type=\"track\".*?</list-item>"), tidalLink = Rx("<a href=\"https://tidal\\.com/(?:browse/)?artist/\\d+\"[^>]*>(.*?)</a>")
    private static func tidalSingers(_ page: String) -> [String] {
        var seen = Set<String>()
        return tidalLink.all(in: page.components(separatedBy: "<list-item")[0]).map { plain($0.groups[1]) }.filter { seen.insert($0).inserted }
    }
    private static func tidalPicture(_ page: String) -> String {
        Rx("(https://resources\\.tidal\\.com/images/[\\w/-]+/)\\d+x\\d+\\.jpg").first(in: page).map { $0.groups[1] + "320x320.jpg" } ?? ""
    }
    static func tidal(_ page: String) -> [Track] {
        // In an album only the album itself names its singer.
        let singers = tidalSingers(page), picture = tidalPicture(page)
        return tidalRow.all(in: page).compactMap { row in
            func part(_ name: String) -> String { Rx("(?s)slot=\"\(name)\"[^>]*>(.*?)</(?:span|time)>").first(in: row.groups[0])?.groups[1] ?? "" }
            let own = part("artist").components(separatedBy: "</a>").map(plain).filter { !$0.isEmpty }
            return named("td", row.groups[1], plain(part("title")), own.isEmpty ? singers : own, plain(part("duration")).split(separator: ":").reduce(0) { $0 * 60 + (Int($1) ?? 0) }, picture, tidalHome + "track/" + row.groups[1])
        }
    }
    static func kkbox(_ o: Object) -> Track? {
        let page = o.str("song_url").components(separatedBy: "?")[0], art = o.obj("cover_image")
        return named("kk", o.str("song_id"), o.str("song_name"), [o.str("artist_name")], 0, art.first("small", "normal"), page)
    }
    static func melon(_ page: String) -> [Track] {
        Rx("(?s)<tr[^>]*data-song-no=\"(\\d+)\".*?</tr>").all(in: page).compactMap { row in
            func part(_ rank: String) -> String { plain(Rx("(?s)class=\"ellipsis rank\(rank)\">.*?<a [^>]*>(.*?)</a>").first(in: row.groups[0])?.groups[1] ?? "") }
            return named("ml", row.groups[1], part("01"), [part("02")], 0, Rx("https://cdnimg\\.melon\\.co\\.kr/[^\"?]+").first(in: row.groups[0])?.groups[0] ?? "", "https://www.melon.com/song/detail.htm?songId=" + row.groups[1])
        }
    }

    // MARK: Spotify

    private static let spotify = Rx("(?:open\\.spotify\\.com/(?:intl-[\\w-]+/)?|spotify:)(track|album|playlist|artist)[/:]([A-Za-z0-9]{10,})")
    /// Reads the public page that is made for showing in other sites.
    private static func spotify(_ kind: String, _ id: String) async throws -> Found? {
        let page = try await text("https://open.spotify.com/embed/\(kind)/\(id)", "https://open.spotify.com/")
        guard let found = spotify(page, kind, id) else { throw LiyueError(tr("没找到这个 Spotify 内容，链接是公开的吗？", "Spotify item not found. Is the link public?")) }
        return found
    }
    static func spotify(_ page: String, _ kind: String, _ id: String) -> Found? {
        func entity(_ x: Any) -> [String: Any]? {
            if let rows = x as? [Any] { return rows.lazy.compactMap(entity).first }
            guard let o = x as? [String: Any] else { return nil }
            return o["entity"] as? [String: Any] ?? o.keys.sorted().lazy.compactMap { entity(o[$0]!) }.first
        }
        guard let data = inside(page, "id=\"__NEXT_DATA__\""), let o = entity(data).map(Object.init) else { return nil }
        let art = o.obj("coverArt").list("sources") + o.obj("visualIdentity").list("image")
        func width(_ a: Object) -> Int { max(a.int("maxWidth"), a.int("width")) }
        let sizes = art.sorted { width($0) < width($1) }, cover = (sizes.first { width($0) >= 300 } ?? sizes.last)?.str("url") ?? ""
        // The names of several singers are joined by commas already, with unusual spaces.
        func song(_ id: String, _ title: String, _ artist: String, _ ms: Int) -> Track? {
            named("sp", id, title, artist.replacingOccurrences(of: "\u{a0}", with: " ").components(separatedBy: ", "), ms / 1000, cover, "https://open.spotify.com/track/" + id)
        }
        let name = o.first("name", "title")
        if kind == "track" {
            let singers = o.list("artists").map { $0.str("name") }.filter { !$0.isEmpty }.joined(separator: ", ")
            return one(song(id, name, singers.nonEmpty ?? o.str("subtitle"), o.int("duration")))
        }
        let songs = o.list("trackList").compactMap { song($0.str("uri").replacingOccurrences(of: "spotify:track:", with: ""), $0.str("title"), $0.str("subtitle"), $0.int("duration")) }
        // The public page shows the first hundred songs, and of a singer the ten that are played most.
        let title = kind == "artist" ? tr("\(name) · Spotify 上最热的 \(songs.count) 首", "\(name) · the \(songs.count) most played on Spotify")
            : songs.count == 100 ? tr("\(name)（Spotify 网页最多公开前 100 首）", "\(name) (Spotify's site shows no more than the first 100)") : name
        return songs.isEmpty ? nil : list(title, songs)
    }

    // MARK: Asking

    /// An answer of which not much can be taken for granted: what is missing or of another kind is empty.
    struct Object {
        let o: [String: Any]
        init(_ o: [String: Any]) { self.o = o }
        func str(_ key: String) -> String { (o[key] as? String) ?? (o[key] as? NSNumber)?.stringValue ?? "" }
        func int(_ key: String) -> Int { (o[key] as? NSNumber)?.intValue ?? Int(str(key)) ?? 0 }
        func obj(_ key: String) -> Object { Object(o[key] as? [String: Any] ?? [:]) }
        func list(_ key: String) -> [Object] { (o[key] as? [Any] ?? []).compactMap { ($0 as? [String: Any]).map(Object.init) } }
        func first(_ keys: String...) -> String { keys.lazy.map(str).first { !$0.trimmed.isEmpty } ?? "" }
    }

    private static let phone = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    private static func request(_ url: String, _ from: String, _ browser: String? = nil) throws -> URLRequest {
        guard let url = URL(string: url) ?? url.addingPercentEncoding(withAllowedCharacters: .urlFragmentAllowed).flatMap(URL.init) else { throw LiyueError(tr("链接不完整", "The link is not complete")) }
        var r = URLRequest(url: url, timeoutInterval: 12)
        r.setValue(browser ?? SecondSource.headers["User-Agent"], forHTTPHeaderField: "User-Agent"); r.setValue(from, forHTTPHeaderField: "Referer")
        return r
    }
    private static func text(_ url: String, _ from: String, _ browser: String? = nil) async throws -> String { String(decoding: try await Net.data(try request(url, from, browser)), as: UTF8.self) }
    private static func object(_ url: String, _ from: String) async throws -> Object {
        guard let o = (try? JSONSerialization.jsonObject(with: try await Net.data(try request(url, from)))) as? [String: Any] else { throw LiyueError("unreadable answer") }
        return Object(o)
    }
    private static func together(_ pages: ClosedRange<Int>, _ get: @escaping @Sendable (Int) async throws -> String) async throws -> [String] {
        try await withThrowingTaskGroup(of: (Int, String).self) { group in
            for n in pages { group.addTask { (n, try await get(n)) } }
            return try await group.reduce(into: [(Int, String)]()) { $0.append($1) }.sorted { $0.0 < $1.0 }.map(\.1)
        }
    }

    private final class Stay: NSObject, URLSessionTaskDelegate {
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest) async -> URLRequest? { nil }
    }
    /// Where a shortened link leads. Followed by hand, because on the way some of them pass through addresses without
    /// encryption, which the system refuses.
    private static func unfold(_ link: String) async throws -> String {
        var at = link.replacingOccurrences(of: "http://", with: "https://")
        for _ in 0..<4 {
            let r = try request(at, kugouHome, phone)
            let (_, response) = try await Net.session.data(for: r, delegate: Stay())
            guard let to = (response as? HTTPURLResponse)?.value(forHTTPHeaderField: "Location"), let next = URL(string: to, relativeTo: r.url)?.absoluteString else { break }
            at = next.replacingOccurrences(of: "http://", with: "https://")
        }
        return at
    }

    /// The object, or with "[" the list, that a page's script gives to `name`.
    static func inside(_ page: String, _ name: String, _ open: Character = "{") -> Any? {
        guard let at = page.range(of: name), let from = page[at.upperBound...].firstIndex(of: open) else { return nil }
        let bytes = Array(page[from...].utf8)
        var depth = 0, quoted = false, escaped = false
        for (i, b) in bytes.enumerated() {
            if quoted {
                if escaped { escaped = false } else if b == UInt8(ascii: "\\") { escaped = true } else if b == UInt8(ascii: "\"") { quoted = false }
                continue
            }
            switch b {
            case UInt8(ascii: "\""): quoted = true
            case UInt8(ascii: "{"), UInt8(ascii: "["): depth += 1
            case UInt8(ascii: "}"), UInt8(ascii: "]"):
                depth -= 1
                if depth == 0 { return try? JSONSerialization.jsonObject(with: Data(bytes[0...i])) }
            default: break
            }
        }
        return nil
    }
}
