// A video on its way into Apple's player. The iPhone and the Apple TV app both use this.

import AVFoundation
import RustTubeCore
import VideoToolbox

/// A video ready for Apple's player, for whoever only wants to play it.
@MainActor
final class Opened {
    let item: AVPlayerItem
    /// The player doesn't keep it, so this has to.
    private let playlists: Playlists
    /// These are our own streams, and not a playlist YouTube made.
    let isOurs: Bool
    private let output = AVPlayerItemVideoOutput(pixelBufferAttributes: nil)

    /// `first` is the height it starts with, and `only` the one height it may have.
    init?(_ loaded: Loaded, first: Int? = nil, only: Int? = nil) {
        let video = loaded.player
        let options = [AVURLAssetHTTPUserAgentKey: YouTube.agent]
        playlists = Playlists(loaded)
        (playlists.first, playlists.only) = (first, only)
        isOurs = !video.live && !video.video.isEmpty && video.audio != nil
        if isOurs {
            let asset = AVURLAsset(url: URL(string: "rusttube://stream/master.m3u8")!, options: options)
            asset.resourceLoader.setDelegate(playlists, queue: .global(qos: .userInitiated))
            item = AVPlayerItem(asset: asset)
            // Its index is there already. Left to itself iOS takes another one, and has to wait for that.
            item.startsOnFirstEligibleVariant = true
        } else if let url = (video.hls ?? video.simple).flatMap({ URL(string: $0) }) {
            item = AVPlayerItem(asset: AVURLAsset(url: url, options: options))
        } else {
            return nil
        }
        // Asks for nothing by itself, it only makes `still` possible.
        item.add(output)
    }

    /// The picture that is on the screen, for the moment until a new item has one.
    func still() -> CGImage? {
        guard let picture = output.copyPixelBuffer(forItemTime: item.currentTime(), itemTimeForDisplay: nil) else { return nil }
        var image: CGImage?
        VTCreateCGImageFromCVPixelBuffer(picture, options: nil, imageOut: &image)
        return image
    }
}

/// The last few videos, kept on this phone only. Without an account they are
/// what the recommendations are made from.
enum Watched {
    static var isKept: Bool {
        get { UserDefaults.standard.object(forKey: "keepsWatched") as? Bool ?? true }
        set {
            UserDefaults.standard.set(newValue, forKey: "keepsWatched")
            if !newValue { clear() }
        }
    }

    static var all: [String] { UserDefaults.standard.stringArray(forKey: "watched") ?? [] }

    static func add(_ video: String) {
        guard isKept else { return }
        let rest = all.filter { $0 != video }
        UserDefaults.standard.set(Array(([video] + rest).prefix(30)), forKey: "watched")
    }

    static func clear() { UserDefaults.standard.removeObject(forKey: "watched") }
}

/// Answers Apple's player when it asks for a playlist. The core writes them; the
/// video itself comes straight from YouTube's servers.
final class Playlists: NSObject, AVAssetResourceLoaderDelegate, @unchecked Sendable {
    private let loaded: Loaded
    /// The player starts with it.
    var first: Int?
    /// No other quality at all.
    var only: Int?
    /// The server doesn't take the addresses anymore. Apple's player only hears that something went wrong.
    var refused: (@Sendable () -> Void)?

    init(_ loaded: Loaded) { self.loaded = loaded }

    #if DEBUG
    private let born = Date()
    #endif

    func resourceLoader(
        _ loader: AVAssetResourceLoader, shouldWaitForLoadingOfRequestedResource request: AVAssetResourceLoadingRequest
    ) -> Bool {
        guard let url = request.request.url, url.scheme == "rusttube" else { return false }
        let name = url.deletingPathExtension().lastPathComponent
        nonisolated(unsafe) let request = request
        #if DEBUG
        let asked = Int(-born.timeIntervalSinceNow * 1000)
        #endif
        Task {
            do {
                let list = try await playlist(name)
                #if DEBUG
                FileHandle.standardError.write(Data("[list] \(name) after \(Int(-born.timeIntervalSinceNow * 1000)) ms, asked at \(asked)\n".utf8))
                #endif
                request.contentInformationRequest?.contentType = "public.m3u-playlist"
                request.contentInformationRequest?.contentLength = Int64(list.count)
                request.contentInformationRequest?.isByteRangeAccessSupported = false
                request.dataRequest?.respond(with: list)
                request.finishLoading()
            } catch {
                // The player has to know if only the internet is gone.
                request.finishLoading(with: Problem.isGone(error) ? URLError(.networkConnectionLost) : URLError(.cannotParseResponse))
            }
        }
        return true
    }

    private func playlist(_ name: String) async throws -> Data {
        guard let itag = Int(name) else {
            guard let list = Core.call(rt_master, Core.joined(Loaded.Phone(voice: loaded.voice, first: first, only: only), loaded.reply)) else { throw Problem.unreadable }
            return list
        }
        let all = loaded.player.video + [loaded.player.audio].compactMap { $0 }
        guard let stream = all.first(where: { $0.itag == itag }) else { throw Problem.unreadable }
        let index: Data
        do {
            index = try await YouTube.shared.index(of: stream)
        } catch Problem.refused(400..<410) {
            refused?()
            throw Problem.unreadable
        }
        guard let list = Core.call(rt_pieces, Core.joined(Loaded.Phone(voice: loaded.voice, itag: itag, reply: loaded.reply.count), loaded.reply, index)) else { throw Problem.unreadable }
        #if DEBUG
        return spoiled(list)
        #else
        return list
        #endif
    }

    #if DEBUG
    /// `TryBreaks` in Info.plist, like 2: the first two times a video is loaded, the server refuses
    /// everything after 15 seconds, and then after 30. For trying what happens then.
    nonisolated(unsafe) private static var loads = 0
    private let load: Int = { loads += 1; return loads }()

    private func spoiled(_ list: Data) -> Data {
        guard load <= Bundle.main.object(forInfoDictionaryKey: "TryBreaks") as? Int ?? 0 else { return list }
        var at = 0.0
        let lines = String(decoding: list, as: UTF8.self).split(separator: "\n", omittingEmptySubsequences: false).map { line -> String in
            if line.hasPrefix("#EXTINF:") { at += Double(line.dropFirst(8).dropLast()) ?? 0 }
            guard line.hasPrefix("https://"), at > Double(load) * 15 else { return String(line) }
            return line.replacingOccurrences(of: "&sig=", with: "&sig=x").replacingOccurrences(of: "&lsig=", with: "&lsig=x")
        }
        return Data(lines.joined(separator: "\n").utf8)
    }
    #endif
}
