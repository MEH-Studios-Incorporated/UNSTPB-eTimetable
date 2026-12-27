// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Every slot of one subject, grouped by type. A national student adds another group's slot
/// once or for the semester; an Erasmus student adds and removes picks. Overlaps are refused
/// in both cases, naming the clash.
struct SubjectView: View {
    let dataset: Dataset
    let timetable: StudentTimetable
    let subjectId: String
    let now: LocalDateTime
    @EnvironmentObject private var model: AppModel
    @State private var fitsOnly = false
    @State private var adding: Slot?
    @State private var busy = false
    @State private var error: String?

    private var profile: Profile { timetable.profile }
    private var erasmus: Bool { profile.enrollment is EnrollmentErasmus }

    private var slots: [Slot] {
        dataset.activities.filter { $0.subjectId == subjectId }.sorted(by: Activity.inOrder).map { activity in
            let standing = timetable.standing(activity: activity)
            let next = timetable.nextMeeting(activity: activity, at: now)
            let visit = (standing as? SlotStandingExtra)?.date != nil
            return Slot(
                activity: activity,
                standing: standing,
                nextDate: next?.date,
                onceFits: next.map { timetable.clashFor(candidate: activity, date: $0.date) == nil } ?? false,
                canRemove: visit || timetable.canRemove(activity: activity)
            )
        }
    }

    var body: some View {
        let slots = slots
        let shown = slots.filter { !fitsOnly || ($0.standing as? SlotStandingOpen)?.clash == nil }
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                header
                if let error { Text(error).foregroundStyle(Color.etError) }
                Divider().padding(.horizontal, -16).padding(.vertical, 8)
                if slots.isEmpty {
                    Text(text("subject_no_slots")).foregroundStyle(Color.etTextMuted)
                } else if shown.isEmpty {
                    Text(text("subject_all_clash")).foregroundStyle(Color.etTextMuted)
                }
                ForEach(ActivityType.entries, id: \.self) { type in
                    let group = shown.filter { $0.activity.type == type }
                    if !group.isEmpty { section(type, group) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
        }
        .navigationTitle(text("page_subject"))
        .sheet(item: $adding) { slot in
            AddSheet(slot: slot) { date in
                let extra = ExtraSlot(activityId: slot.activity.id, date: date)
                save(profile.with(extraSlots: extras(without: slot) + [extra]))
            }
        }
    }

    @ViewBuilder private var header: some View {
        if let subject = dataset.subjectsById[subjectId] {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                RoundedRectangle(cornerRadius: 3).fill(dataset.color(ofSubject: subjectId)).frame(width: 14, height: 14)
                VStack(alignment: .leading, spacing: 2) {
                    Text(subject.name.shown).font(.etTitle).accessibilityAddTraits(.isHeader)
                    Text(dataset.subtitle(of: subject)).foregroundStyle(Color.etTextMuted)
                }
            }
        }
        Toggle(isOn: $fitsOnly) {
            VStack(alignment: .leading, spacing: 2) {
                Text(text("subject_fits"))
                Text(text("subject_fits_hint")).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
        }
        .padding(.top, 8)
    }

    private func section(_ type: ActivityType, _ group: [Slot]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(
                type == .course || group.count < 2
                    ? type.label : joined(type.label, text("subject_slots", group.count))
            )
            .font(.etLabel).foregroundStyle(Color.etTextMuted)
            .accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) {
                ForEach(group) { slot in
                    if slot.id != group.first?.id { Divider() }
                    row(slot)
                }
            }
            .modifier(Outlined(selected: false))
        }
        .padding(.bottom, 12)
    }

    private func row(_ slot: Slot) -> some View {
        let activity = slot.activity
        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("\(weekdayName(activity.slot.isoDay).capitalizedFirst), \(activity.slot.hours)").font(.etHeading)
                Text(
                    joined(
                        activity.roomId.flatMap { dataset.roomsById[$0]?.code },
                        dataset.audienceText(activity),
                        activity.professorId.flatMap { dataset.professorsById[$0]?.displayName },
                        activity.slot.weeks is WeekRuleAll ? nil : activity.slot.weeks.label
                    )
                )
                .foregroundStyle(Color.etTextMuted)
                if let clash = slot.clash {
                    Text(
                        text(
                            "subject_clash",
                            dataset.name(ofSubject: clash.subjectId),
                            clash.type.label.lowercased(with: AppLanguage.locale),
                            "\(dayInitials(clash.slot.isoDay)) \(clash.slot.start)"
                        )
                    )
                    .foregroundStyle(Color.etError)
                }
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 0) { actions(slot) }.multilineTextAlignment(.trailing)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    @ViewBuilder private func actions(_ slot: Slot) -> some View {
        switch slot.standing {
        case is SlotStandingGroup:
            status(text(slot.activity.type == .course ? "subject_in_timetable" : "subject_your_group"))
            // only once another slot of this kind is in the timetable
            if slot.canRemove {
                // the group's own slot stays in the group; the student drops it
                action("subject_remove", slot) {
                    profile.with(droppedSlots: profile.droppedSlots.union([slot.activity.id]))
                }
            }
        case let dropped as SlotStandingDropped:
            status(text("subject_dropped"), color: .etTextMuted)
            action("subject_restore", slot) {
                profile.with(droppedSlots: profile.droppedSlots.subtracting([slot.activity.id]))
            }
            .disabled(dropped.clash != nil)
        case is SlotStandingPicked:
            status(text("subject_in_timetable"))
            action("subject_remove", slot) { withPicks { $0.subtracting([slot.activity.id]) } }
        case let extra as SlotStandingExtra:
            status(extra.date.map { text("subject_added_once", $0.shortLabel) } ?? text("subject_added"))
            if slot.canRemove {
                action("subject_remove", slot) { profile.with(extraSlots: extras(without: slot)) }
            } else {
                // it replaced the group's own slot, which is out of the timetable
                Text(text("subject_last_one")).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
        default:
            let possible = slot.canAdd(erasmus: erasmus)
            Button(text("subject_add")) {
                if erasmus { save(withPicks { $0.union([slot.activity.id]) }) } else { adding = slot }
            }
            .font(.etButton)
            .foregroundStyle(possible ? Color.etPrimary : Color.etTextMuted)
            .padding(.horizontal, 14)
            .frame(minHeight: 44)
            .overlay {
                RoundedRectangle(cornerRadius: 6).strokeBorder(possible ? Color.etPrimary : Color.etBorder)
            }
            .disabled(busy || !possible)
            .accessibilityIdentifier("add-\(slot.id)")
        }
    }

    private func status(_ label: String, color: Color = .etPrimary) -> some View {
        Text(label).font(.etLabel).foregroundStyle(color)
    }

    private func action(_ label: String, _ slot: Slot, change: @escaping () -> Profile) -> some View {
        Button(text(label)) { save(change()) }
            .font(.etButton)
            .frame(minHeight: 44)
            .disabled(busy)
            .accessibilityIdentifier("change-\(slot.id)")
    }

    private func withPicks(_ change: (Set<String>) -> Set<String>) -> Profile {
        let picks = (profile.enrollment as? EnrollmentErasmus)?.activityIds ?? []
        return profile.with(enrollment: EnrollmentErasmus(activityIds: change(picks)))
    }

    private func extras(without slot: Slot) -> [ExtraSlot] {
        profile.extraSlots.filter { $0.activityId != slot.activity.id }
    }

    private func save(_ changed: Profile) {
        guard !busy else { return }
        busy = true
        Task {
            error = (try? await model.repository.saveProfile(profile: changed))?.message
            busy = false
        }
    }
}

