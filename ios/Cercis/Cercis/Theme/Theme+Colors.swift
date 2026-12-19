import SwiftUI

extension Theme {
    /// De OLIVE-tabellen uit docs/IOS-DESIGN.md §1.2/§1.3, 1-op-1 de
    /// hexwaarden van Android Theme.kt (containers vooraf berekend).
    static func make(mode: ThemeMode) -> Theme {
        switch mode {
        case .dark:
            return Theme(
                colors: Colors(
                    primary: Color(hex: 0xB9C7A9),
                    secondary: Color(hex: 0xD6C5A0),
                    tertiary: Color(hex: 0x9CB0B5),
                    background: Color(hex: 0x10120E),
                    surface: Color(hex: 0x191C16),
                    text: Color(hex: 0xF1ECE0),
                    onAccent: Color(hex: 0x10120E),
                    textSecondary: Color(hex: 0xAEABA1),
                    outline: Color(hex: 0x5A5C56),
                    outlineVariant: Color(hex: 0x262823),
                    surfaceVariant: Color(hex: 0x21241D),
                    surfaceContainerHigh: Color(hex: 0x1F231C),
                    surfaceContainerHighest: Color(hex: 0x23271F),
                    inverseSurface: Color(hex: 0xF1ECE0),
                    inverseOnSurface: Color(hex: 0x10120E)
                ),
                metrics: Metrics(
                    steps: Color(hex: 0xA8BE91),
                    heart: Color(hex: 0xCF9C92),
                    stress: Color(hex: 0xD2B073),
                    battery: Color(hex: 0x9BAFBF),
                    sleep: Color(hex: 0xB0A3C9),
                    distance: Color(hex: 0x8FB8AC),
                    calories: Color(hex: 0xD8BE93),
                    readiness: Color(hex: 0xC3D3A3)
                ),
                type: Typography.make(),
                shapes: Shapes(),
                spacing: Spacing()
            )
        case .light, .system:
            // `.system` zonder trait-context valt hier op light terug;
            // de root kiest bij `.system` expliciet dark of light op
            // basis van de colorScheme-omgeving (zie RootView).
            return Theme(
                colors: Colors(
                    primary: Color(hex: 0x4C5D3F),
                    secondary: Color(hex: 0x6E5F42),
                    tertiary: Color(hex: 0x4F6A64),
                    background: Color(hex: 0xF2EFE6),
                    surface: Color(hex: 0xFAF7EF),
                    text: Color(hex: 0x23281F),
                    onAccent: Color(hex: 0xFFFFFF),
                    textSecondary: Color(hex: 0x61645B),
                    outline: Color(hex: 0xC3C1B7),
                    outlineVariant: Color(hex: 0xE9E6DC),
                    surfaceVariant: Color(hex: 0xF5F2E9),
                    surfaceContainerHigh: Color(hex: 0xF5F3EA),
                    surfaceContainerHighest: Color(hex: 0xF4F2E8),
                    inverseSurface: Color(hex: 0x23281F),
                    inverseOnSurface: Color(hex: 0xF2EFE6)
                ),
                metrics: Metrics(
                    steps: Color(hex: 0x4E6B3B),
                    heart: Color(hex: 0x9A5047),
                    stress: Color(hex: 0x8A6523),
                    battery: Color(hex: 0x3F6476),
                    sleep: Color(hex: 0x5E5478),
                    distance: Color(hex: 0x3D6E63),
                    calories: Color(hex: 0x7E6128),
                    readiness: Color(hex: 0x4F6B3A)
                ),
                type: Typography.make(),
                shapes: Shapes(),
                spacing: Spacing()
            )
        }
    }
}
