import LiyueCore
import SwiftUI
import UIKit

// What a long press on a song offers. It is the same wherever the song is listed.

/// Looks for something on the search page, wherever that was asked for.
private struct SearchForKey: EnvironmentKey { static let defaultValue: (String) -> Void = { _ in } }
extension EnvironmentValues {
    var searchFor: (String) -> Void { get { self[SearchForKey.self] } set { self[SearchForKey.self] = newValue } }
}

/// Questions that a menu leads to and only a screen can ask. Every sheet that lists songs has its own, see `songDialogs`.
@MainActor final class SongDialogs: ObservableObject {
    @Published var deleting: Song?
    @Published var editing: Song?
    @Published var naming = false
    @Published var name = ""
    fileprivate var first: [String] = []

    /// Asks for the name of a new playlist that begins with these songs.
    func newPlaylist(with songs: [String] = []) { first = songs; name = ""; naming = true }
}

private struct SongDialogsModifier: ViewModifier {
    @StateObject private var dialogs = SongDialogs()
    @EnvironmentObject private var library: Library

    func body(content: Content) -> some View {
        content
            .alert(tr("新建歌单", "New playlist"), isPresented: $dialogs.naming) {
                TextField(tr("名称", "Name"), text: $dialogs.name)
                Button(tr("取消", "Cancel"), role: .cancel) {}
                Button(tr("创建", "Create")) {
                    let name = dialogs.name.trimmingCharacters(in: .whitespaces)
                    library.createPlaylist(name.isEmpty ? tr("新歌单", "New playlist") : name, with: dialogs.first)
                }
            }
            .alert(tr("删除这首歌？", "Delete this song?"), isPresented: Binding(get: { dialogs.deleting != nil }, set: { if !$0 { dialogs.deleting = nil } }), presenting: dialogs.deleting) { s in
                Button(tr("删除", "Delete"), role: .destructive) { library.delete([s.id]) }
                Button(tr("取消", "Cancel"), role: .cancel) {}
            } message: { Text($0.track.title + "\n" + tr("文件会从手机上永久删除。", "The file is permanently removed from this phone.")) }
            .sheet(item: $dialogs.editing) { EditView(song: $0) }
            .environmentObject(dialogs)
    }
}

@MainActor struct SongMenu: View {
    private let track: Track
    // Handed over, not taken from the environment: a menu is shown outside the screen it belongs to.
    private let player: Player, library: Library, downloads: Downloads, dialogs: SongDialogs
    private let searchFor: (String) -> Void
    private let play: (() -> Void)?
    private let list: UUID?, place: Int?, task: DownloadItem?
    private let song: Song?, favourite: Bool, waiting: Bool, lists: [Playlist], now: Int

    /// `list` is the playlist the song is shown in, `place` its place in the queue, `task` its download.
    init(_ track: Track, player: Player, library: Library, downloads: Downloads, dialogs: SongDialogs, searchFor: @escaping (String) -> Void,
         play: (() -> Void)? = nil, list: UUID? = nil, place: Int? = nil, task: DownloadItem? = nil) {
        self.track = track; self.player = player; self.library = library; self.downloads = downloads; self.dialogs = dialogs
        self.searchFor = searchFor; self.play = play; self.list = list; self.place = place; self.task = task
        song = library.song(track.id)
        favourite = library.favourites.contains(track.id)
        waiting = downloads.items.contains { $0.id == track.id && $0.isOpen }
        lists = library.playlists
        now = player.index
    }

    var body: some View {
        if let task { Section { download(task) } }
        Section { playing }
        Section { keeping }
        Section { finding }
        if let song {
            Section {
                Button { dialogs.editing = song } label: { Label(tr("编辑歌名", "Edit title"), systemImage: "pencil") }
                Button(role: .destructive) { dialogs.deleting = song } label: { Label(tr("删除", "Delete"), systemImage: "trash") }
            }
        }
    }

    @ViewBuilder private func download(_ task: DownloadItem) -> some View {
        if case .failed = task.state { Button { downloads.add([track]) } label: { Label(tr("重试", "Retry"), systemImage: "arrow.clockwise") } }
        Button(role: .destructive) { downloads.cancel(track.id) } label: {
            if task.isOpen { Label(tr("取消下载", "Cancel download"), systemImage: "xmark") } else { Label(tr("从列表移除", "Remove from list"), systemImage: "xmark") }
        }
    }

