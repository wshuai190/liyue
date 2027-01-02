import Foundation

/// Both sites send sound as a file in fragments, each with its own table. AVFoundation looks at every one of them
/// before it plays the first, and reads the length wrongly. This writes the head of an ordinary .m4a instead: one
/// table for the whole song, followed by the original bytes as they are. The fragments' tables stay among
/// them, a hundredth of the file, and are never looked at.
struct PlainHead {
    let data: Data
    /// The original bytes from here on belong behind `data`.
    let from: Int
    let seconds: Double

    /// Where the fragments begin, from the index in the head of the file. Empty when there is none.
    static func fragments(_ head: Data) -> [Int] {
        guard let index = boxes(head).first(where: { $0.name == "sidx" }), index.end <= head.count else { return [] }
        let b = index.body, long = head.byte(b) == 1
        // Version and flags, id, timescale, earliest time, offset of the first fragment, a count, then twelve bytes each.
        let list = b + 12 + (long ? 16 : 8), count = head.int(list) & 0xFFFF
        guard count > 0, list + 4 + 12 * count <= index.end else { return [] }
        var at = index.end + head.int(long ? b + 24 : b + 16), out: [Int] = []
        for i in 0..<count { out.append(at); at += head.int(list + 4 + 12 * i) & 0x7FFF_FFFF }
        return out
    }

    /// From the head of the file and the tables of its fragments, by position. Nil for anything out of the ordinary.
    init?(head: Data, tables: [(at: Int, data: Data)], total: Int) {
        guard let moov = Self.boxes(head).first(where: { $0.name == "moov" }), moov.end <= head.count, let from = tables.first?.at,
              let trex = Self.find(head, moov, ["mvex", "trex"]), let mdhd = Self.find(head, moov, ["trak", "mdia", "mdhd"]), let mvhd = Self.find(head, moov, ["mvhd"]),
              Self.boxes(head, moov.body, moov.end).filter({ $0.name == "trak" }).count == 1 else { return nil }
        var sizes: [Int] = [], lengths: [(count: Int, ticks: Int)] = [], chunks: [(offset: Int, samples: Int)] = []
        for (at, t) in tables {
            guard let moof = Self.boxes(t).first, moof.name == "moof", moof.end <= t.count else { return nil }
            let trafs = Self.boxes(t, moof.body, moof.end).filter { $0.name == "traf" }
            guard trafs.count == 1, let tfhd = Self.find(t, trafs[0], ["tfhd"]) else { return nil }
            var p = tfhd.body + 8, base = at, ticks = head.int(trex.body + 12), size = head.int(trex.body + 16)
            let has = t.int(tfhd.body) & 0xFFFFFF
            if has & 1 != 0 { guard t.int(p) == 0 else { return nil }; base = t.int(p + 4); p += 8 }
            if has & 2 != 0 { p += 4 }
            if has & 8 != 0 { ticks = t.int(p); p += 4 }
            if has & 16 != 0 { size = t.int(p); p += 4 }
            for run in Self.boxes(t, trafs[0].body, trafs[0].end) where run.name == "trun" {
                let has = t.int(run.body) & 0xFFFFFF, count = t.int(run.body + 4)
                let row = [0x100, 0x200, 0x400, 0x800].filter { has & $0 != 0 }.count * 4
                // Each run says where its samples are; times of display that differ from the order do not occur in sound.
                guard has & 1 != 0, has & 0x800 == 0, (1...100_000).contains(count), run.end <= moof.end, run.body + 12 + (has & 4 != 0 ? 4 : 0) + row * count <= run.end else { return nil }
                var q = run.body + 12 + (has & 4 != 0 ? 4 : 0)
                let begin = base + t.int(run.body + 8)
                var end = begin
                for _ in 0..<count {
                    let length = has & 0x100 != 0 ? t.int(q) : ticks, bytes = has & 0x200 != 0 ? t.int(q + (has & 0x100 != 0 ? 4 : 0)) : size
                    guard length > 0, bytes > 0 else { return nil }
                    if lengths.last?.ticks == length { lengths[lengths.count - 1].count += 1 } else { lengths.append((1, length)) }
                    sizes.append(bytes); end += bytes; q += row
                }
                guard begin >= from, end <= total else { return nil }
                chunks.append((begin, count))
            }
        }
        let ticks = lengths.reduce(0) { $0 + $1.count * $1.ticks }
        // The timescale follows two times, which are longer in version 1.
        func scale(_ b: Box) -> Int { head.int(b.body + (head.byte(b.body) == 1 ? 20 : 12)) }
        guard !sizes.isEmpty, scale(mdhd) > 0, scale(mvhd) > 0 else { return nil }
        seconds = Double(ticks) / Double(scale(mdhd))
        let movie = Int(seconds * Double(scale(mvhd)))
        guard ticks < 1 << 32, movie < 1 << 32, total < 1 << 32 - 1 << 24 else { return nil }

        func box(_ name: String, _ body: Data) -> Data { Data(int: body.count + 8) + Data(name.utf8) + body }
        func table(_ name: String, _ rows: [[Int]], before: [Int] = []) -> Data {
            box(name, Data(ints: [0] + before + [rows.count] + rows.flatMap { $0 }))
        }
        func length(_ b: Box, _ value: Int, short: Int, long: Int) -> Data {
            var d = head.part(b.at, b.end)
            if head.byte(b.body) == 1 { d.put(0, at: 8 + long); d.put(value, at: 12 + long) } else { d.put(value, at: 8 + short) }
            return d
        }
        func rewritten(_ b: Box, _ shift: Int) -> Data {
            switch b.name {
            case "mvex": return Data()
            case "moov", "trak", "mdia", "minf", "edts": return box(b.name, Self.boxes(head, b.body, b.end).reduce(Data()) { $0 + rewritten($1, shift) })
            case "mvhd": return length(b, movie, short: 16, long: 24)
            case "mdhd": return length(b, ticks, short: 16, long: 24)
            case "tkhd": return length(b, movie, short: 20, long: 28)
            case "elst":
                // One entry at most: where the sound begins. "Zero long" means "all" only in files made of fragments.
                var d = head.part(b.at, b.end)
                if head.byte(b.body) == 0, head.int(b.body + 4) == 1 {
                    d.put(max(0, movie - head.int(b.body + 12) * scale(mvhd) / scale(mdhd)), at: 16)
                }
                return d
            case "stbl":
                var rows: [[Int]] = []
                for (i, c) in chunks.enumerated() where rows.last?[1] != c.samples { rows.append([i + 1, c.samples, 1]) }
                let kept = Self.boxes(head, b.body, b.end).first { $0.name == "stsd" }.map { head.part($0.at, $0.end) } ?? Data()
                return box("stbl", kept + table("stts", lengths.map { [$0.count, $0.ticks] }) + table("stsc", rows)
                    + table("stsz", sizes.map { [$0] }, before: [0]) + table("stco", chunks.map { [$0.offset + shift] }))
            default: return head.part(b.at, b.end)
            }
        }
        let kind = box("ftyp", Data("M4A ".utf8) + Data(int: 0) + Data("M4A mp42isom".utf8))
        let size = kind.count + rewritten(moov, 0).count + 8
        data = kind + rewritten(moov, size - from) + Data(int: total - from + 8) + Data("mdat".utf8)
        self.from = from
        guard data.count == size else { return nil }
    }

