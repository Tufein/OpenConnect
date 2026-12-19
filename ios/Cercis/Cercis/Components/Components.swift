import SwiftUI

// Componentvertalingen uit Android, 1-op-1 volgens docs/IOS-DESIGN.md §4:
// SyncPill → StatusPill, Panel/SurfaceCard, FoldSection → DisclosureCard,
// SwitchRow → ToggleRow (+ EditorialToggleStyle), RingGauge (Canvas),
// MetricRing, EmptyState, SectionTitle, ScreenTitle, Chevron, ActivityRow,
// PrimaryButton/SecondaryButton/QuietButton.

// MARK: - Panel / SurfaceCard

/// Android `Panel`: surface-kaart met een 1 pt outline-rand, géén schaduw
/// (DESIGN-regel). `accent` geeft een lichte was van een signaalkleur.
struct Panel<Content: View>: View {
    @Environment(\.theme) private var theme
    var padding: CGFloat = 14
    var accent: Color? = nil
    @ViewBuilder let content: () -> Content

    var body: some View {
        content()
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(accent.map { $0.opacity(0.10) } ?? theme.colors.surface)
            .clipShape(RoundedRectangle(cornerRadius: theme.shapes.small))
            .overlay(
                RoundedRectangle(cornerRadius: theme.shapes.small)
                    .stroke(theme.colors.outline, lineWidth: theme.spacing.hairline)
            )
    }
}

/// Android `SurfaceCard`: een Panel zonder rand, op surfaceVariant.
struct SurfaceCard<Content: View>: View {
    @Environment(\.theme) private var theme
    @ViewBuilder let content: () -> Content

    var body: some View {
        content()
            .padding(theme.spacing.cardPadding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(theme.colors.surfaceVariant)
            .clipShape(RoundedRectangle(cornerRadius: theme.shapes.small))
    }
}

// MARK: - Knoppen

private struct EditorialButton: View {
    enum Kind { case primary, secondary, quiet }

    @Environment(\.theme) private var theme
    let kind: Kind
    let title: String
    var enabled: Bool = true
    var accessibilityID: String?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(theme.type.titleMedium)
                .frame(maxWidth: .infinity, minHeight: theme.spacing.minTapTarget)
                .background(backgroundColor)
                .foregroundStyle(foregroundColor)
                .clipShape(Capsule())
                .overlay(
                    Capsule().stroke(borderColor, lineWidth: theme.spacing.hairline)
                )
                .opacity(enabled ? 1 : 0.45)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityIdentifier(accessibilityID ?? "")
    }

    private var backgroundColor: Color {
        switch kind {
        case .primary: return theme.colors.primary
        case .secondary, .quiet: return Color.clear
        }
    }

    private var foregroundColor: Color {
        switch kind {
        case .primary: return theme.colors.onAccent
        case .secondary, .quiet: return theme.colors.text
        }
    }

    private var borderColor: Color {
        switch kind {
        case .secondary: return theme.colors.outline
        case .primary, .quiet: return Color.clear
        }
    }
}

struct PrimaryButton: View {
    let title: String
    var enabled: Bool = true
    var accessibilityID: String? = nil
    let action: () -> Void

    var body: some View {
        EditorialButton(kind: .primary, title: title, enabled: enabled,
                        accessibilityID: accessibilityID, action: action)
    }
}

struct SecondaryButton: View {
    let title: String
    var enabled: Bool = true
    var accessibilityID: String? = nil
    let action: () -> Void

    var body: some View {
        EditorialButton(kind: .secondary, title: title, enabled: enabled,
                        accessibilityID: accessibilityID, action: action)
    }
}

struct QuietButton: View {
    let title: String
    var enabled: Bool = true
    var accessibilityID: String? = nil
    let action: () -> Void

    var body: some View {
        EditorialButton(kind: .quiet, title: title, enabled: enabled,
                        accessibilityID: accessibilityID, action: action)
    }
}

