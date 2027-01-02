import Foundation

/// Spreads the questions of a long download over time. YouTube lets a visitor look at some three hundred videos an hour
/// and turns away networks that want more than that, so the more were asked for lately, the longer the pauses get.
/// The same numbers as in the Android app's Pace.kt.
public actor Pace {
    public static let youTube = Pace()
    private var lately: [Date] = []
    private var next = Date.distantPast

    static func pause(_ lately: Int) -> TimeInterval { lately < 30 ? 3 : lately < 100 ? 8 : 15 }

    /// Takes the next turn and says in how many seconds it comes.
    func turn(at now: Date = Date()) -> TimeInterval {
        lately.removeAll { $0 < now.addingTimeInterval(-3_600) }
        let at = max(now, next)
        next = at.addingTimeInterval(Pace.pause(lately.count))
        lately.append(at)
        return at.timeIntervalSince(now)
    }

    /// Waits until it is this song's turn, if YouTube has to be asked for it.
    public func wait(for track: Track) async throws {
        guard track.site == nil || track.isNamed, await !SecondSource.refusing else { return }
        try await Task.sleep(nanoseconds: UInt64(turn() * 1_000_000_000))
    }
}
