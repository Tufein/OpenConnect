import SwiftUI
import UIKit

/// Weergavekeuze uit Settings (ontwerp §1.4): systeem volgt iOS,
/// dark/light forceren de modus.
enum ThemeMode: String, CaseIterable, Sendable {
    case system
    case dark
    case light
}

/// EDITORIAL + OLIVE, 1-op-1 uit het ontwerp (docs/IOS-DESIGN.md §1).
/// Eén stijl, één palet; `Theme.make(mode:)` kiest dark of light.
/// De afgeleide rollen zijn vooraf berekend (identieke hex op iOS en
/// Android) — er wordt nergens gemixt met `.opacity` voor semantische
/// kleuren.
struct Theme: Sendable {
    struct Colors: Sendable {
        let primary: Color
        let secondary: Color
        let tertiary: Color
        let background: Color
        let surface: Color
        let text: Color
        let onAccent: Color
        let textSecondary: Color
        let outline: Color
        let outlineVariant: Color
        let surfaceVariant: Color
        let surfaceContainerHigh: Color
        let surfaceContainerHighest: Color
        let inverseSurface: Color
        let inverseOnSurface: Color
    }

    struct Metrics: Sendable {
        let steps: Color
        let heart: Color
        let stress: Color
        let battery: Color
        let sleep: Color
        let distance: Color
        let calories: Color
        let readiness: Color
    }

    /// 16 typografie-slots. De eerste 15 zijn de ontwerp-slots uit
    /// EditorialTypography (docs/IOS-DESIGN.md §1.5); `caption` is er als
    /// 16e bij gekomen voor bronlabels en bijschriften. Fonts zijn nog
    /// niet gebundeld (zie Theme+Typography): zonder fontbestanden valt
    /// elke slot terug op de systeem-serif/-sans in dezelfde grootte.
    struct Typography: Sendable {
        let displayLarge: Font
        let displayMedium: Font
        let displaySmall: Font
        let headlineLarge: Font
        let headlineMedium: Font
        let headlineSmall: Font
        let titleLarge: Font
        let titleMedium: Font
        let titleSmall: Font
        let bodyLarge: Font
        let bodyMedium: Font
        let bodySmall: Font
        let labelLarge: Font
        let labelMedium: Font
        let labelSmall: Font
        let caption: Font
    }

    struct Shapes: Sendable {
        let extraSmall: CGFloat = 10
        let small: CGFloat = 14
        let medium: CGFloat = 18
        let large: CGFloat = 24
        let extraLarge: CGFloat = 28
        let pill: CGFloat = 999
    }

    struct Spacing: Sendable {
        let gutter: CGFloat = 20
        let cardPadding: CGFloat = 14
        let sectionGap: CGFloat = 8
        let rowGap: CGFloat = 10
        let minTapTarget: CGFloat = 48
        let hairline: CGFloat = 1
    }

    let colors: Colors
    let metrics: Metrics
    let type: Typography
    let shapes: Shapes
    let spacing: Spacing
}

private struct ThemeKey: EnvironmentKey {
    static let defaultValue = Theme.make(mode: .dark)
}

extension EnvironmentValues {
    var theme: Theme {
        get { self[ThemeKey.self] }
        set { self[ThemeKey.self] = newValue }
    }
}

extension Color {
    /// `Color(0xFFRRGGBB)` zoals in Theme.kt/Android, als vaste sRGB.
    init(hex: UInt32) {
        let r = Double((hex >> 16) & 0xFF) / 255
        let g = Double((hex >> 8) & 0xFF) / 255
        let b = Double(hex & 0xFF) / 255
        self.init(.sRGB, red: r, green: g, blue: b, opacity: 1)
    }
}
