// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Every professor with where the timetable puts them now, searchable by name, email or subject.
struct ProfessorsView: View {
    let dataset: Dataset
    let calendar: TeachingCalendar
    let now: LocalDateTime
    @State private var query = ""
    @State private var activeOnly = false

    private var shown: [(professor: Professor, status: ProfessorStatus)] {
        let taught = Dictionary(grouping: dataset.activities, by: { $0.professorId ?? "" })
        return dataset.professors
            .filter { professor in
                let subjects = Set((taught[professor.id] ?? []).map(\.subjectId))
                return professor.displayName.matches(query) || professor.email?.matches(query) == true
                    || subjects.contains { dataset.subjectsById[$0]?.matches(query) == true }
            }
            .sorted { $0.name.sortsBefore($1.name) }
            .map { ($0, calendar.professorStatus(dataset: dataset, professorId: $0.id, at: now)) }
            .filter { !activeOnly || $0.1 is ProfessorStatusNow }
    }

    var body: some View {
        let shown = shown
        VStack(alignment: .leading, spacing: 0) {
            SearchField(prompt: text("prof_search"), query: $query).padding(.horizontal, 16).padding(.vertical, 8)
            Toggle(text("prof_active_only"), isOn: $activeOnly).padding(.horizontal, 16).padding(.vertical, 6)
            Divider()
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if shown.isEmpty { EmptyNote(message: text("prof_search_empty")) }
                    ForEach(shown, id: \.professor.id) { professor, status in
                        NavigationLink(value: Page.professor(professor.id)) {
                            HStack {
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(professor.shownName).font(.etHeading)
                                    ProfessorStatusLine(dataset: dataset, status: status)
                                }
                                .multilineTextAlignment(.leading)
                                Spacer(minLength: 0)
                                Chevron()
                            }
                            .padding(16)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        Divider()
                    }
                }
            }
            .scrollDismissesKeyboard(.immediately)
        }
    }
}

extension Professor {
    /// Without the space an empty title leaves in front.
    var shownName: String { displayName.trimmingCharacters(in: .whitespaces) }
}

/// "Acum la oră, până la 12:00 · Microeconomie", with the room and the building's address under it.
struct ProfessorStatusLine: View {
    let dataset: Dataset
    let status: ProfessorStatus

    private var slot: ProfessorSlot? {
        (status as? ProfessorStatusNow)?.slot ?? (status as? ProfessorStatusLaterToday)?.slot
    }

    private var line: String {
        switch status {
        case let now as ProfessorStatusNow:
            let end = "\(now.slot.end.time)"
            guard let activity = now.slot.activity else { return text("prof_now_office", end) }
            return joined(text("prof_now_teaching", end), dataset.name(ofSubject: activity.subjectId))
        case let later as ProfessorStatusLaterToday:
            return text("prof_later_today", "\(later.slot.start.time)")
        default:
            guard let next = (status as? ProfessorStatusNothingMoreToday)?.next else { return text("prof_done_today") }
            let day = "\(weekdayName(next.start.date.isoDay)) \(next.start.date.shortLabel)"
            return text("prof_next_on", day, "\(next.start.time)")
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Circle().fill(status is ProfessorStatusNow ? Color.etNow : Color.etBorder).frame(width: 8, height: 8)
                Text(line)
            }
            if let slot {
                let room = (slot.activity?.roomId ?? slot.officeHour?.roomId).flatMap { dataset.roomsById[$0] }
                Text(
                    joined(
                        slot.activity.map { dataset.name(ofSubject: $0.subjectId) } ?? text("office_hours"),
                        room?.code ?? text("prof_not_provided"),
                        room.flatMap { dataset.buildingsById[$0.buildingId]?.address }
                    )
                )
                .foregroundStyle(Color.etTextMuted)
            }
        }
    }
}
