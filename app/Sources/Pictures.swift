// Loads thumbnails without holding up scrolling: pictures are fetched, made small
// and decoded away from the main thread, so drawing them costs next to nothing.

import ImageIO
import RustTubeCore
import SwiftUI

actor Pictures {
    static let shared = Pictures()

    /// Ready to draw. Emptied by iOS when memory gets tight.
    private nonisolated(unsafe) static let ready: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.totalCostLimit = 120_000_000
        return cache
    }()

    private let session: URLSession = {
        let setup = URLSessionConfiguration.default
        setup.httpCookieStorage = nil
        setup.httpShouldSetCookies = false
        setup.urlCache = URLCache(memoryCapacity: 8_000_000, diskCapacity: 200_000_000, directory: nil)
        setup.requestCachePolicy = .returnCacheDataElseLoad
        setup.httpMaximumConnectionsPerHost = 8
        setup.timeoutIntervalForRequest = 20
        return URLSession(configuration: setup)
    }()

    /// For the anonymous profile. It keeps nothing on the disk.
    private let secret: URLSession = {
        let setup = URLSessionConfiguration.ephemeral
        setup.httpCookieStorage = nil
        setup.httpShouldSetCookies = false
        setup.requestCachePolicy = .returnCacheDataElseLoad
        setup.httpMaximumConnectionsPerHost = 8
        setup.timeoutIntervalForRequest = 20
        return URLSession(configuration: setup)
    }()
    private var isKept: Bool?

    /// What the anonymous profile saw is gone when it is left.
    func changeProfile(isKept: Bool) {
        self.isKept = isKept
        secret.configuration.urlCache?.removeAllCachedResponses()
        Self.ready.removeAllObjects()
    }

    private var loading: [String: Task<UIImage?, Never>] = [:]
    /// YouTube has no picture there, so nobody asks a second time.
    private var missing: Set<String> = []

    private nonisolated static func name(_ address: String, _ width: CGFloat) -> String { "\(Int(width)) \(address)" }

    nonisolated static func atHand(_ address: String?, width: CGFloat) -> UIImage? {
        address.flatMap { ready.object(forKey: name($0, width) as NSString) }
    }

    /// With the account, or what was watched here, the pictures go, too.
    func forget() {
        session.configuration.urlCache?.removeAllCachedResponses()
        Self.ready.removeAllObjects()
    }

    /// `width` is in pixels.
    func picture(_ address: String, width: CGFloat) async -> UIImage? {
        if let image = Self.atHand(address, width: width) { return image }
        let name = Self.name(address, width)
        if let task = loading[name] { return await task.value }
        // Lists name small ones, and there often is a sharp one. The core knows where.
        let all = Self.addresses(address, width).filter { !missing.contains($0) }
        let isKept: Bool
        if let known = self.isKept { isKept = known } else { isKept = await Profiles.shared.drawer.isKept }
        let session = isKept ? session : secret
        let task = Task.detached(priority: .userInitiated) { [session] () -> UIImage? in
            for one in all {
                guard let url = URL(string: one), let (data, response) = try? await session.data(from: url) else { continue }
                let status = (response as? HTTPURLResponse)?.statusCode
                if status == 200, let image = Self.small(data, width) { return image }
                if status == 404 { await self.miss(one) }
            }
            return nil
        }
        loading[name] = task
        let image = await task.value
        loading[name] = nil
        if let image, let pixels = image.cgImage {
            Self.ready.setObject(image, forKey: name as NSString, cost: pixels.bytesPerRow * pixels.height)
        }
        return image
    }

    private func miss(_ address: String) { missing.insert(address) }

    private nonisolated static func addresses(_ address: String, _ width: CGFloat) -> [String] {
        struct Wish: Encodable {
            var address: String
            var pixels: Double
        }
        return (try? JSONEncoder().encode(Wish(address: address, pixels: width))).flatMap { Core.value(rt_pictures, $0) } ?? [address]
    }

    private nonisolated static func small(_ data: Data, _ width: CGFloat) -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: width,
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
        else { return nil }
        return UIImage(cgImage: image)
    }
}

/// A picture from the internet that fills its frame. `width` is how wide it is
/// drawn, in points.
struct Picture: View {
    var address: String?
    var width: CGFloat
    @State private var image: UIImage?
    @State private var shown: String?
    @Environment(\.displayScale) private var scale
    @Environment(\.palette) private var palette

    var body: some View {
        // A picture that is there already must not fade in again while scrolling back.
        let picture = image ?? Pictures.atHand(address, width: width * scale)
        palette[.surfaceHigh]
            .overlay {
                if let picture {
                    Image(uiImage: picture).resizable().scaledToFill().transition(.opacity)
                }
            }
            .clipped()
            .task(id: "\(Int(width * scale)) \(address ?? "")") {
                // Held here as well: iOS empties the common store when it likes.
                if let ready = Pictures.atHand(address, width: width * scale) {
                    (image, shown) = (ready, address)
                    return
                }
                // The same in another size stays until the sharp one is there.
                if shown != address { image = nil }
                shown = address
                guard let address else { return }
                // The internet can be gone for a moment.
                for wait in [0.0, 2, 6, 15] {
                    if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
                    guard !Task.isCancelled else { return }
                    guard let loaded = await Pictures.shared.picture(address, width: width * scale) else { continue }
                    if !Task.isCancelled { withAnimation(.easeOut(duration: 0.18)) { image = loaded } }
                    return
                }
            }
            .accessibilityHidden(true)
    }
}

struct Avatar: View {
    var channel: Channel?
    var size: CGFloat = 40
    /// One of its videos, for a list that doesn't even say which channel it is.
    var video: String?
    @Environment(\.palette) private var palette

    var body: some View {
        let picture = channel?.avatar ?? Subscribed.shared.picture(of: channel) ?? Logos.shared.picture(of: channel)
        Group {
            if let picture {
                Picture(address: picture, width: size)
            } else {
                Text(channel?.name.first.map { String($0).uppercased() } ?? "")
                    .font(.google(size * 0.42, .semibold))
                    .foregroundStyle(palette[.onPrimaryContainer])
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(palette[.primaryContainer])
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .task(id: picture == nil ? channel : nil) {
            if picture == nil, let channel { await Logos.shared.look(for: channel, video: video) }
        }
    }
}
