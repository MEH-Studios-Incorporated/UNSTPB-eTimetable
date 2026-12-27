// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation

/// The student's coming classes as the app leaves them for the widget, which runs without the app
/// and without the shared Kotlin code. Compiled into both.
struct TimetableSnapshot: Codable, Equatable {
    struct Class: Codable, Equatable {
        let start: Date
        let end: Date
        /// "10:00", at the faculty.
        let startTime: String
        let endTime: String
        let subject: String
        let type: String
        let room: String?
        /// Index in `Color.etSubjects`.
        let color: Int
    }

    struct Day: Codable, Equatable {
        /// Midnight at the faculty.
        let date: Date
        /// "Săpt. 5 · impară", or that it is a holiday.
        let week: String?
        let classes: [Class]
    }

    let language: String
    let days: [Day]
    /// Seconds between the real time and the one a debug build was launched with.
    let shift: TimeInterval

    private static var file: URL? {
        // nil in builds without the App Group, such as xtool's
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.net.mehstudios.etimetable")?
            .appendingPathComponent("timetable.json")
    }

    static func read() -> TimetableSnapshot? {
        file.flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(Self.self, from: $0) }
    }

    /// nil when there is no timetable: signed out, or no group chosen.
    static func write(_ snapshot: TimetableSnapshot?) throws {
        guard let file else { return }
        if let snapshot {
            try JSONEncoder().encode(snapshot).write(to: file, options: .atomic)
        } else if FileManager.default.fileExists(atPath: file.path) {
            try FileManager.default.removeItem(at: file)
        }
    }
}

let facultyCalendar: Calendar = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "Europe/Bucharest")!
    return calendar
}()

/// What the widget shows at one moment.
struct WidgetMoment {
    /// Midnight at the faculty.
    let date: Date
    let week: String?
    /// The class happening now, or else the next one.
    let focus: TimetableSnapshot.Class?
    let isNow: Bool
    /// Set when the next class starts today within the hour.
    let minutesToNext: Int?
    /// Today's classes that have not ended.
    let today: [TimetableSnapshot.Class]
    /// The next day with classes.
    let nextDay: TimetableSnapshot.Day?

    init(_ snapshot: TimetableSnapshot, at now: Date) {
        date = facultyCalendar.startOfDay(for: now)
        let date = date
        let days = snapshot.days.filter { $0.date >= date }
        let todayEntry = days.first { $0.date == date }
        let left = todayEntry?.classes.filter { $0.end > now } ?? []
        today = left
        nextDay = days.first { $0.date > date && !$0.classes.isEmpty }
        // on Saturday and Sunday the week that matters is the coming one, as in the app
        let weekend = facultyCalendar.isDateInWeekend(date)
        week = (weekend ? days.first { !facultyCalendar.isDateInWeekend($0.date) } : todayEntry)?.week
        let current = left.last { $0.start <= now }
        let next = left.first { $0.start > now }
        focus = current ?? next ?? nextDay?.classes.first
        isNow = current != nil
        let minutes = next.map { Int(($0.start.timeIntervalSince(now) / 60).rounded(.up)) }
        minutesToNext = current == nil ? minutes.flatMap { $0 < 60 ? $0 : nil } : nil
    }
}

extension TimetableSnapshot {
    /// When the widget's text changes in the day after `now`: a class starts or ends, every 5 minutes
    /// in the hour before one, and midnight.
    func changes(after now: Date) -> [Date] {
        let end = now.addingTimeInterval(24 * 60 * 60)
        let classes = days.flatMap(\.classes).filter { $0.end > now && $0.start < end }
        let countdown = classes.flatMap { lesson in
            stride(from: 5, to: 60, by: 5).map { lesson.start.addingTimeInterval(-60 * $0) }
        }
        let moments = classes.flatMap { [$0.start, $0.end] } + countdown + days.map(\.date)
        return Set(moments.filter { $0 > now && $0 <= end }).sorted()
    }
}
