// Colors, type and springs in Material style. The colors are worked out by the
// core with Google's own color math.

import Observation
import RustTubeCore
import SwiftUI

/// Material's names for what a color is for.
enum Tone: String {
    case primary
    case onPrimary = "on-primary"
    case primaryContainer = "primary-container"
    case onPrimaryContainer = "on-primary-container"
    case secondaryContainer = "secondary-container"
    case onSecondaryContainer = "on-secondary-container"
    case tertiary
    case surface
    case surfaceLow = "surface-low"
    case surfaceContainer = "surface-container"
    case surfaceHigh = "surface-high"
    case surfaceHighest = "surface-highest"
    case onSurface = "on-surface"
    case onSurfaceVariant = "on-surface-variant"
    case outline
    case outlineVariant = "outline-variant"
    case inverseSurface = "inverse-surface"
    case inverseOnSurface = "inverse-on-surface"
}

struct Palette: Equatable {
    private var colors: [String: Color]

    init(_ hex: [String: String]) { colors = hex.mapValues { Color(hex: $0) } }

    subscript(_ tone: Tone) -> Color { colors[tone.rawValue] ?? .gray }
}

extension Color {
    init(hex: String) {
        let number = UInt32(hex.dropFirst(), radix: 16) ?? 0x808080
        self.init(
            red: Double(number >> 16 & 0xFF) / 255,
            green: Double(number >> 8 & 0xFF) / 255,
            blue: Double(number & 0xFF) / 255
        )
    }
}

extension EnvironmentValues {
    @Entry var palette = ThemeStore.first.dark
}

struct ColorChoice: Identifiable {
    var id: String
    var name: String
    var light: Palette
    var dark: Palette
    /// Without a light side, whatever the phone says.
    var isAlwaysBlack: Bool
}

@MainActor @Observable
final class ThemeStore {
    static let shared = ThemeStore()

    enum Mode: String, CaseIterable { case system, light, dark }
    enum Movement: String, CaseIterable { case expressive, calm, off }
    /// What the app is made of, see Glass.swift.
    enum Style: String, CaseIterable { case material, glass }

    private(set) var light: Palette
    private(set) var dark: Palette
    private(set) var choices: [ColorChoice]

    /// One of the ids in [choices].
    var color: String { didSet { save(color, "color"); paint() } }
    /// `#rrggbb`, for "Your own".
    var custom: String { didSet { save(custom, "custom"); paint() } }
    /// `#rrggbb`, from the thumbnail of the video that is playing.
    var video: String {
        didSet {
            // It could tell what somebody watched.
            if Profiles.shared.drawer.isKept { save(video, "video") }
            if color == "video" { paint() }
        }
    }
    var mode: Mode { didSet { save(mode.rawValue, "mode") } }
    /// Dark is really black then.
    var isBlack: Bool { didSet { UserDefaults.standard.set(isBlack, forKey: "black"); paint() } }
    var style: Style { didSet { save(style.rawValue, "style") } }
    /// How frosted the glass is: 0 is clear, 1 hides nearly everything behind it.
    var frost: Double { didSet { UserDefaults.standard.set(frost, forKey: "frost") } }
    var movement: Movement { didSet { save(movement.rawValue, "movement") } }

    var isAlwaysBlack: Bool { choices.first { $0.id == color }?.isAlwaysBlack ?? false }

    /// Whether the app is dark, on a phone that looks like this.
    func isDark(on phone: ColorScheme) -> Bool { isAlwaysBlack || (mode == .system ? phone == .dark : mode == .dark) }

    /// Whether the page behind everything is really black. `scheme` is the one of the app.
    func isBlack(in scheme: ColorScheme) -> Bool { isAlwaysBlack || scheme == .dark && isBlack }

    /// What iOS makes its own things in, nil for what the phone says.
    var wished: ColorScheme? { isAlwaysBlack || mode == .dark ? .dark : mode == .light ? .light : nil }

    /// What the core answers.
    struct Painted {
        var light: Palette
        var dark: Palette
        var choices: [ColorChoice]
    }

    nonisolated static let first = paint(color: "blue", custom: "#00897b", video: "#4285f4", black: false)

    private init() {
        let saved = UserDefaults.standard
        color = saved.string(forKey: "color") ?? "blue"
        custom = saved.string(forKey: "custom") ?? "#00897b"
        video = saved.string(forKey: "video") ?? "#4285f4"
        style = saved.string(forKey: "style").flatMap(Style.init) ?? .material
        frost = saved.object(forKey: "frost") as? Double ?? 0.3
        isBlack = saved.bool(forKey: "black")
        mode = saved.string(forKey: "mode").flatMap(Mode.init) ?? .system
        movement = saved.string(forKey: "movement").flatMap(Movement.init) ?? .expressive
        light = Self.first.light
        dark = Self.first.dark
        choices = Self.first.choices
        paint()
    }

