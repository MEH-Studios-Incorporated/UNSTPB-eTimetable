// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

private struct ChangeNotesKey: EnvironmentKey {
    static let defaultValue: [String: [ChangeNote]] = [:]
}

extension EnvironmentValues {
    /// The change notes shown now, by activity id; removed classes are under their old id.
    var changeNotes: [String: [ChangeNote]] {
        get { self[ChangeNotesKey.self] }
        set { self[ChangeNotesKey.self] = newValue }
    }
}

extension [String: [ChangeNote]] {
    func notes(for activity: Activity) -> [ChangeNote] {
        (self[activity.id] ?? []).filter { $0.kind != .removed }
    }

    /// One line for a card: the note itself, or which things changed when there are several.
    func summary(for activity: Activity) -> String? {
        let notes = notes(for: activity)
        if notes.count < 2 { return notes.first?.sentence }
        let kinds = notes.sorted { $0.kind.ordinal < $1.kind.ordinal }.map { note in
            switch note.kind {
            case .room: return text("change_kind_room")
            case .time: return text("change_kind_time")
            default: return text("change_kind_teacher")
            }
        }
        return text("change_several", kinds.joined(separator: ", "))
    }
}

extension ChangeNote {
    /// "Sală schimbată, era BN 024"
    var sentence: String {
        switch kind {
        // no old value: the timetable named no room or teacher before
        case .room: return old.map { text("change_room_was", $0) } ?? text("change_room_set")
        case .teacher: return old.map { text("change_teacher_was", $0) } ?? text("change_teacher_set")
        case .time: return timeSentence
        case .added: return text("change_added")
        default: return text("change_removed")
        }
    }

    private var timeSentence: String {
        guard let before = oldSlot, let after = newSlot else { return text("change_time") }
        if before.isoDay != after.isoDay {
            return text("change_day_was", "\(weekdayName(before.isoDay)), \(before.start)")
        }
        if before.hours != after.hours { return text("change_time_was", before.hours) }
        return text("change_weeks_were", before.weeks.label.lowercasedFirst)
    }
}

/// The yellow tag of a changed class.
struct ChangeTag: View {
    let label: String
    var lines = 1

    var body: some View {
        Text(label)
            .font(.etLabel)
            .fontWeight(.semibold)
            .lineLimit(lines)
            .foregroundStyle(Color.etOnChange)
            .padding(.horizontal, 8)
            .padding(.vertical, 2)
            .background(Color.etChange, in: RoundedRectangle(cornerRadius: 4))
    }
}

/// The tag of an activity's changes, or nothing.
struct ChangeTagFor: View {
    let activity: Activity
    @Environment(\.changeNotes) private var changes

    var body: some View {
        if let summary = changes.summary(for: activity) { ChangeTag(label: summary).padding(.top, 2) }
    }
}

/// For blocks too small for the tag; it reads out the change.
struct ChangeDot: View {
    let activity: Activity
    @Environment(\.changeNotes) private var changes

    var body: some View {
        if let summary = changes.summary(for: activity) {
            Circle().fill(Color.etChange)
                .overlay { Circle().strokeBorder(Color.etOnChange.opacity(0.4)) }
                .frame(width: 8, height: 8)
                .accessibilityElement()
                .accessibilityLabel(summary)
        }
    }
}

/// Classes taken out of the student's timetable that would have met on a day, each on a yellow line.
struct RemovedClasses: View {
    let dataset: Dataset
    let calendar: TeachingCalendar
    let days: [LocalDate]
    @Environment(\.changeNotes) private var changes

    private var lines: [String] {
        let removed = changes.values.joined().compactMap(\.removed)
        return days.flatMap { day in
            removed.filter { calendar.meetsOn(slot: $0.slot, date: day) }
                .sorted { $0.slot.start.compareTo(other: $1.slot.start) < 0 }
        }.map {
            text("change_removed_class", "\(dataset.name(ofSubject: $0.subjectId)), \($0.type.label), \($0.slot.hours)")
        }
    }

    var body: some View {
        if !lines.isEmpty {
            VStack(alignment: .leading, spacing: 4) {
                ForEach(lines, id: \.self) { ChangeTag(label: $0, lines: 2) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
