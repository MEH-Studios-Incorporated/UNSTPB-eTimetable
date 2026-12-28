// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// How the student studies, then their group or their Erasmus classes: the first start, or a page
/// of the profile that starts from what they have.
struct OnboardingView: View {
    private enum Mode { case national, erasmus }

    let dataset: Dataset
    let profile: Profile?
    /// Set when it is a page: called once the change is saved.
    let saved: (() -> Void)?
    @EnvironmentObject private var model: AppModel
    @State private var mode: Mode?
    @State private var busy = false
    @State private var error: String?

    init(dataset: Dataset, profile: Profile?, saved: (() -> Void)?) {
        self.dataset = dataset
        self.profile = profile
        self.saved = saved
        let mode: Mode?
        switch profile?.enrollment {
        case is EnrollmentNational: mode = .national
        case is EnrollmentErasmus: mode = .erasmus
        default: mode = nil
        }
        _mode = State(initialValue: mode)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if saved == nil { BrandBar { LanguageToggle() }.padding(.horizontal, 16) }
            Text(text("onb_title")).font(.etTitle).padding(.horizontal, 16).padding(.vertical, 8)
                .accessibilityAddTraits(.isHeader)
            HStack(spacing: 8) {
                modeCard(.national, "onb_national", "onb_national_hint")
                modeCard(.erasmus, "onb_erasmus", "onb_erasmus_hint")
            }
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 16)
            if let error {
                Text(error).foregroundStyle(Color.etError).padding(16)
            }
            switch mode {
            case .national:
                NationalPicker(
                    dataset: dataset,
                    current: profile?.enrollment as? EnrollmentNational,
                    busy: busy,
                    submit: submit
                )
            case .erasmus:
                ErasmusPicker(
                    dataset: dataset,
                    current: profile?.enrollment as? EnrollmentErasmus,
                    busy: busy,
                    submit: submit
                )
            case nil:
                Text(text("onb_change_hint")).foregroundStyle(Color.etTextMuted).padding(16)
                Spacer()
            }
        }
    }

    private func modeCard(_ value: Mode, _ title: String, _ hint: String) -> some View {
        Button {
            mode = value
        } label: {
            VStack(alignment: .leading, spacing: 4) {
                Text(text(title)).font(.etHeading)
                Text(text(hint)).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            .multilineTextAlignment(.leading)
            .padding(14)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .modifier(Outlined(selected: mode == value))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(mode == value ? .isSelected : [])
    }

    private func submit(_ enrollment: Enrollment) {
        guard !busy, let profile = profile ?? model.state.profile else { return }
        busy = true
        Task {
            let result = try? await model.repository.saveProfile(
                profile: profile.with(
                    language: AppLanguage.current,
                    enrollment: enrollment,
                    // slots dropped from the old group mean nothing in a new one
                    droppedSlots: (profile.enrollment as? NSObject)?.isEqual(enrollment) == true ? nil : []
                )
            )
            error = result?.message
            busy = false
            if result != nil, error == nil { saved?() }
        }
    }
}

private struct NationalPicker: View {
    let dataset: Dataset
    let busy: Bool
    let submit: (Enrollment) -> Void
    @State private var programmeId: String?
    @State private var year: Int32?
    @State private var groupId: String?
    @State private var halfId: String?

    init(dataset: Dataset, current: EnrollmentNational?, busy: Bool, submit: @escaping (Enrollment) -> Void) {
        self.dataset = dataset
        self.busy = busy
        self.submit = submit
        let group = current.flatMap { dataset.groupsById[$0.groupId] }
        let series = dataset.series.first { $0.id == group?.seriesId }
        // a faculty with one programme needs no tap for it
        let only = dataset.programmes.count == 1 ? dataset.programmes[0].id : nil
        _programmeId = State(initialValue: series?.programmeId ?? only)
        _year = State(initialValue: series?.year)
        _groupId = State(initialValue: group?.id)
        _halfId = State(initialValue: group == nil ? nil : current?.halfGroupId)
    }

    private var years: [Int32] {
        Set(dataset.series.filter { $0.programmeId == programmeId }.map(\.year)).sorted()
    }

    private var groups: [Shared.Group] {
        let series = Set(dataset.series.filter { $0.programmeId == programmeId && $0.year == year }.map(\.id))
        return dataset.groups.filter { series.contains($0.seriesId) }.sorted { $0.code < $1.code }
    }

    private var halves: [HalfGroup] {
        dataset.halfGroups.filter { $0.groupId == groupId }.sorted { $0.suffix < $1.suffix }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                section("onb_programme") {
                    ForEach(dataset.programmes, id: \.id) { programme in
                        Choice(title: programme.name.shown, selected: programme.id == programmeId) {
                            programmeId = programme.id
                            year = nil
                            groupId = nil
                            halfId = nil
                        }
                    }
                }
                if programmeId != nil {
                    section("onb_year") {
                        ForEach(years, id: \.self) { value in
                            Choice(title: text("onb_year_n", Int(value)), selected: value == year) {
                                year = value
                                groupId = nil
                                halfId = nil
                            }
                        }
                    }
                }
                if year != nil {
                    section("onb_group") {
                        ForEach(groups, id: \.id) { group in
                            Choice(title: group.code, selected: group.id == groupId) {
                                groupId = group.id
                                halfId = nil
                            }
                        }
                    }
                }
                if groupId != nil, !halves.isEmpty {
                    section("onb_half") {
                        ForEach(halves, id: \.id) { half in
                            Choice(title: half.suffix, selected: half.id == halfId) { halfId = half.id }
                        }
                        Choice(title: text("onb_both_halves"), selected: halfId == nil) { halfId = nil }
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .animation(.easeInOut(duration: 0.15), value: [programmeId, year.map(String.init), groupId])
        }
        BottomAction(note: nil, enabled: groupId != nil && !busy) {
            if let groupId { submit(EnrollmentNational(groupId: groupId, halfGroupId: halfId)) }
        }
    }

    private func section(_ title: String, @ViewBuilder choices: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(text(title)).font(.etLabel).foregroundStyle(Color.etTextMuted).padding(.top, 12)
                .accessibilityAddTraits(.isHeader)
            WrappingRow(spacing: 8) { choices() }
        }
        .transition(.opacity)
    }
}

private struct Choice: View {
    let title: String
    let selected: Bool
    let pick: () -> Void

    var body: some View {
        Button(action: pick) {
            Text(title).multilineTextAlignment(.leading)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .frame(minHeight: 44)
                .modifier(Outlined(selected: selected))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct ErasmusPicker: View {
    let dataset: Dataset
    let busy: Bool
    let submit: (Enrollment) -> Void
    @State private var query = ""
    @State private var picked: Set<String>
    @State private var clashes: [String: String] = [:]
    @State private var open: Set<String> = []

    init(dataset: Dataset, current: EnrollmentErasmus?, busy: Bool, submit: @escaping (Enrollment) -> Void) {
        self.dataset = dataset
        self.busy = busy
        self.submit = submit
        // a class that left the timetable cannot be shown, so it cannot be unpicked either
        _picked = State(initialValue: (current?.activityIds ?? []).filter { dataset.activitiesById[$0] != nil })
    }

    private var subjects: [Subject] {
        dataset.subjects.filter { $0.matches(query) }
    }

    var body: some View {
        let slots = Dictionary(grouping: dataset.activities, by: \.subjectId)
        VStack(spacing: 0) {
            SearchField(prompt: text("onb_search"), query: $query).padding(16)
            ScrollView {
                // the name stays at the top while its slots scroll under it
                LazyVStack(alignment: .leading, spacing: 0, pinnedViews: .sectionHeaders) {
                    ForEach(subjects, id: \.id) { subject in
                        let activities = (slots[subject.id] ?? []).sorted(by: Activity.inOrder)
                        Section {
                            if open.contains(subject.id) { rows(activities) }
                            Divider()
                        } header: {
                            header(subject, count: activities.filter { picked.contains($0.id) }.count)
                        }
                    }
                }
            }
            .scrollDismissesKeyboard(.immediately)
            BottomAction(note: text("onb_subjects_picked", picked.count), enabled: !busy && !picked.isEmpty) {
                submit(EnrollmentErasmus(activityIds: picked))
            }
        }
    }

    private func header(_ subject: Subject, count: Int) -> some View {
        Button {
            if open.remove(subject.id) == nil { open.insert(subject.id) }
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 10) {
                    RoundedRectangle(cornerRadius: 3).fill(dataset.color(ofSubject: subject.id))
                        .frame(width: 10, height: 10)
                    Text(subject.name.shown).font(.etHeading).multilineTextAlignment(.leading)
                    Spacer()
                    if count > 0 { Text(String(count)).font(.etLabel).foregroundStyle(Color.etPrimary) }
                    Image(systemName: open.contains(subject.id) ? "chevron.up" : "chevron.down")
                        .font(.caption).foregroundStyle(Color.etTextMuted).accessibilityHidden(true)
                }
                Text(dataset.subtitle(of: subject))
                    .font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
            .background(Color.etBackground)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder private func rows(_ activities: [Activity]) -> some View {
        if activities.isEmpty {
            Text(text("onb_no_classes")).foregroundStyle(Color.etTextMuted)
                .padding(.leading, 36).padding(.trailing, 16).padding(.bottom, 12)
        }
        ForEach(activities, id: \.id) { activity in
            SlotRow(
                dataset: dataset,
                activity: activity,
                selected: picked.contains(activity.id),
                clash: clashes[activity.id]
            ) { toggle(activity) }
        }
    }

    private func toggle(_ activity: Activity) {
        clashes[activity.id] = nil
        if picked.remove(activity.id) != nil {
            // the refusals may have been because of this one
            clashes = [:]
            return
        }
        let timetable = StudentTimetable(
            dataset: dataset,
            profile: Profile.empty.with(enrollment: EnrollmentErasmus(activityIds: picked)),
            calendar: TeachingCalendar(semester: dataset.semester)
        )
        if let clash = timetable.clashFor(candidate: activity, date: nil) {
            let name = "\(dataset.name(ofSubject: clash.subjectId)), \(clash.slotText)"
            clashes[activity.id] = name
            UIAccessibility.post(notification: .announcement, argument: text("onb_clash", name))
        } else {
            picked.insert(activity.id)
        }
    }
}

private struct SlotRow: View {
    let dataset: Dataset
    let activity: Activity
    let selected: Bool
    let clash: String?
    let toggle: () -> Void

    private var details: String {
        [
            dataset.audienceText(activity),
            activity.roomId.flatMap { dataset.roomsById[$0]?.code },
            activity.slot.weeks is WeekRuleAll ? nil : activity.slot.weeks.label,
        ].compactMap { $0 }.joined(separator: " · ")
    }

    var body: some View {
        Button(action: toggle) {
            HStack(alignment: .top, spacing: 12) {
                Image(systemName: selected ? "checkmark.square.fill" : "square")
                    .font(.title3)
                    .foregroundStyle(selected ? Color.etPrimary : Color.etTextMuted)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(activity.type.label) · \(activity.slotText)")
                    if !details.isEmpty { Text(details).font(.etCaption).foregroundStyle(Color.etTextMuted) }
                    if activity.openToErasmus {
                        Text(text("onb_open_to_erasmus")).font(.etLabel).foregroundStyle(Color.etPrimary)
                    }
                    if let clash {
                        Text(text("onb_clash", clash)).font(.etLabel).foregroundStyle(Color.etError)
                    }
                }
                Spacer(minLength: 0)
            }
            .multilineTextAlignment(.leading)
            .padding(.leading, 36).padding(.trailing, 16).padding(.vertical, 10)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct BottomAction: View {
    let note: String?
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            Divider()
            HStack {
                if let note { Text(note).foregroundStyle(Color.etTextMuted) }
                Spacer()
                Button(text("save"), action: action)
                    .buttonStyle(EtButtonStyle(kind: .primary))
                    .frame(width: 140)
                    .disabled(!enabled)
            }
            .padding(16)
        }
    }
}

/// Lays its views in rows, starting a new row when the next one does not fit.
private struct WrappingRow: Layout {
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache _: inout ()) -> CGSize {
        let frames = place(subviews, width: proposal.width ?? .infinity)
        return CGSize(width: frames.map(\.maxX).max() ?? 0, height: frames.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal _: ProposedViewSize, subviews: Subviews, cache _: inout ()) {
        for (view, frame) in zip(subviews, place(subviews, width: bounds.width)) {
            view.place(
                at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                proposal: ProposedViewSize(frame.size)
            )
        }
    }

    private func place(_ subviews: Subviews, width: CGFloat) -> [CGRect] {
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        return subviews.map { view in
            // a long programme name wraps inside its own row
            let size = view.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            defer {
                x += size.width + spacing
                rowHeight = max(rowHeight, size.height)
            }
            return CGRect(origin: CGPoint(x: x, y: y), size: size)
        }
    }
}
