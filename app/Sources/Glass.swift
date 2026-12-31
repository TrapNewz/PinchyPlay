// The theme "Liquid Glass". Every surface of the app is drawn with `paper`, so that one
// setting changes all of them: solid Material colors, or glass that shows what is behind.

import SwiftUI

extension EnvironmentValues {
    @Entry var isGlass = false
    /// See `ThemeStore.frost`.
    @Entry var frost = 0.3
}

extension View {
    /// What a button, a card or a bar is made of. `tint` is how much of the color the glass
    /// takes on, `presses` lets it answer a finger.
    func paper(_ color: Color, in shape: some InsettableShape, tint: Double = 0, presses: Bool = false) -> some View {
        modifier(Paper(color: color, shape: shape, tint: tint, presses: presses))
    }

    /// Around buttons that stand side by side. Glass can't show other glass, so they have to
    /// share what is behind them. It is also quicker than one after the other. `spacing` is
    /// the one between them: closer ones would flow together.
    func glassGroup(_ spacing: CGFloat) -> some View { modifier(GlassGroup(spacing: spacing)) }

    /// For what floats above every tab. Shorts are black in light mode, too, and glass shows that,
    /// so dark letters on it could hardly be seen.
    func brightOverShorts() -> some View { modifier(BrightOverShorts()) }

    /// The same for a sheet. iOS makes sheets of glass by itself, if nothing lies in them.
    func sheetPaper(_ color: Color) -> some View { modifier(SheetPaper(color: color)) }
}

private struct Paper<Form: InsettableShape>: ViewModifier {
    var color: Color
    var shape: Form
    var tint: Double
    var presses: Bool
    @Environment(\.isGlass) private var isGlass
    @Environment(\.frost) private var frost
    @Environment(\.palette) private var palette

    /// Up to here Apple's clear glass, from here on its normal one with more and more behind it.
    private static var clear: Double { 0.2 }

    /// What lies behind the glass, so that less shines through.
    private var veil: Color { palette[.surfaceHigh].opacity(max(frost - 0.3, 0) / 0.7 * 0.92) }

    /// A thin white over black would only be grey, and the black letters on it hard to read.
    private var strength: Double { tint > 0 && ThemeStore.shared.isAlwaysBlack ? max(tint, 0.85) : tint }

    func body(content: Content) -> some View {
        if !isGlass {
            content.background(color, in: shape)
        } else if #available(iOS 26, *) {
            content
                .glassEffect((frost < Self.clear ? Glass.clear : .regular).tint(strength > 0 ? color.opacity(strength) : nil).interactive(presses), in: shape)
                .background(veil, in: shape)
        } else {
            // Before iOS 26 there is no liquid glass, this is the frosted kind.
            content
                .background(color.opacity(strength * 0.7), in: shape)
                .background(veil, in: shape)
                .background(.ultraThinMaterial, in: shape)
                .overlay {
                    shape.strokeBorder(
                        LinearGradient(colors: [.white.opacity(0.45), .white.opacity(0.08)], startPoint: .top, endPoint: .bottom),
                        lineWidth: 0.8
                    )
                    .allowsHitTesting(false)
                }
        }
    }
}

private struct GlassGroup: ViewModifier {
    var spacing: CGFloat
    @Environment(\.isGlass) private var isGlass

    func body(content: Content) -> some View {
        if isGlass, #available(iOS 26, *) {
            GlassEffectContainer(spacing: spacing) { content }
        } else {
            content
        }
    }
}

private struct BrightOverShorts: ViewModifier {
    @State private var theme = ThemeStore.shared
    @State private var router = Router.shared
    @Environment(\.palette) private var palette
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        let isBright = theme.style == .glass && router.showsShorts
        content
            .environment(\.palette, isBright ? theme.dark : palette)
            .environment(\.colorScheme, isBright ? .dark : scheme)
    }
}

private struct SheetPaper: ViewModifier {
    var color: Color
    @Environment(\.isGlass) private var isGlass

    func body(content: Content) -> some View {
        if !isGlass {
            content.background(color)
        } else if #available(iOS 26, *) {
            content
        } else {
            content.presentationBackground(.ultraThinMaterial)
        }
    }
}

/// What lies behind everything. Glass over one flat color looks like nothing, so with that
/// theme there is some light in the colors of the app.
struct Ground: View {
    @State private var theme = ThemeStore.shared
    @Environment(\.colorScheme) private var scheme
    @Environment(\.isGlass) private var isGlass
    @Environment(\.palette) private var palette

    var body: some View {
        ZStack {
            palette[.surface]
            // Black means black.
            if isGlass, !theme.isBlack(in: scheme) {
                glow(palette[.primary], 0.38, UnitPoint(x: 0.05, y: 0.02), 420)
                glow(palette[.tertiary], 0.32, UnitPoint(x: 1, y: 0.38), 380)
                glow(palette[.primaryContainer], 0.55, UnitPoint(x: 0.1, y: 0.95), 460)
            }
        }
    }

    private func glow(_ color: Color, _ strength: Double, _ place: UnitPoint, _ size: CGFloat) -> some View {
        RadialGradient(colors: [color.opacity(strength), color.opacity(0)], center: place, startRadius: 0, endRadius: size)
    }
}
