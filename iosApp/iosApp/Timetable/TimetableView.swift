// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// How the timetable draws a day and a week.
enum TimetableLayout: String, CaseIterable {
    case timeline, list, table

    static let key = "timetableLayout"
    var label: String { text("layout_\(rawValue)") }
}

/// What the timetable shows at once; the profile picks which one opens first.
enum TimetableSpan: String, CaseIterable {
    case day, week

    static let key = "timetableOpensOn"
    var label: String { text(rawValue) }
}

struct TimetableView: View {
    let dataset: Dataset
    let timetable: StudentTimetable
    let now: LocalDateTime
    let openPage: (Page) -> Void
    @AppStorage(TimetableLayout.key) private var layout = TimetableLayout.timeline
    @State private var span =
        UserDefaults.standard.string(forKey: TimetableSpan.key).flatMap(TimetableSpan.init) ?? .day
    /// nil is today, whichever day that is.
    @State private var picked: LocalDate?
    @State private var opened: Occurrence?

    var body: some View {
        let days = weekdays
        let today = page(for: now.date, in: days)
        let selected = page(for: picked ?? now.date, in: days)
        let week = days.filter { $0.mondayOfWeek() == selected.mondayOfWeek() }
        VStack(spacing: 0) {
            header(selected, week, days)
            controls(showsToday: selected != today)
            switch span {
            case .day:
                DayStrip(days: week, selected: selected, timetable: timetable) { day in
                    withAnimation(.easeInOut(duration: 0.25)) { picked = day }
                }
                Pager(pages: days, selection: Binding(get: { selected }, set: { picked = $0 })) { dayPage($0) }
            case .week:
                Pager(
                    pages: days.filter { $0 == $0.mondayOfWeek() },
                    selection: Binding(
                        get: { selected.mondayOfWeek() },
                        set: { monday in
                            // the same weekday of the week swiped to
                            guard monday != selected.mondayOfWeek() else { return }
                            picked = page(for: monday.adding(days: Int64(selected.isoDay - 1)), in: days)
                        }
                    )
                ) { monday in weekPage(days.filter { $0.mondayOfWeek() == monday }) }
            }
        }
        .sheet(item: $opened) { ClassSheet(dataset: dataset, occurrence: $0, open: openPage) }
    }

    /// Every weekday of the semester and of this week; Saturdays only when the student has classes then.
    private var weekdays: [LocalDate] {
        let lastIsoDay: Int32 = timetable.recurring.contains { $0.slot.isoDay == 6 } ? 6 : 5
        let semester = dataset.semester
        let first = (semester.firstDay.isBefore(now.date) ? semester.firstDay : now.date).mondayOfWeek()
        let last = (now.date.isBefore(semester.lastDay) ? semester.lastDay : now.date).mondayOfWeek().adding(days: 6)
        return (0...(last.toEpochDays() - first.toEpochDays())).map { first.adding(days: $0) }
            .filter { $0.isoDay <= lastIsoDay }
    }

    /// The day itself, or the next weekday when it falls on a weekend.
    private func page(for date: LocalDate, in days: [LocalDate]) -> LocalDate {
        days.first { !$0.isBefore(date) } ?? days.last!
    }

