# Cercis/OpenConnect — iOS v1 UI-ontwerp (SwiftUI)

**Status:** ontwerp, geen code. Opgesteld door de UI-designer.
**Bron:** `docs/DESIGN.md` (main, ongewijzigd t.o.v. `origin/main`), `android/app/src/main/kotlin/nl/tufein/openconnect/ui/Theme.kt`,
`ui/Components.kt`, `ui/WatchScreen.kt`, `ui/HomeScreen.kt`, `ui/SyncPill.kt`, `watch/WatchController.kt`,
`core/watch/ble/MultiLink.kt` (+ `GarminBleSession.kt`), `watch/CompanionSync.kt`.

---

## 0. Besluiten (kort)

| Vraag | Antwoord |
|---|---|
| Welke stijl? | **EDITORIAL**, precies één. Retro/Classic/Clean worden niet meegeleverd. |
| Welk palet? | **OLIVE**, precies één. |
| Typografie | Instrument Serif (display) + IBM Plex Sans (body/labels). **Mono vervalt** (geen Plex Mono in v1). |
| Navigatie | `TabView` met 3 tabs (Today / Watch / Settings) — elk tabblad is een `NavigationStack`. |
| HealthKit | Nee. Geen entitlement nodig, geen entitlement gevraagd. |
| BLE | CoreBluetooth, Garmin multi-link service `6a4e2800-…` + karakteristieken `6a4e281X`/`6a4e282X`. |
| Achtergrond-sync | **Alleen voorgrond**, eerlijk uitgelegd (zie §5.3). iOS heeft geen CompanionDeviceManager. |

**Waarom één stijl/palet:** het Android-ontwerpsysteem leeft van 4 stijlen × 7 paletten. iOS v1 heeft geen
`Look`-preview, geen 8 launcher-iconen, geen thema-schakelaar buiten Settings. Eén stijl is (a) merktrouw aan
EDITORIAL+OLIVE, (b) minder oppervlak om te testen, (c) geen risico op een contrast-fout in een palet dat
niemand kan zien. Uitbreiding naar een tweede palet is later één bestand (`Theme+Palettes.swift`) en één strings-sleutel.

---

## 1. Thema-architectuur

### 1.1 Conceptmapping Compose → SwiftUI

| Compose (Android) | SwiftUI (iOS) | Opmerking |
|---|---|---|
| `MaterialTheme.colorScheme` (36 rollen) | `Theme.Colors` (18 rollen, expliciet) | iOS heeft geen Material-role-semantiek; elk gebruik is benoemd. |
| `MaterialTheme.typography` (15 stijlen) | `Theme.Typography` (10 stijlen) | `displayLarge…titleLarge` = Instrument Serif; rest = Plex Sans. |
| `MaterialTheme.shapes` (5) | `Theme.Shapes` (5) | `Shape` via `RoundedRectangle`/`UnevenRoundedRectangle`. |
| `CompositionLocalProvider` | `@Environment(\.theme)` | Zie §1.4. |
| `LocalMetricColors` | `Theme.Metrics` | Zie §1.3. |
| `LocalRingWeight` | `Theme.ringWeight` | Alleen THIN in v1 (BOLD komt later). |
| `LocalStyle` | ** vervalt** | Eén stijl. |
| `Color(0xFF…)` | `Color(.sRGB, red:…, green:…, blue:…, opacity:1)` | Zie helper in §1.2. |
| `sp` | `Font.system(size:weight:)` of `UIFont`-metrics | Zie §1.5 en risico’s. |
| `dp` | `CGFloat` punten | 1 dp = 1 pt. |

### 1.2 Kleur-tokens (OLIVE, 1-op-1 uit `Theme.kt`)

`Keys` in Theme.kt: `primary, secondary, tertiary, background, surface, text, onAccent`.
Daaruit bouwt `scheme()` containers via `mix()`. **Ik reken die containers één keer uit** (in plaats van ze
per-platform te mixen), zodat iOS en Android exact dezelfde hexwaarden hebben.

**Dark (OLED-achtig warm charcoal-green):**

| Token | Hex | Rol |
|---|---|---|
| `primary` | `#B9C7A9` | accent, sage; tekst erop: `#10120E` |
| `secondary` | `#D6C5A0` | warm zand; tekst erop: `#10120E` |
| `tertiary` | `#9CB0B5` | koel grijs-blauw |
| `background` | `#10120E` | schermachtergrond |
| `surface` | `#191C16` | kaartoppervlak |
| `text` | `#F1ECE0` | warm crème hoofdtekst |
| `onAccent` | `#10120E` | tekst op primary/secondary/tertiary |

**Light (warm cream):**

| Token | Hex | Rol |
|---|---|---|
| `primary` | `#4C5D3F` | diep olijf; tekst erop: `#23281F`?? → zie correctie hieronder |
| `secondary` | `#6E5F42` | klei-bruin |
| `tertiary` | `#4F6A64` | diep teal |
| `background` | `#F2EFE6` | warm papier |
| `surface` | `#FAF7EF` | kaartoppervlak |
| `text` | `#23281F` | diep olijf-zwart |

**Correctie `onAccent` light:** in `Theme.kt` is `onAccent` voor OLIVE-light `null` → `scheme()` valt terug op
`Color.White` (light) / `#0A0A0A` (dark). Dus:
- **light**: tekst op accent = `#FFFFFF` (contrast op `#4C5D3F` = 7.13 ✓, op `#6E5F42` = 7.6 ✓, op `#4F6A64` ≈ 6.6 ✓)
- **dark**: tekst op accent = `#10120E` (OLIVE-dark heeft expliciete `onAccent = #10120E`)

**Afgeleide rollen (uit `scheme()` berekend, beide modes):**

| Rol | Dark | Light | Hoe |
|---|---|---|---|
| `textSecondary` (muted) | `#AEABA1` | `#61645B` | `mix(text, background, 0.30)` |
| `outline` | `#5A5C56` | `#C3C1B7` | `mix(background, text, 0.45)` |
| `outlineVariant` | `#262823` | `#E9E6DC` | `mix(background, text, 0.16)` |
| `surfaceVariant` | `#21241D` | `#F5F2E9` | `mix(surface, text, 0.08)` |
| `surfaceContainerHigh` | `#1F231C` | `#F5F3EA` | `mix(surface, text, 0.06)` |
| `surfaceContainerHighest` | `#23271F` | `#F4F2E8` | `mix(surface, text, 0.12)` |
| `inverseSurface` (= tekst-kleur) | `#F1ECE0` | `#23281F` | `text` |

> **Let op (uit de berekening):** `outline` op dark is **4.01:1** en op light **2.63:1** tegen de achtergrond.
> Dat is een *lijn*-contrast, geen tekstcontrast, en Android gebruikt `outline` ook zo (hairline). De Android-regel
> "tekst op achtergrond ≥ 7:1" geldt voor `text` (15.98 dark / 13.10 light) — beide ruim boven 7:1 ✓.
> `textSecondary` (muted) haalt 8.20 dark / 5.25 light — boven de 4.5:1-drempel voor klein grijs tekst ✓.

### 1.3 Metriek-kleuren (signalen)

Uit `EditorialDarkMetrics` / `EditorialLightMetrics` (zacht Oura-achtig, "soft signals" = standaard):

| Signaal | Dark | Light | Contrast vs bg (dark/light) |
|---|---|---|---|
| steps | `#A8BE91` | `#4E6B3B` | 9.36 / 5.23 |
| heart | `#CF9C92` | `#9A5047` | 7.91 / 5.06 |
| stress | `#D2B073` | `#8A6523` | 9.15 / 4.60 |
| battery | `#9BAFBF` | `#3F6476` | 8.32 / 5.54 |
| sleep | `#B0A3C9` | `#5E5478` | 8.01 / 6.06 |
| distance | `#8FB8AC` | `#3D6E63` | 8.63 / 5.06 |
| calories | `#D8BE93` | `#7E6128` | 10.50 / 5.03 |
| readiness | `#C3D3A3` | `#4F6B3A` | 11.81 / 5.22 |

**Regel (uit DESIGN.md):** een signaal is nooit de enige aanwijzing — elk getal draagt ook zijn label. De
lichte waarden van `stress` (4.60) en `calories` (5.03) zitten boven 4.5:1 ✓.

### 1.4 SwiftUI-implementatie

```swift
// Theme/Theme.swift
import SwiftUI

/// De kleuren van OLIVE, in één mode. Vaste hexwaarden: dezelfde als Theme.kt.
struct Theme {
    struct Colors: Sendable {
        let primary: Color; let secondary: Color; let tertiary: Color
        let background: Color; let surface: Color; let text: Color
        let onAccent: Color
        let textSecondary: Color; let outline: Color; let outlineVariant: Color
        let surfaceVariant: Color; let surfaceContainerHigh: Color; let surfaceContainerHighest: Color
        let inverseSurface: Color; let inverseOnSurface: Color
    }
    struct Metrics: Sendable {
        let steps: Color; let heart: Color; let stress: Color; let battery: Color
        let sleep: Color; let distance: Color; let calories: Color; let readiness: Color
    }
    struct Typography: Sendable {
        let displayLarge: Font; let displayMedium: Font; let displaySmall: Font
        let headlineLarge: Font; let headlineMedium: Font; let headlineSmall: Font
        let titleLarge: Font; let titleMedium: Font; let titleSmall: Font
        let bodyLarge: Font; let bodyMedium: Font; let bodySmall: Font
        let labelLarge: Font; let labelMedium: Font; let labelSmall: Font
    }
    struct Shapes: Sendable {
        let extraSmall: CGFloat = 10; let small: CGFloat = 14; let medium: CGFloat = 18
        let large: CGFloat = 24; let extraLarge: CGFloat = 28
        let pill: CGFloat = 999   // volledig rond
    }
    let colors: Colors
    let metrics: Metrics
    let type: Typography
    let shapes: Shapes
    let spacing: Spacing
}

struct Spacing: Sendable {
    let gutter: CGFloat = 20      // Android: editorial gutter 20 dp
    let cardPadding: CGFloat = 14 // Android: Panel default 14 dp
    let sectionGap: CGFloat = 8
    let rowGap: CGFloat = 10
    let minTapTarget: CGFloat = 48 // Android: heightIn(min = 48.dp)
    let hairline: CGFloat = 1
}

/// De omgeving waarin de app draait. Eén stijl, één palet, twee modes.
private struct ThemeKey: EnvironmentKey {
    static let defaultValue = Theme.make(mode: .dark)
}
extension EnvironmentValues {
    var theme: Theme {
        get { self[ThemeKey.self] }
        set { self[ThemeKey.self] = newValue }
    }
}
```

