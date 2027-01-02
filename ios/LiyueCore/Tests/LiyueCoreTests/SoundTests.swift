import XCTest
@testable import LiyueCore

final class SoundTests: XCTestCase {
    func testYouTubesAnswer() throws {
        func answer(_ formats: String, status: String = #""status":"OK""#, id: String = "abcdefghijk") -> Data {
            Data(#"{"playabilityStatus":{\#(status)},"videoDetails":{"videoId":"\#(id)"},"streamingData":{"adaptiveFormats":[\#(formats)]}}"#.utf8)
        }
        let low = #"{"itag":139,"url":"https://a.example/low"}"#, good = #"{"itag":140,"url":"https://a.example/good"}"#
        let dubbed = #"{"itag":140,"url":"https://a.example/dub","audioTrack":{"displayName":"German"}}"#, own = #"{"itag":140,"url":"https://a.example/own","audioTrack":{"displayName":"Korean original"}}"#
        XCTAssertEqual(try YouTubeSound.parse(answer(low + "," + good), for: "abcdefghijk")?.absoluteString, "https://a.example/good")
        XCTAssertEqual(try YouTubeSound.parse(answer(dubbed + "," + own), for: "abcdefghijk")?.absoluteString, "https://a.example/own")
        XCTAssertNil(try YouTubeSound.parse(answer(low), for: "abcdefghijk"), "half the quality is not taken here")
        XCTAssertNil(try YouTubeSound.parse(answer(good), for: "anothersong"))
        XCTAssertNil(try YouTubeSound.parse(answer(#"{"itag":140,"signatureCipher":"s=x"}"#), for: "abcdefghijk"))
        XCTAssertThrowsError(try YouTubeSound.parse(answer("", status: #""status":"LOGIN_REQUIRED","reason":"Sign in to confirm you’re not a bot""#), for: "abcdefghijk")) { XCTAssertTrue($0 is YouTubeSound.Refused) }
        XCTAssertNil(try YouTubeSound.parse(answer("", status: #""status":"LOGIN_REQUIRED","reason":"This is a private video""#), for: "abcdefghijk"), "not a refusal")
        XCTAssertEqual(YouTubeSound.visitorID(in: #"ytcfg.set({"VISITOR_DATA":"Cgt2aXNpdG9y%3D%3D"})"#), "Cgt2aXNpdG9y%3D%3D")
    }

    // MARK: A file in fragments

    private func box(_ name: String, _ body: [UInt8]) -> [UInt8] { int(body.count + 8) + Array(name.utf8) + body }
    private func int(_ n: Int...) -> [UInt8] { n.flatMap { n in (0..<4).map { UInt8(n >> (24 - 8 * $0) & 255) } } }
    /// One moof and its mdat: the sound of each sample is its own number, repeated.
    private func fragment(_ samples: [(size: Int, value: UInt8)]) -> [UInt8] {
        func moof(_ offset: Int) -> [UInt8] {
            box("moof", box("mfhd", int(0, 1)) + box("traf", box("tfhd", int(0x2000A, 1, 1, 1024)) + box("trun", int(0x201, samples.count, offset) + samples.flatMap { int($0.size) })))
        }
        return moof(moof(0).count + 8) + box("mdat", samples.flatMap { [UInt8](repeating: $0.value, count: $0.size) })
    }
    private lazy var song: (file: Data, head: Data, tables: [(at: Int, data: Data)]) = {
        let table = ["stts", "stsc", "stco"].flatMap { box($0, int(0, 0)) } + box("stsz", int(0, 0, 0))
        let mdia = box("mdia", box("mdhd", int(0, 0, 0, 1024, 99, 0)) + box("minf", box("stbl", box("stsd", int(0, 0)) + table)))
        let moov = box("moov", box("mvhd", int(0, 0, 0, 1000, 99) + [UInt8](repeating: 0, count: 80)) + box("trak", box("tkhd", int(7, 0, 0, 1, 0, 99) + [UInt8](repeating: 0, count: 60)) + mdia)
            + box("mvex", box("trex", int(0, 1, 1, 0, 0, 0))))
        let parts = [fragment([(3, 1), (4, 2)]), fragment([(5, 3), (1, 4)]), fragment([(2, 5)])]
        let index = box("sidx", int(0, 1, 1024, 0, 0, parts.count) + parts.flatMap { int($0.count, 2048, 0) })
        let head = box("ftyp", Array("dash".utf8) + int(0)) + moov + index
        var at = head.count, tables: [(at: Int, data: Data)] = []
        for p in parts { tables.append((at, Data(p))); at += p.count }
        return (Data(head + parts.flatMap { $0 }), Data(head), tables)
    }()

    func testOneTableForTheWholeSong() throws {
        let (file, head, tables) = song
        XCTAssertEqual(PlainHead.fragments(head), tables.map(\.at))
        let plain = try XCTUnwrap(PlainHead(head: head, tables: tables, total: file.count))
        XCTAssertEqual(plain.seconds, 5); XCTAssertEqual(plain.from, head.count)
        let whole = plain.data + file.dropFirst(plain.from)
        func number(_ at: Int) -> Int { (0..<4).reduce(0) { $0 << 8 | Int(whole[at + $1]) } }
        func find(_ path: String...) throws -> PlainHead.Box {
            var b = PlainHead.Box(name: "", at: 0, body: 0, end: whole.count)
            for name in path { b = try XCTUnwrap(PlainHead.boxes(whole, b.body, b.end).first { $0.name == name }, name) }
            return b
        }
        XCTAssertEqual(PlainHead.boxes(whole).map(\.name), ["ftyp", "moov", "mdat"]); XCTAssertEqual(PlainHead.boxes(whole).last?.end, whole.count)
        let moov = try find("moov"); XCTAssertEqual(PlainHead.boxes(whole, moov.body, moov.end).map(\.name), ["mvhd", "trak"])
        XCTAssertEqual(number(try find("moov", "mvhd").body + 16), 5000)
        XCTAssertEqual(number(try find("moov", "trak", "mdia", "mdhd").body + 16), 5120)
        XCTAssertEqual(number(try find("moov", "trak", "tkhd").body + 20), 5000)
        let sizes = try find("moov", "trak", "mdia", "minf", "stbl", "stsz").body, places = try find("moov", "trak", "mdia", "minf", "stbl", "stco").body
        XCTAssertEqual(number(sizes + 8), 5); XCTAssertEqual((0..<5).map { number(sizes + 12 + 4 * $0) }, [3, 4, 5, 1, 2])
        // Every place leads to the sound that was there before.
        XCTAssertEqual((0..<3).map { whole[number(places + 8 + 4 * $0)] }, [1, 3, 5])
        XCTAssertEqual(number(try find("moov", "trak", "mdia", "minf", "stbl", "stsc").body + 4), 2, "two samples each, then one")
    }

    /// What comes from the network may be anything; it must lead to nil, never to a crash.
    func testBrokenFiles() {
        let (file, head, tables) = song
        XCTAssertNil(PlainHead(head: head, tables: tables, total: file.count - 3), "shorter than its tables say")
        XCTAssertNil(PlainHead(head: head, tables: [], total: file.count)); XCTAssertNil(PlainHead(head: Data(), tables: tables, total: file.count))
        XCTAssertEqual(PlainHead.fragments(Data("nonsense, and not short".utf8)), []); XCTAssertEqual(PlainHead.fragments(head.prefix(200)), [])
        var chance = SystemRandomNumberGenerator()
        for _ in 0..<3000 {
            var h = head, t = tables
            for _ in 0..<Int.random(in: 1...4, using: &chance) { h[Int.random(in: 0..<h.count, using: &chance)] = [0, 1, 127, 255, UInt8.random(in: 0...255, using: &chance)].randomElement(using: &chance)! }
            let i = Int.random(in: 0..<t.count, using: &chance)
            t[i].data[Int.random(in: 0..<t[i].data.count, using: &chance)] = UInt8.random(in: 0...255, using: &chance)
            if Bool.random(using: &chance) { h = Data(h.prefix(Int.random(in: 0...h.count, using: &chance))) }
            _ = PlainHead.fragments(h); _ = PlainHead(head: h, tables: t, total: file.count)
        }
    }
}
