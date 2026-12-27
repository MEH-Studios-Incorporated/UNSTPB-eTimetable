// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Every subject of the semester, searchable. A national student sees their programme and
/// year first, with a switch for the rest; an Erasmus student has no programme here.
struct SubjectsView: View {
    let dataset: Dataset
    let timetable: StudentTimetable
    @State private var query = ""
    @State private var showAll = false

    /// The series of a national student's group.
    private var home: Series? {
        guard let national = timetable.profile.enrollment as? EnrollmentNational,
            let group = dataset.groupsById[national.groupId]
        else { return nil }
        return dataset.series.first { $0.id == group.seriesId }
    }

    var body: some View {
        let home = home
        let subjects = dataset.subjects
            .filter { showAll || home == nil || ($0.programmeId == home?.programmeId && $0.year == home?.year) }
            .filter { $0.matches(query) }
            .sorted { $0.name.shown.sortsBefore($1.name.shown) }
        let extras = timetable.profile.extraSlots.compactMap { dataset.activitiesById[$0.activityId] }
        let mine = Set((timetable.recurring + extras).map(\.subjectId))
        VStack(spacing: 0) {
            SearchField(prompt: text("onb_search"), query: $query).padding(.horizontal, 16).padding(.vertical, 8)
            if home != nil {
                Toggle(text("subjects_show_all"), isOn: $showAll).padding(.horizontal, 16).padding(.vertical, 6)
            }
            Divider()
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if subjects.isEmpty { EmptyNote(message: text("subjects_none")) }
                    ForEach(subjects, id: \.id) { subject in
                        NavigationLink(value: Page.subject(subject.id)) { row(subject, mine.contains(subject.id)) }
                            .buttonStyle(.plain)
                        Divider()
                    }
                }
            }
            .scrollDismissesKeyboard(.immediately)
        }
    }

    private func row(_ subject: Subject, _ mine: Bool) -> some View {
        HStack(spacing: 12) {
            RoundedRectangle(cornerRadius: 3).fill(dataset.color(ofSubject: subject.id)).frame(width: 10, height: 10)
            VStack(alignment: .leading, spacing: 2) {
                Text(subject.name.shown).font(.etHeading)
                Text(dataset.subtitle(of: subject)).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            .multilineTextAlignment(.leading)
            Spacer(minLength: 0)
            if mine { Text(text("subject_in_timetable")).font(.etLabel).foregroundStyle(Color.etPrimary) }
            Chevron()
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .contentShape(Rectangle())
    }
}
