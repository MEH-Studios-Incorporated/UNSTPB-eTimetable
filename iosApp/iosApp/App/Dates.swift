// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import Shared

typealias LocalDate = Kotlinx_datetimeLocalDate
typealias LocalDateTime = Kotlinx_datetimeLocalDateTime
typealias LocalTime = Kotlinx_datetimeLocalTime

/// The time at the faculty: an Erasmus student's phone may still be on another time zone.
func facultyTime(at date: Date) -> LocalDateTime {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "Europe/Bucharest")!
    let parts = calendar.dateComponents([.year, .month, .day, .hour, .minute, .second], from: date)
    return LocalDateTime(
        year: Int32(parts.year!),
        month: Int32(parts.month!),
        day: Int32(parts.day!),
        hour: Int32(parts.hour!),
        minute: Int32(parts.minute!),
        second: Int32(parts.second!),
        nanosecond: 0
    )
}

/// The faculty's time now, for a clock that says `date`.
func facultyNow(_ date: Date) -> LocalDateTime { facultyTime(at: date + debugShift) }

/// A debug build launched with `-now 2026-10-28T11:36:00+02:00` starts at that time (UI tests).
private let debugShift: TimeInterval = {
    #if DEBUG
        if let given = UserDefaults.standard.string(forKey: "now"),
            let date = ISO8601DateFormatter().date(from: given)
        {
            return date.timeIntervalSinceNow
        }
    #endif
    return 0
}()

extension LocalDate {
    func adding(days: Int64) -> LocalDate {
        LocalDate.companion.fromEpochDays(epochDays: Int32(toEpochDays() + days))
    }

    func isBefore(_ other: LocalDate) -> Bool { compareTo(other: other) < 0 }

    /// 1 is Monday, 7 is Sunday.
    var isoDay: Int32 { Int32(toEpochDays() - mondayOfWeek().toEpochDays()) + 1 }

    /// "Miercuri, 28 octombrie"; not capitalized, as written mid-sentence.
    func longLabel(capitalized: Bool = true) -> String {
        let label = formatted("EEEE, d MMMM")
        return capitalized ? label.capitalizedFirst : label
    }

    /// "30 oct."
    var shortLabel: String { formatted("d MMM") }

    /// "Mi 28"
    var columnLabel: String { "\(dayInitials(isoDay)) \(day)" }

    func formatted(_ pattern: String) -> String {
        let formatter = DateFormatter()
        formatter.locale = AppLanguage.locale
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = pattern
        return formatter.string(from: Date(timeIntervalSince1970: TimeInterval(toEpochDays()) * 86400))
    }
}

extension String {
    var capitalizedFirst: String { prefix(1).uppercased(with: AppLanguage.locale) + dropFirst() }

    var lowercasedFirst: String { prefix(1).lowercased(with: AppLanguage.locale) + dropFirst() }
}

/// "26 - 30 octombrie" or "28 septembrie - 2 octombrie"
func weekLabel(_ first: LocalDate, _ last: LocalDate) -> String {
    let start = first.formatted(first.formatted("M") == last.formatted("M") ? "d" : "d MMMM")
    return "\(start) - \(last.formatted("d MMMM"))"
}

/// "miercuri" for 3, as written mid-sentence.
func weekdayName(_ isoDay: Int32) -> String {
    var calendar = Calendar(identifier: .gregorian)
    calendar.locale = AppLanguage.locale
    return calendar.weekdaySymbols[Int(isoDay) % 7]
}

extension WeeklySlot {
    /// "08:00 - 10:00"
    var hours: String { "\(start) - \(end)" }

    var minutes: Int { Int(end.toSecondOfDay() - start.toSecondOfDay()) / 60 }
}

extension Occurrence {
    func isOver(at now: LocalDateTime) -> Bool { end.compareTo(other: now) <= 0 }

    func isOn(at now: LocalDateTime) -> Bool { start.compareTo(other: now) <= 0 && !isOver(at: now) }
}