    private func save(_ value: String, _ key: String) { UserDefaults.standard.set(value, forKey: key) }

    /// Another profile doesn't wear the colors of the last one's video.
    func forgetVideo() { video = "#4285f4" }

    private func paint() {
        let painted = Self.paint(color: color, custom: custom, video: video, black: isBlack)
        withAnimation(.easeInOut(duration: 0.35)) {
            light = painted.light
            dark = painted.dark
            choices = painted.choices
        }
    }

    nonisolated private static func paint(color: String, custom: String, video: String, black: Bool) -> Painted {
        struct Wish: Encodable {
            var color: String
            var custom: String
            var video: String
            var black: Bool
        }
        struct Answer: Decodable {
            struct Choice: Decodable {
                var id: String
                var name: String
                var light: [String: String]
                var dark: [String: String]
                var always_black: Bool
            }
            var light: [String: String]
            var dark: [String: String]
            var choices: [Choice]
        }
        let wish = (try? JSONEncoder().encode(Wish(color: color, custom: custom, video: video, black: black))) ?? Data()
        guard let answer: Answer = Core.value(rt_theme, wish) else {
            return Painted(light: Palette([:]), dark: Palette([:]), choices: [])
        }
        return Painted(
            light: Palette(answer.light),
            dark: Palette(answer.dark),
            choices: answer.choices.map {
                ColorChoice(id: $0.id, name: $0.name, light: Palette($0.light), dark: Palette($0.dark), isAlwaysBlack: $0.always_black)
            }
        )
    }

    /// Takes the color that suits a picture best.
    func follow(_ picture: UIImage) {
        guard let image = picture.cgImage else { return }
        let (width, height) = (96, 54)
        var pixels = Data(count: width * height * 4)
        let drawn = pixels.withUnsafeMutableBytes { bytes -> Bool in
            guard let canvas = CGContext(
                data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
            ) else { return false }
            canvas.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return }
        // Without transparency the fourth byte holds anything, and the core only takes solid pixels.
        for alpha in stride(from: 3, to: pixels.count, by: 4) { pixels[alpha] = 255 }
        if let seed = Core.text(rt_seed, pixels) { video = seed }
    }
}

/// Material 3 Expressive describes movement as springs. "Spatial" ones move and
/// reshape things and may bounce, "effect" ones change color and never do. The
/// numbers are the ones in PinchyPlay's extension.
@MainActor
enum Motion {
    static var spatialFast: Animation { spatial(expressive: (0.6, 800), calm: (0.9, 1400)) }
    static var spatial: Animation { spatial(expressive: (0.8, 380), calm: (0.9, 700)) }
    static var spatialSlow: Animation { spatial(expressive: (0.8, 200), calm: (0.9, 300)) }
    static var effect: Animation { isOff ? .linear(duration: 0) : spring(1, 1600) }

    /// Things stay where they are when the phone or the person asks for that.
    static var isOff: Bool { ThemeStore.shared.movement == .off || UIAccessibility.isReduceMotionEnabled }

    private static func spatial(expressive: (Double, Double), calm: (Double, Double)) -> Animation {
        if isOff { return .linear(duration: 0) }
        let (damping, stiffness) = ThemeStore.shared.movement == .calm ? calm : expressive
        return spring(damping, stiffness)
    }

    private static func spring(_ damping: Double, _ stiffness: Double) -> Animation {
        // This kind goes on with the speed things have already, also a finger's.
        .spring(Spring(mass: 1, stiffness: stiffness, damping: 2 * damping * stiffness.squareRoot()))
    }
}

extension Font {
    /// Google Sans Flex, in sizes that follow the phone's text size.
    static func google(_ size: CGFloat, _ weight: Font.Weight = .regular, like style: Font.TextStyle = .body) -> Font {
        .custom("GoogleSansFlex-Regular", size: size, relativeTo: style).weight(weight)
    }

    static let headline1 = google(28, .bold, like: .title)
    static let title1 = google(20, .semibold, like: .title3)
    static let title2 = google(16, .semibold, like: .headline)
    static let words = google(15, like: .body)
    static let label = google(14, .medium, like: .subheadline)
    static let small = google(13, like: .footnote)
}
