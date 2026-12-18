import SwiftUI

/// Activiteitdetail — een push vanuit Today (géén vierde tab,
/// docs/IOS-DESIGN.md §2.1). Toont de samenvatting die de
/// concept-subset bewaart, met bronlabel.
struct ActivityDetailView: View {
    @Environment(\.theme) private var theme
    let activity: ActivitySummary
    let model: AppModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: theme.spacing.sectionGap) {
                Panel {
                    VStack(alignment: .leading, spacing: 10) {
                        Text(activity.name)
                            .font(theme.type.headlineMedium)
                            .foregroundStyle(theme.colors.text)
                        HStack {
                            Text(activity.sport)
                                .font(theme.type.bodyMedium)
                                .foregroundStyle(theme.colors.textSecondary)
                            Spacer()
                            SourceLabel(source: activity.source)
                        }
                        Divider()
                        row(String(localized: "label_start"), Self.dateText(activity.startTime))
                        row(String(localized: "label_distance"), ActivityRow.distanceText(activity.distanceM))
                        row(String(localized: "label_duration"), ActivityRow.durationText(activity.durationS))
                        row(String(localized: "label_elevation"), ActivityRow.elevationText(activity.elevationGainM))
                        if let avgHr = activity.avgHr {
                            row(String(localized: "label_avg_hr"), "\(avgHr) bpm")
                        }
                        if let maxHr = activity.maxHr {
                            row(String(localized: "label_max_hr"), "\(maxHr) bpm")
                        }
                        if let calories = activity.calories {
                            row(String(localized: "label_calories"), "\(calories)")
                        }
                        if let device = activity.deviceName {
                            row(String(localized: "label_device"), device)
                        }
                    }
                }
            }
            .padding(.horizontal, theme.spacing.gutter)
            .padding(.vertical, 12)
        }
        .background(theme.colors.background)
        .navigationTitle(Text("tab_today"))
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("today-activity-detail")
    }

    private func row(_ label: String, _ value: String) -> some View {
        HStack {
            Text(label)
                .font(theme.type.bodyMedium)
                .foregroundStyle(theme.colors.textSecondary)
            Spacer()
            Text(value)
                .font(theme.type.bodyMedium)
                .foregroundStyle(theme.colors.text)
        }
    }

    static func dateText(_ iso: String) -> String {
        let parser = ISO8601DateFormatter()
        parser.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let plain = ISO8601DateFormatter()
        plain.formatOptions = [.withInternetDateTime]
        guard let date = parser.date(from: iso) ?? plain.date(from: iso) else { return iso }
        return date.formatted(date: .abbreviated, time: .shortened)
    }
}
