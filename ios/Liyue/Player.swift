import AVFoundation
import LiyueCore
import MediaPlayer
import UIKit

enum RepeatMode: String { case off, all, one }

/// Where the song is. Not part of the player's own state: it changes four times a second, and every list and open menu
/// would be made again each time.
@MainActor final class PlayTime: ObservableObject { @Published fileprivate(set) var position = 0.0 }

@MainActor final class Player: ObservableObject {
    @Published private(set) var queue: [Track] = []
    @Published private(set) var index = 0
    @Published private(set) var isPlaying = false
    /// Set while the current song is being fetched: 0 to 1.
    @Published private(set) var loading: Double?
    let time = PlayTime()
    private(set) var position: Double { get { time.position } set { time.position = newValue } }
    @Published private(set) var duration = 0.0
    @Published private(set) var radio = false
    @Published private(set) var lyrics: LyricSheet?
    @Published private(set) var lyricsNote = ""
    @Published var message: String?
    @Published var repeatMode = RepeatMode.off
    @Published var speed: Float = 1 { didSet { if isPlaying { av.rate = speed }; publishNowPlaying() } }
    /// The equalizer's ten bands in dB, kept between launches.
    @Published var gains = Equalizer.valid((UserDefaults.standard.array(forKey: "equalizer") as? [Double])?.map { Float($0) }) {
        didSet { Equalizer.use(gains); UserDefaults.standard.set(gains.map { Double($0) }, forKey: "equalizer"); equalize() }
    }
    var equalizerOn: Bool { gains != Equalizer.Preset.off.gains }
    @Published private(set) var sleepAt: Date?
    @Published private(set) var sleepAfterSong = false

    var current: Track? { queue.indices.contains(index) ? queue[index] : nil }

    /// Every listen, for the statistics.
    let history = PlayHistory(file: Library.plays)
    /// The one that is going on and not in the history yet.
    var listening: Play? { tracker.soFar(now: uptime, length: duration) }

    private let library: Library
    private var tracker = PlayTracker()
    private var uptime: Double { ProcessInfo.processInfo.systemUptime }
    private let av = AVPlayer()
    /// A song on its way: `sound` is there as soon as it can be heard, `file` when all of it is.
    private struct Fetch { let file: Task<URL, Error>; let sound: Task<AVURLAsset, Error> }
    private var fetches: [String: Fetch] = [:]
    /// The song that broke off while it was still on its way and was begun again.
    private var mended: String?
    private var starting: Task<Void, Never>?
    private var lyricsTask: Task<Void, Never>?
    private var radioTask: Task<Void, Never>?
    private var sleepTask: Task<Void, Never>?
    private var failures = 0
    private var counted = false
    private var artwork: (id: String, image: MPMediaItemArtwork)?
    private var resumeAfterInterruption = false

