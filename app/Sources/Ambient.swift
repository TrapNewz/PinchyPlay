// Ambient mode: on a black page some light from the video falls on what is around it.

import AVFoundation
import CoreImage
import Observation
import RustTubeCore
import SwiftUI

@MainActor @Observable
final class Ambient {
    static let shared = Ambient()

    /// The video in the middle of the light it throws. Tiny, the screen makes it large and soft.
    private(set) var light: CGImage?
    private var savesPower = ProcessInfo.processInfo.isLowPowerModeEnabled

    @ObservationIgnored private var looking: Task<Void, Never>?
    @ObservationIgnored private var source: (item: AVPlayerItem, output: AVPlayerItemVideoOutput)?
    @ObservationIgnored private var changed = Date.distantPast

    /// Rarely, because it is only light, and each look needs power.
    private static let pause = 2.0
    /// A bit less, so that each change is done before the next one.
    static let fade = 1.8

    private init() {
        NotificationCenter.default.addObserver(forName: .NSProcessInfoPowerStateDidChange, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { Ambient.shared.savesPower = ProcessInfo.processInfo.isLowPowerModeEnabled }
        }
    }

    /// Any black page, whichever theme made it black. Light only shows on that.
    func isWanted(on palette: Palette) -> Bool {
        guard Watching.shared.isAmbient, !savesPower, !UIAccessibility.isReduceTransparencyEnabled else { return false }
        var (red, green, blue): (CGFloat, CGFloat, CGFloat) = (1, 1, 1)
        UIColor(palette[.surface]).getRed(&red, green: &green, blue: &blue, alpha: nil)
        return max(red, green, blue) < 0.02
    }

    /// The thumbnail is there before the video is.
    func begin(with picture: UIImage) {
        guard Watching.shared.isAmbient, let picture = picture.cgImage else { return }
        changed = Date()
        let video = PlayerModel.shared.item?.id
        Task {
            guard let light = await Self.light(of: CIImage(cgImage: picture)), PlayerModel.shared.item?.id == video else { return }
            self.light = light
        }
    }

    /// Looks at the video from time to time, as long as someone sees the light.
    func follow(_ isOn: Bool) {
        looking?.cancel()
        looking = nil
        guard isOn else { return letGo() }
        looking = Task {
            while !Task.isCancelled {
                // Whoever wants things to stay still gets one light for each video.
                if Motion.isOff, light != nil { return letGo() }
                let rest = Self.pause + changed.timeIntervalSinceNow
                try? await Task.sleep(for: .seconds(max(rest, 0.4)))
                if !Task.isCancelled, rest <= 0.4 { await look() }
            }
        }
    }

    func end() {
        follow(false)
        light = nil
    }

    private func look() async {
        // The page has no video then.
        guard !PiP.shared.isActive else {
            letGo()
            light = nil
            return
        }
        guard let item = PlayerModel.shared.player.currentItem, item.status == .readyToPlay else { return }
        if source?.item !== item {
            letGo()
            let output = AVPlayerItemVideoOutput(pixelBufferAttributes: nil)
            item.add(output)
            source = (item, output)
        }
        guard let picture = source?.output.copyPixelBuffer(forItemTime: item.currentTime(), itemTimeForDisplay: nil) else { return }
        guard let light = await Self.light(of: CIImage(cvPixelBuffer: picture)), !Task.isCancelled else { return }
        changed = Date()
        self.light = light
    }

    /// Nothing may ask for pictures while nobody sees them, above all not in the background.
    private func letGo() {
        if let source { source.item.remove(source.output) }
        source = nil
    }

    nonisolated private static let canvas = CIContext(options: [.cacheIntermediates: false, .priorityRequestLow: true])

    /// The graphics chip makes the picture small, so that the core only gets a handful of pixels.
    nonisolated private static func light(of picture: CIImage) async -> CGImage? {
        let (width, height) = (32, 18)
        let size = picture.extent.size
        guard size.width > 0, size.height > 0, let space = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
        let small = picture.clampedToExtent().transformed(
            by: CGAffineTransform(scaleX: CGFloat(width) / size.width, y: CGFloat(height) / size.height), highQualityDownsample: true
        )
        var pixels = Data(count: width * height * 4)
        pixels.withUnsafeMutableBytes { bytes in
            guard let start = bytes.baseAddress else { return }
            canvas.render(small, toBitmap: start, rowBytes: width * 4, bounds: CGRect(x: 0, y: 0, width: width, height: height), format: .RGBA8, colorSpace: space)
        }
        guard let light = Core.call(rt_glow, pixels), let source = CGDataProvider(data: light as CFData) else { return nil }
        return CGImage(
            width: Glow.wide, height: Glow.high, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: Glow.wide * 4, space: space,
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue), provider: source, decode: nil, shouldInterpolate: true, intent: .defaultIntent
        )
    }
}

/// The light behind the page of a video.
struct Glow: View {
    /// Where the video is.
    var video: CGRect
    /// The large player is open, and there is a page around the video.
    var isSeen: Bool
    @State private var ambient = Ambient.shared
    @State private var model = PlayerModel.shared
    @Environment(\.palette) private var palette
    @Environment(\.scenePhase) private var phase

    /// The same numbers as in core/src/glow.rs. The video is 32 of them wide, with 16 around it.
    static let wide = 64
    static let high = 50

    var body: some View {
        let isWanted = ambient.isWanted(on: palette)
        // On top of something without a size of its own, or the light would make the page wider.
        Color.clear
            .overlay(alignment: .topLeading) {
                if isWanted {
                    Light(picture: ambient.light)
                        .frame(width: video.width * 2, height: video.width * 2 * CGFloat(Self.high) / CGFloat(Self.wide))
                        .offset(x: video.minX - video.width / 2, y: video.minY - video.width / 2)
                        .transition(.opacity)
                }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .onChange(of: isWanted && isSeen && phase == .active && model.isPlaying && model.hasPicture, initial: true) { _, isOn in ambient.follow(isOn) }
            .onDisappear { ambient.end() }
    }
}

/// iOS fades from one picture to the next by itself, without the app having to draw each step.
private struct Light: UIViewRepresentable {
    var picture: CGImage?

    /// Fading needs something to begin with.
    private static let dark = CGContext(
        data: nil, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
    )?.makeImage()

    final class Coordinator { var shown: CGImage? }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> UIView { UIView() }

    func updateUIView(_ view: UIView, context: Context) {
        let before = context.coordinator.shown
        guard before !== picture else { return }
        context.coordinator.shown = picture
        view.layer.contents = picture ?? Self.dark
        guard !Motion.isOff else { return }
        let fade = CABasicAnimation(keyPath: "contents")
        fade.fromValue = before ?? Self.dark
        fade.toValue = picture ?? Self.dark
        fade.duration = Ambient.fade
        // Slow light needs few steps.
        fade.preferredFrameRateRange = CAFrameRateRange(minimum: 10, maximum: 30, preferred: 15)
        view.layer.add(fade, forKey: "light")
    }
}
