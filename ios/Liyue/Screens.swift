import LiyueCore
import SwiftUI
import UIKit

// MARK: Search

struct SearchView: View {
    @Binding var query: String
    @State private var results: [Track] = []
    /// The name of the playlist, album or chart that the results are.
    @State private var list: String?
    @State private var searchedFor = ""
    @State private var note: String?
    @State private var task: Task<Void, Never>?
    @State private var busy = false
    @FocusState private var typing: Bool
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var downloads: Downloads

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                HStack {
                    Image(systemName: "magnifyingglass").foregroundStyle(.accent)
                    TextField(tr("歌名、歌手或链接", "Song, artist or link"), text: $query).focused($typing).submitLabel(.search)
                        .autocorrectionDisabled().textInputAutocapitalization(.never).onSubmit(run).accessibilityIdentifier("query")
                    if !query.isEmpty {
                        Button { query = ""; typing = true } label: { Image(systemName: "xmark.circle.fill") }.foregroundStyle(.secondary).accessibilityLabel(tr("清除", "Clear"))
                    }
                }.padding(14).background(Color.card, in: Capsule())
                if busy { ProgressView().padding(40) }
                else if let note { EmptyNote(icon: "exclamationmark.circle", title: tr("没有结果", "No results"), text: note) }
                else if results.isEmpty { history }
                else {
                    if let list { ListHead(name: list, count: results.count) { player.play(results) } download: { downloads.add(results) } }
                    ForEach(Array(results.enumerated()), id: \.element.id) { i, t in TrackRow(track: t) { typing = false; player.play(results, at: i) } }
                }
            }.padding(.horizontal, 16).padding(.vertical, 8)
        }
        .scrollDismissesKeyboard(.immediately)
        .onChange(of: query) { text in
            // Set from the discover page rather than typed.
            if !typing, !text.isEmpty, text != searchedFor { run() }
            if text.isEmpty { task?.cancel(); busy = false; results = []; list = nil; note = nil; searchedFor = "" }
        }
        .onAppear { if !query.isEmpty, query != searchedFor { run() } }
    }

    @ViewBuilder private var history: some View {
        if library.searches.isEmpty {
            EmptyNote(icon: "music.quarternote.3", title: tr("发现音乐", "Find music"), text: tr("同时搜索 YouTube、哔哩哔哩和 SoundCloud", "Searches YouTube, Bilibili and SoundCloud together") + "\n\n" + pasting)
        } else {
            HStack {
                Text(tr("最近搜索", "Recent searches")).font(.headline); Spacer()
                Button(tr("清空", "Clear")) { library.clearSearches() }.font(.subheadline)
            }.padding(.top, 8)
            ForEach(library.searches, id: \.self) { s in
                Button { typing = false; query = s; run() } label: {
                    Label(s, systemImage: "clock").frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 8).contentShape(Rectangle())
                }.buttonStyle(.plain).foregroundStyle(.secondary)
            }
            Text(pasting).font(.footnote).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading).padding(.top, 12)
        }
    }

    private var pasting: String {
        tr("也可以粘贴网易云、QQ 音乐、酷狗、酷我、咪咕、汽水、Apple Music、Deezer、Spotify 的歌单、专辑或单曲链接。",
           "You can also paste playlists, albums and songs from NetEase, QQ Music, Kugou, Kuwo, Migu, Qishui, Apple Music, Deezer and Spotify.")
    }

    private func run() {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        task?.cancel(); typing = false; busy = true; note = nil; searchedFor = query
        task = Task {
            do {
                let found = try await Search.found(text)
                guard !Task.isCancelled else { return }
                results = found.tracks; list = found.list
                if found.tracks.isEmpty { note = tr("换个关键词试试", "Try other words") } else if found.list == nil { library.searched(text) }
            } catch { guard !Task.isCancelled else { return }; results = []; list = nil; note = error.localizedDescription }
            busy = false
        }
    }
}