    @ViewBuilder private var playing: some View {
        if let play { Button(action: play) { Label(tr("播放", "Play now"), systemImage: "play") } }
        if let place {
            if place != now, place != now + 1 {
                Button { player.move(from: IndexSet(integer: place), to: player.index + 1) } label: { Label(tr("下一首播放", "Play next"), systemImage: "text.insert") }
            }
            Button(role: .destructive) { player.remove(at: IndexSet(integer: place)) } label: { Label(tr("移出队列", "Remove from queue"), systemImage: "minus.circle") }
        } else {
            Button { player.playNext(track) } label: { Label(tr("下一首播放", "Play next"), systemImage: "text.insert") }
            Button { player.append(track) } label: { Label(tr("加入队列", "Add to queue"), systemImage: "text.append") }
        }
    }

    @ViewBuilder private var keeping: some View {
        if let song {
            Button { library.toggleFavourite(song.id) } label: {
                Label(favourite ? tr("取消收藏", "Unfavourite") : tr("收藏", "Favourite"), systemImage: favourite ? "heart.slash" : "heart")
            }
            Menu {
                ForEach(lists) { p in Button(p.name) { library.add(song.id, to: p.id) } }
                Button { dialogs.newPlaylist(with: [song.id]) } label: { Label(tr("新建歌单", "New playlist"), systemImage: "plus") }
            } label: { Label(tr("加入歌单", "Add to playlist"), systemImage: "music.note.list") }
            if let list { Button { library.remove(song.id, from: list) } label: { Label(tr("从歌单移除", "Remove from playlist"), systemImage: "minus.circle") } }
        } else if !waiting, task == nil {
            Button { downloads.add([track]) } label: { Label(tr("下载", "Download"), systemImage: "arrow.down.circle") }
        }
    }

    @ViewBuilder private var finding: some View {
        let artist = artistName(track)
        if !artist.isEmpty { Button { searchFor(artist) } label: { Label(tr("搜索「\(artist)」", "Search for “\(artist)”"), systemImage: "magnifyingglass") } }
        if let song, let file = library.file(song.id) { ShareLink(item: file) { Label(tr("分享文件", "Share file"), systemImage: "square.and.arrow.up") } }
        ShareLink(item: track.page) { Label(tr("分享链接", "Share link"), systemImage: song == nil ? "square.and.arrow.up" : "link.badge.plus") }
        Button { UIPasteboard.general.string = track.page.absoluteString } label: { Label(tr("复制链接", "Copy link"), systemImage: "link") }
        Link(destination: track.page) { Label(tr("打开网页", "Open the page"), systemImage: "safari") }
    }
}

/// Who to look for to find more like this song: a singer the app knows, else the channel without what YouTube adds to its name.
func artistName(_ t: Track) -> String {
    singerOf(t.title, t.artist) ?? t.artist.replacingOccurrences(of: " - Topic", with: "").trimmingCharacters(in: .whitespaces)
}

private struct SongMenuModifier: ViewModifier {
    let track: Track?
    let play: (() -> Void)?
    let place: Int?
    let task: DownloadItem?
    let corner: CGFloat
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: Downloads
    @EnvironmentObject private var dialogs: SongDialogs
    @Environment(\.searchFor) private var searchFor

    func body(content: Content) -> some View {
        content.contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: corner)).contextMenu {
            if let track { SongMenu(track, player: player, library: library, downloads: downloads, dialogs: dialogs, searchFor: searchFor, play: play, place: place, task: task) }
        }
    }
}

extension View {
    /// The song's menu on a long press; nothing without a song.
    func songMenu(_ track: Track?, play: (() -> Void)? = nil, place: Int? = nil, task: DownloadItem? = nil, corner: CGFloat = 16) -> some View {
        modifier(SongMenuModifier(track: track, play: play, place: place, task: task, corner: corner))
    }
    /// What the menus of the songs in here ask.
    func songDialogs() -> some View { modifier(SongDialogsModifier()) }
}