// MARK: - StatusPill (Android: SyncPill)

/// Zelfde toestanden als de Android-`SyncBadge`, plus `.demo` voor het
/// concept (demodata aan): zonder die case zou de pil "gesynct" liegen
/// over voorbeelddata. `.searching`/`.connecting` zijn de
/// diagnostiek-staten van `WatchDiagnosticsModel` (ontwerp W2/W6);
/// `Equatable` maakt de badge-mapping in tests toetsbaar.
enum SyncBadge: Equatable, Sendable {
    case noWatch
    case neverSynced
    case searching
    case connecting
    case syncing(done: Int, total: Int, cancelling: Bool)
    case failed(lastGood: Date?)
    case fresh(since: Date)
    case demo
}

struct StatusPill: View {
    @Environment(\.theme) private var theme
    @Environment(\.locale) private var locale
    let badge: SyncBadge
    var now: Date = Date()
    var accessibilityID: String = "sync-pill"
    var onTap: (() -> Void)? = nil

    var body: some View {
        let content = HStack(spacing: 6) {
            dot
            Text(label)
                .font(theme.type.labelLarge)
                .tracking(0.6)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(theme.colors.surface)
        .clipShape(Capsule())
        .overlay(Capsule().stroke(theme.colors.outline, lineWidth: theme.spacing.hairline))
        .accessibilityIdentifier(accessibilityID)
        .accessibilityLabel(label)

        if let onTap {
            Button(action: onTap) { content }
                .buttonStyle(.plain)
        } else {
            content
        }
    }

    @ViewBuilder private var dot: some View {
        switch badge {
        case .syncing, .searching, .connecting:
            ProgressView().controlSize(.mini)
        case .failed:
            Circle().fill(theme.metrics.heart).frame(width: 8, height: 8)
        case .fresh:
            Circle().fill(theme.colors.primary).frame(width: 8, height: 8)
        case .demo:
            Circle().fill(theme.colors.tertiary).frame(width: 8, height: 8)
        case .noWatch, .neverSynced:
            Circle().fill(theme.colors.outline).frame(width: 8, height: 8)
        }
    }

    private var label: String {
        switch badge {
        case .noWatch:
            return String(localized: "sync_status_none")
        case .neverSynced:
            return String(localized: "sync_status_never")
        case .searching:
            return String(localized: "watch_searching")
        case .connecting:
            return String(localized: "watch_step_connecting")
        case .demo:
            return String(localized: "settings_demo")
        case .syncing(let done, let total, _):
            return String(format: String(localized: "sync_status_running"), done, total)
        case .fresh(let since):
            let ago = RelativeDateTimeFormatter()
            ago.locale = locale
            ago.unitsStyle = .full
            let relative = ago.localizedString(for: since, relativeTo: now)
            return String(format: String(localized: "sync_status_fresh"), relative)
        case .failed(let lastGood):
            guard let lastGood else { return String(localized: "sync_status_failed") }
            let ago = RelativeDateTimeFormatter()
            ago.locale = locale
            ago.unitsStyle = .full
            let relative = ago.localizedString(for: lastGood, relativeTo: now)
            return String(format: String(localized: "sync_status_failed_last"), relative)
        }
    }
}

// MARK: - DisclosureCard (Android: FoldSection / FoldableCard)

/// Eigen implementatie, bewust géén `DisclosureGroup`: de kaart heeft een
/// hairline-rand en de header toont de samengevatte waarde (DESIGN-regel
/// "Fold only secondary information, with its headline value in the fold
/// header").
struct DisclosureCard<Content: View>: View {
    @Environment(\.theme) private var theme
    let title: String
    let summary: String
    var initiallyOpen: Bool = false
    var accessibilityID: String? = nil
    @State private var isOpen: Bool
    @ViewBuilder let content: () -> Content