/// One slot as the page shows it: how it stands now, and its next meeting for a single visit.
private struct Slot: Identifiable {
    let activity: Activity
    let standing: SlotStanding
    let nextDate: LocalDate?
    let onceFits: Bool
    /// False for the last weekly slot of its kind in the subject: one always stays.
    let canRemove: Bool

    var id: String { activity.id }

    var clash: Activity? {
        (standing as? SlotStandingOpen)?.clash ?? (standing as? SlotStandingDropped)?.clash
    }

    /// A national student can still add a clashing slot once, when that date is free.
    func canAdd(erasmus: Bool) -> Bool { clash == nil || (!erasmus && onceFits) }
}

/// Once (the next meeting) or every week: the choice a national student makes when adding a slot.
private struct AddSheet: View {
    let slot: Slot
    /// With nil, every week.
    let add: (LocalDate?) -> Void
    @Environment(\.dismiss) private var dismiss

    private var title: String {
        let when = "\(weekdayName(slot.activity.slot.isoDay)), \(slot.activity.slot.start)"
        switch slot.activity.type {
        case .course: return text("subject_add_course", when)
        case .seminar: return text("subject_add_seminar", when)
        case .lab: return text("subject_add_lab", when)
        default: return text("subject_add_project", when)
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text(title).font(.etHeading).accessibilityAddTraits(.isHeader)
                Text(text(slot.clash == nil ? "subject_add_hint" : "subject_add_hint_clash"))
                    .foregroundStyle(Color.etTextMuted)
                HStack(spacing: 12) {
                    Button(
                        slot.nextDate.map { text("subject_add_once", $0.shortLabel) } ?? text("subject_no_more_dates")
                    ) {
                        dismiss()
                        add(slot.nextDate)
                    }
                    .buttonStyle(EtButtonStyle(kind: .secondary))
                    .disabled(!slot.onceFits)
                    .accessibilityIdentifier("add-once")
                    Button(text("subject_add_semester")) {
                        dismiss()
                        add(nil)
                    }
                    .buttonStyle(EtButtonStyle(kind: .primary))
                    .disabled(slot.clash != nil)
                }
            }
            .padding(24)
        }
        .font(.etBody)
        .foregroundStyle(Color.etText)
        .background(Color.etSurface)
        .presentationDetents([.height(230), .medium])
        .presentationDragIndicator(.visible)
    }
}
