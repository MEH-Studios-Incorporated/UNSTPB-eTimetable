// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import Shared
import SwiftUI

extension ActionResult {
    /// The sentence to show for a failed action, or nil when it worked.
    var message: String? {
        if self is ActionResultNoConnection { return text("error_no_connection") }
        guard let refused = self as? ActionResultRefused else { return nil }
        let codes = ErrorCodes.shared
        switch refused.code {
        case codes.WRONG_CREDENTIALS: return text("error_wrong_credentials")
        case codes.EMAIL_TAKEN: return text("error_email_taken")
        case codes.INVALID_EMAIL: return text("error_invalid_email")
        case codes.MISSING_NAME: return text("error_missing_name")
        case codes.INVALID_PHONE: return text("error_invalid_phone")
        case codes.CLASH: return text("error_clash")
        case codes.INVALID_RESET_CODE: return text("error_invalid_reset_code")
        case codes.PASSWORD_RESET_UNAVAILABLE: return text("password_reset_unavailable_hint")
        case codes.WEAK_PASSWORD: return text("error_weak_password", minPasswordLength)
        default: return text("error_generic")
        }
    }
}

let minPasswordLength = Int(AccountsKt.MIN_PASSWORD_LENGTH)

extension Profile {
    /// A profile with nothing chosen, for checking Erasmus picks before they are saved.
    static let empty = Profile(
        firstName: "",
        lastName: "",
        phone: "",
        language: "ro",
        enrollment: nil,
        extraSlots: [],
        droppedSlots: []
    )

    /// Kotlin's default arguments do not reach Swift, so copying names every field once, here.
    func with(
        language: String? = nil,
        enrollment: Enrollment? = nil,
        extraSlots: [ExtraSlot]? = nil,
        droppedSlots: Set<String>? = nil
    ) -> Profile {
        doCopy(
            firstName: firstName,
            lastName: lastName,
            phone: phone,
            language: language ?? self.language,
            enrollment: enrollment ?? self.enrollment,
            extraSlots: extraSlots ?? self.extraSlots,
            droppedSlots: droppedSlots ?? self.droppedSlots
        )
    }
}

extension Profile {
    func initials(orFrom email: String?) -> String {
        let letters = String(firstName.prefix(1) + lastName.prefix(1))
        return (letters.isEmpty ? String((email ?? "").prefix(1)) : letters).uppercased()
    }
}

extension LocalizedText {
    var shown: String { self.get(language: AppLanguage.current) }
}

extension ActivityType {
    var label: String {
        switch self {
        case .course: return text("type_course")
        case .seminar: return text("type_seminar")
        case .lab: return text("type_lab")
        default: return text("type_project")
        }
    }

    /// Who runs it: "Titular curs", "Asistent laborator".
    var roleLabel: String {
        switch self {
        case .course: return text("role_course")
        case .seminar: return text("role_seminar")
        case .lab: return text("role_lab")
        default: return text("role_project")
        }
    }
}

extension WeekRule {
    var label: String {
        if self is WeekRuleOdd { return text("weeks_odd") }
        if self is WeekRuleEven { return text("weeks_even") }
        if let only = self as? WeekRuleOnly {
            return text("weeks_only", only.weeks.map(\.intValue).sorted().map(String.init).joined(separator: ", "))
        }
        return text("weeks_all")
    }
}

/// "Mi" for 3; ISO days start on Monday.
func dayInitials(_ isoDay: Int32) -> String {
    var calendar = Calendar(identifier: .gregorian)
    calendar.locale = AppLanguage.locale
    let name = calendar.shortStandaloneWeekdaySymbols[Int(isoDay) % 7]
    return name.prefix(2).capitalized(with: AppLanguage.locale)
}

extension Activity {
    /// "Mi 12:00-14:00"
    var slotText: String { "\(dayInitials(slot.isoDay)) \(slot.start)-\(slot.end)" }

    /// By type, then by day and hour.
    static func inOrder(_ a: Activity, _ b: Activity) -> Bool {
        let key = { (x: Activity) in (x.type.ordinal, x.slot.isoDay, x.slot.start.toSecondOfDay()) }
        return key(a) < key(b)
    }
}

extension String {
    /// Ignores case and diacritics: "stiinta" finds "știința". An empty search finds everything.
    func matches(_ query: String) -> Bool {
        let wanted = query.trimmingCharacters(in: .whitespaces)
        return wanted.isEmpty || range(of: wanted, options: [.caseInsensitive, .diacriticInsensitive]) != nil
    }

    func sortsBefore(_ other: String) -> Bool {
        compare(other, options: [.caseInsensitive, .diacriticInsensitive], locale: AppLanguage.locale)
            == .orderedAscending
    }
}

extension Subject {
    func matches(_ query: String) -> Bool { [name.ro, name.en, code].contains { $0.matches(query) } }
}

extension Dataset {
    /// The subject's colour from docs/design.md, fixed by its place in the dataset.
    func color(ofSubject id: String) -> Color {
        Color.etSubjects[colorIndex(ofSubject: id)]
    }

    func colorIndex(ofSubject id: String) -> Int {
        (subjects.firstIndex { $0.id == id } ?? 0) % Color.etSubjects.count
    }

    /// "IEDEEE · Anul 4"
    func subtitle(of subject: Subject) -> String {
        joined(programmes.first { $0.id == subject.programmeId }?.code, text("onb_year_n", Int(subject.year)))
    }

    func name(ofSubject id: String) -> String { subjectsById[id]?.name.shown ?? id }

    /// "1541E/A", "1541E, 1542E" or "Seria E"; every half of a group reads as the group.
    func audienceText(_ activity: Activity) -> String? {
        let audience = activity.audience
        let whole = series.filter { audience.seriesIds.contains($0.id) }
        if !whole.isEmpty { return whole.map { text("whole_series", $0.name) }.joined(separator: ", ") }
        var names = Set(audience.groupIds.compactMap { groupsById[$0]?.code })
        let halves = audience.halfGroupIds.compactMap { halfGroupsById[$0] }
        for (groupId, picked) in Dictionary(grouping: halves, by: \.groupId) {
            let code = groupsById[groupId]?.code ?? groupId
            if picked.count == halfGroups.filter({ $0.groupId == groupId }).count {
                names.insert(code)
            } else {
                names.formUnion(picked.map { "\(code)/\($0.suffix)" })
            }
        }
        return names.isEmpty ? nil : names.sorted().joined(separator: ", ")
    }
}
