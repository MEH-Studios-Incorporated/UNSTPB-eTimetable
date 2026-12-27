// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI
import WidgetKit

@main
struct TimetableWidget: Widget {
    init() { registerFonts() }

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "timetable", provider: Provider()) { entry in
            TimetableWidgetView(entry: entry)
                .foregroundStyle(Color.etText)
                .containerBackground(Color.etSurface, for: .widget)
        }
        .configurationDisplayName(LocalizedStringResource("widget_label"))
        .description(LocalizedStringResource("widget_description"))
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

struct Entry: TimelineEntry {
    let date: Date
    /// nil until the student is signed in and has chosen a group or subjects.
    let moment: WidgetMoment?
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Entry { Entry(date: Date(), moment: nil) }

    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
        completion(entry(TimetableSnapshot.read(), at: Date()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        let snapshot = TimetableSnapshot.read()
        let now = Date()
        let shift = snapshot?.shift ?? 0
        let later = snapshot?.changes(after: now + shift).map { $0 - shift } ?? []
        // the app reloads it when the timetable changes; without one there is nothing to wait for
        completion(
            Timeline(entries: ([now] + later).map { entry(snapshot, at: $0) }, policy: later.isEmpty ? .never : .atEnd)
        )
    }

    private func entry(_ snapshot: TimetableSnapshot?, at date: Date) -> Entry {
        // text() answers in the app's language
        if let snapshot { UserDefaults.standard.set(snapshot.language, forKey: AppLanguage.key) }
        return Entry(date: date, moment: snapshot.map { WidgetMoment($0, at: date + $0.shift) })
    }
}

/// design/mockups/Widgets.png: the next class, the rest of today, or today and the next day.
struct TimetableWidgetView: View {
    let entry: Entry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        if let moment = entry.moment {
            Group {
                switch family {
                case .systemSmall: SmallWidget(moment: moment)
                case .systemMedium: MediumWidget(moment: moment)
                default: LargeWidget(moment: moment)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        } else {
            message("widget_no_group")
        }
    }
}

private func message(_ key: String) -> some View {
    Text(text(key)).font(.etBody).foregroundStyle(Color.etTextMuted)
}

private struct SmallWidget: View {
    let moment: WidgetMoment

    var body: some View {
        if let focus = moment.focus {
            VStack(alignment: .leading, spacing: 2) {
                Text(label(focus)).font(.etLabel)
                    .foregroundStyle(moment.isNow || moment.minutesToNext != nil ? Color.etNow : Color.etTextMuted)
                Spacer(minLength: 0)
                Text(focus.startTime).font(.etName).monospacedDigit()
                Text(focus.subject).font(.etButton).lineLimit(2)
                Text(focus.details).font(.etCaption).foregroundStyle(Color.etTextMuted).lineLimit(1)
            }
            .minimumScaleFactor(0.8)
            .accessibilityElement(children: .combine)
        } else {
            message("widget_nothing")
        }
    }

    private func label(_ focus: TimetableSnapshot.Class) -> String {
        if moment.isNow { return text("widget_now", focus.endTime) }
        if let minutes = moment.minutesToNext { return text("widget_in_minutes", minutes) }
        return dayName(focus.start, from: moment.date)
    }
}

private struct MediumWidget: View {
    let moment: WidgetMoment

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Header(left: dateLabel(moment.date), right: moment.week)
            if moment.today.isEmpty {
                // the next day with classes, so the widget is still useful in the evening
                message("widget_done_today")
                if let next = moment.nextDay {
                    Text(dayName(next.date, from: moment.date)).font(.etLabel).foregroundStyle(Color.etTextMuted)
                    rows(next.classes.prefix(2))
                }
            } else {
                rows(moment.today.prefix(4))
            }
        }
    }

    private func rows(_ classes: ArraySlice<TimetableSnapshot.Class>) -> some View {
        ForEach(Array(classes.enumerated()), id: \.offset) { _, lesson in
            HStack(spacing: 10) {
                Bar(lesson: lesson).frame(height: 18)
                Text(lesson.startTime).font(.etTime).fixedSize()
                Text(lesson.subject).font(.etButton)
                Spacer(minLength: 0)
                Text(lesson.room ?? "").font(.etCaption).foregroundStyle(Color.etTextMuted).fixedSize()
            }
            .lineLimit(1)
            .accessibilityElement(children: .combine)
        }
    }
}

private struct LargeWidget: View {
    let moment: WidgetMoment

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Header(left: text("widget_today"), right: moment.week)
            if moment.today.isEmpty { message("widget_done_today") }
            detailed(moment.today.prefix(3))
            if let next = moment.nextDay {
                Rectangle().fill(Color.etBorder).frame(height: 1)
                Text(dayName(next.date, from: moment.date)).font(.etLabel).foregroundStyle(Color.etTextMuted)
                detailed(next.classes.prefix(2))
            }
        }
    }

    private func detailed(_ classes: ArraySlice<TimetableSnapshot.Class>) -> some View {
        ForEach(Array(classes.enumerated()), id: \.offset) { _, lesson in
            HStack(spacing: 10) {
                Bar(lesson: lesson)
                VStack(alignment: .leading, spacing: 1) {
                    Text("\(lesson.startTime) - \(lesson.endTime)").font(.etTime)
                        .foregroundStyle(Color.etTextMuted)
                    Text(lesson.subject).font(.etButton)
                    Text(lesson.details).font(.etCaption).foregroundStyle(Color.etTextMuted)
                }
                .lineLimit(1)
            }
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityElement(children: .combine)
        }
    }
}

private struct Header: View {
    let left: String
    let right: String?

    var body: some View {
        HStack {
            Text(left)
            Spacer(minLength: 8)
            Text(right ?? "")
        }
        .font(.etLabel)
        .foregroundStyle(Color.etTextMuted)
        .lineLimit(1)
    }
}

private struct Bar: View {
    let lesson: TimetableSnapshot.Class

    var body: some View {
        RoundedRectangle(cornerRadius: 2).fill(Color.etSubjects[lesson.color % Color.etSubjects.count])
            .frame(width: 4)
            .widgetAccentable()
    }
}

private extension TimetableSnapshot.Class {
    /// "Laborator · BN 212 b"
    var details: String { [type, room].compactMap { $0 }.joined(separator: " · ") }
}

/// "Azi", "Mâine", or "Joi, 17 dec.", since the next day with classes can be days away.
private func dayName(_ date: Date, from today: Date) -> String {
    switch facultyCalendar.dateComponents([.day], from: today, to: facultyCalendar.startOfDay(for: date)).day {
    case 0: return text("widget_today")
    case 1: return text("widget_tomorrow")
    default: return dateLabel(date)
    }
}

/// "Miercuri, 28 oct."
private func dateLabel(_ date: Date) -> String {
    let formatter = DateFormatter()
    formatter.locale = AppLanguage.locale
    formatter.timeZone = facultyCalendar.timeZone
    formatter.dateFormat = "EEEE, d MMM"
    let label = formatter.string(from: date)
    return label.prefix(1).uppercased(with: AppLanguage.locale) + label.dropFirst()
}