    private func header(_ selected: LocalDate, _ week: [LocalDate], _ days: [LocalDate]) -> some View {
        HStack(alignment: .top, spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                Text(span == .day ? selected.longLabel() : weekLabel(week.first!, week.last!))
                    .font(.etTitle)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("shown-dates")
                if let subtitle = subtitle(selected) {
                    Text(subtitle).font(.etLabel).foregroundStyle(Color.etTextMuted)
                }
            }
            Spacer(minLength: 0)
            if span == .week {
                arrow("chevron.left", "previous_week", to: selected.adding(days: -7), in: days)
                arrow("chevron.right", "next_week", to: selected.adding(days: 7), in: days)
            }
        }
        .frame(minHeight: 44)
        .padding(.leading, 16)
        .padding(.trailing, 8)
        .padding(.vertical, 12)
    }

    private func subtitle(_ day: LocalDate) -> String? {
        guard let week = timetable.calendar.weekOf(date: day) else {
            return timetable.calendar.breakOn(date: day)?.name.shown
        }
        return text(week.parity == .odd ? "week_odd" : "week_even", Int(week.number))
    }

    private func arrow(_ symbol: String, _ label: String, to day: LocalDate, in days: [LocalDate]) -> some View {
        Button {
            withAnimation(.easeInOut(duration: 0.25)) { picked = day }
        } label: {
            Image(systemName: symbol).frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .foregroundStyle(Color.etText)
        .disabled(day.isBefore(days.first!) || days.last!.isBefore(day))
        .accessibilityLabel(text(label))
    }

    private func controls(showsToday: Bool) -> some View {
        HStack {
            Picker(text("timetable_opens_on"), selection: $span.animation(.easeInOut(duration: 0.25))) {
                ForEach(TimetableSpan.allCases, id: \.self) { Text($0.label).tag($0) }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .fixedSize()
            Spacer()
            if showsToday {
                Button {
                    withAnimation(.easeInOut(duration: 0.25)) { picked = nil }
                } label: {
                    Text(text("today")).font(.etButton)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 44)
                        .background(Color.etSurface, in: RoundedRectangle(cornerRadius: 6))
                        .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(Color.etBorder) }
                }
            }
        }
        .frame(minHeight: 44)
        .padding(.horizontal, 16)
    }

    private func dayPage(_ day: LocalDate) -> some View {
        let occurrences = timetable.on(date: day)
        return Refreshable {
            VStack(spacing: 12) {
                if day == now.date {
                    NowNextCard(dataset: dataset, timetable: timetable, now: now) { opened = $0 }
                }
                RemovedClasses(dataset: dataset, calendar: timetable.calendar, days: [day])
            }
            .padding(.horizontal, 16)
            if occurrences.isEmpty {
                EmptyNote(message: text("nothing_today"))
            } else {
                switch layout {
                case .timeline: DayTimeline(dataset: dataset, occurrences: occurrences, now: now) { opened = $0 }
                case .list: DayList(dataset: dataset, occurrences: occurrences, now: now) { opened = $0 }
                case .table: DayRows(dataset: dataset, occurrences: occurrences, now: now) { opened = $0 }
                }
            }
        }
    }

    private func weekPage(_ days: [LocalDate]) -> some View {
        VStack(spacing: 0) {
            if layout != .list {
                // over the columns: the hours or the starting times take the rest
                WeekHeader(days: days, today: now.date, leading: layout == .table ? 52 : 36)
            }
            Refreshable {
                if layout != .list {
                    RemovedClasses(dataset: dataset, calendar: timetable.calendar, days: days)
                        .padding(.horizontal, 16)
                }
                switch layout {
                case .timeline:
                    WeekGrid(dataset: dataset, days: days, timetable: timetable, now: now) { opened = $0 }
                case .list:
                    WeekAgenda(dataset: dataset, days: days, timetable: timetable, now: now) { opened = $0 }
                case .table:
                    WeekTable(dataset: dataset, days: days, timetable: timetable, now: now) { opened = $0 }
                }
            }
        }
    }
}

extension Occurrence: @retroactive Identifiable {
    public var id: String { "\(activity.id) \(date)" }
}

/// Full-width pages to swipe through, one for each date.
private struct Pager<Page: View>: View {
    let pages: [LocalDate]
    @Binding var selection: LocalDate
    @ViewBuilder let page: (LocalDate) -> Page

    var body: some View {
        ScrollView(.horizontal) {
            LazyHStack(spacing: 0) {
                ForEach(pages, id: \.self) { page($0).containerRelativeFrame(.horizontal) }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging)
        .scrollIndicators(.hidden)
        .scrollPosition(id: Binding(get: { selection }, set: { if let shown = $0 { selection = shown } }))
    }
}

/// Scrolls up and down, and syncs when pulled.
private struct Refreshable<Content: View>: View {
    @ViewBuilder let content: Content
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ScrollView {
            VStack(spacing: 0) { content }.padding(.top, 4)
        }
        .refreshable { await model.refresh() }
    }
}

/// The week's days to pick from, a dot for each class.
private struct DayStrip: View {
    let days: [LocalDate]
    let selected: LocalDate
    let timetable: StudentTimetable
    let select: (LocalDate) -> Void

    var body: some View {
        HStack(spacing: 6) {
            ForEach(days, id: \.self) { day in
                let isSelected = day == selected
                Button {
                    select(day)
                } label: {
                    VStack(spacing: 2) {
                        Text(dayInitials(day.isoDay)).font(.etCaption)
                        Text("\(day.day)").font(.etHeading).monospacedDigit()
                        HStack(spacing: 3) {
                            ForEach(0..<min(timetable.on(date: day).count, 5), id: \.self) { _ in
                                Circle().frame(width: 4, height: 4).opacity(0.7)
                            }
                        }
                        .frame(height: 4)
                    }
                    .frame(maxWidth: .infinity, minHeight: 64)
                    .foregroundStyle(isSelected ? Color.etSurface : Color.etText)
                    .background(isSelected ? Color.etText : Color.etSurface, in: RoundedRectangle(cornerRadius: 8))
                    .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(isSelected ? .clear : Color.etBorder) }
                }
                .buttonStyle(.plain)
                .accessibilityLabel(day.longLabel())
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }
}