    init(library: Library) {
        self.library = library
        av.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 4), queue: .main) { [weak self] t in
            MainActor.assumeIsolated { self?.tick(t.seconds) }
        }
        Equalizer.use(gains)
        observe(); remoteCommands(); restore()
    }

    // MARK: Queue

    func play(_ tracks: [Track], at start: Int = 0, radio: Bool = false) {
        guard tracks.indices.contains(start) else { return }
        radioTask?.cancel(); radioTask = nil
        queue = tracks; self.radio = radio; failures = 0
        begin(start)
    }

    func shuffle(_ tracks: [Track]) { play(tracks.shuffled()) }

    func playNext(_ t: Track) {
        guard !queue.isEmpty else { play([t]); return }
        queue.insert(t, at: index + 1); save()
    }
    func append(_ t: Track) {
        guard !queue.isEmpty else { play([t]); return }
        queue.append(t); save()
    }
    func move(from: IndexSet, to: Int) {
        let now = index
        var order = Array(queue.indices); order.move(fromOffsets: from, toOffset: to)
        queue = order.map { queue[$0] }; index = order.firstIndex(of: now) ?? 0; save()
    }
    func remove(at offsets: IndexSet) {
        let playingRemoved = offsets.contains(index)
        let before = offsets.filter { $0 < index }.count
        queue.remove(atOffsets: offsets)
        index = max(0, min(index - before, queue.count - 1))
        if queue.isEmpty { stop() } else if playingRemoved { begin(index, play: isPlaying) }
        save()
    }
    func jump(to i: Int) { if queue.indices.contains(i) { failures = 0; begin(i) } }

    /// Songs removed from the library can still be in the queue; they are then streamed again.
    /// With `start`, a song left earlier goes on there, and so does its listen.
    private func begin(_ i: Int, at start: Double? = nil, play: Bool = true) {
        if start == nil { endListen(); mended = nil }
        let seconds = start ?? 0
        index = i; counted = false; position = seconds
        guard let track = current else { return }
        duration = Double(track.seconds)
        av.pause(); av.replaceCurrentItem(with: nil)
        isPlaying = play; loading = 0
        // Skipped songs must not hold up this one.
        for (id, fetch) in fetches where id != track.id { fetch.file.cancel(); fetches[id] = nil }
        loadLyrics(track); save(); publishNowPlaying()
        // Without sound the app may be suspended; this keeps it awake while the next song is fetched.
        let extra = ExtraTime()
        starting?.cancel()
        starting = Task {
            defer { extra.end() }
            do {
                let asset = try await mended == track.id ? AVURLAsset(url: file(for: track)) : sound(for: track)
                guard !Task.isCancelled, current?.id == track.id else { return }
                let item = AVPlayerItem(asset: asset)
                item.audioTimePitchAlgorithm = .timeDomain
                // Only when it is wanted, because a song with filters starts a third of a second later.
                if equalizerOn {
                    item.audioMix = await Equalizer.mix(for: asset)
                    guard !Task.isCancelled, current?.id == track.id else { return }
                }
                av.replaceCurrentItem(with: item)
                if seconds > 0 { await av.seek(to: CMTime(seconds: seconds, preferredTimescale: 600)) }
                if let d = try? await item.asset.load(.duration).seconds, d.isFinite, d > 0 { duration = d }
                guard !Task.isCancelled, current?.id == track.id else { return }
                loading = nil; failures = 0
                if isPlaying { resume() }
                publishNowPlaying(); prepareNext()
            } catch {
                guard !Task.isCancelled, !(error is CancellationError), current?.id == track.id else { return }
                loading = nil; failures += 1
                message = "\(track.title)\n\(error.localizedDescription)"
                if failures < 3, index + 1 < queue.count, isPlaying { begin(index + 1) } else { isPlaying = false; publishNowPlaying() }
            }
        }
    }

    /// Gives the song that is already playing its filters. Once they are there, `Equalizer.use` is enough.
    private func equalize() {
        guard equalizerOn, let item = av.currentItem, item.audioMix == nil else { return }
        Task { if let mix = await Equalizer.mix(for: item.asset), item.audioMix == nil { item.audioMix = mix } }
    }

    /// The track's file if it is on the device: saved or cached.
    private func local(_ track: Track) -> URL? {
        if let saved = library.file(track.id), FileManager.default.fileExists(atPath: saved.path) { return saved }
        return AudioCache.cached(track.id)
    }
    private func file(for track: Track) async throws -> URL {
        if let here = local(track) { return here }
        return try await fetch(track).file.value
    }
    /// What can be played of the track now; the rest may still be on its way.
    private func sound(for track: Track) async throws -> AVURLAsset {
        if let here = local(track) { return AVURLAsset(url: here) }
        return try await fetch(track).sound.value
    }
    private func fetch(_ track: Track) -> Fetch {
        if let running = fetches[track.id] { return running }
        let (early, tell) = AsyncStream<AVURLAsset>.makeStream()
        let file = Task { () throws -> URL in
            defer { tell.finish() }
            let target = AudioCache.url(track.id)
            try await Audio.fetch(track, to: target, playable: { tell.yield($0); tell.finish() }) { p in Task { @MainActor [weak self] in self?.fetched(track.id, p) } }
            return target
        }
        let sound = Task { () throws -> AVURLAsset in
            for await asset in early { return asset }
            return AVURLAsset(url: try await file.value)
        }
        fetches[track.id] = Fetch(file: file, sound: sound)
        Task {
            _ = try? await file.value
            if fetches[track.id]?.file == file { fetches[track.id] = nil }
            AudioCache.trim(keeping: Set([current?.id, track.id].compactMap { $0 }))
        }
        return Fetch(file: file, sound: sound)
    }
    /// The connection was lost, or the source closed, while the song was playing: on from here once all of it is there.
    private func mend() {
        guard let track = current else { return }
        guard mended != track.id else { isPlaying = false; publishNowPlaying(); return }
        mended = track.id
        begin(index, at: position, play: isPlaying)
    }
    private func fetched(_ id: String, _ p: Double) { if loading != nil, current?.id == id { loading = p } }

    private func prepareNext() {
        extendRadio()
        guard index + 1 < queue.count else { return }
        let next = queue[index + 1], now = current?.id
        Task {
            // This song comes first.
            if let now, let fetch = fetches[now] { _ = try? await fetch.file.value }
            if current?.id == now { _ = try? await file(for: next) }
        }
    }

    // MARK: Transport

    func toggle() { isPlaying ? pause() : resume() }

    func resume() {
        guard current != nil else { return }
        isPlaying = true
        if av.currentItem == nil { if loading == nil { begin(index, at: position) }; return }
        if av.currentItem?.status == .failed { mend(); return }
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try AVAudioSession.sharedInstance().setActive(true)
        } catch { isPlaying = false; message = error.localizedDescription; return }
        av.playImmediately(atRate: speed)
        if let t = current { tracker.playing(t, now: uptime) }
        publishNowPlaying()
    }
    func pause() { isPlaying = false; av.pause(); tracker.paused(now: uptime); save(); publishNowPlaying() }

    private func stop() { endListen(); starting?.cancel(); av.replaceCurrentItem(with: nil); isPlaying = false; loading = nil; radio = false; lyrics = nil; publishNowPlaying() }

    var hasNext: Bool { index + 1 < queue.count || repeatMode == .all && !queue.isEmpty || radio }
    func next() {
        if index + 1 < queue.count { failures = 0; begin(index + 1) }
        else if repeatMode == .all { begin(0) }
        else if radio { extendRadio(thenPlay: true) }
    }
    func previous() { if position > 4 || index == 0 { seek(0) } else { begin(index - 1) } }

    /// The song before this one, also when this one has been playing for a while.
    func previousSong() { if index == 0 { seek(0) } else { begin(index - 1) } }

    func seek(_ seconds: Double) {
        position = max(0, min(seconds, duration))
        av.seek(to: CMTime(seconds: position, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
        publishNowPlaying()
    }

    private func tick(_ seconds: Double) {
        guard loading == nil, av.currentItem != nil, seconds.isFinite else { return }
        position = seconds
        if !counted, seconds > 30 || seconds > duration / 2, let id = current?.id { counted = true; library.played(id, radio: radio) }
    }

    private func endListen(ended: Bool = false) {
        guard let play = tracker.finish(now: uptime, length: duration, ended: ended) else { return }
        // Saved at once, or a listen stored with the queue would be counted again at the next launch.
        history.add(play); save()
    }

    private func finished() {
        endListen(ended: true)
        if sleepAfterSong { sleepAfterSong = false; pause(); return }
        if repeatMode == .one { seek(0); resume(); return }
        if index + 1 < queue.count || repeatMode == .all || radio { next() } else { isPlaying = false; seek(0); av.pause(); publishNowPlaying() }
    }

    // MARK: Radio

    func startRadio() {
        radioTask?.cancel(); endListen()
        radio = true
        message = nil
        queue = []; index = 0; av.replaceCurrentItem(with: nil); isPlaying = false; loading = 0
        extendRadio(thenPlay: true)
    }

    private func extendRadio(thenPlay: Bool = false) {
        guard radio, radioTask == nil || thenPlay, queue.count - index <= 2 else { return }
        radioTask?.cancel()
        radioTask = Task {
            do {
                let more = try await Radio.next(library: library.songs.map(\.track) + queue, favourites: library.favourites, heard: library.heard)
                guard !Task.isCancelled, radio else { return }
                radioTask = nil
                let at = queue.count
                queue += more; save()
                if more.isEmpty { if thenPlay { loading = nil; message = tr("暂时没有找到新歌，请稍后再试", "No new songs found, try again later") } }
                else if thenPlay { begin(at) } else { prepareNext() }
            } catch {
                guard !Task.isCancelled else { return }
                radioTask = nil
                if thenPlay { loading = nil; message = error.localizedDescription }
            }
        }
    }

    // MARK: Sleep timer

    func sleep(minutes: Int?) {
        sleepTask?.cancel(); sleepAt = nil; sleepAfterSong = false
        guard let minutes else { return }
        sleepAt = Date().addingTimeInterval(Double(minutes) * 60)
        sleepTask = Task {
            try? await Task.sleep(nanoseconds: UInt64(minutes) * 60_000_000_000)
            guard !Task.isCancelled else { return }
            sleepAt = nil; pause()
        }
    }
    func sleepAfterThisSong() { sleep(minutes: nil); sleepAfterSong = true }

    // MARK: Lyrics

    private func loadLyrics(_ t: Track) {
        lyricsTask?.cancel(); lyrics = nil; lyricsNote = tr("正在找歌词…", "Finding lyrics…")
        lyricsTask = Task {
            let store = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("Lyrics/\(t.id).json")
            if let raw = try? Data(contentsOf: store), let sheet = try? JSONDecoder().decode(LyricSheet.self, from: raw) { lyrics = sheet; return }
            do {
                let found = try await Lyrics.find(title: t.title, artist: t.artist, seconds: Double(t.seconds))
                guard !Task.isCancelled else { return }
                lyrics = found
                if let found {
                    try? FileManager.default.createDirectory(at: store.deletingLastPathComponent(), withIntermediateDirectories: true)
                    try? JSONEncoder().encode(found).write(to: store)
                } else { lyricsNote = tr("没有找到歌词", "No lyrics found") }
            } catch { if !Task.isCancelled { lyricsNote = tr("歌词加载失败：", "Could not load lyrics: ") + error.localizedDescription } }
        }
    }

    // MARK: System

    private func observe() {
        let center = NotificationCenter.default
        center.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: nil, queue: .main) { [weak self] n in
            let item = n.object as? AVPlayerItem
            MainActor.assumeIsolated { if let self, item === self.av.currentItem { self.finished() } }
        }
        center.addObserver(forName: .AVPlayerItemFailedToPlayToEndTime, object: nil, queue: .main) { [weak self] n in
            let item = n.object as? AVPlayerItem
            MainActor.assumeIsolated { if let self, item === self.av.currentItem { self.mend() } }
        }
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            let type = (n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt).flatMap(AVAudioSession.InterruptionType.init)
            let options = AVAudioSession.InterruptionOptions(rawValue: n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0)
            MainActor.assumeIsolated {
                guard let self else { return }
                if type == .began { self.resumeAfterInterruption = self.isPlaying; self.pause() }
                else if self.resumeAfterInterruption, options.contains(.shouldResume) { self.resume() }
            }
        }
        // Headphones unplugged: stop instead of switching to the speaker.
        center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] n in
            let reason = (n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt).flatMap(AVAudioSession.RouteChangeReason.init)
            MainActor.assumeIsolated { if reason == .oldDeviceUnavailable { self?.pause() } }
        }
        for name in [UIApplication.didEnterBackgroundNotification, UIApplication.willTerminateNotification] {
            center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.save() } }
        }
    }

    private func remoteCommands() {
        let c = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ action: @escaping @MainActor (Player) -> Void) {
            command.addTarget { [weak self] _ in MainActor.assumeIsolated { if let self { action(self) } }; return .success }
        }
        on(c.playCommand) { $0.resume() }
        on(c.pauseCommand) { $0.pause() }
        on(c.togglePlayPauseCommand) { $0.toggle() }
        on(c.nextTrackCommand) { $0.next() }
        on(c.previousTrackCommand) { $0.previous() }
        c.changePlaybackPositionCommand.addTarget { [weak self] e in
            guard let e = e as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            let time = e.positionTime
            MainActor.assumeIsolated { self?.seek(time) }
            return .success
        }
    }

    private func publishNowPlaying() {
        guard let t = current else { MPNowPlayingInfoCenter.default().nowPlayingInfo = nil; return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: t.title, MPMediaItemPropertyArtist: t.artist, MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: position, MPNowPlayingInfoPropertyPlaybackRate: isPlaying && loading == nil ? Double(speed) : 0,
        ]
        if artwork?.id == t.id { info[MPMediaItemPropertyArtwork] = artwork?.image } else if let url = t.largeArtwork {
            artwork = nil
            Task {
                guard let (data, _) = try? await URLSession.shared.data(from: url), let image = UIImage(data: data), current?.id == t.id, artwork == nil else { return }
                artwork = (t.id, Self.art(image)); publishNowPlaying()
            }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
    /// The system calls the handler on its own queue, so it must not belong to the main actor.
    private nonisolated static func art(_ image: UIImage) -> MPMediaItemArtwork { MPMediaItemArtwork(boundsSize: image.size) { _ in image } }

    // MARK: Saved state

    private struct Saved: Codable { var queue: [Track]; var index: Int; var position: Double; var radio: Bool; var listen: Play? }
    private func save() {
        if let raw = try? JSONEncoder().encode(Saved(queue: queue, index: index, position: position, radio: radio, listen: listening)) { UserDefaults.standard.set(raw, forKey: "queue") }
    }
    private func restore() {
        guard let raw = UserDefaults.standard.data(forKey: "queue"), let s = try? JSONDecoder().decode(Saved.self, from: raw), s.queue.indices.contains(s.index) else { return }
        queue = s.queue; index = s.index; position = s.position; radio = s.radio
        // The app may be closed for good while a song is paused; its listen goes on when the song does.
        tracker = PlayTracker(resuming: s.listen)
        duration = Double(current?.seconds ?? 0)
        if let t = current { loadLyrics(t) }
    }
}