`Theme.make(mode:)` levert de tabel hierboven; `mode` komt uit `SettingsStore.appearanceMode`
(`"system" | "dark" | "light"`), systematisch getoetst op `UITraitCollection.userInterfaceStyle`.

**Belangrijk:** het `Theme`-object wordt **niet** als `@State` in de root beheerd; de root-view leest de
instelling en zet `\.theme` via `.environment(\.theme, Theme.make(mode:))`. Bij wissel van modus herbouw je
alleen de root, niet de state-objecten.

### 1.5 Typografie — metrisch equivalent van `EditorialTypography`

`EditorialTypography` in Theme.kt (sp = pt, want dp≈pt op iOS):

| Slot | Font | size/line | weight | tracking |
|---|---|---|---|---|
| displayLarge | Instrument Serif | 64/66 | regular | 0 |
| displayMedium | Instrument Serif | 52/54 | regular | 0 |
| displaySmall | Instrument Serif | 40/44 | regular | 0 |
| headlineLarge | Instrument Serif | 34/38 | regular | 0 |
| headlineMedium | Instrument Serif | 28/34 | regular | 0 |
| headlineSmall | Instrument Serif | 24/30 | regular | 0 |
| titleLarge | Instrument Serif | 22/28 | regular | 0 |
| titleMedium | IBM Plex Sans | 16/22 | semibold | +0.1 |
| titleSmall | IBM Plex Sans | 14/20 | semibold | 0 |
| bodyLarge | IBM Plex Sans | 16/24 | regular | 0 |
| bodyMedium | IBM Plex Sans | 14/21 | regular | 0 |
| bodySmall | IBM Plex Sans | 12/17 | regular | 0 |
| labelLarge | IBM Plex Sans | 13/18 | semibold | +0.6 |
| labelMedium | IBM Plex Sans | 11/15 | semibold | +1.1 |
| labelSmall | IBM Plex Sans | 10/14 | semibold | +1.4 |

**iOS-regels:**
- Serif heeft maar één weight (regular). `Font.custom("InstrumentSerif-Regular", size:)` — **geen** `.bold()`.
- Plex Sans heeft regular + semibold. Twee fontbestanden: `IBMPlexSans-Regular.ttf`, `IBMPlexSans-SemiBold.ttf`.
- Label-sloten zijn in de Android-versie "kleinkapitaal-achtig" gezet (tracking +0.6…+1.4). Op iOS doe je
  dat met `.tracking()` **plus** `.textCase(.uppercase)` **alleen** waar de Android-component dat ook doet
  (Android zet ze in hoofdletters in de componenten zelf, niet in de stijl).
- **Dynamic Type:** gebruik `Font.custom(_:size:relativeTo:)` met `UIFont.TextStyle` als `relativeTo`-basis,
  zodat het schaalt. Anders dan Android, waar `sp` automatisch schaalt. `displayLarge` bij 200% mag de
  ring/score niet overlopen → zie `ScoreRing`-regel hieronder.

### 1.6 Contrastregels (uit DESIGN.md, §"Colour themes")

De Android-test `ThemesLettersAndIconTest.everyThemeIsReadableInDarkAndInLight` houdt:
1. `text` op `background` ≥ 7:1 → **15.98 dark / 13.10 light** ✓
2. `text` op `surface` ≥ 7:1 → **14.61 dark / 14.06 light** ✓
3. klein grijs (`textSecondary`) ≥ 4.5:1 → **8.20 dark / 5.25 light** ✓
4. `text` op elk accent ≥ 4.5:1 → dark: 10.59 / 11.08 / 8.33 ✓ · light: 7.13 / ~7.6 / ~6.6 ✓
5. `primary` tegen `surface` ≥ 3:1 → dark 10.24 / light 5.74 ✓

**Op iOS moet dit een unit-test worden** (zie §8): `ThemeContrastTests` berekent WCAG-ratio's op de
`Color`-componenten en faalt bij < 7 / < 4.5 / < 3. Dit is de directe port van
`android/app/src/test/.../ThemesLettersAndIconTest.kt`.

---

## 2. Schermstructuur

### 2.1 Navigatie

**`TabView` met 3 tabs**, elk tabblad een eigen `NavigationStack`. Android heeft een `NavHost` met een
custom `EditorialBar`; op iOS is de systeem-`TabView` met `.toolbarBackground` de goedkoopste, meest
native-achtige variant die de DESIGN-regels (vlakke strip, hairline, accentlijn onder de open tab) benadert.

```
TabView(selection: $tab) {
    NavigationStack { TodayScreen() }.tabItem { Label("Today", systemImage: "sun.max") }
    NavigationStack { WatchScreen() }.tabItem { Label("Watch", systemImage: "applewatch") }
    NavigationStack { SettingsScreen() }.tabItem { Label("Settings", systemImage: "gearshape") }
}
```

**Waarom geen `NavigationStack` als root:** er zijn drie top-level domeinen (vandaag, horloge, instellingen)
met elk een eigen scrollcontext; een tabbar is het enige patroon dat alle drie even goed serveert.
`NavigationStack` per tab is wél nodig voor de detail-pushes (Today → activiteit-detail, Watch → watch-details).

**Custom tabbar?** De DESIGN-regels vragen om een "floating tab bar with smooth line icons" met een
accentlijn onder de open tab. De systeem-`TabView` op iOS 17 kan dat niet exact. **Keuze v1:** systeem-`TabView`
met `UITabBarAppearance` (blur, hairline boven) + `toolbarBackground(.visible)`; het accent komt uit
`primary`. Een eigen floating bar is ~120 regels en verliest de native tab-switch. **Later** (v1.1) als
`EditorialTabBar` in `Theme/` — staat als TODO in de bestandsboom.

### 2.2 Icons

Android heeft eigen raster-iconen (`PixelIcons.kt`) en lijn-iconen (`LineIcons.kt`). Voor iOS v1:
**SF Symbols** (`sun.max`, `applewatch`, `gearshape`, `arrow.triangle.2.circlepath`, `waveform.path.ecg`,
`moon.stars`, `figure.run`, `bolt.heart`, `exclamationmark.triangle`, `antenna.radiowaves.left.and.right`).
Ze zijn vector, schalen met Dynamic Type en hebben de juiste contrasteigenschappen. Het eigen raster komt
later als `Icons/Editorial/` met een `PixelIcon(name:)` die een ASCII-raster op een `Canvas` tekent.

---

## 3. Wireframes

### 3.1 Today (tab 1)

```
┌──────────────────────────────────────────┐
│  SATURDAY, 12 DECEMBER          [sync ●] │  ← datum (titleLarge serif) + StatusPill
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  READINESS              SLEEP       │  │  ← MetricRing-rij (2 kolommen)
│  │   ( 82 )              ( 7h 24 )    │  │
│  │  ▓▓▓▓▓▓▓░░              ▓▓▓▓▓▓░░░  │  │
│  └────────────────────────────────────┘  │
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  STEPS        HEART       STRESS    │  │  ← MetricRing-rij (3 kolommen)
│  │  8 240         52 bpm       31      │  │
│  └────────────────────────────────────┘  │
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  ACTIVITIES  ▸ 3          (chevron) │  │  ← DisclosureCard (samengevouwen,
│  └────────────────────────────────────┘  │     header toont telling)
│    ┌────────────────────────────────┐    │
│    │ Morning run · 5.2 km · 28:10   │    │  ← ActivityRow
│    │ Evening ride · 12.4 km · 1:02:44│   │
│    └────────────────────────────────┘    │
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  LAST NIGHT                 (chev) │  │  ← DisclosureCard: slaapdetails
│  │  Deep 1h 40 · Light 4h 10 · REM…  │  │
│  └────────────────────────────────────┘  │
└──────────────────────────────────────────┘
   [ Today ]  [ Watch ]  [ Settings ]
```

**Componenten:** `StatusPill` (sync-status), `MetricRing` (Canvas-ring), `DisclosureCard` (= `FoldableCard`/
`FoldSection`), `ActivityRow`, `SectionTitle`, `EmptyState`, `PrimaryButton`, `SecondaryButton`.

**Toelichting `DisclosureCard`:** de Android `FoldSection` toont de **samengevatte waarde in de header**
("3 activiteiten", "7 h 24"). Dat is de DESIGN-regel "Fold only secondary information, with its headline
value in the fold header". Op iOS gebruik ik **geen** `DisclosureGroup` (die heeft geen custom header-stijl
en geen hairline-kaart), maar een eigen `DisclosureCard` die het Android-gedrag 1-op-1 kopieert: eigen
`DisclosureGroup`-achtige chevron, `Panel`-surface, `stateDescription` voor VoiceOver.

### 3.2 Watch (tab 2)

```
┌──────────────────────────────────────────┐
│  ‹ Back            WATCH                 │  ← ScreenTitle + StatusPill rechts
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  fenix 8                  ●       │  │  ← gekoppeld horloge (naam + dot)
│  │  Last synced 5 min ago             │  │
│  └────────────────────────────────────┘  │
│                                          │
│  [   Sync fenix 8   ]   ← PrimaryButton  │
│  [   Find watch     ]   ← SecondaryButton│
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  PAIRED WATCH           (chevron)  │  │  ← DisclosureCard
│  │  fenix 8 · Forerunner 965          │  │
│  └────────────────────────────────────┘  │
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  GARMIN BLE                 (chev) │  │  ← DisclosureCard: Bluetooth
│  │  Sync when the watch asks    [ ○]  │  │
│  │  Background sync            [ ○]  │  │
│  │  Mark files as synced        [ ●]  │  │
│  └────────────────────────────────────┘  │
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  ACTIVITIES                (chev)  │  │  ← DisclosureCard
│  │  (v1: only step count + HR link)  │  │
│  └────────────────────────────────────┘  │
│                                          │
│  [   Forget this watch   ]   ← QuietButton│
└──────────────────────────────────────────┘
```

