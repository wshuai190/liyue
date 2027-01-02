#if DEBUG
import AVFoundation
import Foundation
import LiyueCore

/// Two self-made tones for the UI tests, which must not depend on the network. Not in release builds.
enum Demo {
    @MainActor static func fill(_ library: Library) {
        guard ProcessInfo.processInfo.environment["LIYUE_DEMO"] == "1" else { return }
        library.delete(Set(library.songs.map(\.id)))
        try? FileManager.default.removeItem(at: Library.plays)
        for key in ["queue", "equalizer", "bulkWords", "bulkEach"] + MiniPlace.keys { UserDefaults.standard.removeObject(forKey: key) }
        for (i, name) in ["测试音 A", "测试音 B"].enumerated() {
            let file = FileManager.default.temporaryDirectory.appendingPathComponent("tone\(i).m4a")
            try? FileManager.default.removeItem(at: file)
            do {
                try tone(440 * Double(i + 1), to: file)
                try library.add(Track(id: "demo-tone-\(i)", title: name, artist: "里乐", seconds: 12), from: file)
            } catch { library.problem = "\(error)" }
        }
    }

    private static func tone(_ hertz: Double, to file: URL) throws {
        let out = try AVAudioFile(forWriting: file, settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44100, AVNumberOfChannelsKey: 1])
        let n = AVAudioFrameCount(44100 * 12)
        let buffer = AVAudioPCMBuffer(pcmFormat: out.processingFormat, frameCapacity: n)!
        buffer.frameLength = n
        for i in 0..<Int(n) { buffer.floatChannelData![0][i] = Float(sin(Double(i) * hertz * 2 * .pi / 44100)) * 0.2 }
        try out.write(from: buffer)
    }
}
#endif