/// Above the songs of a playlist, an album or a chart: its name, and what can be done with all of them.
private struct ListHead: View {
    let name: String, count: Int
    let play: () -> Void, download: () -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(name).font(.headline).accessibilityIdentifier("list-name")
                Text(tr("\(count) 首", count == 1 ? "1 song" : "\(count) songs")).font(.caption).foregroundStyle(.secondary)
            }
            HStack(spacing: 10) {
                Pill(text: tr("全部播放", "Play all"), icon: "play.fill", action: play).accessibilityIdentifier("list-play")
                Pill(text: tr("全部下载", "Download all"), icon: "arrow.down", main: false, action: download).accessibilityIdentifier("list-download")
            }
        }.frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 4)
    }
}

// MARK: Discover

struct DiscoverView: View {
    let search: (String) -> Void
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var downloads: Downloads
    @State private var chart: [ChartSong] = []
    @State private var failed: String?

    private var greeting: String {
        switch Calendar.current.component(.hour, from: Date()) {
        case 5..<12: return tr("早上好", "Good morning")
        case 12..<18: return tr("下午好", "Good afternoon")
        default: return tr("晚上好", "Good evening")
        }
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                Text(greeting).font(.title2.bold())
                VStack(alignment: .leading, spacing: 10) {
                    Text(tr("随便听听", "Radio")).font(.title3.bold())
                    Text(tr("按你曲库里的歌手和作品，自动找歌连续播放", "Keeps playing songs by the artists and from the shows in your library"))
                        .font(.subheadline).foregroundStyle(.secondary)
                    Pill(text: tr("开始播放", "Play"), icon: "play.fill") { player.startRadio() }.accessibilityIdentifier("radio")
                }.padding(18).frame(maxWidth: .infinity, alignment: .leading)
                    .background(LinearGradient(colors: [Color.accent.opacity(0.3), Color.card], startPoint: .topLeading, endPoint: .bottomTrailing), in: RoundedRectangle(cornerRadius: 22))
                let recent = library.songs.filter { $0.lastPlayed != nil }.sorted { $0.lastPlayed! > $1.lastPlayed! }.prefix(10).map(\.track)
                if !recent.isEmpty {
                    Text(tr("继续播放", "Continue listening")).font(.headline).padding(.top, 6)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(alignment: .top, spacing: 12) {
                            ForEach(Array(recent.enumerated()), id: \.element.id) { i, t in
                                Button { player.play(recent, at: i) } label: {
                                    VStack(alignment: .leading, spacing: 6) { Artwork(url: t.artwork, size: 120); Text(t.title).font(.caption).lineLimit(2).frame(width: 120, alignment: .leading) }
                                }.buttonStyle(.plain).songMenu(t, play: { player.play(recent, at: i) })
                            }
                        }
                    }
                }
                Text(tr("各平台榜单", "Charts of other services")).font(.headline).padding(.top, 6)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) { ForEach(Catalogues.charts(), id: \.link) { c in Chip(text: c.name) { search(c.name) } } }.padding(1)
                }
                Text(tr("榜单 · 热门歌曲", "Charts · Top songs")).font(.headline).padding(.top, 6)
                Text(tr("Apple Music 台湾热门，点一首去搜索", "Top songs on Apple Music Taiwan. Tap one to search for it")).font(.caption).foregroundStyle(.secondary)
                if let failed { Button(failed + tr(" · 点按重试", " · Tap to retry")) { Task { await load() } }.font(.subheadline) }
                else if chart.isEmpty { ProgressView().frame(maxWidth: .infinity).padding(30) }
                ForEach(chart) { c in
                    Button { search(c.query) } label: {
                        HStack(spacing: 12) {
                            Text("\(c.id)").font(.headline.monospacedDigit()).foregroundStyle(.accent).frame(width: 30)
                            Artwork(url: c.artwork, size: 46)
                            VStack(alignment: .leading) { Text(c.name).font(.subheadline.weight(.semibold)).lineLimit(1); Text(c.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                            Spacer()
                        }.contentShape(Rectangle())
                    }.buttonStyle(.plain).contextMenu {
                        // A chart only names its songs; what can be played is found by the search.
                        Button { search(c.query) } label: { Label(tr("搜索这首歌", "Search for this song"), systemImage: "magnifyingglass") }
                        Button { search(c.artist) } label: { Label(tr("搜索「\(c.artist)」", "Search for “\(c.artist)”"), systemImage: "music.mic") }
                        if !downloads.bulkActive {
                            Button { downloads.startBulk([c.query], each: 1) } label: { Label(tr("下载最匹配的一首", "Download the best match"), systemImage: "arrow.down.circle") }
                        }
                    }
                }
            }.padding(.horizontal, 16).padding(.vertical, 8)
        }.task { if chart.isEmpty { await load() } }.refreshable { await load() }
    }

    private func load() async {
        failed = nil
        do { chart = try await Charts.top() } catch { if !Task.isCancelled, (error as? URLError)?.code != .cancelled { failed = error.localizedDescription } }
    }
}