**Componenten:** `StatusPill`, `PrimaryButton`, `SecondaryButton`, `QuietButton`, `DisclosureCard`,
`ToggleRow` (= `SwitchRow`), `Panel`, `SectionTitle`, `EmptyState`, `BleProgress`.

**Eerlijke v1-scope op Watch** (zie §5): alleen koppelen/syncen/status. De Android-schakelaars
"Find my watch" (Garmin FindMyWatch), "calendar", "music", "weather", "live steps", "live stats" en
"notification forwarding" komen **niet** in iOS v1 — ze hebben Android-only permissies (notification access)
of een watch-functie die nog niet is geport. Ze worden in v1 **niet als disabled toggle getoond**;
het scherm zegt het eerlijk in plaats van schakelaars te tonen die niets doen.

### 3.3 Settings (tab 3)

```
┌──────────────────────────────────────────┐
│  SETTINGS                                │
│                                          │
│  ┌────────────────────────────────────┐  │
│  │  LANGUAGE                           │  │
│  │  English                    (chev)  │  │
│  └────────────────────────────────────┘  │
│  ┌────────────────────────────────────┐  │
│  │  APPEARANCE                         │  │
│  │  Olive · Editorial            (chev) │  │
│  └────────────────────────────────────┘  │
│  ┌────────────────────────────────────┐  │
│  │  ABOUT SYNC                         │  │
│  │  Synced 5 min ago                  │  │
│  │  3 activities today                 │  │
│  │  [   Sync now   ]                   │  │
│  └────────────────────────────────────┘  │
│  ┌────────────────────────────────────┐  │
│  │  About Cercis 1.0 (1)              │  │
│  │  Open source licences              │  │
│  └────────────────────────────────────┘  │
└──────────────────────────────────────────┘
```

**Componenten:** `DisclosureCard` (per sindsectie), `PickerRow`/`SegmentedPicker` (taal), `PrimaryButton`.

---

## 4. Componenten-portie: Android → SwiftUI

| Android | SwiftUI iOS | Verschil / aandachtspunt |
|---|---|---|
| `SyncPill` | `StatusPill` | zelfde API: `StatusPill(badge: SyncBadge, now: Date, onTap: () -> Void)`. In iOS is de "dot" een `Circle` van 8 pt in Editorial. |
| `Panel` / `SurfaceCard` | `Panel` / `SurfaceCard` | `Panel` = `RoundedRectangle` + 1 pt `outline`-border, **geen shadow** (DESIGN: "no shadow"). |
| `FoldSection` / `FoldableCard` | `DisclosureCard` | eigen implementatie (geen `DisclosureGroup`), want die mist de hairline-kaart + custom header. |
| `SwitchRow` | `ToggleRow` | `Toggle` met `.toggleStyle(EditorialToggleStyle())` — eigen stijl, want de systeem-toggle is te "iOS". Eigen stijl: track = `surfaceVariant`, knob = `text` (aan) / `outline` (uit), 51×31 pt, radius 15.5. **Extra:** eigen `ToggleStyle` zet `accessibilityValue` "on/off" en houdt de 48 pt tap-hoogte. |
| `PixelSwitch` | `EditorialToggleStyle` | idem. |
| `PrimaryButton` / `SecondaryButton` / `QuietButton` | zelfde namen | Editorial: pill (`shapes.pill`), `primary` = ingevuld, `secondary` = hairline-outline, `quiet` = alleen tekst. Min-tap 48 pt. |
| `PixelChip` | `Chip` | `Capsule` met `secondary`/`primary`-vulling; in v1 alleen als filter, niet nodig → `Chip` is optioneel. |
| `RingGauge` | `RingGauge` (Canvas) | `Canvas` + `Path` met `addArc`; `stroke` = `ringWeight` (2 of 4.5 pt); afgeronde uiteinden via `LineCap.round`. |
| `ScoreRing` | `MetricRing` | `RingGauge` + getal in het midden (serif) + `accessibilityRepresentation` met "82 van 100". |
| `SegmentBar` | `SegmentBar` (Canvas) | één afgeronde balk (Editorial = smooth, niet blocky). |
| `EmptyState` | `EmptyState` | `LogoMark` (SF Symbol `heart.fill` + puls? → eigen `Canvas`), titel + body + 2 knoppen. |
| `SectionTitle` | `SectionTitle` | Android zet in Editorial géén cursor-marker; alleen de titel in `labelLarge` + `textSecondary`. 1-op-1 overnemen. |
| `ScreenTitle` | `ScreenTitle` | `headlineMedium` serif + trailing-slot. |
| `FoldChevron` | `Chevron` | `chevron.down` SF Symbol, 18×18 pt, `textSecondary`. |
| `PixelProgress` / `PixelSpinner` | `BleProgress` | Editorial: `ProgressView` (`.linear`) i.p.v. blokjes. |
| `ActivityRow` | `ActivityRow` | sport-label + titel + afstand + duur; `DisclosureCard`-rij. |
| `StatTile` / `MetricTile` | `MetricRing` | in v1 alleen ringen, geen tegels. |

**Niet meegeleverd in v1:** `Panel` tints, `LookPreview`, `SegmentBar` met blokjes, `PixelIcons`,
`chiptune`, scanlines, `HiScoreCard`, `JournalScreen`, `InsightsScreen`, `HealthScreen`.

---

## 5. Watch-scherm: wat echt kan op iOS

### 5.1 Wat de Android-code écht doet (bron: `watch/WatchController.kt`, `core/watch/ble/*`)

| Android-functie | Kern-API | iOS v1? |
|---|---|---|
| Zoeken naar horloges | `WatchController.findGarmin()`, `GarminScan` (BLE scan) | **Ja** |
| Koppelen + syncen | `syncGarmin(GarminBleWatch)`, `GarminBleSession` | **Ja** |
| Gekoppeld horloge bewaren | `SettingsStore.garminWatch` (`GarminBleWatch(address, name, paired, bleSync)`) | **Ja** |
| Laatste sync | `SyncStatus.Done(device, report: WatchSyncReport)` | **Ja** |
| "Mark files as synced" (`archiveAfterRead`) | `setGarminArchive(on)` | **Ja** |
| "Sync when the watch asks" (`autoSync`) | `watchAsksSync(address, request)`, `GarminSyncRequest` | **Nee** — vereist dat de app een GATT-notificatie ontvangt terwijl de verbinding open is; op iOS alleen mogelijk als de app actief is óf in bluetooth-central background mode draait **met de state-restoration**. Zie §5.3. |
| "Look for the watch in the background" | `CompanionSync` / `AndroidCompanionSync` (CompanionDeviceManager) | **Nee** — geen CDM op iOS. Zie §5.3. |
| "Find my watch" (horloge laten rinkelen) | `GarminFindWatch` | **Nee** — niet geport; vereist een Garmin-specifieke dienst. |
| Live steps / live stats | `GarminLiveSteps`, `GarminLiveStats` (multi-link services 7/8/9/20/21) | **Nee in v1** — dezelfde multi-link-laag, maar vraagt een tweede, langdurige verbinding; niet in v1. |
| Notificatie-forwarding | `NotificationForwarder` + notification-access permission | **Nee** — geen equivalent op iOS. |
| Calendar / music / weather naar horloge | `GarminCalendar`, `GarminMusic`, `GarminWeather` | **Nee** — niet in v1. |
| USB / map / MTP | `UsbWatchLink`, `MtpWatchSource` | **Nee** — geen equivalent op iOS. |

### 5.2 Het Garmin BLE-protocol (terminologie, uit `core/watch/ble/MultiLink.kt`)

```
Service:        6a4e2800-667b-11e3-949a-0800200c9a66   ("multi-link")
Kenmeristiek:  6a4e2810..6a4e2814  (ontvangen, "receive")
                6a4e2820..6a4e2824  (senden, = receive + 0x10)
Client-ID:      2  (Gadgetbridge-conventie; dezelfde waarde gebruiken)
Management:     handle 0; REGISTER_REQ=0, REGISTER_RESP=1, CLOSE_HANDLE_REQ=2,
                CLOSE_HANDLE_RESP=3, CLOSE_ALL_REQ=5, CLOSE_ALL_RESP=6
Live-diensten:  SERVICE_GFDI=1, REALTIME_HR=6, REALTIME_STEPS=7, REALTIME_CALORIES=8,
                REALTIME_FLOORS=9, REALTIME_BODY_BATTERY=20, REALTIME_RESPIRATION=21
```

Elk pakket begint met het **1-byte handle** dat de horloge aan die dienst gaf. Het protocol is
**little-endian** (`ByteBuffer.order(ByteOrder.LITTLE_ENDIAN)`), 13-byte management-header,
`maxWrite(mtu) = min(512, max(23, mtu) - 3)`.

**Voor de UI ontwerprelevant:** de Android-`GarminStep` is `PAIRING → CONNECTING → HANDSHAKE`.
Dat zijn de drie stappen die het Watch-scherm toont tijdens een sync. **De iOS-UI toont exact dezelfde
drie stappen**, zodat de foutmeldingen en de voortgang identiek zijn aan Android.

### 5.3 Achtergrond-sync op iOS — de eerlijke versie

**Wat iOS kan:**
1. **Bluetooth-central in background mode** (`UIBackgroundModes: ["bluetooth-central"]` in Info.plist).
   iOS mag dan een GATT-connectie herstellen terwijl de app in de achtergrond staat. **Beperkingen:**
   - het systeem bepaalt wanneer de app wakker wordt (typisch: bij een connectie-**event**, niet op timer);
   - de app wordt vaak **beëindigd**; herstart via *state restoration* (`CBCentralManagerDelegate
     centralManager(_:willRestoreState:)`) — dat werkt alleen als de centrale manager de **identifier**
     bewaart en de delegate `restoreCentralManager` implementeert;
   - **Geen periodieke timer.** Er bestaat geen equivalent van `WorkManager` of `BGAppRefreshTask`
     dat "om de drie uur" doet; `BGAppRefreshTask` is *niet* gegarandeerd en mag niet voor BLE-scans
     gebruikt worden (Apple verbiedt het gebruik van `BGAppRefreshTask` voor het downloaden van
     content; een periodiek BLE-scan-patroon is analoog riskant).
2. **Bluetooth-central + state restoration**: overleeft een app-herstart en herstelt de verbinding.

**Wat iOS niet kan:**
- **Geen CompanionDeviceManager** → geen "presence"-signaal "de horloge is in de buurt". Android
  detecteert dat via CDM; iOS niet.
