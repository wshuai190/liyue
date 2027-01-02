import LiyueCore
import SwiftUI

/// What was listened to, and how much. Everything comes from the history on this phone.
struct StatsView: View {
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @Environment(\.searchFor) private var searchFor
    @State private var period = StatsPeriod.week
    @State private var plays: [Play]?
    /// The former page stays until the next one is ready.
    @State private var stats: Stats?

    var body: some View {
        NavigationStack {
            ScrollView {
                if let plays, let stats {
                    if plays.contains(where: \.heard) { page(stats) } else {
                        EmptyNote(icon: "chart.bar.fill", title: tr("还没有足够的数据", "Not enough data yet"),
                                  text: tr("听满 30 秒或听完一首歌，就会记到这里。", "A song counts once you hear 30 seconds of it or finish it."))
                    }
                } else { ProgressView().padding(60) }
            }
            .frame(maxWidth: .infinity).background(Color.base.ignoresSafeArea())
            .navigationTitle(tr("听歌回顾", "Listening stats")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(tr("完成", "Done")) { dismiss() }.accessibilityIdentifier("done") } }
        }
        .songDialogs().environment(\.searchFor) { text in dismiss(); searchFor(text) }
        .task(id: period) { await update() }
    }

    private func update() async {
        if plays == nil { plays = await player.history.load() + [player.listening].compactMap { $0 } }
        let all = plays ?? [], saved = library.songs.map(\.track), chosen = period
        let made = await Task.detached(priority: .userInitiated) { Stats(all, chosen, library: saved) }.value
        if !Task.isCancelled { stats = made }
    }

    private func page(_ s: Stats) -> some View {
        // Not lazy: there the rows of the two lists, both numbered from 0, are taken for each other.
        VStack(alignment: .leading, spacing: 10) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack { ForEach(StatsPeriod.allCases) { p in Chip(text: p.label, selected: p == period) { period = p }.accessibilityIdentifier("period-\(p.rawValue)") } }.padding(1)
            }
            HStack(spacing: 10) {
                number(tr("听歌时长", "Listening time"), span(s.seconds), "time")
                number(tr("播放次数", "Plays"), "\(s.plays)", "plays")
            }
            HStack(spacing: 10) {
                number(tr("听过的歌", "Different songs"), "\(s.songs)", "songs")
                number(tr("连续听歌", "Current streak"), tr("\(s.streak) 天", s.streak == 1 ? "1 day" : "\(s.streak) days"), "streak")
            }
            if s.plays == 0 { Text(tr("这段时间还没有完整的播放记录。", "No full plays in this period yet.")).font(.subheadline).foregroundStyle(.secondary).padding(.top, 12) }
            songs(s.topSongs)
            artists(s.topArtists)
            Text(tr("听满 30 秒或听完才算一次播放。记录只保存在这台手机上，最多保留最近 \(PlayHistory.limit) 次。",
                    "A play counts after 30 seconds or when the song ends. The history stays on this phone and keeps the latest \(String(PlayHistory.limit)) plays."))
                .font(.caption).foregroundStyle(.secondary).padding(.top, 12)
        }.padding(.horizontal, 16).padding(.vertical, 12)
    }

    private func number(_ label: String, _ value: String, _ id: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.caption).foregroundStyle(.secondary)
            Text(value).font(.title2.bold()).minimumScaleFactor(0.6).accessibilityIdentifier("stat-\(id)")
        }.lineLimit(1).padding(16).frame(maxWidth: .infinity, alignment: .leading).background(Color.card, in: RoundedRectangle(cornerRadius: 20))
    }

    @ViewBuilder private func songs(_ top: [Stats.Song]) -> some View {
        if !top.isEmpty {
            Text(tr("最常听的歌", "Top songs")).font(.headline).padding(.top, 12)
            ForEach(Array(top.enumerated()), id: \.offset) { i, s in
                HStack(spacing: 8) {
                    rank(i)
                    TrackRow(track: s.track, detail: [s.track.artist, times(s), span(s.seconds)].filter { !$0.isEmpty }.joined(separator: " · ")) { player.play(top.map(\.track), at: i) }
                }
            }
        }
    }
    /// The ranking goes by finished plays, so that is the number shown.
    private func times(_ s: Stats.Song) -> String {
        s.finished > 0 ? tr("听完 \(s.finished) 次", s.finished == 1 ? "finished once" : "finished \(s.finished) times") : playsText(s.plays)
    }
    private func playsText(_ n: Int) -> String { tr("播放 \(n) 次", n == 1 ? "1 play" : "\(n) plays") }

    @ViewBuilder private func artists(_ top: [Stats.Artist]) -> some View {
        if !top.isEmpty {
            Text(tr("常听的歌手", "Top artists")).font(.headline).padding(.top, 12)
            ForEach(Array(top.enumerated()), id: \.offset) { i, a in
                HStack(spacing: 8) {
                    rank(i)
                    Text(a.name).font(.subheadline.weight(.semibold)).lineLimit(1).accessibilityIdentifier("artist-\(i)")
                    Spacer()
                    Text(playsText(a.plays) + " · " + span(a.seconds)).font(.caption).foregroundStyle(.secondary)
                }.padding(.vertical, 6)
            }
        }
    }
    private func rank(_ i: Int) -> some View { Text("\(i + 1)").font(.subheadline.monospacedDigit()).foregroundStyle(.accent).frame(width: 24) }
}
