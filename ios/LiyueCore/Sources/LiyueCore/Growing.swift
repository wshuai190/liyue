import AVFoundation
import Foundation

/// A sound file that is still being fetched, as something that can already be played: the player asks for
/// bytes, and gets them when they are there.
final class Growing: NSObject, AVAssetResourceLoaderDelegate, @unchecked Sendable {
    private let queue = DispatchQueue(label: "liyue.growing")
    private let file: FileHandle
    private let total: Int
    private var ready: [Range<Int>] = []
    private var waiting: [AVAssetResourceLoadingRequest] = []
    private var failed: Error?

    /// The file may be deleted afterwards; what this holds open stays readable.
    init(reading file: URL, total: Int) throws { self.file = try FileHandle(forReadingFrom: file); self.total = total }
    deinit { try? file.close() }

    private static var key = 0
    func asset() -> AVURLAsset {
        let asset = AVURLAsset(url: URL(string: "liyue-sound://song/song.m4a")!)
        asset.resourceLoader.setDelegate(self, queue: queue)
        // The loader itself does not keep its delegate.
        objc_setAssociatedObject(asset, &Self.key, self, .OBJC_ASSOCIATION_RETAIN)
        return asset
    }

    /// These bytes are in the file now.
    func add(_ bytes: Range<Int>) { queue.async { self.ready.append(bytes); self.answer() } }
    /// No more will come.
    func fail(_ error: Error) { queue.async { self.failed = error; self.answer() } }

    func resourceLoader(_ loader: AVAssetResourceLoader, shouldWaitForLoadingOfRequestedResource request: AVAssetResourceLoadingRequest) -> Bool {
        if let info = request.contentInformationRequest {
            info.contentType = AVFileType.m4a.rawValue; info.contentLength = Int64(total); info.isByteRangeAccessSupported = true
        }
        waiting.append(request); answer()
        return true
    }
    func resourceLoader(_ loader: AVAssetResourceLoader, didCancel request: AVAssetResourceLoadingRequest) { waiting.removeAll { $0 === request } }

    private func answer() { waiting.removeAll(where: serve) }

    /// Gives what is there; true when the request needs nothing more.
    private func serve(_ request: AVAssetResourceLoadingRequest) -> Bool {
        guard let wanted = request.dataRequest else { request.finishLoading(); return true }
        let end = wanted.requestsAllDataToEndOfResource ? total : min(total, Int(wanted.requestedOffset) + wanted.requestedLength)
        while Int(wanted.currentOffset) < end {
            let at = Int(wanted.currentOffset)
            guard let piece = ready.first(where: { $0.contains(at) }) else {
                guard let failed else { return false }
                request.finishLoading(with: failed); return true
            }
            do {
                try file.seek(toOffset: UInt64(at))
                guard let data = try file.read(upToCount: min(piece.upperBound, end, at + 262_144) - at), !data.isEmpty else { throw CocoaError(.fileReadUnknown) }
                wanted.respond(with: data)
            } catch { request.finishLoading(with: error); return true }
        }
        request.finishLoading(); return true
    }
}