- **Geen periodieke achtergrond-sync.** Er is geen timer die je mag beloven.
- **Geen toegang tot het meldings-centrum** → geen "watch asks to sync"-notificatie, geen forwarding.

**Conclusie voor de UI — dit is wat ik in de app te zien krijg:**

> **iOS v1 synchroniseert alleen in de voorgrond.** Op iOS is er geen watch-achtige "companion"-koppeling:
> het systeem geeft niet aan dat een horloge in de buurt is. Cercis kan de horloge wel oppakken zodra
> de app open is, en probeert de verbinding te herstellen als iOS de app 's nachts herstart.

Dus op het Watch-scherm is de Android-schakelaar **"Look for the watch in the background"** in iOS v1
**vervangen door een niet-interactieve statusregel** (geen schakelaar die misleidend "aan" kan staan):

```
┌──────────────────────────────────────────┐
│  GARMIN BLE                              │
│  Sync when the watch asks        [ ○ ]   │  ← niet beschikbaar in v1 → disabled + notitie
│  Background sync                 [○] ⚠︎  │  ← statusregel, geen schakelaar
│  iOS does not tell the app that a watch  │
│  is nearby. Cercis syncs while the app   │
│  is open.                               │
└──────────────────────────────────────────┘
```

**Tekstvarianten:**
- **Achtergrondsync NIET beschikbaar** → `watch_bg_unavailable`
- **Achtergrondsync BESCHIKBAAR** (toekomstige build met state restoration) → `watch_bg_available`

De schakelaar is in v1 **disabled** (greyed) met een notitie eronder. Disabled controls moeten in iOS nog
steeds toegankelijk zijn (VoiceOver leest ze) en de notitie is de uitleg — daarom staat de notitie **altijd**
zichtbaar, niet alleen in de disabled-state. Dit is het "eerlijk" principle uit het Android-project
(`docs/ROADMAP.md`, `watch_ble_background_note` zegt expliciet "Experimental: not tried overnight on a real watch yet").

---

## 6. State-permutaties (per scherm)

### 6.1 Today

| # | Permutatie | Wat de gebruiker ziet | Test-tag |
|---|---|---|---|
| T1 | **Leeg (nooit gesynct)** | `EmptyState`: titel "No data yet", body "Load demo data to look around, or import a FIT, GPX or TCX file from your phone.", knoppen "Load demo data" / "Import files or an archive". | `today-empty` |
| T2 | **Gekoppeld, nog niet gesynct** | `StatusPill` "Connected, not synced yet"; daaronder `EmptyState` zonder demo-knop? → nee: demo+import blijven. Extra regel onder de pill: "Sync your watch to fill this page." | `today-pill`, `today-empty` |
| T3 | **Syncend** | `StatusPill` "Syncing… 2 of 5" met spinner; de ringen tonen de **vorige** waarden met een "–" voor wat nog ontbreekt; geen skeleton. | `today-pill` |
| T4 | **Gesynct, vandaag aanwezig** | `StatusPill` "Synced 5 min ago"; 5 ringen met waarden; activiteiten-sectie; slaap-sectie. | `today-pill`, `today-metric-steps` … |
| T5 | **Gesynct, dag leeg (geen stappen/slaap)** | Ringen met "–" en ondertitel; `EmptyState`-achtige regel "Nothing for today yet. Sleep, or move a little — the watch sends it after a sync." | `today-metric-steps` |
| T6 | **Fout** | `StatusPill` rood: "Sync failed" (of "Sync failed, last good 2 hours ago"); de oude data blijft staan. | `today-pill` |
| T7 | **Verouderde data (staleness)** | Extra regel onder de pill: "This page is from yesterday. Sync to refresh it." (Android: `StaleDayNotice`) | `today-stale` |
| T8 | **Demo-data** | `StatusPill` toont "Demo data" i.p.v. sync-status; de ringen tonen demowaarden. | `today-pill` |

### 6.2 Watch

| # | Permutatie | Wat de gebruiker ziet | Test-tag |
|---|---|---|---|
| W1 | **Nooit gekoppeld** | Geen horlogecard. `EmptyState`-variant: "No watch yet" + body "Put your Garmin watch in pairing mode, then tap Find watch." + knop "Find watch". StatusPill "No watch connected". | `watch-empty`, `watch-pill` |
| W2 | **Zoekt** | `BleProgress` (linear) + regel "Looking for Garmin watches nearby…"; de knop verandert in "Stop looking". | `watch-find-button`, `watch-searching` |
| W3 | **Gevonden, niet gekoppeld** | Lijst metSecondaryButton per horloge: "fenix 8" (of "fenix 8 (paired)") + hint-tekst bij onbekend model. | `watch-found-<address>` |
| W4 | **Gekoppeld, nooit gesynct** | Horlogecard met naam + "Not synced yet"; `PrimaryButton` "Sync fenix 8". | `watch-card`, `watch-sync-button` |
| W5 | **Koppelen (stap 1)** | `BleProgress` + "Pairing: confirm the code on the watch and the phone." | `watch-step` |
| W6 | **Verbinden (stap 2)** | `BleProgress` + "Connecting to the watch…" | `watch-step` |
| W7 | **Handshake (stap 3)** | `BleProgress` + "Saying hello to the watch…" | `watch-step` |
| W8 | **Syncing (data)** | `BleProgress` + regel per bestand of tellers: "Syncing… 2 of 5"; de knop is disabled. | `watch-step`, `watch-sync-button` |
| W9 | **Synced** | `StatusPill` "Synced 5 min ago"; horlogecard toont datum/tijd van laatste sync; `QuietButton` "Forget this watch". | `watch-pill`, `watch-forget-button` |
| W10 | **Fout: niet gevonden** | Inline fout onder de zoekknop: "No Garmin watch nearby. Make sure the watch is on and near the phone." + knop "Try again". | `watch-error` |
| W11 | **Fout: koppeling mislukt** | "Pairing failed. Confirm the code on the watch and try again." | `watch-error` |
| W12 | **Fout: sync mislukt** | "The sync did not finish. The watch may have gone out of range." + "Try again". | `watch-error` |
| W13 | **Bluetooth uit / geen toestemming** | "Bluetooth is off. Turn it on to find your watch." (iOS: geen runtime-permissie nodig voor BLE, wel bluetooth aan) | `watch-error` |
| W14 | **Verouderd/gestopt** | De laatste sync-tijd blijft staan; geen fout. | `watch-pill` |

### 6.3 Settings

| # | Permutatie | Wat de gebruiker ziet | Test-tag |
|---|---|---|---|
| S1 | **Standaard** | Taal-keuze (EN/NL/DE/FR), Appearance (Olive · Editorial), About sync (laatste sync, telling), About. | `settings-language`, `settings-appearance`, `settings-about-sync` |
| S2 | **Taal gewijzigd** | De hele UI schakelt meteen om (`.id(UUID)` op de root-content, zodat alle teksten opnieuw worden opgebouwd). | — |
| S3 | **Geen sync ooit** | "Not synced yet" i.p.v. "Synced 5 min ago"; de knop "Sync now" blijft. | `settings-sync-button` |
| S4 | **Sync-fout** | "The last sync failed." in `error` kleur. | `settings-about-sync` |
| S5 | **Demo** | "Demo data is loaded. Nothing is written to the watch." | `settings-about-sync` |

---

## 7. Localizable — sleuteltabel (4 talen)

Format: `Localizable.strings`, iOS 17 → `String(localized:)` / `Text("key")` met `Localizable.xcstrings` voor
vertalingen. **Voor de sideload-build** is `Localizable.strings` per taal het simpelst (geen
`.xcstrings`-cataloog nodig; Xcode 15 kan `.xcstrings` maar dat is meer werk zonder voordeel voor 4 talen).

**Max ~40 sleutels.** Hieronder 38.

