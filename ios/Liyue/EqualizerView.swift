import LiyueCore
import SwiftUI

struct EqualizerView: View {
    @EnvironmentObject private var player: Player
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            ForEach(Equalizer.Preset.allCases) { p in
                                Chip(text: p.label, selected: player.gains == p.gains) { player.gains = p.gains }.accessibilityIdentifier("eq-\(p.rawValue)")
                            }
                        }.padding(.horizontal, 20).padding(.vertical, 1)
                    }.padding(.horizontal, -20).padding(.bottom, 8)
                    ForEach(Equalizer.bands.indices, id: \.self, content: band)
                    EqualizerNote(time: player.time)
                }.padding(.horizontal, 20).padding(.vertical, 12)
            }
            .background(Color.base.ignoresSafeArea())
            .navigationTitle(tr("均衡器", "Equalizer")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(tr("完成", "Done")) { dismiss() }.accessibilityIdentifier("done") } }
        }
    }

    private func band(_ i: Int) -> some View {
        let hertz = Equalizer.bands[i], gain = player.gains[i]
        let name = hertz >= 1000 ? "\(hertz / 1000) kHz" : "\(hertz) Hz", value = gain == 0 ? "0 dB" : String(format: "%+.1f dB", gain)
        return HStack(spacing: 12) {
            Text(verbatim: name).frame(width: 52, alignment: .leading)
            // Half decibels; a slider with steps would draw 49 marks.
            Slider(value: Binding(get: { gain }, set: { player.gains[i] = ($0 * 2).rounded() / 2 }), in: Equalizer.range)
                .accessibilityLabel(name).accessibilityValue(value)
            Text(verbatim: value).frame(width: 62, alignment: .trailing)
        }.font(.caption.monospacedDigit()).foregroundStyle(.secondary)
    }
}

private struct EqualizerNote: View {
    @ObservedObject var time: PlayTime
    var body: some View {
        Text(tr("马上生效，对所有歌曲有效。调高某个频段时，整体音量会相应降低，避免破音。", "Works at once and for every song. Raising a band lowers the overall volume a little, so that loud music does not distort."))
            .font(.caption).foregroundStyle(.secondary).padding(.top, 8).accessibilityIdentifier("eq-note")
            #if DEBUG
            .accessibilityValue("\(String(Equalizer.filtered)) \(String(time.position))")
            #endif
    }
}
