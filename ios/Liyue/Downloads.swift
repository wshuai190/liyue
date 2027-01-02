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

/// The short time iOS grants after leaving the app. It must be handed back when it runs out: iOS
/// then pauses the app and the work goes on later, instead of ending it with everything in the queue.
@MainActor final class ExtraTime {
    private var id = UIBackgroundTaskIdentifier.invalid
    init() { id = UIApplication.shared.beginBackgroundTask { [weak self] in MainActor.assumeIsolated { self?.end() } } }
    func end() {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id); id = .invalid
    }
}

/// A bulk download: the keywords, how far the search for songs is, and which songs it added.
struct BulkRun {
    let words: [String]
    var at = 0
    var searching = true
    var ids = Set<String>()
    var empty: [String] = [], failed: [String] = []
    var error = ""
}

/// Saves songs one after another.
@MainActor final class Downloads: ObservableObject {
    @Published private(set) var items: [DownloadItem] = []
    private let library: Library
    private var worker: Task<Void, Never>?
    private var current: Task<Void, Error>?
    @Published private(set) var bulk: BulkRun?
    private var bulkTask: Task<Void, Never>?

    /// While YouTube refuses the network in use.
    @Published private(set) var youTubeRefuses = false
    /// Songs that failed for it. They are fetched again once it lets a network in.
    private var refused = Set<String>()
    private var listening: NSObjectProtocol?

    init(library: Library) {
        self.library = library
        listening = NotificationCenter.default.addObserver(forName: YouTubeAccess.changed, object: nil, queue: .main) { [weak self] note in
            let now = note.object as? Bool ?? false
            MainActor.assumeIsolated { self?.youTube(refuses: now) }
        }
        Task { youTubeRefuses = await YouTubeAccess.isRefused }
    }

    private func youTube(refuses: Bool) {
        if youTubeRefuses != refuses { youTubeRefuses = refuses }
        guard !refuses, !refused.isEmpty else { return }
        let again = items.filter { if case .failed = $0.state { return refused.contains($0.id) } else { return false } }.map(\.track)
        refused = []
        add(again)
    }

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

    // MARK: Bulk

    /// Searches the keywords in turn and queues the best `each` songs for every one.
    func startBulk(_ words: [String], each: Int) {
        guard !bulkActive, !words.isEmpty else { return }
        let taken = library.songs.map(\.track) + items.filter { $0.isOpen || $0.state == .done }.map(\.track)
        bulk = BulkRun(words: words)
        bulkTask = Task {
            let extra = ExtraTime()
            defer { extra.end() }
            var ids = Set(taken.map(\.id))
            var known = await Task.detached { taken.map { SongID(title: $0.title, artist: $0.artist) } }.value
            for (i, word) in words.enumerated() {
                guard !Task.isCancelled else { return }
                bulk?.at = i
                do {
                    let found = try await Bulk.find(word, limit: each, known: known, ids: ids)
                    guard !Task.isCancelled else { return }
                    if found.isEmpty { bulk?.empty.append(word) }
                    known += found.map { SongID(title: $0.title, artist: $0.artist) }; ids.formUnion(found.map(\.id))
                    add(found); bulk?.ids.formUnion(found.map(\.id))
                } catch {
                    guard !Task.isCancelled else { return }
                    bulk?.failed.append(word); bulk?.error = error.localizedDescription
                }
            }
            bulk?.searching = false
        }
    }

    /// Ends the search and drops this batch's songs that are not saved yet.
    func stopBulk() {
        bulkTask?.cancel()
        let mine = bulk?.ids ?? []
        bulk = nil
        for i in items where mine.contains(i.id) && i.isOpen { cancel(i.id) }
    }

    var bulkActive: Bool {
        guard let bulk else { return false }
        return bulk.searching || items.contains { $0.isOpen && bulk.ids.contains($0.id) }
    }

    var bulkText: String {
        guard let b = bulk else { return "" }
        let n = b.ids.count
        if b.searching {
            let word = b.words[b.at]
            return tr("正在查找 \(b.at + 1)/\(b.words.count) · \(word)（已加入 \(n) 首）", "Searching \(b.at + 1) of \(b.words.count) · \(word) (\(n) added)")
        }
        let saved = library.songs.filter { b.ids.contains($0.id) }.count
        let broken = items.filter { if case .failed = $0.state { return b.ids.contains($0.id) } else { return false } }.count
        func names(_ words: [String]) -> String { words.prefix(3).joined(separator: tr("、", ", ")) + (words.count > 3 ? "…" : "") }
        var parts = [n == 0 ? tr("没有找到新歌", "No new songs found") : tr("已保存 \(saved)/\(n) 首", "Saved \(saved) of \(n)")]
        if broken > 0 { parts.append(tr("\(broken) 首失败", "\(broken) failed")) }
        if !b.empty.isEmpty, n > 0 { parts.append(tr("没有新歌：", "nothing new for ") + names(b.empty)) }
        if !b.failed.isEmpty { parts.append(tr("没查成：", "search failed for ") + names(b.failed) + tr("（", " (") + b.error + tr("）", ")")) }
        return parts.joined(separator: tr("；", "; "))
    }

    private func set(_ id: String, _ state: DownloadItem.State) {
        if let i = items.firstIndex(where: { $0.id == id }) { items[i].state = state }
    }

    private func run() async {
        // Music playing extends it.
        let extra = ExtraTime()
        defer { worker = nil; extra.end() }
        while let next = items.first(where: { $0.state == .waiting })?.track {
            set(next.id, .running(0))
            let work = Task { try await save(next) }
            current = work
            do { try await work.value; set(next.id, .done) } catch is CancellationError {} catch {
                set(next.id, .failed(error.localizedDescription))
                if await YouTubeAccess.isRefused { refused.insert(next.id) }
            }
            current = nil
        }
    }

    private func save(_ track: Track) async throws {
        let temporary = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".m4a")
        defer { try? FileManager.default.removeItem(at: temporary) }
        if let cached = AudioCache.cached(track.id) { try FileManager.default.copyItem(at: cached, to: temporary) } else {
            // A few songs go at once, a whole list takes its time.
            if openCount > 3 { try await Pace.youTube.wait(for: track) }
            try await Audio.fetch(track, to: temporary) { p in Task { @MainActor [weak self] in self?.progress(track.id, p) } }
        }
        try Task.checkCancellation()
        try library.add(track, from: temporary)
    }

    private func progress(_ id: String, _ p: Double) {
        if case .running = state(id) { set(id, .running(p)) }
    }
}
