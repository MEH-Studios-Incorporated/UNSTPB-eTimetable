// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// A page opened over a tab.
enum Page: Hashable {
    case subject(String)
    case professor(String)
    case announcement(String)
    case event(String)
}

/// The signed-in app: the notices and the tabs.
struct MainView: View {
    private enum Tab { case timetable, subjects, professors, announcements, events }

    let dataset: Dataset
    let profile: Profile
    @EnvironmentObject private var model: AppModel
    @State private var tab = Tab.timetable
    // each tab keeps the pages opened over it
    @State private var timetablePages: [Page] = []
    @State private var subjectPages: [Page] = []
    @State private var professorPages: [Page] = []
    @State private var announcementPages: [Page] = []
    @State private var eventPages: [Page] = []

    var body: some View {
        let state = model.state
        let timetable = StudentTimetable(
            dataset: dataset,
            profile: profile,
            calendar: TeachingCalendar(semester: dataset.semester)
        )
        // redrawn on the minute, so the time left and the time line keep up
        TimelineView(.everyMinute) { context in
            let now = facultyNow(context.date)
            VStack(spacing: 0) {
                NoticeBars()
                TabView(selection: $tab) {
                    stack($timetablePages, timetable, now) {
                        TimetableView(dataset: dataset, timetable: timetable, now: now) { timetablePages.append($0) }
                            // the day shown belongs to one semester
                            .id(dataset.semester.id)
                    }
                    .tabItem { Label(text("tab_timetable"), systemImage: "calendar") }
                    .tag(Tab.timetable)
                    stack($subjectPages, timetable, now) { SubjectsView(dataset: dataset, timetable: timetable) }
                        .tabItem { Label(text("tab_subjects"), systemImage: "book.closed") }
                        .tag(Tab.subjects)
                    stack($professorPages, timetable, now) {
                        ProfessorsView(dataset: dataset, calendar: timetable.calendar, now: now)
                    }
                    .tabItem { Label(text("tab_professors"), systemImage: "person") }
                    .tag(Tab.professors)
                    stack($announcementPages, timetable, now) { AnnouncementsView(now: now) }
                        .tabItem { Label(text("tab_announcements_short"), systemImage: "bell") }
                        .badge(state.announcements.filter { !$0.read }.count)
                        .tag(Tab.announcements)
                    stack($eventPages, timetable, now) { EventsView(now: now) }
                        .tabItem { Label(text("tab_events"), systemImage: "ticket") }
                        .tag(Tab.events)
                }
            }
            .environment(
                \.changeNotes,
                ChangeNotesKt.shownAt(state.changes, at: now, dataset: dataset, calendar: timetable.calendar)
            )
        }
    }

    /// A tab: the top bar over its screen, and the pages that open over both.
    private func stack(
        _ pages: Binding<[Page]>,
        _ timetable: StudentTimetable,
        _ now: LocalDateTime,
        @ViewBuilder root: () -> some View
    ) -> some View {
        NavigationStack(path: pages) {
            VStack(spacing: 0) {
                BrandBar {
                    WeekTicket(calendar: timetable.calendar, today: now.date)
                    AccountMenu(profile: profile)
                }
                .padding(.horizontal, 16)
                root()
            }
            .background(Color.etBackground)
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: Page.self) { page in
                ZStack {
                    switch page {
                    case .subject(let id): SubjectView(dataset: dataset, timetable: timetable, subjectId: id, now: now)
                    case .professor(let id):
                        ProfessorView(dataset: dataset, calendar: timetable.calendar, professorId: id, now: now)
                    case .announcement(let id): AnnouncementView(id: id)
                    case .event(let id): EventView(id: id)
                    }
                }
                .background(Color.etBackground)
                .navigationBarTitleDisplayMode(.inline)
            }
        }
    }
}

