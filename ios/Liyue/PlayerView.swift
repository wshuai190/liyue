import LiyueCore
import SwiftUI

struct PlayerView: View {
    private enum Page { case cover, lyrics, queue }
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: Downloads
    @Environment(\.dismiss) private var dismiss
    @State private var page = Page.cover
    @State private var dragging: Double?
    @State private var showEqualizer = false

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
                case .cover: Artwork(url: player.current?.largeArtwork).frame(maxWidth: 420).onTapGesture { page = .lyrics }
                case .lyrics: LyricsView()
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
            VStack(spacing: 4) {
                Slider(value: Binding(get: { dragging ?? min(player.position, player.duration) }, set: { dragging = $0 }), in: 0...max(1, player.duration)) { editing in
                    if !editing, let d = dragging { player.seek(d); dragging = nil }
                }.disabled(player.loading != nil).accessibilityLabel(tr("播放进度", "Position"))
                HStack {
                    Text(clock(dragging ?? player.position)).accessibilityIdentifier("position"); Spacer()
                    if let p = player.loading { Text(p > 0 ? tr("加载中 \(Int(p * 100))%", "Loading \(Int(p * 100))%") : tr("正在找音源…", "Finding the audio…")); Spacer() }
                    Text(clock(player.duration)).accessibilityIdentifier("duration")
                }.font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            }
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
                button("slider.horizontal.3", tr("均衡器", "Equalizer"), on: player.gains != Equalizer.Preset.off.gains) { showEqualizer = true }.accessibilityIdentifier("equalizer")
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
        .alert(tr("提示", "Notice"), isPresented: Binding(get: { player.message != nil }, set: { if !$0 { player.message = nil } })) { Button(tr("好", "OK")) {} } message: { Text(player.message ?? "") }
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
        List {
            ForEach(Array(player.queue.enumerated()), id: \.offset) { i, t in
                Button { player.jump(to: i) } label: {
                    HStack {
                        Artwork(url: t.artwork, size: 40)
                        VStack(alignment: .leading) { Text(t.title).font(.subheadline).lineLimit(1); Text(t.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                    }.foregroundStyle(i == player.index ? Color.accent : .primary)
                }.listRowBackground(Color.clear)
            }.onMove(perform: player.move).onDelete(perform: player.remove)
        }.listStyle(.plain).scrollContentBackground(.hidden).environment(\.editMode, .constant(.active))
    }
}

struct LyricsView: View {
    @EnvironmentObject private var player: Player
    var body: some View {
        if let sheet = player.lyrics {
            let now = sheet.line(at: player.position + 0.2)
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