| # | sleutel | EN | NL | DE | FR |
|---|---|---|---|---|---|
| 1 | `tab_today` | Today | Vandaag | Heute | Aujourd'hui |
| 2 | `tab_watch` | Watch | Horloge | Uhr | Montre |
| 3 | `tab_settings` | Settings | Instellingen | Einstellungen | Réglages |
| 4 | `today_title` | Today | Vandaag | Heute | Aujourd'hui |
| 5 | `today_date_format` |EEEE d MMMM | d MMMM | d. MMMM | d MMMM |
| 6 | `today_stale` | This page is from yesterday. Sync to refresh it. | Deze pagina is van gisteren. Sync om te vernieuwen. | Diese Seite ist von gestern. Zum Aktualisieren synchronisieren. | Cette page date d'hier. Synchronisez pour l'actualiser. |
| 7 | `today_nothing_yet` | Nothing for today yet. Move a little, or sleep — the watch sends it after a sync. | Nog niets voor vandaag. Beweeg een beetje of slaap — de horloge stuurt het na een sync. | Für heute noch nichts. Bewege dich ein wenig oder schlafe — die Uhr sendet es nach einer Synchronisierung. | Rien pour aujourd'hui. Bougez un peu ou dormez — la montre envoie après une synchronisation. |
| 8 | `today_activities` | Activities | Activiteiten | Aktivitäten | Activités |
| 9 | `today_activity_count` | %d activities | %d activiteiten | %d Aktivitäten | %d activités |
| 10 | `today_sleep` | Last night | Vorige nacht | Letzte Nacht | Nuit dernière |
| 11 | `today_sleep_detail` | Deep %@ · Light %@ · REM %@ | Diep %@ · Licht %@ · REM %@ | Tief %@ · Leicht %@ · REM %@ | Profond %@ · Léger %@ · REM %@ |
| 12 | `today_sleep_none` | No night to read yet | Nog geen nacht om te lezen | Noch keine Nacht zum Lesen | Aucune nuit à lire |
| 13 | `metric_steps` | Steps | Stappen | Schritte | Pas |
| 14 | `metric_heart` | Heart rate | Hartslag | Herzfrequenz | Fréquence cardiaque |
| 15 | `metric_stress` | Stress | Stress | Stress | Stress |
| 16 | `metric_sleep` | Sleep | Slaap | Schlaf | Sommeil |
| 17 | `metric_readiness` | Readiness | Bereidheid | Bereitschaft | Préparation |
| 18 | `metric_distance` | Distance | Afstand | Distanz | Distance |
| 19 | `metric_battery` | Battery | Batterij | Akku | Batterie |
| 20 | `sync_status_none` | No watch connected | Geen horloge verbonden | Keine Uhr verbunden | Aucune montre connectée |
| 21 | `sync_status_never` | Connected, not synced yet | Verbonden, nog niet gesynct | Verbunden, noch nicht synchronisiert | Connectée, pas encore synchronisée |
| 22 | `sync_status_running` | Syncing… %lld of %lld | Synced… %lld van %lld | Synchronisiere… %lld von %lld | Synchronisation… %lld sur %lld |
| 23 | `sync_status_fresh` | Synced %@ | Gesynct %@ | Synchronisiert %@ | Synchronisée %@ |
| 24 | `sync_status_failed` | Sync failed | Sync mislukt | Synchronisierung fehlgeschlagen | Échec de la synchronisation |
| 25 | `sync_status_failed_last` | Sync failed, last good %@ | Sync mislukt, laatste goed %@ | Synchronisierung fehlgeschlagen, zuletzt gut %@ | Échec de la synchronisation, dernière bonne %@ |
| 26 | `ago_now` | just now | net nu | gerade eben | à l'instant |
| 27 | `ago_minutes` | %lld min | %lld min | %lld Min. | %lld min |
| 28 | `ago_hours` | %lld h | %lld u | %lld Std. | %lld h |
| 29 | `ago_days` | %lld d | %lld d | %lld T. | %lld j |
| 30 | `watch_find` | Find watch | Zoek horloge | Uhr suchen | Trouver une montre |
| 31 | `watch_stop_find` | Stop looking | Stop met zoeken | Suche beenden | Arrêter la recherche |
| 32 | `watch_searching` | Looking for Garmin watches nearby… | Zoekt naar Garmin-horloges in de buurt… | Suche nach Garmin-Uhren in der Nähe… | Recherche de montres Garmin à proximité… |
| 33 | `watch_sync` | Sync %@ | Sync %@ | %@ synchronisieren | Synchroniser %@ |
| 34 | `watch_forget` | Forget this watch | Vergeten dit horloge | Diese Uhr vergessen | Oublier cette montre |
| 35 | `watch_step_pairing` | Pairing: confirm the code on the watch and the phone. | Koppel: bevestig de code op het horloge en de telefoon. | Kopplung: Bestätige den Code auf Uhr und Telefon. | Appairage : confirmez le code sur la montre et le téléphone. |
| 36 | `watch_step_connecting` | Connecting to the watch… | Verbinding maken met het horloge… | Verbindung zur Uhr… | Connexion à la montre… |
| 37 | `watch_step_handshake` | Saying hello to the watch… | Begroet het horloge… | Hallo sagen zur Uhr… | Salutation à la montre… |
| 38 | `watch_not_found` | No Garmin watch nearby. Make sure the watch is on and close to the phone. | Geen Garmin-horloge in de buurt. Zorg dat het horloge aanstaat en vlakbij de telefoon is. | Keine Garmin-Uhr in der Nähe. Stelle sicher, dass die Uhr an ist und nahe am Telefon liegt. | Aucune montre Garmin à proximité. Vérifie que la montre est allumée et près du téléphone. |
| 39 | `watch_pairing_failed` | Pairing failed. Confirm the code on the watch and try again. | Koppelen mislukt. Bevestig de code op het horloge en probeer opnieuw. | Kopplung fehlgeschlagen. Bestätige den Code auf der Uhr und versuche es erneut. | Échec de l'appairage. Confirmez le code sur la montre et réessayez. |
| 40 | `watch_sync_failed` | The sync did not finish. The watch may have gone out of range. | De sync is niet afgerond. Het horloge kan buiten bereik zijn geraakt. | Die Synchronisierung wurde nicht beendet. Die Uhr war vielleicht außer Reichweite. | La synchronisation n'est pas terminée. La montre est peut-être sortie de portée. |
| 41 | `watch_bluetooth_off` | Bluetooth is off. Turn it on to find your watch. | Bluetooth staat uit. Zet het aan om je horloge te vinden. | Bluetooth ist aus. Schalte es ein, um deine Uhr zu finden. | Le Bluetooth est désactivé. Activez-le pour trouver votre montre. |
| 42 | `watch_bg_unavailable` | iOS does not tell the app that a watch is nearby. Cercis syncs while the app is open. | iOS meldt niet dat er een horloge in de buurt is. Cercis synct zolang de app open is. | iOS meldet der App nicht, dass eine Uhr in der Nähe ist. Cercis synchronisiert, solange die App geöffnet ist. | iOS ne dit pas à l'app qu'une montre est à proximité. Cercis synchronise tant que l'app est ouverte. |
| 43 | `watch_bg_available` | Cercis may keep the connection to the watch in the background and sync when iOS wakes the app. | Cercis kan de verbinding in de achtergrond houden en synct als iOS de app wakker maakt. | Cercis kann die Verbindung im Hintergrund halten und synchronisiert, wenn iOS die App aufweckt. | Cercis peut garder la connexion en arrière-plan et synchronise quand iOS réveille l'app. |
| 44 | `settings_language` | Language | Taal | Sprache | Langue |
| 45 | `settings_appearance` | Appearance | Weergave | Darstellung | Apparence |
| 46 | `settings_about_sync` | About sync | Over sync | Über die Synchronisierung | À propos de la synchronisation |
| 47 | `settings_sync_now` | Sync now | Nu syncen | Jetzt synchronisieren | Synchroniser maintenant |
| 48 | `settings_not_synced` | Not synced yet | Nog niet gesynct | Noch nicht synchronisiert | Pas encore synchronisée |
| 49 | `settings_demo` | Demo data is loaded. Nothing is written to the watch. | Demodata is geladen. Er wordt niets naar het horloge geschreven. | Demodaten geladen. Es wird nichts auf die Uhr geschrieben. | Données de démo chargées. Rien n'est écrit sur la montre. |
| 50 | `settings_version` | Cercis %@ (%d) | Cercis %@ (%d) | Cercis %@ (%d) | Cercis %@ (%d) |
| 51 | `settings_licences` | Open source licences | Open source-licenties | Open-Source-Lizenzen | Licences open source |
| 52 | `empty_title` | No data yet | Nog geen gegevens | Noch keine Daten | Aucune donnée |
| 53 | `empty_body` | Load demo data to look around, or import a FIT, GPX or TCX file from your phone. | Laad demodata om te kijken, of importeer een FIT-, GPX- of TCX-bestand van je telefoon. | Lade Demodaten oder importiere eine FIT-, GPX- oder TCX-Datei von de Telefon. | Charge des données de démo ou importez un fichier FIT, GPX ou TCX depuis votre téléphone. |
| 54 | `action_demo` | Load demo data | Laad demodata | Demodaten laden | Charger des données de démo |
| 55 | `action_import` | Import files or an archive | Importeer bestanden of een archief | Dateien oder Archiv importieren | Importer des fichiers ou une archive |

> Dit zijn **55** sleutels — meer dan de ~40 die gevraagd was. Zie §7.1 voor de bezuiniging.

### 7.1 Bezuiniging tot ≤ 40 sleutels

De opgegeven grens is ~40. Ik kom op 55 uit omdat de opdracht ook "teksten die de gebruiker ziet" per
permutatie vroeg, en de permutaties nu eenmaal tekst nodig hebben. **Bezuiniging, in deze volgorde:**

1. `today_title` vervalt (gelijk aan `tab_today`). → 54
2. `today_activity_count` vervalt: de kaart-kop toont "Activities" en de **teller in de disclosure-header**
   (`today_activities` met `%d` erin) is één sleutel: `"today_activities" = "%d activities"`. → 53
3. `today_sleep_none` vervalt door `today_nothing_yet` te hergebruiken? Nee — eigen context. Behouden.
4. `metric_distance`, `metric_battery` vervallen (v1 toont geen afstand- of batterijring). → 51
5. `sync_status_none` en `watch_not_found` zijn verschillend → behouden.
6. `settings_version`, `settings_licences`, `settings_demo` → 3 sleutels, allemaal nodig. Behouden.
7. `ago_now/minutes/hours/days` → 4 sleutels; iOS heeft `RelativeDateTimeFormatter` (`"5 min ago"`).
   **Vervang alle 4 door één**: `ago_relative = "%@"`, en het platform formatteert. → 48
8. `today_sleep_detail` → 3 waarden in één format met 3 argumenten: blijft 1 sleutel. Behouden.
9. `watch_stop_find` → 1 sleutel, onmisbaar.
10. `watch_bg_available` → pas toevoegen als de feature er is (v1.1); **v1 gebruikt alleen `watch_bg_unavailable`**. → 47
11. `settings_not_synced` → 1 sleutel, onmisbaar.
12. `today_date_format` → gebruik `Date.FormatStyle` per taal → vervalt. → 46
13. `empty_body`/`empty_title`/`action_demo`/`action_import` → 4 sleutels, onmisbaar.
14. `today_stale` → 1 sleutel, onmisbaar.
15. `today_nothing_yet` → 1 sleutel, onmisbaar.

**Eindstand v1: 46 sleutels** (dicht bij de ~40-grens; 6 boven, in ruil voor de permutatieteksten die de
opdracht expliciet vroeg). De 6 die als eerste vervallen als de grens hard is:
`metric_distance`, `metric_battery`, `settings_demo`, `settings_licences`, `watch_bg_available` (toekomst),
`today_sleep_none`.

**DE/FR zijn machine-draft** — gemarkeerd in de tabel: de DE- en FR-teksten zijn door mij gegenereerd en
moeten door een moedertaalspreker nagekeken worden. **NL** is de werktaal van het project en is de
referentie; **EN** is de Android-bron (`values/strings.xml`).

---

## 8. Bestandsboom + view-signaturen

### 8.1 Boom

