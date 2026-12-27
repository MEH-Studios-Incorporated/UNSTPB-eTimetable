// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Where a professor is now, their office hours and what they teach this week.
struct ProfessorView: View {
    let dataset: Dataset
    let calendar: TeachingCalendar
    let professorId: String
    let now: LocalDateTime

    var body: some View {
        ScrollView {
            if let professor = dataset.professorsById[professorId] {
                VStack(alignment: .leading, spacing: 8) {
                    contact(professor)
                    Divider().padding(.vertical, 8)
                    officeHours(professor)
                    Divider().padding(.vertical, 8)
                    week
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
            }
        }
        .navigationTitle(text("page_professor"))
    }

    @ViewBuilder private func contact(_ professor: Professor) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            if !professor.title.isEmpty {
                Text(professor.title).font(.etLabel).foregroundStyle(Color.etTextMuted)
            }
            Text(professor.name).font(.etTitle).accessibilityAddTraits(.isHeader)
            ProfessorStatusLine(
                dataset: dataset,
                status: calendar.professorStatus(dataset: dataset, professorId: professorId, at: now)
            )
            Text(text("prof_status_note")).font(.etCaption).foregroundStyle(Color.etTextMuted)
        }
        let office = professor.officeRoomId.flatMap { dataset.roomsById[$0] }
        VStack(alignment: .leading, spacing: 2) {
            Text(text("prof_office", office?.code ?? text("prof_not_provided")))
            if let building = office.flatMap({ dataset.buildingsById[$0.buildingId] }) {
                Text(joined(building.name, building.address)).foregroundStyle(Color.etTextMuted)
            }
        }
        if let email = professor.email, !email.isEmpty, let link = URL(string: "mailto:\(email)") {
            Link("\(text("write_email")): \(email)", destination: link).frame(minHeight: 44)
        } else {
            Text(text("prof_email_none")).foregroundStyle(Color.etTextMuted)
        }
    }

    @ViewBuilder private func officeHours(_ professor: Professor) -> some View {
        Text(text("office_hours")).font(.etHeading).accessibilityAddTraits(.isHeader)
        if professor.officeHours.isEmpty {
            Text(text("office_hours_none")).foregroundStyle(Color.etTextMuted)
        }
        let hours = professor.officeHours.sorted {
            ($0.slot.isoDay, $0.slot.start.toSecondOfDay()) < ($1.slot.isoDay, $1.slot.start.toSecondOfDay())
        }
        ForEach(hours, id: \.self) { office in
            Text(
                joined(
                    "\(weekdayName(office.slot.isoDay).capitalizedFirst), \(office.slot.hours)",
                    office.roomId.flatMap { dataset.roomsById[$0]?.code },
                    office.slot.weeks is WeekRuleAll ? nil : office.slot.weeks.label
                )
            )
        }
    }

    @ViewBuilder private var week: some View {
        // on a weekend the week that matters is the next one
        let shown = now.date.shownWeekDay()
        let monday = shown.mondayOfWeek()
        let days = (0..<7).map { monday.adding(days: $0) }
            .map { ($0, calendar.professorDay(dataset: dataset, professorId: professorId, date: $0)) }
            .filter { !$0.1.isEmpty }
        Text(text(shown == now.date ? "prof_this_week" : "prof_next_week")).font(.etHeading)
            .accessibilityAddTraits(.isHeader)
        if days.isEmpty { Text(text("prof_week_empty")).foregroundStyle(Color.etTextMuted) }
        ForEach(days, id: \.0) { date, slots in
            Text(date.longLabel()).font(.etButton)
                .foregroundStyle(date == now.date ? Color.etPrimary : Color.etText)
                .padding(.top, 6)
            ForEach(slots, id: \.self) { row($0) }
        }
    }

    private func row(_ slot: ProfessorSlot) -> some View {
        let activity = slot.activity
        return HStack(alignment: .top, spacing: 10) {
            Text("\(slot.start.time) - \(slot.end.time)").font(.etTime).foregroundStyle(Color.etTextMuted).fixedSize()
            VStack(alignment: .leading, spacing: 2) {
                Text(activity.map { dataset.name(ofSubject: $0.subjectId) } ?? text("office_hours"))
                Text(
                    joined(
                        activity?.type.label,
                        (activity?.roomId ?? slot.officeHour?.roomId).flatMap { dataset.roomsById[$0]?.code },
                        activity.flatMap(dataset.audienceText)
                    )
                )
                .font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            .padding(.leading, 13)
            .overlay(alignment: .leading) {
                (activity.map { dataset.color(ofSubject: $0.subjectId) } ?? Color.etBorder).frame(width: 3)
            }
        }
        .accessibilityElement(children: .combine)
    }
}
