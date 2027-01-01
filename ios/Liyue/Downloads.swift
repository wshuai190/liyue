import Foundation
import LiyueCore
import UIKit

/// Played songs kept for replay without the network, oldest removed first.
enum AudioCache {
    static let limit = 512_000_000
    static let folder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("Audio", isDirectory: true)
    static func url(_ id: String) -> URL { folder.appendingPathComponent(id + ".m4a") }

    static func cached(_ id: String) -> URL? {
        let file = url(id)
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        // The modification date doubles as "last used".
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
        return file
    }

    private static func files() -> [(url: URL, size: Int, used: Date)] {
        let keys: Set<URLResourceKey> = [.fileSizeKey, .contentModificationDateKey]
        return ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: Array(keys))) ?? []).compactMap { f in
            guard let v = try? f.resourceValues(forKeys: keys) else { return nil }
            return (f, v.fileSize ?? 0, v.contentModificationDate ?? .distantPast)
        }
    }
    static var size: Int { files().reduce(0) { $0 + $1.size } }

    static func trim(keeping ids: Set<String>, to limit: Int = AudioCache.limit) {
        var total = size
        for f in files().sorted(by: { $0.used < $1.used }) where total > limit {
            if ids.contains(f.url.deletingPathExtension().lastPathComponent) { continue }
            try? FileManager.default.removeItem(at: f.url); total -= f.size
        }
    }
}

struct DownloadItem: Identifiable {
    enum State: Equatable { case waiting, running(Double), done, failed(String) }
    let track: Track
    var state: State = .waiting
    var id: String { track.id }
    var isOpen: Bool { switch state { case .waiting, .running: return true; default: return false } }
}

/// Saves songs one after another.
@MainActor final class Downloads: ObservableObject {
    @Published private(set) var items: [DownloadItem] = []
    private let library: Library
    private var worker: Task<Void, Never>?
    private var current: Task<Void, Error>?

    init(library: Library) { self.library = library }

    var openCount: Int { items.filter(\.isOpen).count }
    func state(_ id: String) -> DownloadItem.State? { items.first { $0.id == id }?.state }

    /// Queues songs that are not saved or waiting yet; returns how many were added.
    @discardableResult func add(_ tracks: [Track]) -> Int {
        let new = tracks.filter { t in library.song(t.id) == nil && !items.contains { $0.id == t.id && $0.isOpen } }
        items.removeAll { i in new.contains { $0.id == i.id } }
        items.append(contentsOf: new.map { DownloadItem(track: $0) })
        if worker == nil, !new.isEmpty { worker = Task { await run() } }
        return new.count
    }

    func cancel(_ id: String) {
        guard let i = items.firstIndex(where: { $0.id == id }) else { return }
        if case .running = items[i].state { current?.cancel() }
        items.remove(at: i)
    }
    func cancelAll() { current?.cancel(); items.removeAll(where: \.isOpen) }
    func clearFinished() { items.removeAll { !$0.isOpen } }

    private func set(_ id: String, _ state: DownloadItem.State) {
        if let i = items.firstIndex(where: { $0.id == id }) { items[i].state = state }
    }

    private func run() async {
        // iOS allows a short time to finish after leaving the app; music playing extends it.
        let extra = UIApplication.shared.beginBackgroundTask(expirationHandler: nil)
        defer { worker = nil; UIApplication.shared.endBackgroundTask(extra) }
        while let next = items.first(where: { $0.state == .waiting })?.track {
            set(next.id, .running(0))
            let work = Task { try await save(next) }
            current = work
            do { try await work.value; set(next.id, .done) } catch is CancellationError {} catch {
                set(next.id, .failed(error.localizedDescription))
            }
            current = nil
        }
    }

    private func save(_ track: Track) async throws {
        let temporary = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".m4a")
        defer { try? FileManager.default.removeItem(at: temporary) }
        if let cached = AudioCache.cached(track.id) { try FileManager.default.copyItem(at: cached, to: temporary) } else {
            try await Audio.fetch(track.id, to: temporary) { p in Task { @MainActor [weak self] in self?.progress(track.id, p) } }
        }
        try Task.checkCancellation()
        try library.add(track, from: temporary)
    }

    private func progress(_ id: String, _ p: Double) {
        if case .running = state(id) { set(id, .running(p)) }
    }
}
