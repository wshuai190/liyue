import LiyueCore
import SwiftUI

struct PlayerView: View {
    private enum Page { case cover, lyrics, queue }
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: Downloads
    @Environment(\.dismiss) private var dismiss
    @Environment(\.searchFor) private var searchFor
    @State private var page = Page.cover
    @State private var moved: CGFloat = 0
    @State private var showEqualizer = false
    /// While the queue is put in another order. A list that is always ready for that takes the long press away from the menus.
    @State private var sorting = false

    var body: some View {
        VStack(spacing: 18) {
            HStack {
                Button { dismiss() } label: { Image(systemName: "chevron.down").frame(width: 44, height: 44) }.accessibilityLabel(tr("收起", "Close")).accessibilityIdentifier("close")
                Spacer()
                Text(player.radio ? tr("随便听听", "Radio") : tr("正在播放", "Now playing")).font(.subheadline).foregroundStyle(.secondary)
                Spacer()
                Color.clear.frame(width: 44, height: 44)
            }.foregroundStyle(.primary)
            Group {
                switch page {
                case .cover: cover
                case .lyrics: LyricsView(time: player.time)
                case .queue: queue
                }
            }.frame(maxWidth: .infinity, maxHeight: .infinity)
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(player.current?.title ?? tr("正在找歌…", "Finding songs…")).font(.title3.bold()).lineLimit(2).accessibilityIdentifier("now")
                    Text(player.current?.artist ?? "").font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer()
                if let t = player.current { save(t) }
            }
            SeekBar(time: player.time)
            HStack {
                button(player.repeatMode == .one ? "repeat.1" : "repeat", tr("循环", "Repeat"), on: player.repeatMode != .off) {
                    player.repeatMode = player.repeatMode == .off ? .all : player.repeatMode == .all ? .one : .off
                }
                Spacer()
                Button { player.previous() } label: { Image(systemName: "backward.end.fill").font(.title) }.accessibilityLabel(tr("上一首", "Previous"))
                Spacer()
                Button { player.toggle() } label: { Image(systemName: player.isPlaying ? "pause.circle.fill" : "play.circle.fill").font(.system(size: 66)) }
                    .accessibilityLabel(player.isPlaying ? tr("暂停", "Pause") : tr("播放", "Play"))
                Spacer()
                Button { player.next() } label: { Image(systemName: "forward.end.fill").font(.title) }.accessibilityLabel(tr("下一首", "Next")).accessibilityIdentifier("next")
                Spacer()
                sleepMenu
            }.foregroundStyle(.primary)
            HStack {
                button("quote.bubble", tr("歌词", "Lyrics"), on: page == .lyrics) { page = page == .lyrics ? .cover : .lyrics }.accessibilityIdentifier("lyrics")
                Spacer()
                button("slider.horizontal.3", tr("均衡器", "Equalizer"), on: player.equalizerOn) { showEqualizer = true }.accessibilityIdentifier("equalizer")
                Spacer()
                Menu {
                    Picker("", selection: $player.speed) { ForEach([0.5, 0.75, 1, 1.25, 1.5, 2] as [Float], id: \.self) { Text("\($0, specifier: "%g")×").tag($0) } }
                } label: { Text("\(player.speed, specifier: "%g")×").font(.headline).frame(height: 44) }.accessibilityLabel(tr("倍速", "Speed"))
                Spacer()
                button("list.bullet", tr("队列", "Queue"), on: page == .queue) { page = page == .queue ? .cover : .queue }.accessibilityIdentifier("queue")
            }.padding(.horizontal, 24)
        }
        .padding(.horizontal, 24).padding(.top, 8)
        .background(LinearGradient(colors: [Color.accent.opacity(0.22), Color.base], startPoint: .top, endPoint: .center).ignoresSafeArea())
        .background(Color.base.ignoresSafeArea())
        .sheet(isPresented: $showEqualizer) { EqualizerView() }
        .songDialogs().environment(\.searchFor) { text in dismiss(); searchFor(text) }
        .alert(tr("提示", "Notice"), isPresented: Binding(get: { player.message != nil }, set: { if !$0 { player.message = nil } })) { Button(tr("好", "OK")) {} } message: { Text(player.message ?? "") }
    }

    /// Swiped to the left it makes way for the next song, to the right for the one before; pulled down it closes the page.
    private var cover: some View {
        GeometryReader { g in
            Artwork(url: player.current?.largeArtwork).frame(maxWidth: 420)
                .onTapGesture { page = .lyrics }.songMenu(player.current, corner: 22)
                .rotationEffect(.degrees(Double(moved / 40))).offset(x: moved)
                .gesture(DragGesture(minimumDistance: 16, coordinateSpace: .global)
                    .onChanged { v in if moved != 0 || abs(v.translation.width) > abs(v.translation.height) { moved = v.translation.width } }
                    .onEnded { v in
                        let x = v.translation.width, y = v.translation.height
                        if moved == 0, y > 100 { dismiss(); return }
                        let far = abs(x) > g.size.width / 4 || abs(x) > 40 && abs(v.predictedEndTranslation.width) > g.size.width * 0.7
                        if far, x > 0 || player.hasNext { turn(next: x < 0, width: g.size.width + 60) }
                        else { withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { moved = 0 } }
                    })
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
    /// The cover leaves on one side and the other song's comes in from the opposite one.
    private func turn(next: Bool, width: CGFloat) {
        withAnimation(.easeIn(duration: 0.16)) { moved = next ? -width : width }
        Task {
            try? await Task.sleep(nanoseconds: 170_000_000)
            if next { player.next() } else { player.previousSong() }
            moved = next ? width : -width
            withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { moved = 0 }
        }
    }

    private func button(_ icon: String, _ name: String, on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: icon).font(.title3).frame(width: 44, height: 44) }
            .foregroundStyle(on ? Color.accent : .secondary).accessibilityLabel(name)
    }

    @ViewBuilder private func save(_ t: Track) -> some View {
        if library.song(t.id) != nil {
            let on = library.favourites.contains(t.id)
            button(on ? "heart.fill" : "heart", on ? tr("取消收藏", "Unfavourite") : tr("收藏", "Favourite"), on: on) { library.toggleFavourite(t.id) }
        } else if case .some(let s) = downloads.state(t.id), s == .waiting || downloads.items.contains(where: { $0.id == t.id && $0.isOpen }) {
            ProgressView().frame(width: 44)
        } else { button("arrow.down.circle", tr("下载", "Download"), on: true) { downloads.add([t]) } }
    }

    private var sleepMenu: some View {
        Menu {
            ForEach([15, 30, 45, 60, 90], id: \.self) { m in Button(tr("\(m) 分钟后", "In \(m) minutes")) { player.sleep(minutes: m) } }
            Button(tr("播完这首", "After this song")) { player.sleepAfterThisSong() }
            if player.sleepAt != nil || player.sleepAfterSong { Button(tr("取消定时", "Turn off"), role: .destructive) { player.sleep(minutes: nil) } }
        } label: { Image(systemName: "moon.zzz").font(.title3).frame(width: 44, height: 44) }
            .foregroundStyle(player.sleepAt != nil || player.sleepAfterSong ? Color.accent : .secondary).accessibilityLabel(tr("睡眠定时", "Sleep timer"))
    }

    private var queue: some View {
        VStack(spacing: 0) {
            HStack {
                Text(tr("\(player.queue.count) 首", player.queue.count == 1 ? "1 song" : "\(player.queue.count) songs")).font(.subheadline).foregroundStyle(.secondary)
                Spacer()
                Button(sorting ? tr("完成", "Done") : tr("编辑", "Edit")) { withAnimation { sorting.toggle() } }.font(.subheadline.weight(.semibold)).accessibilityIdentifier("queue-edit")
            }.frame(height: 32)
            songsQueued
        }.onDisappear { sorting = false }
    }
    private var songsQueued: some View {
        let mode: EditMode = sorting ? .active : .inactive
        let move: ((IndexSet, Int) -> Void)? = sorting ? { player.move(from: $0, to: $1) } : nil
        return List {
            ForEach(Array(player.queue.enumerated()), id: \.offset) { i, t in
                Button { player.jump(to: i) } label: {
                    HStack {
                        Artwork(url: t.artwork, size: 40)
                        VStack(alignment: .leading) { Text(t.title).font(.subheadline).lineLimit(1); Text(t.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                    }.foregroundStyle(i == player.index ? Color.accent : .primary)
                }.listRowBackground(Color.clear).songMenu(sorting ? nil : t, play: { player.jump(to: i) }, place: i, corner: 10)
            }.onMove(perform: move).onDelete(perform: player.remove)
        }.listStyle(.plain).scrollContentBackground(.hidden).environment(\.editMode, Binding<EditMode>.constant(mode)).accessibilityIdentifier("songs-queued")
    }
}

/// Apart from the page, which would otherwise be drawn again four times a second.
private struct SeekBar: View {
    @ObservedObject var time: PlayTime
    @EnvironmentObject private var player: Player
    @State private var dragging: Double?

    var body: some View {
        VStack(spacing: 4) {
            Slider(value: Binding(get: { dragging ?? min(time.position, player.duration) }, set: { dragging = $0 }), in: 0...max(1, player.duration)) { editing in
                if !editing, let d = dragging { player.seek(d); dragging = nil }
            }.disabled(player.loading != nil).accessibilityLabel(tr("播放进度", "Position"))
            HStack {
                Text(clock(dragging ?? time.position)).accessibilityIdentifier("position"); Spacer()
                if let p = player.loading { Text(p > 0 ? tr("加载中 \(Int(p * 100))%", "Loading \(Int(p * 100))%") : tr("正在找音源…", "Finding the audio…")); Spacer() }
                Text(clock(player.duration)).accessibilityIdentifier("duration")
            }.font(.caption.monospacedDigit()).foregroundStyle(.secondary)
        }
    }
}

struct LyricsView: View {
    @ObservedObject var time: PlayTime
    @EnvironmentObject private var player: Player
    var body: some View {
        if let sheet = player.lyrics {
            let now = sheet.line(at: time.position + 0.2)
            ScrollViewReader { scroll in
                ScrollView(showsIndicators: false) {
                    LazyVStack(alignment: .leading, spacing: 18) {
                        ForEach(Array(sheet.lines.enumerated()), id: \.offset) { i, line in
                            VStack(alignment: .leading, spacing: 4) {
                                Text(line.text).font(.title3.weight(i == now ? .bold : .medium))
                                if let t = line.translation, !Language.english { Text(t).font(.subheadline) }
                            }
                            .foregroundStyle(i == now ? Color.accent : sheet.isSynced ? .secondary : .primary)
                            .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
                            .onTapGesture { if let t = line.time { player.seek(t) } }.id(i)
                        }
                        Text(tr("歌词来源：", "Lyrics: ") + (sheet.source == "网易云" ? tr("网易云音乐", "NetEase") : sheet.source)).font(.caption).foregroundStyle(.tertiary)
                    }.padding(.vertical, 60)
                }
                .onChange(of: now) { i in if let i { withAnimation { scroll.scrollTo(i, anchor: .init(x: 0.5, y: 0.35)) } } }
                .onAppear { if let now { scroll.scrollTo(now, anchor: .init(x: 0.5, y: 0.35)) } }
            }
        } else { Text(player.lyricsNote).foregroundStyle(.secondary) }
    }
}
