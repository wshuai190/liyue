#if DEBUG
import AVFoundation
import Foundation
import LiyueCore

/// Temporary: how long the ways to start and filter a song take.
@MainActor enum Measure {
    static var lines: [String] = []
    static func tone(_ hz: Double, _ s: Double) throws -> URL {
        let u = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".m4a")
        let out = try AVAudioFile(forWriting: u, settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44100, AVNumberOfChannelsKey: 1])
        let b = AVAudioPCMBuffer(pcmFormat: out.processingFormat, frameCapacity: AVAudioFrameCount(44100 * s))!; b.frameLength = b.frameCapacity
        for i in 0..<Int(b.frameLength) { b.floatChannelData![0][i] = Float(sin(Double(i) * hz * 2 * .pi / 44100)) * 0.1 }
        try out.write(from: b); return u
    }
    /// Seconds until the player has gone on past `from`, and the longest stand-still within `watch` seconds.
    static func moves(_ av: AVPlayer, past from: Double, watch: Double) async -> String {
        let start = Date(); var first: Double?, last = av.currentTime().seconds, at = Date(), stall = 0.0
        let frames = Equalizer.filtered; var ran: Double?
        while Date().timeIntervalSince(start) < watch || (first == nil && Date().timeIntervalSince(start) < 40) {
            let now = av.currentTime().seconds
            if now != last { stall = max(stall, Date().timeIntervalSince(at)); last = now; at = Date() }
            if first == nil, now > from + 0.05 { first = Date().timeIntervalSince(start) }
            if ran == nil, Equalizer.filtered > frames { ran = Date().timeIntervalSince(start) }
            try? await Task.sleep(nanoseconds: 5_000_000)
        }
        stall = max(stall, Date().timeIntervalSince(at))
        return String(format: "moved on after %.2f, longest stall %.2f, filters after %.2f, at %.2f", first ?? -1, stall, ran ?? -1, last)
    }
    static func run(_ rounds: Int) async -> String {
        do {
            #if os(iOS)
            var t = Date()
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default); try AVAudioSession.sharedInstance().setActive(true)
            lines.append(String(format: "session %.2f", Date().timeIntervalSince(t)))
            #endif
            let av = AVPlayer(); av.automaticallyWaitsToMinimizeStalling = false
            #if os(macOS)
            av.isMuted = true
            #endif
            let rock = Equalizer.Preset.rock.gains, off = Equalizer.Preset.off.gains
            for n in 0..<rounds {
                let file = try tone(300, 30)
                func item(_ tap: Bool) async -> AVPlayerItem { let a = AVURLAsset(url: file), i = AVPlayerItem(asset: a); i.audioTimePitchAlgorithm = .timeDomain; if tap { i.audioMix = await Equalizer.mix(for: a) }; return i }
                Equalizer.use(off)
                let plain = await item(false); av.replaceCurrentItem(with: plain); av.playImmediately(atRate: 1)
                lines.append("\(n) start plain: " + (await moves(av, past: 0, watch: 3)))
                Equalizer.use(rock)
                let live = av.currentTime().seconds; plain.audioMix = await Equalizer.mix(for: plain.asset)
                lines.append("\(n) added live: " + (await moves(av, past: live, watch: 5)))
                let again = await item(false); av.replaceCurrentItem(with: again); av.playImmediately(atRate: 1)
                _ = await moves(av, past: 0, watch: 2)
                let here = av.currentTime(), next = await item(true)
                av.replaceCurrentItem(with: next); await av.seek(to: here, toleranceBefore: .zero, toleranceAfter: .zero); av.playImmediately(atRate: 1)
                lines.append("\(n) reloaded: " + (await moves(av, past: here.seconds, watch: 4)))
                let filtered = await item(true); av.replaceCurrentItem(with: filtered); av.playImmediately(atRate: 1)
                lines.append("\(n) start filtered: " + (await moves(av, past: 0, watch: 3)))
                av.pause()
            }
        } catch { lines.append("\(error)") }
        return lines.joined(separator: "\n")
    }
}
#endif