/// Thin bars over everything: the app is too old, there is no connection, or a sync failed.
private struct NoticeBars: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(spacing: 0) {
            if model.tooOld { bar(text("update_needed"), color: .etPrimary, on: .etOnPrimary) }
            if let message { bar(message, color: .etText, on: .etSurface) }
        }
        .animation(.easeInOut(duration: 0.25), value: message)
    }

    private func bar(_ message: String, color: Color, on: Color) -> some View {
        Text(message).font(.etCaption).foregroundStyle(on)
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(color)
    }

    private var message: String? {
        let state = model.state
        let serverDown = model.online && state.lastSyncFailed
        if model.online && !serverDown {
            if state.partsFailed.isEmpty { return nil }
            let parts = state.partsFailed.sorted { $0.ordinal < $1.ordinal }.map(\.label)
            return text("sync_partly", parts.joined(separator: ", "))
        }
        guard let checked = state.checkedAt else { return text(serverDown ? "server_down" : "offline_never") }
        let at = facultyTime(at: checked.date)
        return text(
            serverDown ? "server_down_since" : "offline_since",
            "\(at.date.longLabel(capitalized: false)), " + at.hourAndMinute
        )
    }
}

private extension SyncPart {
    var label: String {
        switch self {
        case .timetable: return text("sync_part_timetable")
        case .announcements: return text("sync_part_announcements")
        case .events: return text("sync_part_events")
        default: return text("sync_part_profile")
        }
    }
}

/// The teaching week as a small ticket; on Saturday and Sunday already the coming one.
private struct WeekTicket: View {
    let calendar: TeachingCalendar
    let today: LocalDate

    var body: some View {
        let day = today.shownWeekDay()
        if let week = calendar.weekOf(date: day) {
            ticket {
                Text("\(week.number)").font(.etTitle).monospacedDigit()
                    .frame(minWidth: 40, maxHeight: .infinity)
                    .background(Color.etSurfaceAlt)
                VStack(alignment: .leading, spacing: 0) {
                    Text(text("week_label")).font(.etCaption).foregroundStyle(Color.etTextMuted)
                    Text(text(week.parity == .odd ? "parity_odd" : "parity_even")).font(.etLabel)
                }
                .padding(.trailing, 10)
            }
        } else if calendar.breakOn(date: day) != nil {
            ticket { Text(text("on_break")).font(.etLabel).padding(.horizontal, 12) }
        }
    }

    private func ticket(@ViewBuilder _ content: () -> some View) -> some View {
        HStack(spacing: 8, content: content)
            .lineLimit(1)
            .frame(height: 44)
            .background(Color.etSurface)
            .clipShape(RoundedRectangle(cornerRadius: 10))
            .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(Color.etBorder) }
            .fixedSize()
            .accessibilityElement(children: .combine)
    }
}

/// The student's initials, with the few settings there are until the profile page exists.
private struct AccountMenu: View {
    let profile: Profile
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var settings: AppSettings
    @AppStorage(TimetableLayout.key) private var layout = TimetableLayout.timeline
    @AppStorage(TimetableSpan.key) private var opensOn = TimetableSpan.day

    var body: some View {
        Menu {
            Section(profile.fullName) {
                Picker(text("timetable_layout"), selection: $layout) {
                    ForEach(TimetableLayout.allCases, id: \.self) { Text($0.label).tag($0) }
                }
                Picker(text("timetable_opens_on"), selection: $opensOn) {
                    ForEach(TimetableSpan.allCases, id: \.self) { Text($0.label).tag($0) }
                }
                Picker(
                    text("language"),
                    selection: Binding(get: { settings.language }, set: { settings.pickLanguage($0) })
                ) {
                    ForEach(AppLanguage.supported, id: \.self) { Text($0.uppercased()).tag($0) }
                }
            }
            .pickerStyle(.menu)
            Button(text("sign_out"), role: .destructive) { Task { try? await model.repository.signOut() } }
        } label: {
            Text(initials).font(.etButton).foregroundStyle(Color.etText)
                .frame(width: 44, height: 44)
                .background(Color.etSurface, in: Circle())
                .overlay { Circle().strokeBorder(Color.etBorder) }
        }
        .accessibilityLabel(text("profile"))
        .accessibilityIdentifier("account")
    }

    private var initials: String {
        let letters = String(profile.firstName.prefix(1) + profile.lastName.prefix(1))
        return (letters.isEmpty ? String((model.state.email ?? "").prefix(1)) : letters).uppercased()
    }
}
