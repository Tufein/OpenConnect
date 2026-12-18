import SwiftUI

/// Today-tab: datum + StatusPill, de vijf metriek-ringen uit het ontwerp
/// (readiness/sleep boven, steps/heart/stress eronder), laatste
/// activiteit, en de twee DisclosureCards (activiteiten, slaap).
/// Activiteitdetail is een push vanuit deze pil — geen vierde tab.
struct TodayView: View {
    @Environment(\.theme) private var theme
    let model: AppModel

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: theme.spacing.sectionGap) {
                header
                if let error = model.lastImportError {
                    Panel {
                        Text(error)
                            .font(theme.type.bodyMedium)
                            .foregroundStyle(theme.metrics.heart)
                    }
                }
                content
            }
            .padding(.horizontal, theme.spacing.gutter)
            .padding(.vertical, 12)
        }
        .background(theme.colors.background)
        .navigationTitle(Text("tab_today"))
        .navigationBarTitleDisplayMode(.large)
        .refreshable { [model = self.model] in
            await MainActor.run { model.refresh() }
        }
        .onAppear { model.refresh() }
    }

    private var header: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(Date().formatted(date: .complete, time: .omitted))
                .font(theme.type.titleLarge)
                .foregroundStyle(theme.colors.text)
            Spacer()
            StatusPill(badge: model.todayBadge, accessibilityID: "today-pill")
        }
        .accessibilityIdentifier("today-date")
    }

    @ViewBuilder private var content: some View {
        let snapshot = model.snapshot
        if let snapshot, !snapshot.isEmpty {
            filled(snapshot)
        } else {
            EmptyState(
                title: String(localized: "empty_title"),
                message: String(localized: "empty_body"),
                primaryTitle: String(localized: "action_demo"),
                secondaryTitle: String(localized: "action_import"),
                accessibilityID: "today-empty",
                onPrimary: { model.setDemoEnabled(true) },
                onSecondary: { model.isImporterPresented = true }
            )
            if case .failed(let message) = model.dataStatus {
                Text(message)
                    .font(theme.type.bodySmall)
                    .foregroundStyle(theme.metrics.heart)
            }
        }
    }

    @ViewBuilder private func filled(_ snapshot: TodaySnapshot) -> some View {
        if snapshot.daily != nil, snapshot.daily?.date != AppModel.todayString() {
            Text("today_stale")
                .font(theme.type.bodyMedium)
                .foregroundStyle(theme.colors.textSecondary)
                .accessibilityIdentifier("today-stale")
        }
        if snapshot.daily == nil, snapshot.sleep == nil {
            Text("today_nothing_yet")
                .font(theme.type.bodyMedium)
                .foregroundStyle(theme.colors.textSecondary)
        }

        // Ring-rij 1: readiness + sleep. Readiness-data zit niet in de
        // concept-subset, dus de ring toont eerlijk "–".
        HStack(alignment: .top, spacing: 12) {
            MetricRing(
                label: String(localized: "metric_readiness"),
                value: "–",
                progress: nil,
                color: theme.metrics.readiness,
                accessibilityID: "today-metric-readiness"
            )
            MetricRing(
                label: String(localized: "metric_sleep"),
                value: snapshot.sleep?.score.map { String($0) } ?? "–",
                caption: snapshot.sleep.map { Self.hoursMinutes($0.durationS) },
                progress: sleepProgress(snapshot.sleep),
                color: theme.metrics.sleep,
                accessibilityID: "today-metric-sleep"
            )
        }

        // Ring-rij 2: steps, heart (rusthartslag), stress.
        HStack(alignment: .top, spacing: 12) {
            MetricRing(
                label: String(localized: "metric_steps"),
                value: snapshot.daily.map { $0.steps.formatted() } ?? "–",
                caption: snapshot.daily?.stepsGoal.map {
                    String(format: String(localized: "today_steps_goal"), $0)
                },
                progress: stepsProgress(snapshot.daily),
                color: theme.metrics.steps,
                accessibilityID: "today-metric-steps"
            )
            MetricRing(
                label: String(localized: "metric_heart"),
                value: snapshot.daily?.restingHr.map { String($0) } ?? "–",
                caption: snapshot.daily?.restingHr.map { "\($0) bpm" },
                progress: snapshot.daily?.restingHr.map { Double($0) / 100 },
                color: theme.metrics.heart,
                accessibilityID: "today-metric-heart"
            )
            MetricRing(
                label: String(localized: "metric_stress"),
                value: snapshot.daily?.avgStress.map { String($0) } ?? "–",
                progress: snapshot.daily?.avgStress.map { Double($0) / 100 },
                color: theme.metrics.stress,
                accessibilityID: "today-metric-stress"
            )
        }

        if let last = snapshot.lastActivity {
            Panel {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        SectionTitle(text: String(localized: "today_last_activity"))
                        Spacer()
                        SourceLabel(source: last.source)
                    }
                    NavigationLink {
                        ActivityDetailView(activity: last, model: model)
                    } label: {
                        ActivityRow(activity: last)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("today-activity-\(last.id)")
                }
            }
        }

        DisclosureCard(
            title: String(localized: "today_activities"),
            summary: String(format: String(localized: "today_activities"), snapshot.activityCount),
            accessibilityID: "today-activities-card"
        ) {
            if snapshot.recentActivities.isEmpty {
                Text("today_nothing_yet")
                    .font(theme.type.bodyMedium)
                    .foregroundStyle(theme.colors.textSecondary)
            } else {
                ForEach(snapshot.recentActivities) { activity in
                    NavigationLink {
                        ActivityDetailView(activity: activity, model: model)
                    } label: {
                        ActivityRow(activity: activity)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("today-activity-\(activity.id)")
                }
            }
        }

        DisclosureCard(
            title: String(localized: "today_sleep"),
            summary: sleepSummary(snapshot.sleep),
            accessibilityID: "today-sleep-card"
        ) {
            if let sleep = snapshot.sleep {
                sleepDetail(sleep)
            } else {
                Text("today_sleep_none")
                    .font(theme.type.bodyMedium)
                    .foregroundStyle(theme.colors.textSecondary)
            }
        }
    }

    private func sleepDetail(_ sleep: Sleep) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(String(
                format: String(localized: "today_sleep_detail"),
                Self.hoursMinutes(sleep.deepS),
                Self.hoursMinutes(sleep.lightS),
                Self.hoursMinutes(sleep.remS)
            ))
            .font(theme.type.bodyMedium)
            .foregroundStyle(theme.colors.text)
            if let score = sleep.score {
                Text(String(format: String(localized: "today_sleep_score"), score))
                    .font(theme.type.bodyMedium)
                    .foregroundStyle(theme.colors.textSecondary)
            }
            SourceLabel(source: sleep.source)
        }
    }

    private func sleepSummary(_ sleep: Sleep?) -> String {
        guard let sleep else { return String(localized: "today_sleep_none") }
        return String(
            format: String(localized: "today_sleep_detail"),
            Self.hoursMinutes(sleep.deepS),
            Self.hoursMinutes(sleep.lightS),
            Self.hoursMinutes(sleep.remS)
        )
    }

    private func stepsProgress(_ daily: Daily?) -> Double? {
        guard let daily, let goal = daily.stepsGoal, goal > 0 else { return nil }
        return Double(daily.steps) / Double(goal)
    }

    private func sleepProgress(_ sleep: Sleep?) -> Double? {
        if let score = sleep?.score { return Double(score) / 100 }
        if let sleep { return min(1, sleep.durationS / (8 * 3600)) }
        return nil
    }

    static func hoursMinutes(_ seconds: Double) -> String {
        let total = Int(seconds)
        return "\(total / 3600) h \(total % 3600 / 60) min"
    }
}