    init(title: String, summary: String, initiallyOpen: Bool = false,
         accessibilityID: String? = nil,
         @ViewBuilder content: @escaping () -> Content) {
        self.title = title
        self.summary = summary
        self.initiallyOpen = initiallyOpen
        self.accessibilityID = accessibilityID
        _isOpen = State(initialValue: initiallyOpen)
        self.content = content
    }

    var body: some View {
        Panel(padding: 0) {
            VStack(alignment: .leading, spacing: 0) {
                Button {
                    withAnimation(.easeInOut(duration: 0.2)) { isOpen.toggle() }
                } label: {
                    HStack(spacing: 8) {
                        Text(title)
                            .font(theme.type.labelLarge)
                            .tracking(0.6)
                            .foregroundStyle(theme.colors.text)
                        Spacer()
                        Text(summary)
                            .font(theme.type.bodySmall)
                            .foregroundStyle(theme.colors.textSecondary)
                            .lineLimit(1)
                        Chevron(isOpen: isOpen)
                    }
                    .padding(theme.spacing.cardPadding)
                    .frame(minHeight: theme.spacing.minTapTarget)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(title)
                .accessibilityValue(summary)
                .accessibilityIdentifier(accessibilityID ?? "")

                if isOpen {
                    VStack(alignment: .leading, spacing: theme.spacing.rowGap) {
                        content()
                    }
                    .padding(.horizontal, theme.spacing.cardPadding)
                    .padding(.bottom, theme.spacing.cardPadding)
                }
            }
        }
    }
}

struct Chevron: View {
    @Environment(\.theme) private var theme
    var isOpen: Bool = false

    var body: some View {
        Image(systemName: "chevron.down")
            .font(.system(size: 13, weight: .semibold))
            .foregroundStyle(theme.colors.textSecondary)
            .rotationEffect(.degrees(isOpen ? 180 : 0))
            .accessibilityHidden(true)
    }
}

// MARK: - ToggleRow (Android: SwitchRow)

/// Eigen toggle-stijl (Editorial): track 51×31 pt, radius 15,5.
struct EditorialToggleStyle: ToggleStyle {
    var onTrack: Color
    var offTrack: Color
    var onKnob: Color
    var offKnob: Color

    func makeBody(configuration: Configuration) -> some View {
        let isOn = configuration.isOn
        return HStack(spacing: 0) {
            if isOn { Spacer(minLength: 0) }
            Circle()
                .fill(isOn ? onKnob : offKnob)
                .frame(width: 25, height: 25)
                .padding(2)
            if !isOn { Spacer(minLength: 0) }
        }
        .frame(width: 51, height: 31)
        .background(isOn ? onTrack : offTrack)
        .clipShape(Capsule())
        .contentShape(Capsule())
        .onTapGesture {
            withAnimation(.easeInOut(duration: 0.2)) { configuration.isOn.toggle() }
        }
        .accessibilityValue(isOn ? "on" : "off")
    }
}

/// Android `SwitchRow`: label links, schakelaar rechts (iOS-conventie),
/// minstens 48 pt hoog. Een disabled rij blijft leesbaar voor VoiceOver
/// en de bijbehorende notitie blijft zichtbaar (ontwerp §5.3).
struct ToggleRow: View {
    @Environment(\.theme) private var theme
    let title: String
    var note: String? = nil
    @Binding var isOn: Bool
    var enabled: Bool = true
    var accessibilityID: String? = nil

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(theme.type.titleSmall)
                    .foregroundStyle(theme.colors.text)
                if let note {
                    Text(note)
                        .font(theme.type.bodySmall)
                        .foregroundStyle(theme.colors.textSecondary)
                }
            }
            Spacer()
            Toggle("", isOn: $isOn)
                .labelsHidden()
                .toggleStyle(EditorialToggleStyle(
                    onTrack: theme.colors.primary,
                    offTrack: theme.colors.outlineVariant,
                    onKnob: theme.colors.onAccent,
                    offKnob: theme.colors.outline
                ))
                .accessibilityLabel(title)
                .accessibilityIdentifier(accessibilityID ?? "")
        }
        .frame(minHeight: theme.spacing.minTapTarget)
        .opacity(enabled ? 1 : 0.55)
        .disabled(!enabled)
    }
}

