import SwiftUI
import UIKit

extension Theme.Typography {
    /// De 16 slots uit docs/IOS-DESIGN.md §1.5 (sp ≈ pt; de regelafstand
    /// uit de tabel hoort bij de slot maar Font kent die niet — views
    /// zetten `.lineSpacing` waar het ertoe doet).
    static func make() -> Theme.Typography {
        Theme.Typography(
            displayLarge: serif(64, relativeTo: .extraLargeTitle),
            displayMedium: serif(52, relativeTo: .extraLargeTitle),
            displaySmall: serif(40, relativeTo: .largeTitle),
            headlineLarge: serif(34, relativeTo: .largeTitle),
            headlineMedium: serif(28, relativeTo: .title),
            headlineSmall: serif(24, relativeTo: .title2),
            titleLarge: serif(22, relativeTo: .title3),
            titleMedium: sans(16, weight: .semibold, relativeTo: .headline),
            titleSmall: sans(14, weight: .semibold, relativeTo: .subheadline),
            bodyLarge: sans(16, weight: .regular, relativeTo: .body),
            bodyMedium: sans(14, weight: .regular, relativeTo: .body),
            bodySmall: sans(12, weight: .regular, relativeTo: .callout),
            labelLarge: sans(13, weight: .semibold, relativeTo: .footnote),
            labelMedium: sans(11, weight: .semibold, relativeTo: .footnote),
            labelSmall: sans(10, weight: .semibold, relativeTo: .caption),
            caption: sans(11, weight: .regular, relativeTo: .caption)
        )
    }

    /// Instrument Serif (één weight, nooit `.bold()`), met terugval op
    /// de systeem-serif (New York) zolang de fontbestanden nog niet
    /// gebundeld zijn (risico R1 uit het ontwerp). `Font.custom` met een
    /// ontbrekende naam geeft stilletjes een placeholder-font, dus de
    /// aanwezigheid wordt eerst met `UIFont(name:)` gecontroleerd.
    static func serif(_ size: CGFloat, relativeTo style: Font.TextStyle) -> Font {
        if UIFont(name: "InstrumentSerif-Regular", size: size) != nil {
            return Font.custom("InstrumentSerif-Regular", size: size, relativeTo: style)
        }
        return Font.system(size: size, weight: .regular, design: .serif)
    }

    /// IBM Plex Sans (Regular + SemiBold), met terugval op de
    /// systeem-font zolang de bestanden ontbreken.
    static func sans(_ size: CGFloat, weight: Font.Weight, relativeTo style: Font.TextStyle) -> Font {
        let name = weight == .semibold ? "IBMPlexSans-SemiBold" : "IBMPlexSans-Regular"
        if UIFont(name: name, size: size) != nil {
            return Font.custom(name, size: size, relativeTo: style)
        }
        return Font.system(size: size, weight: weight, design: .default)
    }
}
