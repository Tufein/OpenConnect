# Fonts (nog niet gebundeld)

Het ontwerp (docs/IOS-DESIGN.md §1.5) gebruikt twee extra fonts:

- `InstrumentSerif-Regular.ttf` (display-koppen, één weight)
- `IBMPlexSans-Regular.ttf` + `IBMPlexSans-SemiBold.ttf` (body/labels)

Die bestanden zitten nog niet in dit concept (licentie/bron zijn een
losse keuze voor de eigenaar). `Theme+Typography.swift` controleert met
`UIFont(name:size:)` of ze er zijn en valt anders terug op de
systeem-serif (New York) respectievelijk de systeem-sans, in dezelfde
grootte en met Dynamic Type (`relativeTo:`). Zo verandert er niets aan
de lay-out als de fonts later alsnog worden toegevoegd; alleen de
lettervormen worden dan die van het ontwerp, zoals op Android.

Om ze ooit te bundelen: zet de .ttf-bestanden in deze map, voeg de map
toe aan de Cercis-target in project.yml (`sources`) en registreer de
bestanden in Info.plist onder `UIAppFonts`.