// MARK: - RingGauge / MetricRing (Canvas)

/// Android `RingGauge`: één boog op een Canvas, afgeronde uiteinden.
struct RingGauge: View {
    @Environment(\.theme) private var theme
    var progress: Double
    var color: Color
    var lineWidth: CGFloat = 4.5
    var size: CGFloat = 72

    var body: some View {
        ZStack {
            arc(fraction: 1, color: theme.colors.outlineVariant)
            arc(fraction: min(max(progress, 0), 1), color: color)
        }
        .frame(width: size, height: size)
    }

    private func arc(fraction: Double, color: Color) -> some View {
        Canvas { context, canvasSize in
            let center = CGPoint(x: canvasSize.width / 2, y: canvasSize.height / 2)
            let radius = (min(canvasSize.width, canvasSize.height) - lineWidth) / 2
            var path = Path()
            path.addArc(
                center: center,
                radius: radius,
                startAngle: .degrees(-90),
                endAngle: .degrees(-90 + 360 * fraction),
                clockwise: false
            )
            context.stroke(
                path,
                with: .color(color),
                style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
            )
        }
    }
}

/// Android `ScoreRing`/`MetricRing`: ring met het getal in het midden,
/// label eronder. Een signaal is nooit de enige aanwijzing: het label
/// en de waarde blijven altijd staan (ook bij "–").
struct MetricRing: View {
    @Environment(\.theme) private var theme
    let label: String
    let value: String
    var caption: String? = nil
    var progress: Double? = nil
    var color: Color
    var accessibilityID: String? = nil

