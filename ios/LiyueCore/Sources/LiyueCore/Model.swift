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

/// One song, online or saved. `id` is the YouTube video id.
public struct Track: Identifiable, Hashable, Codable, Sendable {
    public let id: String
    public var title: String
    public var artist: String
    public var seconds: Int

    public init(id: String, title: String, artist: String, seconds: Int) {
        self.id = id; self.title = title; self.artist = artist; self.seconds = seconds
    }
    public var artwork: URL? { URL(string: "https://i.ytimg.com/vi/\(id)/mqdefault.jpg") }
    public var largeArtwork: URL? { URL(string: "https://i.ytimg.com/vi/\(id)/hqdefault.jpg") }
    public var page: URL { URL(string: "https://www.youtube.com/watch?v=\(id)")! }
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