// MARK: Tasks

/// Shown while YouTube refuses the network in use: what that means, and what helps.
private struct RefusedCard: View {
    @State private var trying = false
    @State private var still = false
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(tr("YouTube 暂时不放行当前网络", "YouTube refuses this network for now")).font(.subheadline.weight(.semibold))
            Text(tr("歌会先从别的平台放。在控制中心换到蜂窝数据或别的 Wi-Fi、开关一次飞行模式，或重启路由器后，里乐会自动再试，没下成的歌也会接着下。",
                    "Songs come from the other sites meanwhile. Once you switch to mobile data or another Wi-Fi in Control Centre, turn airplane mode on and off, or restart the router, Liyue tries again by itself and goes on with the songs that failed."))
                .font(.caption).foregroundStyle(.secondary)
            HStack {
                Button(trying ? tr("正在试…", "Trying…") : tr("现在重试", "Try now")) {
                    trying = true; still = false
                    Task { still = await YouTubeAccess.check(); trying = false }
                }.disabled(trying).font(.subheadline.weight(.semibold)).accessibilityIdentifier("youtube-retry")
                if still { Text(tr("YouTube 还是不放行", "YouTube still refuses")).font(.caption).foregroundStyle(.secondary) }
            }
        }.padding(14).frame(maxWidth: .infinity, alignment: .leading).background(Color.card, in: RoundedRectangle(cornerRadius: 16))
    }
}

struct TasksView: View {
    @EnvironmentObject private var downloads: Downloads
    @EnvironmentObject private var player: Player
    @State private var showBulk = false
    var body: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                if downloads.youTubeRefuses { RefusedCard() }
                BulkCard { showBulk = true }
                if downloads.items.isEmpty {
                    EmptyNote(icon: "arrow.down.circle", title: tr("还没有任务", "No tasks yet"), text: tr("在搜索结果里点下载，歌曲会保存到曲库", "Tap download in the search results to save songs to the library"))
                } else {
                    HStack {
                        Button(tr("全部取消", "Cancel all"), role: .destructive) { downloads.cancelAll() }.disabled(downloads.openCount == 0); Spacer()
                        Button(tr("清除已结束", "Clear finished")) { downloads.clearFinished() }
                    }.font(.subheadline)
                }
                ForEach(downloads.items) { item in
                    HStack(spacing: 12) {
                        Artwork(url: item.track.artwork, size: 48)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(item.track.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                            switch item.state {
                            case .waiting: Text(tr("排队中…", "Waiting…")).font(.caption).foregroundStyle(.secondary)
                            case .running(let p):
                                if p > 0 { ProgressView(value: p) } else { Text(tr("正在找音源…", "Finding the audio…")).font(.caption).foregroundStyle(.secondary) }
                            case .done: Text(tr("已保存到曲库 ✓", "Saved to the library ✓")).font(.caption).foregroundStyle(.accent)
                            case .failed(let why): Text(tr("失败 · ", "Failed · ") + why).font(.caption).foregroundStyle(.red).lineLimit(2)
                            }
                        }
                        Spacer(minLength: 0)
                        if case .failed = item.state {
                            Button { downloads.add([item.track]) } label: { Image(systemName: "arrow.clockwise") }.accessibilityLabel(tr("重试", "Retry"))
                        }
                        Button { downloads.cancel(item.id) } label: { Image(systemName: "xmark").frame(width: 30, height: 40) }.foregroundStyle(.secondary).accessibilityLabel(tr("移除", "Remove"))
                    }.padding(10).background(Color.card, in: RoundedRectangle(cornerRadius: 16))
                        .songMenu(item.track, play: { player.play([item.track]) }, task: item)
                }
            }.padding(.horizontal, 16).padding(.vertical, 8)
        }.sheet(isPresented: $showBulk) { BulkView() }
    }
}