    struct Box { let name: String; let at, body, end: Int }

    static func boxes(_ d: Data, _ from: Int = 0, _ to: Int? = nil) -> [Box] {
        var at = from, out: [Box] = []
        while at + 8 <= min(to ?? .max, d.count) {
            let size = d.int(at)
            guard size >= 8 else { break }
            out.append(Box(name: String(decoding: d.part(at + 4, at + 8), as: UTF8.self), at: at, body: at + 8, end: at + size))
            at += size
        }
        return out
    }

    private static func find(_ d: Data, _ inside: Box, _ path: [String]) -> Box? {
        var b = inside
        for name in path { guard let next = boxes(d, b.body, b.end).first(where: { $0.name == name }) else { return nil }; b = next }
        return b
    }
}

private extension Data {
    init(int: Int) { self.init(ints: [int]) }
    init(ints: [Int]) { self.init(capacity: ints.count * 4); for i in ints { let v = UInt32(truncatingIfNeeded: i); append(contentsOf: [UInt8(v >> 24), UInt8(v >> 16 & 255), UInt8(v >> 8 & 255), UInt8(v & 255)]) } }
    func byte(_ at: Int) -> Int { at < count ? Int(self[startIndex + at]) : 0 }
    func int(_ at: Int) -> Int { at >= 0 && at + 4 <= count ? (0..<4).reduce(0) { $0 << 8 | Int(self[startIndex + at + $1]) } : 0 }
    func part(_ from: Int, _ to: Int) -> Data { from < Swift.min(to, count) ? Data(self[(startIndex + from)..<(startIndex + Swift.min(to, count))]) : Data() }
    mutating func put(_ value: Int, at: Int) { if at + 4 <= count { replaceSubrange((startIndex + at)..<(startIndex + at + 4), with: Data(int: value)) } }
}
