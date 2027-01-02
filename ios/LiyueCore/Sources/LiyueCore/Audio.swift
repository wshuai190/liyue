import AVFoundation
import Foundation

/// Fetches the sound of a song into a file, entirely on the device.
public enum Audio {
    private static let piece = 524_288
    /// The first one is small: a quarter of a minute of sound, to begin with.
    private static let start = 262_144
    /// Pieces under way at once. They are all that is held in memory.
    private static let together = 3
    private static let limit = 300_000_000

    /// Writes an .m4a file to `target`. `progress` runs from 0 to 1. `playable` is called once, as soon as
    /// the song can be heard while the rest of it is on its way.
    public static func fetch(_ track: Track, to target: URL, playable: (@Sendable (AVURLAsset) -> Void)? = nil,
                             progress: @escaping @Sendable (Double) -> Void = { _ in }) async throws {
        if track.isNamed {
            let there = try await SecondSource.place(track)
            do { return try await fetch(there, to: target, playable: playable, progress: progress) } catch {
                try Task.checkCancellation()
                // YouTube may have refused only just now: then the other sites get their turn.
                guard there.site == nil, await SecondSource.refusing else { throw error }
            }
            return try await fetch(try await SecondSource.place(track), to: target, playable: playable, progress: progress)
        }
        let work = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: work, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: work) }
        var early = playable
        func save(_ url: URL, _ headers: [String: String] = [:]) async throws {
            let raw = work.appendingPathComponent(UUID().uuidString + ".m4a")
            try await download(url, headers, to: raw, playable: { early?($0); early = nil }, progress: progress)
            try keep(raw)
        }
        func keep(_ raw: URL) throws {
            try FileManager.default.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            if FileManager.default.fileExists(atPath: target.path) { try FileManager.default.removeItem(at: target) }
            try FileManager.default.moveItem(at: raw, to: target)
        }
        func elsewhere() async throws -> Bool {
            for url in await quickest(SecondSource.sounds(for: track), SecondSource.headers) {
                do { try await save(url, SecondSource.headers); return true } catch {
                    try Task.checkCancellation()
                    await SecondSource.avoid(url)
                }
            }
            try Task.checkCancellation()
            if !track.onBilibili, let song = await SecondSource.spare(track) {
                do { try await parts(song); return true } catch { try Task.checkCancellation() }
            }
            try Task.checkCancellation()
            return false
        }
        func parts(_ song: SoundCloud.Song) async throws {
            let raw = work.appendingPathComponent(UUID().uuidString + ".m4a")
            try await SoundCloud.save(song, to: raw, progress: progress)
            try await repack(raw)
            try keep(raw)
        }

        // Songs picked from the other sites come from there.
        if track.site != nil {
            if track.onSoundCloud { if let song = try await SoundCloud.song(track) { try await parts(song); return } } else if try await elsewhere() { return }
            throw LiyueError(tr("这首歌在\(track.site!)上暂时不能完整播放，换一条结果试试。", "\(track.site!) does not play this song in full at the moment. Try another result."))
        }

        // While YouTube refuses this network it is only asked now and then.
        let refusing = await SecondSource.refusing
        if refusing, try await elsewhere() { await SecondSource.askYouTubeAgain(track.id); return }
        do {
            if let url = try await YouTubeSound.quick(track.id) {
                await SecondSource.welcome()
                try await save(url); return
            }
        } catch is YouTubeSound.Refused {
            await SecondSource.refused(track.site == nil ? track.id : nil)
            if !refusing, try await elsewhere() { return }
            throw LiyueError(tr("YouTube 暂时不让当前网络播放，别处也没找到同一首。换个网络（比如手机流量）或换一条结果试试。",
                                "YouTube is refusing this network for now, and the song was not found elsewhere. Try another network, such as mobile data, or another result."))
        } catch {
            try Task.checkCancellation()
            if (error as? URLError)?.code == .notConnectedToInternet { throw error }
            await YouTubeSound.forget()
        }
        if !refusing, try await elsewhere() { return }

        // The last resort is half the quality.
        var last: Error = LiyueError(tr("没有可播放的音频", "No playable audio"))
        for tag in ["140", "140", "139"] {
            try Task.checkCancellation()
            do { if let url = try await YouTubeSound.thorough(track.id, tag: tag) { try await save(url); return } } catch let e as YouTubeSound.Failure {
                last = LiyueError(e.text)
                if e.isFinal { break }
            } catch { try Task.checkCancellation(); last = error }
        }
        throw last
    }

    // MARK: Download

    /// Writes an ordinary .m4a to `file`.
    static func download(_ url: URL, _ headers: [String: String], to file: URL, playable: (AVURLAsset) -> Void, progress: @escaping @Sendable (Double) -> Void) async throws {
        // The first piece says how long the file is.
        let (head, total) = try await part(url, headers, 0..<start)
        guard total <= limit, head.count == min(start, total) else { throw LiyueError(tr("下载不完整", "The download is incomplete")) }
        let plain = try await tables(url, headers, head, total).flatMap { PlainHead(head: head, tables: $0, total: total) }
        let shift = plain.map { $0.data.count - $0.from } ?? 0
        FileManager.default.createFile(atPath: file.path, contents: nil)
        let out = try FileHandle(forWritingTo: file)
        defer { try? out.close() }
        let growing = try Growing(reading: file, total: total + shift)
        func write(_ data: Data, _ bytes: Range<Int>) throws {
            guard data.count == bytes.count else { throw LiyueError(tr("下载不完整", "The download is incomplete")) }
            try out.seek(toOffset: UInt64(bytes.lowerBound)); try out.write(contentsOf: data)
            growing.add(bytes)
        }
        do {
            let from = plain?.from ?? 0
            let begin = (plain?.data ?? Data()) + head.dropFirst(from)
            try write(begin, 0..<begin.count)
            if plain != nil { playable(growing.asset()) }
            var done = head.count
            progress(Double(done) / Double(total))
            try await withThrowingTaskGroup(of: (Range<Int>, Data).self) { group in
                var starts = stride(from: max(start, from), to: total, by: piece).makeIterator()
                func more() {
                    guard let at = starts.next() else { return }
                    let bytes = at..<min(at + piece, total)
                    group.addTask { (bytes, try await part(url, headers, bytes).data) }
                }
                for _ in 0..<together { more() }
                while let (bytes, data) = try await group.next() {
                    try write(data, (bytes.lowerBound + shift)..<(bytes.upperBound + shift)); more()
                    done += data.count; progress(Double(done) / Double(total))
                }
            }
        } catch { growing.fail(error); throw error }
        if plain == nil { try await repack(file) }
    }

    /// The tables of all fragments, most of which are far behind the first piece. Nil when the file is not made like that.
    private static func tables(_ url: URL, _ headers: [String: String], _ head: Data, _ total: Int) async throws -> [(at: Int, data: Data)]? {
        let starts = PlainHead.fragments(head)
        guard let first = starts.first, starts.count <= 200, let table = PlainHead.boxes(head, first).first, table.end <= head.count else { return nil }
        // Most are about as long as the first.
        let size = (table.end - table.at) * 5 / 4 + 256
        @Sendable func whole(_ at: Int) async throws -> Data {
            let some = try await part(url, headers, at..<min(at + size, total)).data
            guard let box = PlainHead.boxes(some).first, box.end > some.count, box.end < 1_000_000 else { return some }
            return try await part(url, headers, at..<min(at + box.end, total)).data
        }
        var out = starts.prefix { at in
            PlainHead.boxes(head, at, at + 8).first.map { $0.end <= head.count } ?? false
        }.map { (at: $0, data: Data(head[$0..<min($0 + 1_000_000, head.count)])) }
        try await withThrowingTaskGroup(of: (Int, Data).self) { group in
            var rest = starts.dropFirst(out.count).makeIterator()
            func more() { if let at = rest.next() { group.addTask { (at, try await whole(at)) } } }
            for _ in 0..<32 { more() }
            while let (at, data) = try await group.next() { out.append((at, data)); more() }
        }
        return out.sorted { $0.at < $1.at }
    }

    /// The server that answers first goes first: the site has them on several continents.
    private static func quickest(_ urls: [URL], _ headers: [String: String]) async -> [URL] {
        guard urls.count > 1 else { return urls }
        let first = await withTaskGroup(of: URL?.self) { group -> URL? in
            for url in urls.prefix(3) { group.addTask { (try? await part(url, headers, 0..<2)) == nil ? nil : url } }
            for await url in group where url != nil { group.cancelAll(); return url }
            return nil
        }
        return [first].compactMap { $0 } + urls.filter { $0 != first }
    }

    private static func part(_ url: URL, _ headers: [String: String], _ bytes: Range<Int>) async throws -> (data: Data, total: Int) {
        var r = URLRequest(url: url)
        for (name, value) in headers { r.setValue(value, forHTTPHeaderField: name) }
        r.setValue("bytes=\(bytes.lowerBound)-\(bytes.upperBound - 1)", forHTTPHeaderField: "Range")
        for attempt in 0... {
            do {
                let (data, response) = try await Net.session.data(for: r)
                let code = (response as? HTTPURLResponse)?.statusCode ?? 0
                guard code == 206, let total = (response as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Range")?.split(separator: "/").last.flatMap({ Int($0) }), total > 0
                else { throw LiyueError(tr("来源拒绝了请求（HTTP \(code)）", "The source refused the request (HTTP \(code))")) }
                return (data, total)
            } catch let e as URLError where e.code != .cancelled && e.code != .notConnectedToInternet && attempt < 2 { try await Task.sleep(nanoseconds: 1_000_000_000) }
        }
        throw CancellationError()   // never reached
    }

    /// For a file that `PlainHead` cannot make sense of: copies the samples into an ordinary .m4a, without re-encoding.
    private static func repack(_ file: URL) async throws {
        let bad = LiyueError(tr("音频格式无效", "Invalid audio file")), out = file.deletingLastPathComponent().appendingPathComponent(UUID().uuidString + ".m4a")
        guard let export = AVAssetExportSession(asset: AVURLAsset(url: file), presetName: AVAssetExportPresetPassthrough) else { throw bad }
        export.outputURL = out; export.outputFileType = .m4a
        await export.export()
        guard export.status == .completed else { throw export.error ?? bad }
        _ = try FileManager.default.replaceItemAt(file, withItemAt: out)
    }
}
