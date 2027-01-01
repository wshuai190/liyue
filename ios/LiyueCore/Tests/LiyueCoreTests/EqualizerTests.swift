import AVFoundation
import XCTest
@testable import LiyueCore

final class EqualizerTests: XCTestCase {
    override func tearDown() { Equalizer.use(Equalizer.Preset.off.gains) }

    private func only(_ band: Int, _ db: Float) -> [Float] { (0..<10).map { $0 == band ? db : 0 } }

    /// Plays a tone through a real player tap, without a speaker, and returns the samples of the left channel.
    private func rendered(_ hertz: Double, _ loudness: Float = 0.25, rate: Double = 44100, seconds: Double = 2,
                          channels: AVAudioChannelCount = 2, during: (Int) -> Void = { _ in }) async throws -> [Float] {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".caf")
        defer { try? FileManager.default.removeItem(at: file) }
        let format = try XCTUnwrap(AVAudioFormat(standardFormatWithSampleRate: rate, channels: channels))
        let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(rate * seconds)))
        buffer.frameLength = buffer.frameCapacity
        for c in 0..<Int(channels) { for i in 0..<Int(buffer.frameLength) { buffer.floatChannelData![c][i] = Float(sin(Double(i) * hertz * 2 * .pi / rate)) * loudness } }
        do { try AVAudioFile(forWriting: file, settings: format.settings.merging([AVLinearPCMIsNonInterleaved: false]) { $1 }).write(from: buffer) }

        let asset = AVURLAsset(url: file)
        let tracks = try await asset.loadTracks(withMediaType: .audio)
        let reader = try AVAssetReader(asset: asset)
        let out = AVAssetReaderAudioMixOutput(audioTracks: tracks, audioSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM, AVLinearPCMBitDepthKey: 32, AVLinearPCMIsFloatKey: true, AVLinearPCMIsNonInterleaved: false, AVSampleRateKey: rate,
        ])
        let mix = await Equalizer.mix(for: asset)
        out.audioMix = try XCTUnwrap(mix)
        reader.add(out); XCTAssertTrue(reader.startReading())
        var left: [Float] = []
        while let sample = out.copyNextSampleBuffer(), let block = CMSampleBufferGetDataBuffer(sample) {
            var part = [Float](repeating: 0, count: CMBlockBufferGetDataLength(block) / 4)
            CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: part.count * 4, destination: &part)
            left += stride(from: 0, to: part.count, by: part.count / CMSampleBufferGetNumSamples(sample)).map { part[$0] }
            during(left.count)
        }
        XCTAssertEqual(reader.status, .completed)
        return left
    }
    /// The change of a tone's loudness in dB, once the filters have settled.
    private func change(_ out: [Float], from loudness: Float = 0.25) -> Double { 20 * log10(Double(out.dropFirst(out.count / 2).map(abs).max()! / loudness)) }

    func testEachBandChangesItsOwnTone() async throws {
        for (i, hertz) in Equalizer.bands.enumerated() {
            Equalizer.use(only(i, -12))
            let here = try await rendered(Double(hertz)), there = try await rendered(hertz < 1000 ? 8000 : 62)
            XCTAssertEqual(change(here), -12, accuracy: 0.3, "\(hertz) Hz")
            XCTAssertEqual(change(there), 0, accuracy: 0.3, "\(hertz) Hz")
        }
    }

    func testPresetsSoundAsCalculated() async throws {
        for preset in Equalizer.Preset.allCases {
            Equalizer.use(preset.gains)
            for hertz in [50.0, 700, 9000] {
                let expected = Equalizer.response(preset.gains, at: hertz) + Double(Equalizer.level(preset.gains))
                let out = try await rendered(hertz)
                XCTAssertEqual(change(out), expected, accuracy: 0.3, "\(preset) \(hertz)")
            }
        }
    }

    func testOffLeavesEverySampleAlone() async throws {
        let before = Equalizer.filtered
        let out = try await rendered(440)
        XCTAssertEqual(out.count, 88200)
        XCTAssertEqual(out[1000], Float(sin(1000.0 * 440 * 2 * .pi / 44100)) * 0.25, accuracy: 1e-6)
        XCTAssertEqual(Equalizer.filtered, before)
    }

    func testLoudMusicDoesNotClip() async throws {
        // Side by side, the bands add up to more than the 12 dB of each.
        Equalizer.use([Float](repeating: 12, count: 10))
        for hertz in [45.0, 1000, 1400] {
            let out = try await rendered(hertz, 1)
            XCTAssertLessThan(out.dropFirst(out.count / 2).map(abs).max()!, 1.01)
        }
        for p in Equalizer.Preset.allCases {
            let level = Double(Equalizer.level(p.gains))
            XCTAssertLessThan((20...20000).map { Equalizer.response(p.gains, at: Double($0)) + level }.max()!, 0.05, "\(p)")
        }
        XCTAssertEqual(Equalizer.level(only(3, -12)), 0)
    }

    func testChangingWhileItPlaysDoesNotClick() async throws {
        var changed = false
        // Long, because the reader works ahead of what it hands out.
        let out = try await rendered(200, seconds: 30) { if $0 > 30000, !changed { changed = true; Equalizer.use(self.only(3, -12)) } }
        XCTAssertEqual(change(out), Equalizer.response(only(3, -12), at: 200), accuracy: 0.3)
        // Neighbouring samples of this tone differ by at most 0.0071; a click would show as a jump.
        let steps = zip(out, out.dropFirst()).map { abs($0 - $1) }
        XCTAssertLessThan(steps.max()!, 0.0078)
        XCTAssertEqual(steps.prefix(10000).max()!, 0.0071, accuracy: 0.0002)
    }

    func testOtherSampleRatesStayStable() async throws {
        // The top bands lie above what these files can hold.
        Equalizer.use([Float](repeating: 12, count: 10))
        for rate in [8000.0, 22050, 32000, 48000] {
            let out = try await rendered(500, rate: rate, channels: 1)
            XCTAssertLessThan(out.map(abs).max()!, 0.5, "\(rate)")
            XCTAssertGreaterThan(change(out), -6, "\(rate)")
        }
    }

    func testSavedGainsAreChecked() {
        XCTAssertEqual(Equalizer.bands, [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000])
        XCTAssertEqual(Equalizer.valid(nil), Equalizer.Preset.off.gains)
        XCTAssertEqual(Equalizer.valid([1, 2]), Equalizer.Preset.off.gains)
        XCTAssertEqual(Equalizer.valid([Float](repeating: .nan, count: 10)), Equalizer.Preset.off.gains)
        XCTAssertEqual(Equalizer.valid([20, -20] + [Float](repeating: 1, count: 8)).prefix(3), [12, -12, 1])
        for p in Equalizer.Preset.allCases { XCTAssertEqual(Equalizer.valid(p.gains), p.gains) }
    }
}
