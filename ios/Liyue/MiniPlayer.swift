import LiyueCore
import SwiftUI

/// Where the small player is: a bar above the tabs, or a round cover at a side of the page.
struct MiniPlace: Equatable {
    var aside = false, right = true
    /// 0 is the top of the page, 1 its bottom.
    var height = 1.0

    static let keys = ["miniAside", "miniRight", "miniHeight"]
    static var saved: MiniPlace {
        let d = UserDefaults.standard
        guard d.object(forKey: keys[0]) != nil else { return MiniPlace() }
        let height = d.double(forKey: keys[2])
        return MiniPlace(aside: d.bool(forKey: keys[0]), right: d.bool(forKey: keys[1]), height: height.isFinite ? min(1, max(0, height)) : 1)
    }
    func save() {
        let d = UserDefaults.standard
        d.set(aside, forKey: Self.keys[0]); d.set(right, forKey: Self.keys[1]); d.set(height, forKey: Self.keys[2])
    }

    static let size: CGFloat = 58
    private static let margin: CGFloat = 12
    private static func rows(_ page: CGSize) -> ClosedRange<CGFloat> {
        let top = margin + size / 2
        return top...max(top, page.height - margin - size / 2)
    }
    func center(in page: CGSize) -> CGPoint {
        let rows = Self.rows(page), side = Self.margin + Self.size / 2
        return CGPoint(x: right ? page.width - side : side, y: rows.lowerBound + (rows.upperBound - rows.lowerBound) * height)
    }
    /// At the side nearest to `point`, as high as that.
    mutating func settle(at point: CGPoint, in page: CGSize) {
        let rows = Self.rows(page), span = rows.upperBound - rows.lowerBound
        right = point.x > page.width / 2
        height = span > 0 ? Double(min(1, max(0, (point.y - rows.lowerBound) / span))) : 1
    }
}

/// The bar. Swiped to a side it makes room and becomes a `Bubble`; swiped up it opens the player.
struct MiniPlayer: View {
    let open: () -> Void
    let aside: (_ right: Bool) -> Void
    @EnvironmentObject private var player: Player
    @State private var moved: CGFloat = 0

    var body: some View {
        let gone = min(1, abs(moved) / 260)
        HStack(spacing: 12) {
            Button(action: open) {
                HStack(spacing: 12) {
                    Artwork(url: player.current?.artwork, size: 42)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(player.current?.title ?? tr("正在找歌…", "Finding songs…")).font(.subheadline.weight(.semibold)).lineLimit(1)
                        Text(player.loading.map { $0 > 0 ? tr("加载中 \(Int($0 * 100))%", "Loading \(Int($0 * 100))%") : tr("正在找音源…", "Finding the audio…") } ?? player.current?.artist ?? "")
                            .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }.contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityIdentifier("mini")
                .accessibilityAction(named: tr("缩到屏幕边上", "Move aside")) { aside(true) }
            Button { player.toggle() } label: { Image(systemName: player.isPlaying ? "pause.fill" : "play.fill").font(.title3).frame(width: 40, height: 44) }
                .accessibilityLabel(player.isPlaying ? tr("暂停", "Pause") : tr("播放", "Play")).accessibilityIdentifier("toggle")
            Button { player.next() } label: { Image(systemName: "forward.end.fill").frame(width: 36, height: 44) }.accessibilityLabel(tr("下一首", "Next"))
        }
        .foregroundStyle(.primary).padding(.horizontal, 12).padding(.vertical, 6)
        .overlay(alignment: .bottomLeading) { PlayLine(time: player.time, duration: player.duration).padding(.horizontal, 20).allowsHitTesting(false) }
        .background(Color.card, in: RoundedRectangle(cornerRadius: 22))
        .songMenu(player.current, corner: 22)
        .scaleEffect(1 - gone * 0.3, anchor: moved > 0 ? .trailing : .leading).opacity(1 - Double(gone) * 0.6).offset(x: moved)
        .padding(.horizontal, 16)
        .highPriorityGesture(DragGesture(minimumDistance: 14, coordinateSpace: .global)
            .onChanged { v in if moved != 0 || abs(v.translation.width) > abs(v.translation.height) { moved = v.translation.width } }
            .onEnded { v in
                let x = v.translation.width, y = v.translation.height
                if moved != 0, abs(x) > 90 || abs(x) > 30 && abs(v.predictedEndTranslation.width) > 220 { aside(x > 0); return }
                if y < -40, abs(y) > abs(x) { open() }
                withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { moved = 0 }
            })
    }
}

/// The player out of the way. It goes wherever it is dragged and stays at the nearest side; a tap brings the bar back.
struct Bubble: View {
    @Binding var place: MiniPlace
    let open: () -> Void
    @EnvironmentObject private var player: Player
    @State private var moved = CGSize.zero
    @State private var shown = false