// MARK: Library

struct LibraryView: View {
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var dialogs: SongDialogs
    @State private var filter = ""
    @State private var onlyFavourites = false
    @State private var group: String?
    @State private var list: UUID?
    @State private var showStats = false
    @AppStorage("sort") private var order = SortOrder.added

    private var shown: [Song] {
        let words = searchKey(filter).split(separator: " ").map(String.init)
        var songs = library.sorted(order)
        if let list, let p = library.playlists.first(where: { $0.id == list }) { songs = p.songs.compactMap(library.song) }
        return songs.filter { s in
            let key = searchKey(s.track.title + " " + s.track.artist)
            return (!onlyFavourites || library.favourites.contains(s.id)) && words.allSatisfy(key.contains)
                && (group == nil || workOf(s.track.title) == group || singerOf(s.track.title, s.track.artist) == group)
        }
    }

    var body: some View {
        let songs = shown, tracks = songs.map(\.track)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                HStack {
                    TextField(tr("搜歌名或歌手", "Search your library"), text: $filter).autocorrectionDisabled().padding(12).background(Color.card, in: RoundedRectangle(cornerRadius: 16))
                    Chip(text: tr("收藏", "Favourites"), selected: onlyFavourites) { onlyFavourites.toggle() }
                }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        ForEach(library.playlists) { p in
                            Chip(text: "♪ " + p.name, selected: list == p.id) { list = list == p.id ? nil : p.id }
                                .contextMenu { Button(tr("删除歌单", "Delete playlist"), role: .destructive) { if list == p.id { list = nil }; library.deletePlaylist(p.id) } }
                        }
                        Chip(text: tr("＋ 歌单", "+ Playlist")) { dialogs.newPlaylist() }
                        ForEach(library.groups, id: \.self) { g in Chip(text: g, selected: group == g) { group = group == g ? nil : g } }
                    }.padding(1)
                }
                summary(songs)
                if songs.isEmpty {
                    EmptyNote(icon: "music.note.list", title: library.songs.isEmpty ? tr("曲库是空的", "Your library is empty") : tr("没有符合的歌", "No matching songs"),
                              text: library.songs.isEmpty ? tr("去搜索页找歌，点下载保存到这里", "Find songs in Search and tap download to save them here") : tr("换个条件试试", "Try another filter"))
                } else {
                    HStack {
                        Pill(text: tr("全部播放", "Play all"), icon: "play.fill") { player.play(tracks) }.accessibilityIdentifier("play-all")
                        Pill(text: tr("随机播放", "Shuffle"), icon: "shuffle", main: false) { player.shuffle(tracks) }
                    }
                }
                ForEach(Array(songs.enumerated()), id: \.element.id) { i, s in
                    TrackRow(track: s.track, list: list) { player.play(tracks, at: i) }
                }
            }.padding(.horizontal, 16).padding(.vertical, 8)
        }
        .scrollDismissesKeyboard(.immediately)
        .sheet(isPresented: $showStats) { StatsView() }
    }

    private func summary(_ songs: [Song]) -> some View {
        HStack(spacing: 16) {
            Text(tr("\(songs.count) 首 · ", "\(songs.count) \(songs.count == 1 ? "song" : "songs") · ") + ByteCountFormatter.string(fromByteCount: Int64(songs.reduce(0) { $0 + $1.bytes }), countStyle: .file))
                .foregroundStyle(.secondary).accessibilityIdentifier("count")
            Spacer(minLength: 0)
            Button { showStats = true } label: { Label(tr("听歌回顾", "Stats"), systemImage: "chart.bar.fill") }.accessibilityIdentifier("stats")
            Menu { Picker("", selection: $order) { ForEach(SortOrder.allCases) { Text($0.label).tag($0) } } } label: { Label(order.label, systemImage: "arrow.up.arrow.down") }
        }.font(.caption).lineLimit(1)
    }
}

