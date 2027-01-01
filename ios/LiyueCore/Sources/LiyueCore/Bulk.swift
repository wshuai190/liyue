import Foundation

/// Finds the songs for a bulk download: several keywords, a few single songs for each.
public enum Bulk {
    /// One keyword per line, or separated by commas; blanks, repeats and links are dropped.
    public static func keywords(_ text: String) -> [String] {
        var seen = Set<String>()
        return Array(text.components(separatedBy: CharacterSet(charactersIn: "\n\r,，、;；")).map(\.trimmed)
            .filter { !$0.isEmpty && !$0.contains("://") && seen.insert($0).inserted }.prefix(40))
    }

    /// A bare singer name finds talk-show clips; ask for that singer's songs instead.
    static func query(_ word: String) -> String {
        guard let singer = singerOf(word, ""), searchKey(word).trimmed == singer else { return word }
        return word + " 歌曲 官方 MV"
    }

    /// Single songs of ordinary length in the order given, one version per song, without those in `known`
    /// (by name) and `ids`. What is picked is added to `known`.
    static func picks(_ rows: [Track], limit: Int, known: inout [SongID], ids: Set<String>) -> [Track] {
        var out: [Track] = []
        for t in rows where out.count < limit {
            guard (60...600).contains(t.seconds), !ids.contains(t.id), !looksEpisode(t.title), !looksChatter(t.title),
                  versionOf(t.title)?.isDifferentRecording != true else { continue }
            let id = SongID(title: t.title, artist: t.artist)
            guard !id.song.isEmpty, !sameSong(title: t.title, artist: t.artist, known: known), !known.contains(where: { isCopy($0, id) }) else { continue }
            known.append(id); out.append(t)
        }
        return out
    }
    /// `sameSong` does not judge names of one character, such as 《追》, because they occur in other titles.
    private static func isCopy(_ a: SongID, _ b: SongID) -> Bool {
        a.song == b.song && a.version == b.version && a.singer == b.singer && a.work == b.work && (!a.singer.isEmpty || a.work != nil)
    }

    /// Up to `limit` songs for one keyword, reading further pages of results while there are too few.
    public static func find(_ word: String, limit: Int, known: [SongID], ids: Set<String>) async throws -> [Track] {
        try await find(word, limit: limit, known: known, ids: ids, page: Search.page)
    }
    static func find(_ word: String, limit: Int, known: [SongID], ids: Set<String>,
                     page: (String, String?) async throws -> (rows: [Track], next: String?)) async throws -> [Track] {
        var known = known, out: [Track] = [], token: String?
        for n in 0..<4 {
            do {
                let found = try await page(query(word), token)
                try Task.checkCancellation()
                out += picks(ranked(found.rows, for: word), limit: limit - out.count, known: &known, ids: ids.union(out.map(\.id)))
                token = found.next
            } catch {
                // What the earlier pages gave is still good.
                if n == 0 || Task.isCancelled { throw error }
                break
            }
            if out.count >= limit || token == nil { break }
        }
        return out
    }
}
