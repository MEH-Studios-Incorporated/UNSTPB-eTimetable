// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import Shared
import WidgetKit

/// Leaves the coming classes for the widget each time they change.
@MainActor
struct WidgetWriter {
    /// shortcut: a phone that never opens nor refreshes the app has an empty widget after this
    private static let days: Int64 = 120

    private var written: Key?

    /// What the file is made from; working it out for every change of the state would be slow.
    private struct Key: Equatable {
        let dataset: Dataset?
        let profile: Profile?
        let language: String
        let today: LocalDate
    }

    mutating func update(_ state: AppState) {
        let today = facultyNow(Date()).date
        let key = Key(
            dataset: state.dataset,
            profile: state.profile,
            language: AppLanguage.current,
            today: today
        )
        guard key != written else { return }
        do {
            try TimetableSnapshot.write(snapshot(state, from: today))
            written = key
            WidgetCenter.shared.reloadAllTimelines()
        } catch {
            NSLog("%@", "The widget's timetable was not saved: \(error)")
        }
    }

    private func snapshot(_ state: AppState, from today: LocalDate) -> TimetableSnapshot? {
        guard let dataset = state.dataset, let profile = state.profile, profile.enrollment != nil else { return nil }
        let timetable = StudentTimetable(
            dataset: dataset,
            profile: profile,
            calendar: TeachingCalendar(semester: dataset.semester)
        )
        let days = (0..<Self.days).map { offset in
            let day = today.adding(days: offset)
            return TimetableSnapshot.Day(
                date: date(day, minutes: 0),
                week: week(of: day, timetable.calendar),
                classes: timetable.on(date: day).map { occurrence in
                    let activity = occurrence.activity
                    return TimetableSnapshot.Class(
                        start: date(day, minutes: Int(activity.slot.start.toSecondOfDay()) / 60),
                        end: date(day, minutes: Int(activity.slot.end.toSecondOfDay()) / 60),
                        startTime: "\(activity.slot.start)",
                        endTime: "\(activity.slot.end)",
                        subject: dataset.name(ofSubject: activity.subjectId),
                        type: activity.type.label,
                        room: activity.roomId.flatMap { dataset.roomsById[$0]?.code },
                        color: dataset.colorIndex(ofSubject: activity.subjectId)
                    )
                }
            )
        }
        return TimetableSnapshot(language: AppLanguage.current, days: days, shift: debugShift)
    }

    private func week(of day: LocalDate, _ calendar: TeachingCalendar) -> String? {
        if let week = calendar.weekOf(date: day) {
            return text("widget_week", Int(week.number), text(week.parity == .odd ? "parity_odd" : "parity_even"))
        }
        return calendar.breakOn(date: day) == nil ? nil : text("on_break")
    }

    private func date(_ day: LocalDate, minutes: Int) -> Date {
        let parts = DateComponents(
            year: Int(day.year),
            month: Int(day.month.ordinal) + 1,
            day: Int(day.day),
            hour: minutes / 60,
            minute: minutes % 60
        )
        return facultyCalendar.date(from: parts)!
    }
}
