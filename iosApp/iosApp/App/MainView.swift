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
    case profile
    case enrollment
    case settings
    case about
    case licenses
    case license(String)
}

enum Tab: Hashable { case timetable, subjects, professors, announcements, events }

/// The tab shown and the pages opened over each.
@MainActor
final class Navigation: ObservableObject {
    @Published var tab = Tab.timetable { didSet { if tab != oldValue { pending = nil } } }
    @Published var pages: [Tab: [Page]] = [:] {
        didSet { if pages[tab, default: []] != oldValue[tab, default: []] { pending = nil } }
    }
    /// A tapped notification's post, until it is on the phone; any page opened meanwhile wins.
    @Published private(set) var pending: Page?

    func open(_ page: Page) { pages[tab, default: []].append(page) }

    /// Over its own list, so Back goes there; only the list while the post is not `onPhone`.
    func openFromNotification(_ page: Page, onPhone: Bool) {
        if case .event = page { tab = .events } else { tab = .announcements }
        pages[tab] = onPhone ? [page] : []
        pending = onPhone ? nil : page
    }

    func openPending() {
        if let pending { pages[tab] = [pending] }
    }

    func reset() {
        tab = .timetable
        pages = [:]
    }
}

/// The signed-in app: the notices and the tabs.
struct MainView: View {
    let dataset: Dataset
    let profile: Profile
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var navigation: Navigation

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
                TabView(selection: $navigation.tab) {
                    stack(.timetable, timetable, now) {
                        TimetableView(dataset: dataset, timetable: timetable, now: now) { navigation.open($0) }
                            // the day shown belongs to one semester
                            .id(dataset.semester.id)
                    }
                    .tabItem { Label(text("tab_timetable"), systemImage: "calendar") }
                    .tag(Tab.timetable)
                    stack(.subjects, timetable, now) { SubjectsView(dataset: dataset, timetable: timetable) }
                        .tabItem { Label(text("tab_subjects"), systemImage: "book.closed") }
                        .tag(Tab.subjects)
                    stack(.professors, timetable, now) {
                        ProfessorsView(dataset: dataset, calendar: timetable.calendar, now: now)
                    }
                    .tabItem { Label(text("tab_professors"), systemImage: "person") }
                    .tag(Tab.professors)
                    stack(.announcements, timetable, now) { AnnouncementsView(now: now) }
                        .tabItem { Label(text("tab_announcements_short"), systemImage: "bell") }
                        .badge(state.announcements.filter { !$0.read }.count)
                        .tag(Tab.announcements)
                    stack(.events, timetable, now) { EventsView(now: now) }
                        .tabItem { Label(text("tab_events"), systemImage: "ticket") }
                        .tag(Tab.events)
                }
            }
            .onChange(of: model.tapped, initial: true) { _, page in
                guard let page else { return }
                navigation.openFromNotification(page, onPhone: isOnPhone(page))
                model.tapped = nil
            }
            .onChange(of: isOnPhone(navigation.pending)) { _, arrived in
                if arrived { navigation.openPending() }
            }
            .environment(
                \.changeNotes,
                ChangeNotesKt.shownAt(state.changes, at: now, dataset: dataset, calendar: timetable.calendar)
            )
        }
    }

    private func isOnPhone(_ post: Page?) -> Bool {
        switch post {
        case .announcement(let id): return model.state.announcements.contains { $0.announcement.id == id }
        case .event(let id): return model.state.events.contains { $0.id == id }
        default: return false
        }
    }

    /// A tab: the top bar over its screen, and the pages that open over both.
    private func stack(
        _ tab: Tab,
        _ timetable: StudentTimetable,
        _ now: LocalDateTime,
        @ViewBuilder root: () -> some View
    ) -> some View {
        NavigationStack(
            path: Binding(get: { navigation.pages[tab] ?? [] }, set: { navigation.pages[tab] = $0 })
        ) {
            VStack(spacing: 0) {
                BrandBar {
                    WeekTicket(calendar: timetable.calendar, today: now.date)
                    AccountButton(profile: profile)
                }
                .padding(.horizontal, 16)
                root()
            }
            .background(Color.etBackground)
            .toolbar(.hidden, for: .navigationBar)
            // the days scroll sideways, and by that scroll iOS would leave the bar clear over the classes
            .toolbarBackground(.visible, for: .tabBar)
            .navigationDestination(for: Page.self) { page in
                ZStack {
                    switch page {
                    case .subject(let id): SubjectView(dataset: dataset, timetable: timetable, subjectId: id, now: now)
                    case .professor(let id):
                        ProfessorView(dataset: dataset, calendar: timetable.calendar, professorId: id, now: now)
                    case .profile: ProfileView(dataset: dataset, profile: profile)
                    case .enrollment:
                        OnboardingView(dataset: dataset, profile: profile) { _ = navigation.pages[tab]?.popLast() }
                    case .settings: SettingsView()
                    case .about: AboutView()
                    case .licenses: LicensesView()
                    case .license(let file): LicenseView(file: file)
                    case .announcement(let id): AnnouncementView(id: id)
                    case .event(let id): EventView(id: id)
                    }
                }
                .background(Color.etBackground)
                .navigationBarTitleDisplayMode(.inline)
                // only the arrow: iOS would write "Back" in the phone's language, not the app's
                .toolbarRole(.editor)
            }
        }
    }
}

/// Thin bars over everything: the app is too old, there is no connection, or a sync failed.
private struct NoticeBars: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(spacing: 0) {
            if model.tooOld {
                HStack(spacing: 8) {
                    Text(text("update_needed")).font(.etCaption)
                    Spacer(minLength: 0)
                    // the server's page has the link to the app
                    if let page = URL(string: model.serverAddress) {
                        Link(text("update_action"), destination: page).font(.etButton).frame(minHeight: 44)
                    }
                }
                .foregroundStyle(Color.etOnPrimary)
                .padding(.horizontal, 16)
                .background(Color.etError)
            }
            if let message { bar(message, color: .etText, on: .etSurface) }
        }
        .animation(.easeInOut(duration: 0.25), value: message)
    }

    private func bar(_ message: String, color: Color, on: Color) -> some View {
        Text(message).font(.etCaption).foregroundStyle(on)
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            // the clock above it stays on the page's colour, where it can be read
            .background(color, ignoresSafeAreaEdges: .horizontal)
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
                Text("\(week.number)").font(.etTitle)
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

/// The student's initials; opens the profile.
private struct AccountButton: View {
    let profile: Profile
    @EnvironmentObject private var model: AppModel

    var body: some View {
        NavigationLink(value: Page.profile) {
            Text(profile.initials(orFrom: model.state.email)).font(.etButton).foregroundStyle(Color.etText)
                .frame(width: 44, height: 44)
                .background(Color.etSurface, in: Circle())
                .overlay { Circle().strokeBorder(Color.etBorder) }
        }
        .accessibilityLabel(text("profile"))
        .accessibilityIdentifier("account")
    }
}
