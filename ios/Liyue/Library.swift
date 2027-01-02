import Foundation
import LiyueCore

/// A song saved on the phone.
struct Song: Identifiable, Codable, Hashable {
    var track: Track
    var file: String
    var added: Date
    var bytes: Int
    var plays = 0
    var lastPlayed: Date?
    var id: String { track.id }
}

struct Playlist: Identifiable, Codable, Hashable {
    var id = UUID()
    var name: String
    var songs: [String] = []
}

enum SortOrder: String, CaseIterable, Identifiable {
    case added, title, artist, length, plays
    var id: String { rawValue }
    var label: String {
        switch self {
        case .added: return tr("最近添加", "Recently added")
        case .title: return tr("歌名", "Title")
        case .artist: return tr("歌手", "Artist")
        case .length: return tr("时长", "Length")
        case .plays: return tr("最常听", "Most played")
        }
    }
}

/// Saved songs, favourites, playlists and search history, kept in one JSON file.
@MainActor final class Library: ObservableObject {
    private struct Saved: Codable {
        var songs: [Song] = [], favourites: Set<String> = [], playlists: [Playlist] = [], searches: [String] = []
        var heard: [String: Date] = [:]
    }

    @Published private var data = Saved()
    @Published var problem: String?

    var songs: [Song] { data.songs }
    var favourites: Set<String> { data.favourites }
    var playlists: [Playlist] { data.playlists }
    var searches: [String] { data.searches }
    /// Songs the radio played in the last 30 days.
    var heard: Set<String> { Set(data.heard.filter { $0.value > Date().addingTimeInterval(-30 * 86400) }.keys) }

    static let folder = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("Music", isDirectory: true)
    private static let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    static let plays = support.appendingPathComponent("plays.jsonl")
    private let store = Library.support.appendingPathComponent("library.json")

    init() {
        let files = FileManager.default
        try? files.createDirectory(at: Self.folder, withIntermediateDirectories: true)
        try? files.createDirectory(at: store.deletingLastPathComponent(), withIntermediateDirectories: true)
        guard let raw = try? Data(contentsOf: store) else { return }
        do { data = try JSONDecoder().decode(Saved.self, from: raw) } catch {
            // Keep the unreadable file aside instead of overwriting it.
            let aside = store.appendingPathExtension("broken")
            try? files.removeItem(at: aside); try? files.moveItem(at: store, to: aside)
            problem = tr("曲库记录无法读取，已另存一份", "The library file could not be read; a copy was kept")
        }
        // Files can be removed in the Files app.
        data.songs.removeAll { !files.fileExists(atPath: Self.folder.appendingPathComponent($0.file).path) }
    }

    private func save() {
        do { try JSONEncoder().encode(data).write(to: store, options: .atomic) } catch {
            problem = tr("保存曲库记录失败：", "Could not save the library: ") + error.localizedDescription
        }
    }

    func song(_ id: String) -> Song? { data.songs.first { $0.id == id } }
    func file(_ id: String) -> URL? { song(id).map { Self.folder.appendingPathComponent($0.file) } }

    static func fileName(_ t: Track) -> String {
        let bad = CharacterSet(charactersIn: "/\\:*?\"<>|").union(.controlCharacters).union(.newlines)
        let name = t.title.components(separatedBy: bad).joined(separator: " ").trimmingCharacters(in: CharacterSet(charactersIn: ". "))
        // File names are limited to 255 bytes; a Chinese character takes three.
        return String(name.prefix(60)) + " [\(t.id)].m4a"
    }

    /// Moves a finished file into the library.
    func add(_ track: Track, from temporary: URL) throws {
        let name = Self.fileName(track), target = Self.folder.appendingPathComponent(name)
        if FileManager.default.fileExists(atPath: target.path) { try FileManager.default.removeItem(at: target) }
        try FileManager.default.moveItem(at: temporary, to: target)
        let bytes = (try FileManager.default.attributesOfItem(atPath: target.path)[.size] as? Int) ?? 0
        data.songs.removeAll { $0.id == track.id }
        data.songs.insert(Song(track: track, file: name, added: Date(), bytes: bytes), at: 0)
        save()
    }

    func delete(_ ids: Set<String>) {
        for id in ids {
            guard let url = file(id) else { continue }
            do { try FileManager.default.removeItem(at: url) } catch {
                if FileManager.default.fileExists(atPath: url.path) { problem = error.localizedDescription; continue }
            }
            data.songs.removeAll { $0.id == id }
            data.favourites.remove(id)
            for i in data.playlists.indices { data.playlists[i].songs.removeAll { $0 == id } }
        }
        save()
    }

    func rename(_ id: String, title: String, artist: String) {
        guard let i = data.songs.firstIndex(where: { $0.id == id }), !title.isEmpty else { return }
        data.songs[i].track.title = title; data.songs[i].track.artist = artist
        save()
    }

    func toggleFavourite(_ id: String) {
        if data.favourites.remove(id) == nil { data.favourites.insert(id) }
        save()
    }

    func played(_ id: String, radio: Bool) {
        if let i = data.songs.firstIndex(where: { $0.id == id }) { data.songs[i].plays += 1; data.songs[i].lastPlayed = Date() }
        if radio { data.heard[id] = Date() }
        data.heard = data.heard.filter { $0.value > Date().addingTimeInterval(-30 * 86400) }
        save()
    }

    func searched(_ text: String) {
        // A link says nothing to somebody who reads it here later.
        guard !text.contains("://"), !text.hasPrefix("spotify:") else { return }
        data.searches.removeAll { $0 == text }
        data.searches = Array(([text] + data.searches).prefix(20))
        save()
    }
    func clearSearches() { data.searches = []; save() }

    func createPlaylist(_ name: String, with ids: [String] = []) { data.playlists.append(Playlist(name: name, songs: ids)); save() }
    func deletePlaylist(_ id: UUID) { data.playlists.removeAll { $0.id == id }; save() }
    func add(_ song: String, to list: UUID) {
        guard let i = data.playlists.firstIndex(where: { $0.id == list }), !data.playlists[i].songs.contains(song) else { return }
        data.playlists[i].songs.append(song); save()
    }
    func remove(_ song: String, from list: UUID) {
        guard let i = data.playlists.firstIndex(where: { $0.id == list }) else { return }
        data.playlists[i].songs.removeAll { $0 == song }; save()
    }

    func sorted(_ order: SortOrder) -> [Song] {
        switch order {
        case .added: return songs.sorted { $0.added > $1.added }
        case .title: return songs.sorted { $0.track.title.localizedStandardCompare($1.track.title) == .orderedAscending }
        case .artist: return songs.sorted { $0.track.artist.localizedStandardCompare($1.track.artist) == .orderedAscending }
        case .length: return songs.sorted { $0.track.seconds > $1.track.seconds }
        case .plays: return songs.sorted { $0.plays > $1.plays }
        }
    }

    /// Shows and singers with at least two songs, for the filter row.
    var groups: [String] {
        var count: [String: Int] = [:]
        for s in songs {
            if let w = workOf(s.track.title) { count[w, default: 0] += 1 }
            if let n = singerOf(s.track.title, s.track.artist) { count[n, default: 0] += 1 }
        }
        return count.filter { $0.value > 1 }.sorted { ($1.value, $0.key) < ($0.value, $1.key) }.prefix(12).map(\.key)
    }
}
