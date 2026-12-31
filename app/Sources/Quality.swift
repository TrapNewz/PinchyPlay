// How sharp a video may get. Apple's player follows these limits while it plays, so nothing
// has to start anew. The iPhone and the Apple TV app both use this.

import AVFoundation

@MainActor
enum Quality {
    /// The longest side of the picture for a chosen height, 0 for no limit. A height counts the
    /// shorter side, so that a tall video and a wide one mean the same by "720p". Without that
    /// height it is the next lower one, or the smallest there is.
    static func side(_ height: Int?, _ streams: [Stream]) -> Int {
        guard let height, !streams.isEmpty else { return 0 }
        let sorted = streams.sorted { $0.size < $1.size }
        let best = sorted.last { $0.size <= height } ?? sorted[0]
        return max(best.width, best.height)
    }

    /// 0 takes the limit away.
    static func limit(_ item: AVPlayerItem, to side: Int) {
        let most = CGSize(width: side, height: side)
        if item.preferredMaximumResolution != most { item.preferredMaximumResolution = most }
    }
}
