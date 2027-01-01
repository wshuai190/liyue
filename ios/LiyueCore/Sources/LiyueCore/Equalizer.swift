import AVFoundation
import EqualizerTap

/// Ten bands from 31 Hz to 16 kHz, each up to 12 dB louder or quieter. The filters run in `EqualizerTap`.
public enum Equalizer {
    public static let bands = (0..<Int(EQ_BANDS)).map { Int(eq_centre(Int32($0))) }
    public static let range: ClosedRange<Float> = -12...12

    /// The same sounds as in the desktop app.
    public enum Preset: String, CaseIterable, Identifiable, Sendable {
        case off, bass, vocal, pop, rock, classical, treble
        public var id: String { rawValue }
        public var label: String {
            switch self {
            case .off: return tr("关闭", "Off")
            case .bass: return tr("重低音", "Bass boost")
            case .vocal: return tr("人声", "Vocal")
            case .pop: return tr("流行", "Pop")
            case .rock: return tr("摇滚", "Rock")
            case .classical: return tr("古典", "Classical")
            case .treble: return tr("高音", "Treble boost")
            }
        }
        public var gains: [Float] {
            switch self {
            case .off: return [0, 0, 0, 0, 0, 0, 0, 0, 0, 0]
            case .bass: return [6, 5, 4, 2, 0, 0, 0, 0, 0, 0]
            case .vocal: return [-2, -2, -1, 1, 3, 4, 3, 2, 0, -1]
            case .pop: return [-1, 1, 3, 3, 1, -1, -1, 0, 1, 2]
            case .rock: return [5, 4, 2, 0, -1, -1, 1, 3, 4, 4]
            case .classical: return [3, 2, 1, 0, 0, 0, -1, -1, 2, 3]
            case .treble: return [0, 0, 0, 0, 0, 1, 2, 4, 5, 6]
            }
        }
    }

    /// Ten gains within the limits, whatever was saved.
    public static func valid(_ gains: [Float]?) -> [Float] {
        guard let gains, gains.count == bands.count, gains.allSatisfy(\.isFinite) else { return Preset.off.gains }
        return gains.map { min(max($0, range.lowerBound), range.upperBound) }
    }

    /// The change in dB that the bands together make to a tone.
    static func response(_ gains: [Float], at hertz: Double, rate: Double = 44100) -> Double { eq_response(gains, hertz, rate) }

    /// Turns everything down by the largest boost, so that loud music does not clip. Neighbouring
    /// bands add up, so this is more than the highest slider.
    static func level(_ gains: [Float]) -> Float {
        guard gains.contains(where: { $0 > 0 }) else { return 0 }
        // Twelve steps per octave from 20 Hz.
        return -Float((0..<120).map { response(gains, at: 20 * pow(2, Double($0) / 12)) }.reduce(0, max))
    }

    /// Applies to the song that is playing and to all later ones.
    public static func use(_ gains: [Float]) { eq_set(valid(gains), level(valid(gains))) }

    /// What makes a player item follow the equalizer; nil when the file has no readable sound track.
    public static func mix(for asset: AVAsset) async -> AVAudioMix? {
        guard let track = try? await asset.loadTracks(withMediaType: .audio).first, let tap = eq_tap() else { return nil }
        let input = AVMutableAudioMixInputParameters(track: track), mix = AVMutableAudioMix()
        input.audioTapProcessor = tap
        mix.inputParameters = [input]
        return mix
    }

    /// Frames of sound that were really changed; only for tests.
    public static var filtered: UInt64 { eq_frames() }
}
