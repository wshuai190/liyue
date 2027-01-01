import AVFoundation
import Foundation
import YouTubeKit

/// Runs one piece of work at a time, in the order asked for.
actor Gate {
    private var last: Task<Void, Never>?

    func run<T: Sendable>(_ work: @escaping @Sendable () async throws -> T) async throws -> T {
        let before = last
        let task = Task { await before?.value; try Task.checkCancellation(); return try await work() }
        last = Task { _ = try? await task.value }
        return try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
    }
}

/// Fetches the audio of a video into a file, entirely on the device.
public enum Audio {
    private static let chunk = 1_048_576
    /// YouTubeKit shares one script cache between all lookups; parallel ones break each other.
    private static let gate = Gate()
    private static let limit = 300_000_000

    struct Choice { let url: URL; let bytes: Int }

    /// Writes an .m4a file to `target`. `progress` runs from 0 to 1.
    public static func fetch(_ id: String, to target: URL, progress: @escaping @Sendable (Double) -> Void = { _ in }) async throws {
        let choice = try await resolve(id)
        let work = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: work, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: work) }
        let raw = work.appendingPathComponent("raw.m4a")
        FileManager.default.createFile(atPath: raw.path, contents: nil)
        let file = try FileHandle(forWritingTo: raw)
        defer { try? file.close() }
        var at = 0
        while at < choice.bytes {
            try Task.checkCancellation()
            let (data, code) = try await part(choice.url, at, min(at + chunk, choice.bytes) - 1)
            guard code == 206, !data.isEmpty else { throw LiyueError(tr("下载中断（HTTP \(code)）", "The download stopped (HTTP \(code))")) }
            try file.write(contentsOf: data)
            at += data.count
            progress(Double(at) / Double(choice.bytes))
        }
        try await repack(raw, to: work.appendingPathComponent("song.m4a"), then: target)
    }

    /// A usable audio address. YouTube refuses some addresses (HTTP 403) at random: asking again
    /// usually helps, and the low-bitrate stream from another client is the last resort.
    static func resolve(_ id: String) async throws -> Choice {
        var last: Error = LiyueError(tr("没有可播放的音频", "No playable audio"))
        for attempt in 0..<3 {
            try Task.checkCancellation()
            do {
                let streams = try await gate.run { try await YouTube(videoID: id, methods: [.local]).streams }
                let wanted = attempt < 2 ? ["140"] : ["140", "139"]
                for tag in wanted {
                    guard let url = streams.first(where: { itag($0.url) == tag })?.url else { continue }
                    if let bytes = try await size(url) { return Choice(url: url, bytes: bytes) }
                    last = LiyueError(tr("来源拒绝了请求（HTTP 403）", "The source refused the request (HTTP 403)"))
                }
            } catch let e as YouTubeKitError {
                last = LiyueError(text(e))
                if isFinal(e) { throw last }
            } catch is CancellationError { throw CancellationError() } catch { last = error }
        }
        throw last
    }

    private static func itag(_ url: URL) -> String? {
        URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "itag" }?.value
    }

    private static func isFinal(_ e: YouTubeKitError) -> Bool {
        switch e { case .extractError, .regexMatchError, .htmlParseError, .maxRetriesExceeded: return false; default: return true }
    }

    private static func text(_ e: YouTubeKitError) -> String {
        switch e {
        case .videoPrivate: return tr("这是私享视频", "This video is private")
        case .videoAgeRestricted: return tr("来源有年龄限制", "Age-restricted at the source")
        case .videoRegionBlocked: return tr("来源在当前地区不可用", "Not available in your region")
        case .videoUnavailable, .recordingUnavailable: return tr("来源内容已不可用", "No longer available at the source")
        case .membersOnly: return tr("仅频道会员可听", "For channel members only")
        case .liveStreamError: return tr("直播不能播放", "Live streams cannot be played")
        default: return tr("暂时无法解析这首歌，请重试", "Could not read this song, try again")
        }
    }

    private static func request(_ url: URL, _ from: Int, _ to: Int) -> URLRequest {
        var r = URLRequest(url: url); r.setValue("bytes=\(from)-\(to)", forHTTPHeaderField: "Range"); return r
    }

    private static func part(_ url: URL, _ from: Int, _ to: Int) async throws -> (Data, Int) {
        for attempt in 0..<3 {
            do {
                let (d, r) = try await Net.session.data(for: request(url, from, to))
                return (d, (r as? HTTPURLResponse)?.statusCode ?? 0)
            } catch let e as URLError where e.code != .cancelled && attempt < 2 { try await Task.sleep(nanoseconds: 1_000_000_000) }
        }
        return (Data(), 0)
    }

    /// The length of the file, or nil when the address is refused.
    private static func size(_ url: URL) async throws -> Int? {
        let (_, response) = try await Net.session.data(for: request(url, 0, 1))
        guard let r = response as? HTTPURLResponse, r.statusCode == 206,
              let total = r.value(forHTTPHeaderField: "Content-Range")?.split(separator: "/").last.flatMap({ Int($0) }),
              total > 0, total <= limit else { return nil }
        return total
    }

    /// YouTube's audio is a fragmented file whose length AVFoundation reads as twice the real one.
    /// Copying the samples into an ordinary .m4a, without re-encoding, puts that right.
    private static func repack(_ raw: URL, to out: URL, then target: URL) async throws {
        let bad = LiyueError(tr("音频格式无效", "Invalid audio file"))
        guard let export = AVAssetExportSession(asset: AVURLAsset(url: raw), presetName: AVAssetExportPresetPassthrough) else { throw bad }
        export.outputURL = out; export.outputFileType = .m4a
        await export.export()
        guard export.status == .completed else { throw export.error ?? bad }
        try FileManager.default.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
        if FileManager.default.fileExists(atPath: target.path) { try FileManager.default.removeItem(at: target) }
        try FileManager.default.moveItem(at: out, to: target)
    }
}
