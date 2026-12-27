// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Everything known about one class, and the form that reports a mistake in it.
struct ClassSheet: View {
    let dataset: Dataset
    let occurrence: Occurrence
    let open: (Page) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var reporting = false
    // kept here, so going back to the class does not lose what was typed
    @State private var description = ""
    @State private var sending = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if reporting {
                    ReportForm(
                        dataset: dataset,
                        occurrence: occurrence,
                        description: $description,
                        sending: $sending
                    ) { reporting = false }
                } else {
                    ClassDetails(dataset: dataset, occurrence: occurrence, open: leave) { reporting = true }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(24)
        }
        .font(.etBody)
        .foregroundStyle(Color.etText)
        .background(Color.etSurface)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .interactiveDismissDisabled(sending)
    }

    private func leave(to page: Page) {
        dismiss()
        open(page)
    }
}

private struct ClassDetails: View {
    let dataset: Dataset
    let occurrence: Occurrence
    let open: (Page) -> Void
    let report: () -> Void
    @Environment(\.changeNotes) private var changes

    var body: some View {
        let activity = occurrence.activity
        VStack(alignment: .leading, spacing: 4) {
            Text(activity.type.label).font(.etLabel).foregroundStyle(Color.etTextMuted)
            Button {
                open(.subject(activity.subjectId))
            } label: {
                HStack {
                    Text(dataset.name(ofSubject: activity.subjectId)).font(.etTitle).multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                    Chevron()
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("open-subject")
            Text("\(occurrence.date.longLabel()), \(activity.slot.hours)")
        }
        // every change since the last syncs, in full
        ForEach(changes.notes(for: activity), id: \.self) { ChangeTag(label: $0.sentence, lines: 3) }
        field(text("room"), room)
        person(activity.type.roleLabel, activity.professorId.flatMap { dataset.professorsById[$0] })
        // whoever gives the course too: students also ask them about a seminar or a lab
        ForEach(dataset.courseProfessors(activity: activity), id: \.id) {
            person(ActivityType.course.roleLabel, $0)
        }
        field(text("weeks"), activity.slot.weeks.label)
        if let groups = dataset.audienceText(activity) { field(text("groups"), groups) }
        Button(text("timetable_report"), action: report)
            .font(.etButton)
            .foregroundStyle(Color.etPrimary)
            .frame(minHeight: 44)
    }

    @ViewBuilder private func person(_ role: String, _ professor: Professor?) -> some View {
        if let professor {
            Button {
                open(.professor(professor.id))
            } label: {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(role).font(.etLabel).foregroundStyle(Color.etTextMuted)
                        Text(professor.displayName).foregroundStyle(Color.etPrimary)
                    }
                    Spacer(minLength: 0)
                    Chevron()
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else {
            field(role, nil)
        }
    }

    private var room: String? {
        guard let room = occurrence.activity.roomId.flatMap({ dataset.roomsById[$0] }) else { return nil }
        let building = dataset.buildingsById[room.buildingId]
        return [room.code, building?.name == building?.code ? nil : building?.name]
            .compactMap { $0 }.joined(separator: ", ")
    }

    private func field(_ name: String, _ value: String?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).font(.etLabel).foregroundStyle(Color.etTextMuted)
            Text(value ?? text("not_listed")).foregroundStyle(value == nil ? Color.etTextMuted : Color.etText)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Sent only with a connection; a failed report keeps its text.
private struct ReportForm: View {
    let dataset: Dataset
    let occurrence: Occurrence
    @Binding var description: String
    @Binding var sending: Bool
    let back: () -> Void
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @FocusState private var typing: Bool
    @State private var result: ActionResult?

    private let shortest = Int(TimetableReportsKt.MIN_REPORT_DESCRIPTION_LENGTH)
    private let longest = Int(TimetableReportsKt.MAX_REPORT_DESCRIPTION_LENGTH)

    private var trimmed: String { description.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var alreadyOpen: Bool {
        (result as? ActionResultRefused)?.code == ErrorCodes.shared.REPORT_ALREADY_OPEN
    }

    var body: some View {
        let activity = occurrence.activity
        VStack(alignment: .leading, spacing: 4) {
            Text(text("timetable_report")).font(.etTitle).accessibilityAddTraits(.isHeader)
            Text(dataset.name(ofSubject: activity.subjectId)).font(.etHeading)
            Text("\(activity.type.label) · \(occurrence.date.longLabel()), \(activity.slot.hours)")
        }
        if result is ActionResultDone {
            Text(text("report_sent"))
            Button(text("report_done")) { dismiss() }.buttonStyle(EtButtonStyle(kind: .primary))
        } else {
            form
        }
    }

    @ViewBuilder private var form: some View {
        Text(text("report_hint")).foregroundStyle(Color.etTextMuted)
        VStack(alignment: .leading, spacing: 6) {
            Text(text("report_description")).font(.etLabel)
            TextField("", text: $description, axis: .vertical)
                .lineLimit(3...8)
                .focused($typing)
                .disabled(sending)
                .padding(12)
                .background(Color.etBackground, in: RoundedRectangle(cornerRadius: 6))
                .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(Color.etBorder) }
                .accessibilityLabel(text("report_description"))
                .accessibilityIdentifier("report-description")
                // counted as the server counts, in code points
                .onChange(of: description) { _, typed in
                    if typed.unicodeScalars.count > longest {
                        description = String(String.UnicodeScalarView(typed.unicodeScalars.prefix(longest)))
                    }
                }
            Text(text("report_length", description.unicodeScalars.count, longest))
                .font(.etCaption).foregroundStyle(Color.etTextMuted)
        }
        if let message = result?.reportMessage { Text(message).foregroundStyle(Color.etError) }
        HStack(spacing: 12) {
            Button(text("back"), action: back).buttonStyle(EtButtonStyle(kind: .secondary)).disabled(sending)
            Button(action: send) {
                if sending { ProgressView() } else { Text(text("report_send")) }
            }
            .buttonStyle(EtButtonStyle(kind: .primary))
            .disabled(sending || alreadyOpen || !(shortest...longest).contains(trimmed.unicodeScalars.count))
        }
    }

    private func send() {
        typing = false
        sending = true
        let request = TimetableReportRequest(
            semesterId: dataset.semester.id,
            activityId: occurrence.activity.id,
            description: trimmed
        )
        Task {
            result = try? await model.repository.reportTimetableProblem(request: request)
            sending = false
        }
    }
}

private extension ActionResult {
    var reportMessage: String? {
        if self is ActionResultNoConnection { return text("report_no_connection") }
        let codes = ErrorCodes.shared
        switch (self as? ActionResultRefused)?.code {
        case codes.REPORT_ALREADY_OPEN: return text("report_already_open")
        case codes.TOO_MANY_REQUESTS: return text("report_rate_limited")
        case codes.UNKNOWN_ACTIVITY, codes.NO_SEMESTER: return text("report_stale_class")
        case codes.INVALID_REPORT: return text("report_invalid")
        case codes.UNAUTHORIZED: return text("report_sign_in")
        default: return message
        }
    }
}
