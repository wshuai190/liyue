import Foundation
import YouTubeKit

/// The quick way to a video's sound. YouTubeKit asks several of YouTube's players, prefers the one whose
/// addresses need a script of three megabytes worked through first, and fetches the video's page every time.
/// Another of these players gives the same sound without a script, and one page is enough for many songs.
/// It is asked here alone, in YouTubeKit's words; whatever that does not settle is left to YouTubeKit.
enum YouTubeSound {
    /// YouTube wants to see a sign-in. That is respected: the song is looked up elsewhere instead.
    struct Refused: Error {}

    static func isBotCheck(_ text: String) -> Bool { ["confirm you", "not a bot", "sign in to confirm"].contains { text.lowercased().contains($0) } }

    /// The anonymous visitor a video page names. Kept in memory for some hours, never on disk.
    private actor Visitor {
        private var asking: Task<String, Error>?
        private var since = Date.distantPast

        func id(_ video: String) async throws -> String {
            if let asking, since.timeIntervalSinceNow > -4 * 3600 { return try await asking.value }
            let task = Task { try await YouTubeSound.page(video) }
            asking = task; since = Date()
            do { return try await task.value } catch { if asking == task { asking = nil }; throw error }
        }
        func forget() { asking = nil }
        var known: Bool { asking != nil }
    }
    private static let visitor = Visitor()
    static func forget() async { await visitor.forget() }

    /// Fetches what all songs share ahead of the first one: a second less to wait for it.
    static func prepare(_ id: String) {
        Task.detached(priority: .utility) { if await !visitor.known { _ = try? await visitor.id(id) } }
    }

    /// The address of the 128 kbit/s AAC sound; nil when this player has none to give.
    static func quick(_ id: String) async throws -> URL? {
        var r = URLRequest(url: URL(string: "https://www.youtube.com/youtubei/v1/player?prettyPrint=false")!)
        r.httpMethod = "POST"
        for (name, value) in ["Content-Type": "application/json", "accept-language": "en-US,en", "Origin": "https://www.youtube.com",
                              "X-Goog-Visitor-Id": try await visitor.id(id), "X-Youtube-Client-Version": "1.02", "X-Youtube-Client-Name": "101",
                              "User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"] {
            r.setValue(value, forHTTPHeaderField: name)
        }
        r.httpBody = try JSONSerialization.data(withJSONObject: [
            "context": ["client": ["clientName": "VISIONOS", "clientVersion": "1.02", "deviceMake": "Apple", "deviceModel": "RealityDevice17,1",
                                   "osName": "visionOS", "osVersion": "26.5.23O471"]],
            "videoId": id, "contentCheckOk": true, "racyCheckOk": true,
            "playbackContext": ["contentPlaybackContext": ["html5Preference": "HTML5_PREF_WANTS"]],
        ] as [String: Any])
        return try parse(try await ask(r), for: id)
    }

    static func parse(_ data: Data, for id: String) throws -> URL? {
        struct Answer: Decodable {
            struct Status: Decodable { let reason: String? }
            struct Streams: Decodable { let adaptiveFormats: [Format]? }
            struct Format: Decodable { let itag: Int; let url: String?; let audioTrack: Name?; let drmFamilies: [String]? }
            struct Name: Decodable { let displayName: String? }
            struct Details: Decodable { let videoId: String? }
            let playabilityStatus: Status?, streamingData: Streams?, videoDetails: Details?
        }
        let answer = try JSONDecoder().decode(Answer.self, from: data)
        if let reason = answer.playabilityStatus?.reason, isBotCheck(reason) { throw Refused() }
        guard answer.videoDetails?.videoId == id else { return nil }
        return answer.streamingData?.adaptiveFormats?.first {
            // Dubbed sound comes with the name of its language.
            $0.itag == 140 && ($0.drmFamilies ?? []).isEmpty && $0.audioTrack?.displayName?.lowercased().hasSuffix("original") != false
        }?.url.flatMap { URL(string: $0) }.flatMap { $0.scheme == "https" ? $0 : nil }
    }

    private static func page(_ id: String) async throws -> String {
        var r = URLRequest(url: URL(string: "https://www.youtube.com/watch?v=\(id)")!)
        r.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent"); r.setValue("en-US,en", forHTTPHeaderField: "accept-language")
        let html = String(decoding: try await ask(r), as: UTF8.self)
        guard let found = visitorID(in: html) else { throw LiyueError(tr("暂时无法解析这首歌，请重试", "Could not read this song, try again")) }
        return found
    }

    static func visitorID(in html: String) -> String? {
        Rx("\"(?:VISITOR_DATA|visitorData)\":\"([^\"\\\\]{10,2000})\"").first(in: html)?.groups[1]
    }

    /// Through the system's shared session, as YouTubeKit does, but without cookies.
    private static func ask(_ request: URLRequest) async throws -> Data {
        var r = request
        r.httpShouldHandleCookies = false; r.timeoutInterval = 15; r.cachePolicy = .reloadIgnoringLocalCacheData
        let (data, response) = try await URLSession.shared.data(for: r)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard code == 200 else { throw LiyueError("HTTP \(code)") }
        return data
    }

    /// YouTubeKit shares one script cache between all lookups; parallel ones break each other.
    private static let gate = Gate()

    /// The thorough way, for what the quick one cannot do. YouTube serves nothing before the advertisements
    /// in front of a video are over, and an address that is asked too early stays closed.
    static func thorough(_ id: String, tag: String) async throws -> URL? {
        do {
            let streams = try await gate.run { try await YouTube(videoID: id, methods: [.local]).streams }
            let found = streams.first { s in
                URLComponents(url: s.url, resolvingAgainstBaseURL: false)?.queryItems?.contains { $0.name == "itag" && $0.value == tag } == true
            }
            try await found?.waitUntilAvailable()
            return found?.url
        } catch let e as YouTubeKitError { throw Failure(text: text(e), isFinal: isFinal(e)) }
    }

    struct Failure: Error { let text: String; let isFinal: Bool }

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
}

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
