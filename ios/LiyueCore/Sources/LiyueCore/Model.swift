import Foundation

/// The interface language. Chinese on Chinese systems, English otherwise, unless the user picked one.
public enum Language {
    public static var english = resolve(choice: UserDefaults.standard.string(forKey: "language") ?? "system",
                                        system: Locale.preferredLanguages.first ?? "en")
    public static func resolve(choice: String, system: String) -> Bool {
        switch choice { case "en": return true; case "zh": return false; default: return !system.lowercased().hasPrefix("zh") }
    }
}

/// `zh` or `en`, by the current interface language.
public func tr(_ zh: String, _ en: String) -> String { Language.english ? en : zh }

/// One song, online or saved. `id` is the YouTube video id, "BV…" for a Bilibili video, or "sc~" and a number for a song on SoundCloud.
/// Songs that a music service only names have an id of that service, see `Catalogues`.
public struct Track: Identifiable, Hashable, Codable, Sendable {
    public let id: String
    public var title: String
    public var artist: String
    public var seconds: Int
    /// Only for the sites where neither follows from the id.
    public var picture: URL?
    public var link: URL?

    public init(id: String, title: String, artist: String, seconds: Int, picture: URL? = nil, link: URL? = nil) {
        self.id = id; self.title = title; self.artist = artist; self.seconds = seconds; self.picture = picture; self.link = link
    }
    public var onBilibili: Bool { id.count == 12 && id.hasPrefix("BV") }
    public var onSoundCloud: Bool { id.hasPrefix("sc~") }
    /// A music service names it, and it has to be found where it plays.
    public var isNamed: Bool { Catalogues.service(id) != nil }
    private var onYouTube: Bool { !onBilibili && !onSoundCloud && !isNamed }
    public var artwork: URL? { onYouTube ? URL(string: "https://i.ytimg.com/vi/\(id)/mqdefault.jpg") : picture }
    public var largeArtwork: URL? { onYouTube ? URL(string: "https://i.ytimg.com/vi/\(id)/hqdefault.jpg") : picture }
    public var page: URL { link ?? URL(string: onBilibili ? "https://www.bilibili.com/video/\(id)" : "https://www.youtube.com/watch?v=\(id)")! }
    /// The site it comes from, where that is not YouTube.
    public var site: String? { onBilibili ? tr("哔哩哔哩", "Bilibili") : onSoundCloud ? "SoundCloud" : Catalogues.service(id) }
}

public struct LiyueError: LocalizedError, Equatable, Sendable {
    public let errorDescription: String?
    public init(_ text: String) { errorDescription = text }
}

/// "3:05", "1:02:03".
public func clock(_ seconds: Double) -> String {
    let s = seconds.isFinite ? max(0, Int(seconds)) : 0
    return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}