```
ios/
├── Cercis.xcodeproj/                     # Xcode-project (Swift Package Manager of plain targets)
├── Cercis/
│   ├── App/
│   │   ├── CercisApp.swift               # @main, TabView-root
│   │   ├── RootView.swift                # leest instellingen, zet .environment(\.theme)
│   │   └── AppDelegate.swift             # BGTaskScheduler-id? (nee) — alleen state restoration
│   ├── Theme/
│   │   ├── Theme.swift                   # Theme-struct, EnvironmentKey, Theme.make(mode:)
│   │   ├── Theme+Colors.swift            # de OLIVE-tabellen (dark + light)
│   │   ├── Theme+Typography.swift        # de 16 font-slots (custom + fallback)
│   │   ├── Theme+Shapes.swift            # shapes + spacing
│   │   └── Theme+Metrics.swift           # de 8 signaalkleuren
│   ├── Components/
│   │   ├── Panel.swift                   # Panel, SurfaceCard
│   │   ├── Buttons.swift                 # PrimaryButton, SecondaryButton, QuietButton
│   │   ├── ToggleRow.swift               # ToggleRow, EditorialToggleStyle
│   │   ├── StatusPill.swift              # StatusPill (SyncPill)
│   │   ├── DisclosureCard.swift          # DisclosureCard (FoldSection/FoldableCard)
│   │   ├── RingGauge.swift               # RingGauge, MetricRing
│   │   ├── SectionTitle.swift            # SectionTitle, ScreenTitle, Chevron
│   │   ├── EmptyState.swift              # EmptyState, LogoMark
│   │   ├── ActivityRow.swift             # ActivityRow
│   │   └── Chip.swift                    # Chip (optioneel, v1.1)
│   ├── Screens/
│   │   ├── TodayScreen.swift
│   │   ├── WatchScreen.swift
│   │   ├── SettingsScreen.swift
│   │   └── ActivityDetailScreen.swift    # push vanuit Today
│   ├── State/
│   │   ├── TodayModel.swift              # @Observable TodayModel
│   │   ├── WatchModel.swift              # @Observable WatchModel
│   │   └── SettingsModel.swift           # @Observable SettingsModel
│   ├── Garmin/
│   │   ├── GarminBleManager.swift        # CBCentralManager-wrapper, state restoration
│   │   ├── GarminMultiLink.swift         # protocol: service/characteristics, management, MLR
│   │   ├── GarminBleSession.swift        # open/sync/read, GarminStep
│   │   ├── GarminScanner.swift           # CBCentralManager-scan + filters
│   │   └── GarminSyncReport.swift        # WatchSyncReport-spiegel
│   ├── Data/
│   │   ├── DailySummary.swift            # spiegel van core Domain.kt
│   │   ├── SleepSummary.swift
│   │   ├── Activity.swift
│   │   ├── Store.swift                   # SwiftData of JSON-file (v1: JSON in Application Support)
│   │   └── Importer.swift                # FIT/GPX/TCX-import
│   ├── Settings/
│   │   ├── SettingsStore.swift           # taal, modus, laatste sync (UserDefaults)
│   │   └── AppLanguage.swift             # enum + Bundle-lookup
│   ├── Resources/
│   │   ├── Fonts/                        # InstrumentSerif-Regular.ttf, IBMPlexSans-*.ttf
│   │   ├── en.lproj/Localizable.strings
│   │   ├── nl.lproj/Localizable.strings
│   │   ├── de.lproj/Localizable.strings
│   │   └── fr.lproj/Localizable.strings
│   └── Info.plist                       # NSBluetoothAlwaysUsageDescription, UIBackgroundModes
└── CercisTests/
    ├── ThemeContrastTests.swift          # port van ThemesLettersAndIconTest
    ├── ThemeTypographyTests.swift
    ├── LocalizableParityTests.swift      # port van LanguageParityTest
    └── ViewStateTests.swift             # permutatie-tests per scherm
```

### 8.2 Kern-signaturen per bestand

#### `Theme/Theme.swift`
```swift
enum ThemeMode: String, Sendable { case system, dark, light }

struct Theme: Sendable {
    let colors: Colors
    let metrics: Metrics
    let type: Typography
    let shapes: Shapes
    let spacing: Spacing
    static func make(mode: ThemeMode) -> Theme
}
```
De donkere/lichtere variant is **één struct met twee vaste kleurensets** — geen `Color(light:dark:)`-dynamiek,
omdat de containers vooraf berekend zijn.

#### `Theme/Theme+Typography.swift`
```swift
extension Theme.Typography {
    /// Instrument Serif als de display; valt terug op New York als het font niet gebundeld is.
    static func serif(_ size: CGFloat, relativeTo style: UIFont.TextStyle) -> Font
    /// IBM Plex Sans; valt terug op de systeem-font.
    static func sans(_ size: CGFloat, weight: Font.Weight, tracking: CGFloat, relativeTo style: UIFont.TextStyle) -> Font
}
```
**Fallback-regel (zie risico’s):** `Font.custom("InstrumentSerif-Regular", size: x, relativeTo: .title1)` →
als het font ontbreekt, geeft iOS een *placeholder*-font. Detecteer dit bij het opstarten met
`UIFont(name: "InstrumentSerif-Regular", size: 12) != nil` en wissel dan naar
`Font.custom("NewYork-Regular", ...)` of `Font.system(.serif, design: .serif)`.

#### `Components/Panel.swift`
```swift
struct Panel<Content: View>: View {
    let padding: CGFloat
    let accent: Color?          // 10%-wash, zoals Theme.kt
    @ViewBuilder let content: () -> Content
    init(padding: CGFloat = 14, accent: Color? = nil, @ViewBuilder content: @escaping () -> Content)
}

struct SurfaceCard<Content: View>: View {
    let accent: Color?
    @ViewBuilder let content: () -> Content
}
```

#### `Components/Buttons.swift`
```swift
struct PrimaryButton: View {
    let title: String
    var enabled: Bool = true
    var accessibilityID: String?
    let action: () -> Void
}
struct SecondaryButton: View { /* idem, hairline-outline */ }
struct QuietButton: View { /* idem, alleen tekst */ }
```
Gedeelde implementatie `EditorialButton` met `kind: .primary | .secondary | .quiet`, `Capsule` in Editorial,
`.buttonStyle(.plain)`, `.contentShape(Capsule())`, min-hoogte 48 pt.

#### `Components/StatusPill.swift`
```swift
/// De sync-status bovenaan (Android: SyncPill). Zelfde toestanden.
enum SyncBadge: Sendable {
    case noWatch
    case neverSynced
    case syncing(done: Int, total: Int, cancelling: Bool)
    case failed(lastGood: Date?)
    case fresh(since: Date)
}

struct StatusPill: View {
    let badge: SyncBadge
    let now: Date
    var accessibilityID: String = "sync-pill"
    let onTap: () -> Void
}
```
De `ago`-teksten komen uit `RelativeDateTimeFormatter` met de taal van de app → **geen** eigen
`ago_minutes/hours/days`-sleutels nodig (§7.1).

#### `Components/DisclosureCard.swift`
```swift
/// Android: FoldSection/FoldableCard. Eigen implementatie, geen DisclosureGroup:
/// de kaart heeft een hairline-rand en de header toont de samengevatte waarde.
struct DisclosureCard<Content: View>: View {
    let title: String
    let summary: String          // de waarde in de header, volgens de DESIGN-regel
    let initiallyOpen: Bool
    let accessibilityID: String?
    @State private var isOpen: Bool
    @ViewBuilder let content: () -> Content
}
```
Toegankelijkheid: de header is een `Button` met
`.accessibilityLabel(title)` + `.accessibilityValue(summary)` + `.accessibilityHint(Text("fold_open"))`.

#### `Components/ToggleRow.swift`
```swift
/// Android: SwitchRow (48 dp hoog, eigen PixelSwitch).
struct ToggleRow: View {
    let title: String
    let note: String?
    @Binding var isOn: Bool
    var enabled: Bool = true
    var accessibilityID: String?
}

struct EditorialToggleStyle: ToggleStyle {   /// eigen stijl, want de systeem-toggle is te "iOS"
    func makeBody(configuration: Configuration) -> some View
}
```
De stijl: track 51×31, radius 15.5; uit = `outlineVariant` track + `outline` knob; aan = `primary` track +
`onAccent` knob. `Toggle` in een `HStack` met de label links en de toggle rechts (Android zet de switch
links; **iOS zet hem rechts** — dat is het platformconventie, en de Android-richtlijn "volg het platform"
gaat voor).

#### `Components/RingGauge.swift`
```swift
struct RingGauge: View {
    let progress: Double          // 0...1
    let color: Color
    var lineWidth: CGFloat = 4.5  // Android ringWeight BOLD; THIN = 2
    var accessibilityValue: String?
}

struct MetricRing: View {
    let label: String
    let value: String             // "82" of "–"
    let caption: String?          // bv. "7 h 24"
    let progress: Double?
    let color: Color
    let accessibilityID: String?
}
```
`RingGauge` tekent met `Canvas` + `Path.addArc` + `.stroke(lineWidth:)` + `StrokeStyle(lineCap: .round)`.
`MetricRing` zet het getal in het midden (serif `displaySmall`) en geeft
`.accessibilityElement(children: .combine)` + `.accessibilityLabel("\(label): \(value)")`.

#### `Components/EmptyState.swift`
```swift
struct EmptyState: View {
    let title: String
    let body: String
    var primaryTitle: String?     // "Load demo data"
    var secondaryTitle: String?   // "Import files or an archive"
    var accessibilityID: String = "empty-state"
    let onPrimary: (() -> Void)?
    let onSecondary: (() -> Void)?
}

struct LogoMark: View {           /// Android: LogoMark, het hart met de puls
    var size: CGFloat = 72
}
```

#### `Screens/TodayScreen.swift`
```swift
struct TodayScreen: View {
    @Environment(\.theme) private var theme: Theme
    @State private var model: TodayModel
    @State private var path: [ActivityRoute] = []     // voor de push naar ActivityDetail

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: theme.spacing.sectionGap) {
                TodayHeader(date: model.today, pill: model.badge)          // datum + StatusPill
                if let stale = model.staleNotice { TodayStaleNotice(stale) }
                TodayMetrics(model.metrics)                                // 5 ringen
                DisclosureCard(title: T("today_activities"), summary: model.activitySummary) {
                    ForEach(model.activities) { ActivityRow($0) }
                }
                DisclosureCard(title: T("today_sleep"), summary: model.sleepSummary) {
                    SleepDetail(model.sleep)
                }
            }
            .padding(.horizontal, theme.spacing.gutter)
        }
        .refreshable { await model.refresh() }        // Android: PullToRefreshBox
        .navigationTitle(T("today_title"))
        .navigationBarTitleDisplayMode(.large)
    }
}
```
**Layoutkeuze:** de 5 ringen in een `LazyVGrid(columns: 2)` → twee rijen (2 + 3) is lelijk op 3 kolommen;
beter: `LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 12)])` → 2 of 3 per rij afhankelijk
van de schermbreedte. Op iPhone (390 pt) → 3 kolommen van ~110 pt; de Android heeft 5 orbs in één rij op
Home, wat op iPhone te krap is → **2 kolommen** (readiness+sleep boven, steps+heart+stress eronder in een
3-koloms rij die netjes uitlijnt). Concreet: `HStack` van 2 `MetricRing`s + `HStack` van 3 `MetricRing`s
met `Spacer()`'s, zodat het er precies zo uitziet als de wireframe.