struct EditView: View {
    let song: Song
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var title = ""
    @State private var artist = ""
    var body: some View {
        NavigationStack {
            Form {
                TextField(tr("歌名", "Title"), text: $title)
                TextField(tr("歌手", "Artist"), text: $artist)
                let found = songAndSinger(title: song.track.title, artist: song.track.artist)
                if !found.song.isEmpty {
                    Button(tr("使用识别结果：", "Use suggestion: ") + [found.song, found.singer].filter { !$0.isEmpty }.joined(separator: " · ")) {
                        title = found.song; if !found.singer.isEmpty { artist = found.singer }
                    }
                }
            }
            .navigationTitle(tr("编辑歌名", "Edit title")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(tr("取消", "Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(tr("保存", "Save")) { library.rename(song.id, title: title.trimmingCharacters(in: .whitespaces), artist: artist.trimmingCharacters(in: .whitespaces)); dismiss() }
                        .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }.onAppear { title = song.track.title; artist = song.track.artist }.presentationDetents([.medium])
    }
}

// MARK: Settings

struct SettingsView: View {
    @AppStorage("language") private var language = "system"
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var player: Player
    @State private var choice = "system"
    @State private var cache = 0
    var body: some View {
        NavigationStack {
            Form {
                Section("语言 / Language") {
                    Picker("语言 / Language", selection: $choice) {
                        Text(tr("跟随系统", "System")).tag("system"); Text("中文").tag("zh"); Text("English").tag("en")
                    }.pickerStyle(.inline).labelsHidden()
                }
                Section(tr("播放缓存", "Playback cache")) {
                    LabeledContent(tr("已用", "Used"), value: ByteCountFormatter.string(fromByteCount: Int64(cache), countStyle: .file) + " / 512 MB")
                    Button(tr("清空缓存", "Clear cache")) { AudioCache.trim(keeping: Set([player.current?.id].compactMap { $0 }), to: 0); cache = AudioCache.size }
                }
                Section {
                    LabeledContent(tr("版本", "Version"), value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "")
                    Link(tr("源代码", "Source code"), destination: URL(string: "https://github.com/wshuai190/liyue")!)
                } footer: {
                    Text(tr("下载的歌曲在「文件」App 的「我的 iPhone › 里乐 › Music」里。歌词来自 LRCLIB 和网易云音乐，音频解析使用 YouTubeKit（MIT 许可证）。",
                            "Saved songs are in the Files app under On My iPhone › Liyue › Music. Lyrics come from LRCLIB and NetEase; audio is read with YouTubeKit (MIT License)."))
                }
            }
            .navigationTitle(tr("设置", "Settings")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(tr("完成", "Done")) { close() }.accessibilityIdentifier("done") } }
        }
        .onAppear { choice = language; cache = AudioCache.size }
        .onDisappear(perform: apply)
    }
    private func close() { dismiss() }
    /// Applied once the sheet is gone, because it rebuilds the screen underneath.
    private func apply() {
        guard choice != language else { return }
        Language.english = Language.resolve(choice: choice, system: Locale.preferredLanguages.first ?? "en")
        language = choice
    }
}