    var body: some View {
        GeometryReader { page in
            let center = place.center(in: page.size)
            Button { withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { place.aside = false } } label: { cover }
                .buttonStyle(.plain).accessibilityIdentifier("bubble")
                .accessibilityLabel(tr("小播放器：", "Mini player: ") + (player.current?.title ?? tr("正在找歌…", "Finding songs…")))
                .accessibilityValue(player.isPlaying ? tr("正在播放", "Playing") : tr("已暂停", "Paused"))
                .accessibilityHint(tr("恢复成一条", "Brings the bar back"))
                .accessibilityAction(named: player.isPlaying ? tr("暂停", "Pause") : tr("播放", "Play")) { player.toggle() }
                .accessibilityAction(named: tr("下一首", "Next")) { player.next() }
                .accessibilityAction(named: tr("打开播放器", "Open the player"), open)
                .scaleEffect(shown ? 1 : 0.4)
                // In the screen's coordinates, because its own move with it.
                .highPriorityGesture(DragGesture(minimumDistance: 6, coordinateSpace: .global)
                    .onChanged { moved = $0.translation }
                    .onEnded { v in
                        withAnimation(.spring(response: 0.35, dampingFraction: 0.75)) {
                            place.settle(at: CGPoint(x: center.x + v.translation.width, y: center.y + v.translation.height), in: page.size)
                            moved = .zero
                        }
                    })
                .position(x: center.x + moved.width, y: center.y + moved.height)
        }.onAppear { withAnimation(.spring(response: 0.35, dampingFraction: 0.7)) { shown = true } }
    }

    private var cover: some View {
        Artwork(url: player.current?.artwork, size: MiniPlace.size - 8).clipShape(Circle())
            .overlay {
                if player.loading != nil { Circle().fill(.black.opacity(0.5)); ProgressView() }
                else if !player.isPlaying { Circle().fill(.black.opacity(0.5)); Image(systemName: "play.fill").foregroundStyle(.white) }
            }
            .padding(4).background(Color.card, in: Circle()).overlay { PlayRing(time: player.time, duration: player.duration) }
            .shadow(color: .black.opacity(0.5), radius: 8, y: 3).contentShape(Circle())
    }
}

/// The parts that move with the song; nothing else has to be drawn again for them.
@MainActor private func played(_ time: PlayTime, _ duration: Double) -> CGFloat { duration > 0 ? CGFloat(min(1, max(0, time.position / duration))) : 0 }

private struct PlayLine: View {
    @ObservedObject var time: PlayTime
    let duration: Double
    var body: some View {
        GeometryReader { g in
            Capsule().fill(Color.accent).frame(width: g.size.width * played(time, duration), height: 2).frame(maxHeight: .infinity, alignment: .bottom)
        }
    }
}

private struct PlayRing: View {
    @ObservedObject var time: PlayTime
    let duration: Double
    var body: some View {
        Circle().trim(from: 0, to: played(time, duration)).stroke(Color.accent, style: StrokeStyle(lineWidth: 3, lineCap: .round)).rotationEffect(.degrees(-90)).padding(1.5)
    }
}