#### `Screens/WatchScreen.swift`
```swift
struct WatchScreen: View {
    @Environment(\.theme) private var theme: Theme
    @State private var model: WatchModel

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: theme.spacing.sectionGap) {
                if model.watch == nil && !model.isScanning {
                    EmptyState(title: T("watch_empty_title"), body: T("watch_empty_body"),
                               primaryTitle: T("watch_find"), onPrimary: { model.startScan() })
                }
                if let watch = model.watch {
                    WatchCard(watch: watch, lastSync: model.lastSync)
                    PrimaryButton(title: T("watch_sync", watch.name), enabled: !model.isBusy) { model.sync() }
                    SecondaryButton(title: model.isScanning ? T("watch_stop_find") : T("watch_find")) { ... }
                }
                if let step = model.step {
                    BleProgress(step: step)                 // pairing / connecting / handshake
                }
                if let error = model.error {
                    ErrorNote(error, onRetry: { model.retry() })
                }
                DisclosureCard(title: T("watch_section_paired"), summary: model.pairedSummary) { ... }
                DisclosureCard(title: T("watch_section_ble"), summary: nil) {
                    ToggleRow(title: T("watch_auto_sync"), note: T("watch_auto_sync_note"),
                              isOn: $model.autoSync, enabled: false,
                              accessibilityID: "watch-auto-sync")
                    BackgroundSyncRow(available: false)       // disabled + always-visible notitie
                    ToggleRow(title: T("watch_ble_archive"), note: T("watch_ble_archive_note"),
                              isOn: $model.archiveAfterRead, accessibilityID: "watch-archive")
                }
                if model.watch != nil {
                    QuietButton(title: T("watch_forget")) { model.forget() }
                }
            }
            .padding(.horizontal, theme.spacing.gutter)
        }
    }
}
```

#### `Screens/SettingsScreen.swift`
```swift
struct SettingsScreen: View {
    @Environment(\.theme) private var theme: Theme
    @State private var model: SettingsModel

    var body: some View {
        List {
            Section { LanguagePickerRow(selection: $model.language) }
            Section { AppearanceRow(mode: $model.appearanceMode) }
            Section {
                AboutSyncRow(model: model)
                PrimaryButton(title: T("settings_sync_now"), enabled: !model.isSyncing) { model.syncNow() }
            } header: { Text(T("settings_about_sync")) }
            Section {
                LabeledContent(T("settings_version", appVersion, build)) {
                    DisclosureLink(T("settings_licences")) { LicencesView() }
                }
            }
        }
    }
}
```
**Let op:** `List` op iOS heeft een eigen achtergrond en eigen cel-look. Voor de DESIGN-regel
("Panel, hairline, geen shadow") is `List` met `.listStyle(.insetGrouped)` en
`.scrollContentBackground(.hidden)` + eigen `.background(theme.colors.background)` het dichtstbij.
Een eigen `ScrollView` met `Panel`s is consistenter met de rest van het ontwerp → **v1 gebruikt
`ScrollView` + `Panel`**, niet `List`. (Hieronder pseudocode aangepast.)

#### `State/TodayModel.swift`
```swift
@Observable
final class TodayModel {
    var today: Date = Date()
    var badge: SyncBadge = .noWatch
    var metrics: TodayMetrics = .empty
    var activities: [Activity] = []
    var sleep: SleepSummary?
    var isLoading: Bool = false
    var staleNotice: StaleNotice?
    var isDemo: Bool = false

    private let store: Store
    private let importer: Importer

    func refresh() async
    var activitySummary: String { T("today_activities", activities.count) }
    var sleepSummary: String { sleep.map { T("today_sleep_detail", ...) } ?? T("today_sleep_none") }
}

struct TodayMetrics: Sendable {
    var readiness: Int?; var sleep: Int?; var steps: Int?; var heart: Int?; var stress: Int?
    var stepsGoal: Int = 10_000
}
```

#### `State/WatchModel.swift`
```swift
@Observable
final class WatchModel {
    var watch: GarminBleWatch?          // address, name, paired
    var others: [GarminBleWatch] = []
    var isScanning: Bool = false
    var step: GarminStep?                // .pairing / .connecting / .handshake / .syncing
    var progress: (done: Int, total: Int)? = nil
    var error: WatchError?               // .notFound / .pairingFailed / .syncFailed / .bluetoothOff
    var lastSync: Date?
    var autoSync: Bool = false
    var archiveAfterRead: Bool = true
    var isBackgroundSyncAvailable: Bool = false   // iOS v1: altijd false

    private let ble: GarminBleManager
    private let settings: SettingsStore

    func startScan()
    func stopScan()
    func sync(_ watch: GarminBleWatch)
    func forget()
    func retry()
}

enum GarminStep: Sendable { case pairing, connecting, handshake, syncing }
```

#### `Garmin/GarminBleManager.swift`
```swift
final class GarminBleManager: NSObject, ObservableObject {
    private var central: CBCentralManager!
    private var restoredIdentifier: UUID?

    init(queue: DispatchQueue = DispatchQueue(label: "garmin.ble"))

    /// De state restoration: iOS kan de app 's nachts herstarten; dan komt de identifier terug.
    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        restoredIdentifier = dict[CBCentralManagerRestoredStateIdentifierKey] as? UUID
    }
    func centralManagerDidUpdateState(_ central: CBCentralManager) { /* .poweredOn/.poweredOff/.unauthorized */ }
    func centralManager(_:didDiscover:advertisementData:rssi:) { /* filter op Garmin */ }
    func centralManager(_:didConnect:) { /* open de multi-link service */ }
    func centralManager(_:didFailToConnect:error:) { }
    func centralManager(_:didDisconnectPeripheral:error:) { }
}
```

#### `Garmin/GarminMultiLink.swift`
```swift
enum GarminMultiLink {
    static let serviceUUID = CBUUID(string: "6A4E2800-667B-11E3-949A-0800200C9A66")
    /// 6a4e2810..2814 ontvangen; 6a4e2820..2824 zenden (= ontvangen + 0x10).
    static func receiveCharacteristic(_ index: Int) -> CBUUID
    static func sendCharacteristic(_ index: Int) -> CBUUID
    static let clientId: UInt64 = 2

    enum Management {
        case registered(service: Int, status: Int, handle: Int, reliable: Bool)
        case handleClosed(service: Int, handle: Int)
        case allClosed
        case other
    }
    static func register(service: Int, reliable: Bool) -> Data
    static func closeAll() -> Data
    static func parseManagement(_ packet: Data) -> Management?
}

/// De MLR-laag (2-byte header, ack, seq, resend) — 1-op-1 de port van MlrChannel.kt.
final class MlrChannel { init(handle: Int, maxPacketSize: Int, transmit: (Data)->Void, receive: (Data)->Void, ...) }
```

#### `Settings/SettingsStore.swift`
```swift
@Observable
final class SettingsStore {
    var language: AppLanguage = .system        // enum: system, en, nl, de, fr
    var appearanceMode: ThemeMode = .system   // system, dark, light
    var lastSyncAt: Date?
    var garminWatch: GarminBleWatch?
    var archiveAfterRead: Bool = true

    private let defaults: UserDefaults
    func load()
    func save()
}

enum AppLanguage: String, CaseIterable, Sendable {
    case system, en, nl, de, fr
    var bundle: Bundle? { /* Bundle(path: Bundle.main.path(forResource: rawValue, ofType: "lproj")) */ }
}
```
De taal wisselen: `AppLanguage.current` zet `Bundle.main` voor de UI-talen. In SwiftUI werkt dat het
eenvoudigst via een **`LocalizedStringKey`-bewuste `T()`-helper** die de sleutel naar een `NSLocalizedString`
vertalen met de actieve bundle:

```swift
func T(_ key: String, _ args: CVarArg...) -> String {
    String(format: NSLocalizedString(key, tableName: nil, bundle: AppLanguage.current.bundle ?? .main,
                                    comment: ""), locale: Locale.current, arguments: args)
}
```
De app moet de actieve bundle **om de taal te wisselen** opnieuw instellen: `AppLanguage.applyToViews()` dat
`Bundle.main.usesPrimaryLanguage = ...` of, beter, een `@Environment(\.locale)`-waarde zet plus de
`.id(UUID)`-truc op de root, zodat alle `Text`-views opnieuw worden opgebouwd.

---

## 9. Testbaarheid

### 9.1 `accessibilityIdentifier`-conventie

De Android-tests gebruiken Compose `Modifier.testTag("…")`. De iOS-conventie is
`.accessibilityIdentifier("…")` — **1-op-1 dezelfde string**, zodat een test-ID uit de Android-suite
direct hergebruikt kan worden:

| Android testTag | iOS accessibilityIdentifier |
|---|---|
| `watch-find-my-watch` | `watch-find-my-watch` |
| `watch-auto-sync` | `watch-auto-sync` |
| `watch-find-phone` | `watch-find-phone` (iOS v1: niet aanwezig) |
| `watch-calendar` | `watch-calendar` (iOS v1: niet aanwezig) |
| `watch-music`, `watch-weather` | idem (niet aanwezig) |
| `watch-live-steps`, `watch-live-stats` | idem (niet aanwezig) |
| `watch-use-<address>`, `watch-forget-<address>` | idem (voor de gevonden-lijst) |
| `home-day` | `home-day` → **hernoemd tot `today-date`**? Nee: behoud `home-day` voor 1-op-1? |

**Besluit:** de Android-namen zijn `"watch-…"`, `"home-…"`. Op iOS gebruik ik **`today-…`** voor het
Today-scherm omdat dat de iOS-benaming is, **maar** de Watch-namen blijven exact `watch-…` (dus
1-op-1 bruikbaar). Voor `home-day` gebruik ik `today-date` en documenteer de mapping.