    var body: some View {
        VStack(spacing: 6) {
            ZStack {
                RingGauge(progress: progress ?? 0, color: color, size: 72)
                Text(value)
                    .font(theme.type.headlineSmall)
                    .foregroundStyle(theme.colors.text)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
            Text(label.uppercased())
                .font(theme.type.labelMedium)
                .tracking(1.1)
                .foregroundStyle(theme.colors.textSecondary)
                .lineLimit(1)
            if let caption {
                Text(caption)
                    .font(theme.type.caption)
                    .foregroundStyle(theme.colors.textSecondary)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(label): \(value)")
        .accessibilityIdentifier(accessibilityID ?? "")
    }
}

// MARK: - EmptyState

/// Android `EmptyState`: logo, titel, body en hooguit twee knoppen.
struct EmptyState: View {
    @Environment(\.theme) private var theme
    let title: String
    let message: String
    var primaryTitle: String? = nil
    var secondaryTitle: String? = nil
    var accessibilityID: String = "empty-state"
    var onPrimary: (() -> Void)? = nil
    var onSecondary: (() -> Void)? = nil

    var body: some View {
        VStack(alignment: .center, spacing: 12) {
            LogoMark(size: 56)
            Text(title)
                .font(theme.type.headlineMedium)
                .foregroundStyle(theme.colors.text)
                .multilineTextAlignment(.center)
            Text(message)
                .font(theme.type.bodyMedium)
                .foregroundStyle(theme.colors.textSecondary)
                .multilineTextAlignment(.center)
            if let primaryTitle, let onPrimary {
                PrimaryButton(title: primaryTitle, action: onPrimary)
                    .padding(.top, 4)
            }
            if let secondaryTitle, let onSecondary {
                SecondaryButton(title: secondaryTitle, action: onSecondary)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 24)
        .accessibilityIdentifier(accessibilityID)
    }
}

/// Vervolgpunt van het hart-met-puls (Android `LogoMark`): SF-symbool in
/// het accent, geen eigen Canvas nodig voor v1.
struct LogoMark: View {
    @Environment(\.theme) private var theme
    var size: CGFloat = 72

    var body: some View {
        Image(systemName: "heart.fill")
            .font(.system(size: size * 0.7, weight: .regular))
            .foregroundStyle(theme.colors.primary)
            .accessibilityHidden(true)
    }
}

// MARK: - Titels

/// Android `SectionTitle`: labelLarge in textSecondary, zonder marker
/// (EDITORIAL zet geen cursor-marker).
struct SectionTitle: View {
    @Environment(\.theme) private var theme
    let text: String

    var body: some View {
        Text(text.uppercased())
            .font(theme.type.labelLarge)
            .tracking(0.6)
            .foregroundStyle(theme.colors.textSecondary)
    }
}

/// Android `ScreenTitle`: serif-kop met een optionele trailing inhoud.
struct ScreenTitle<Trailing: View>: View {
    @Environment(\.theme) private var theme
    let title: String
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title)
                .font(theme.type.headlineMedium)
                .foregroundStyle(theme.colors.text)
            Spacer()
            trailing()
        }
    }
}

extension ScreenTitle where Trailing == EmptyView {
    init(title: String) {
        self.title = title
        self.trailing = { EmptyView() }
    }
}

// MARK: - ActivityRow

/// Android `ActivityRow`: sportpictogram, titel, afstand + duur.
struct ActivityRow: View {
    @Environment(\.theme) private var theme
    let activity: ActivitySummary

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: Self.icon(for: activity.sport))
                .foregroundStyle(theme.metrics.steps)
                .frame(width: 28)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(activity.name)
                    .font(theme.type.titleSmall)
                    .foregroundStyle(theme.colors.text)
                    .lineLimit(1)
                Text("\(Self.distanceText(activity.distanceM)) · \(Self.durationText(activity.durationS))")
                    .font(theme.type.bodySmall)
                    .foregroundStyle(theme.colors.textSecondary)
                    .lineLimit(1)
            }
            Spacer()
            Image(systemName: "chevron.right")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(theme.colors.textSecondary)
                .accessibilityHidden(true)
        }
        .frame(minHeight: 44)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(activity.name): \(Self.distanceText(activity.distanceM)), \(Self.durationText(activity.durationS))")
    }

    static func icon(for sport: String) -> String {
        switch sport {
        case "running": return "figure.run"
        case "cycling": return "figure.outdoor.cycle"
        case "swimming": return "figure.pool.swim"
        case "walking": return "figure.walk"
        case "hiking": return "figure.hiking"
        case "strength": return "dumbbell"
        default: return "bolt.heart"
        }
    }

    static func distanceText(_ metres: Double) -> String {
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        formatter.maximumFractionDigits = 1
        formatter.minimumFractionDigits = 0
        let km = metres / 1000
        return (formatter.string(from: NSNumber(value: km)) ?? String(km)) + " km"
    }

    static func elevationText(_ metres: Double) -> String {
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        formatter.maximumFractionDigits = 0
        return (formatter.string(from: NSNumber(value: metres)) ?? String(Int(metres))) + " m"
    }

    static func durationText(_ seconds: Double) -> String {
        let total = Int(seconds)
        let hours = total / 3600
        let minutes = (total % 3600) / 60
        let secs = total % 60
        if hours > 0 { return String(format: "%d:%02d:%02d", hours, minutes, secs) }
        return String(format: "%d:%02d", minutes, secs)
    }
}

/// Bronlabel onder een waarde: "uit import" of "voorbeelddata".
/// Beide sleutels staan in de catalogus (EN/NL/DE/FR).
struct SourceLabel: View {
    @Environment(\.theme) private var theme
    let source: String

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: source == "demo" ? "testtube.2" : "square.and.arrow.down")
                .font(.system(size: 10))
            if source == "demo" {
                Text("today_source_demo")
            } else {
                Text("today_source_import")
            }
        }
        .font(theme.type.caption)
        .foregroundStyle(theme.colors.textSecondary)
        .accessibilityIdentifier(source == "demo" ? "source-demo" : "source-import")
    }
}