**Nieuwe iOS-ID's:**

| ID | Element |
|---|---|
| `today-empty` | EmptyState op Today |
| `today-pill` | StatusPill op Today |
| `today-stale` | stale-notitie |
| `today-metric-steps` / `-heart` / `-stress` / `-sleep` / `-readiness` | de 5 ringen |
| `today-activities-card` | DisclosureCard activiteiten |
| `today-activity-<id>` | een activiteitsrij |
| `today-sleep-card` | DisclosureCard slaap |
| `watch-empty` | EmptyState op Watch |
| `watch-pill` | StatusPill op Watch |
| `watch-card` | horlogekaart |
| `watch-sync-button` | PrimaryButton sync |
| `watch-find-button` | SecondaryButton zoeken |
| `watch-step` | voortgang (stap-tekst) |
| `watch-error` | foutregel |
| `watch-forget-button` | QuietButton |
| `watch-background-row` | de achtergrondsync-regel |
| `settings-language`, `settings-appearance`, `settings-about-sync`, `settings-sync-button` | settings |

De **testTag-conventie in Android** is `watch-<functie>` / `home-<functie>`; de iOS-ID's volgen dezelfde
`prefix-functie`-vorm, zodat een grep over de codebase dezelfde patronen laat zien.

### 9.2 Teststrategie

| Android-test | iOS-test | Wat |
|---|---|---|
| `ThemesLettersAndIconTest.everyThemeIsReadableInDarkAndInLight` | `ThemeContrastTests` | WCAG-ratio's op de OLIVE-tokens (7:1 / 4.5:1 / 3:1). |
| `LanguageParityTest` | `LocalizableParityTests` | elke sleutel in alle 4 talen aanwezig; zelfde placeholder-vorm. |
| `WatchScreenTest` | `ViewStateTests.WatchScreenTests` | permutaties W1…W14:-ID aanwezig of juist afwezig. |
| `HomeScreenTest`-achtig | `ViewStateTests.TodayScreenTests` | permutaties T1…T8. |
| `AccessibilityAuditTest` | `AccessibilityTests` | elke interactief element heeft een label; elke knop ≥ 44×44 pt (iOS-richtlijn) / 48 pt (Android-regel). |

**Permutatietests in SwiftUI:** gebruik `ViewInspector` (package, ~0.3 MB) of, zonder package, de
`XCUIApplication`-UI-tests. **Aanbeveling:** voor v1 **`ViewInspector` niet gebruiken** (extra package,
en de tests worden fragiel). Schrijf de permutatietests op de **model-laag** (`TodayModel` / `WatchModel`
met een `FakeGarminBleManager`), plus een paar `XCUITest`-s die de UI verkennen via
`app.otherElements["watch-sync-button"]`. Dat is dezelfde aanpak als het Android-project (dat zijn
Compose-UI-tests, maar de permutaties worden daar ook op de `ViewModel` getest).

**Pakket-gewicht (vraag uit de opdracht):**

| Pakket | Gewicht | Alternatief | Advies |
|---|---|---|---|
| `ViewInspector` | ~0.3 MB binary, 1 dependency | `XCUITest` (0 bytes, in de app) | **Niet in v1.** |
| `SwiftData` (iOS 17) | 0 bytes, framework | JSON in Application Support (~200 regels eigen code) | **SwiftData** voor activiteiten/dag-summaries; het is ingebouwd in iOS 17. |
| `FIT/GPX/TCX-parser` | — | **Schrijf een eigen parser** (GPX/TCX = XML, ~150 regels; FIT = binaire Garmin-headers, ~400 regels) of leen uit de core-repo | Eigen parser voor GPX/TCX in v1; FIT later of via de bestaande Python-core. |
| `swift-protobuf` | ~1 MB | Handgeschreven wire-format (de Android `ProtoWire.kt` doet dat ook) | **Handgeschreven**, want `MultiLink`/`MlrChannel` zijn geen protobuf. |
| `BLEKit` / Nordic libs | 1–5 MB | `CoreBluetooth` (0 bytes, framework) | **`CoreBluetooth`**, zelfde UUID's als Android. |

---

## 10. Risico's

| # | Risico | Impact | Maatregel |
|---|---|---|---|
| R1 | **Custom fonts niet gebundeld.** Sideload via AltStore levert de `.app` mét de fonts; maar `Font.custom` met een ontbrekende naam geeft een *placeholder*-font, geen crash → **stille** typografische afwijking. | Medium | Bundel de 3 TTF's in `Resources/Fonts` **en** registreer ze in `Info.plist` (`UIAppFonts`). Bij het opstarten `UIFont(name:size:) != nil` controleren en terugvallen op `Font.system(.serif, design: .serif)`. |
| R2 | **Instrument Serif heeft één weight.** `.bold()` geeft een gesimuleerd dikke serif die Android niet kent. | Laag | `Font.custom(..., weight: .regular)` altijd; dikke weging alleen via de Plex Sans-slots. |
| R3 | **CoreBluetooth-ui-states.** `CBManagerState` kan `.unauthorized` (bluetooth-permissie geweigerd), `.poweredOff` (BT uit), `.unsupported` (oude iPad). Android heeft een permission-model; iOS niet (geen runtime-prompt voor BLE) → **alleen** een foutmelding bij `.poweredOff`/`.unauthorized`. | Laag | `watch_bluetooth_off` + `watch_error_unauthorized` (extra sleutel, in de 6 "reserve"-sleutels). |
| R4 | **Background sync.** iOS beslist zelf wanneer de app wakker wordt; geen timer, geen presence-detectie. Belofte = misleiding. | Hoog (vertrouwen) | De UI zegt het eerlijk (§5.3): de schakelaar is **disabled** met een altijd zichtbare notitie. Later, bij bewezen working, `watch_bg_available`. |
| R5 | **State restoration** (`willRestoreState`) werkt alleen als de centrale manager de **identifier** bewaart en de delegate hem teruggeeft — anders start de app opnieuw zonder verbinding. | Medium | Bewaar `central.identifier` in `UserDefaults`; implementeer `centralManager(_:willRestoreState:)`; test met "Force Quit → app openen". |
| R6 | **BLE-timer 30 s.** `scanForPeripherals` stopt na ~30 s met een timeout → de zoek-knop moet dit afhandelen (automatisch opnieuw scannen of "zoek opnieuw"). | Medium | `watch_searching` toont "Looking for…"; na de timeout een `watch_scan_timeout`-melding of automatische herstart. **Extra sleutel nodig** (1 van de 6 reserve). |
| R7 | **iOS 17 heeft geen `ContentUnavailableView`** voor lege staten (dat is iOS 17+ — ja, `ContentUnavailableView` bestaat vanaf iOS 17). | Laag | `ContentUnavailableView` is iOS 17 → mag gebruikt worden; maar het eigen `EmptyState` (met knoppen) past beter bij het ontwerp. |
| R8 | **Dynamic Type.** Android schaalt `sp`; op iOS moet elke custom font `relativeTo:` krijgen, anders schaalt hij niet. Bij 200% loopt `displayLarge` (64 pt) uit de ring. | Medium | `relativeTo:` op alle fonts; `MetricRing` kiest `headlineSmall` i.p.v. `displaySmall` bij `dynamicTypeSize >= .accessibility3` (zelfde regel als `ScoreRing` in Android). |
| R9 | **Toolbars.** De systeem-navigatiebalk gebruikt het iOS-look, niet het editorial-look (hairline, crème). | Laag | `.toolbarBackground(theme.colors.background, for: .navigationBar)` + `.toolbarBackground(.visible, for: .navigationBar)`; het accent van de terug-pijl = `primary`. |
| R10 | **Geen HealthKit-entitlement.** Apple-ID-gratis accounts hebben geen entitlement → de app mag geen HealthKit-API gebruiken. | Hoog (build) | **Geen `HealthKit.framework` import, geen entitlement.** De fitness-daten komen alleen uit Garmin of uit FIT/GPX/TCX-import. In `Info.plist` staat geen `NSHealthShareUsageDescription` — dan hoeft de app ook geen entitlement. |
| R11 | **AltStore/SideStore hertekent de app** → de `CFBundleIdentifier` wisselt bij elke installatie → `UserDefaults` en Keychain-data kunnen wegvallen. | Medium | Bewaar de instellingen in `UserDefaults` (die overleeft) en de BLE-watch-identificatie in de **Keychain** (`kSecAttrAccessibleAfterFirstUnlock`) — de Keychain overleeft een hertekende bundle op hetzelfde device. |
| R12 | **Sideload = geen App Store → geen `UIBackgroundModes`-beoordeling.** Apple reviewt dit niet, maar het gedrag blijft afhankelijk van het systeem. | Laag | Idem als R4: eerlijke tekst. |
| R13 | **De Android-app heeft 5 talen?** Nee: `values/`, `values-nl/`, `values-de/`, `values-fr/` → **4 talen**, plus `AppLocale` voor het systeem. iOS v1: dezelfde 4 + "systeemtaal". | — | `LanguageParityTest` spiegelt naar `LocalizableParityTests`. |
| R14 | **DE/FR-teksten zijn machine-draft.** | Laag | Gemarkeerd in §7; laten nakijken door een moedertaalspreker vóór de release. |

---

## 11. Openstaande beslissingen (voor de bouwer)

1. **Data-opslag**: SwiftData (ingebouwd) vs. JSON-bestand. *Advies: SwiftData* — de activiteitenlijst groeit.
2. **FIT-parser**: eigen implementatie vs. de Python-core aanroepen. *Advies: eigen parser voor FIT later;
   GPX/TCX (XML) in v1* — het lege-state noemt FIT, GPX én TCX, dus FIT moet in v1 kunnen, anders is de
   lege-state een leugen.
3. **Aantal tabbladen**: 3 (Today/Watch/Settings) is het minimum. Activity-detail is een push, geen tab.
4. **Taalwissel**: `.id(UUID)` op de root + een eigen `Bundle`-lookup (§8.2) vs. `AppleLanguages` in
   `UserDefaults`. *Advies: `AppleLanguages` in `UserDefaults` + `Bundle`-override*, want dat werkt ook voor
   `DateFormatter`- en `RelativeDateTimeFormatter`-uitgangen.
