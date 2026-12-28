// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// The white box around a poll or a form.
private struct Card<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) { content }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .modifier(Outlined(selected: false))
    }
}

private struct Note: View {
    let key: String
    var color = Color.etTextMuted

    var body: some View { Text(text(key)).font(.etCaption).foregroundStyle(color) }
}

/// One answer to pick, as a round or a square box.
private struct Option: View {
    let label: String
    let selected: Bool
    let multiple: Bool
    let toggle: () -> Void

    private var symbol: String {
        multiple
            ? (selected ? "checkmark.square.fill" : "square") : (selected ? "largecircle.fill.circle" : "circle")
    }

    var body: some View {
        Button(action: toggle) {
            HStack(spacing: 10) {
                Image(systemName: symbol).font(.title3)
                    .foregroundStyle(selected ? Color.etPrimary : Color.etTextMuted)
                    .accessibilityHidden(true)
                Text(label).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private func isPast(_ moment: KotlinInstant?) -> Bool {
    moment.map { TimeInterval($0.epochSeconds) <= Date.now.timeIntervalSince1970 } ?? false
}

/// An anonymous poll; the vote can change while the poll is open.
struct PollCard: View {
    let poll: PostPoll
    @EnvironmentObject private var model: AppModel
    @State private var state: PollState?
    @State private var offline = false
    @State private var closedByServer = false
    @State private var selected: Set<String> = []
    @State private var sending = false
    @State private var saved = false
    @State private var failed = false

    private var closed: Bool { closedByServer || state?.closed == true || isPast(poll.closesAt) }
    private var vote: Set<String> { Set(state?.myOptionIds ?? []) }

    var body: some View {
        Card {
            Text(poll.question).font(.etHeading).accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: 2) {
                ForEach(poll.options, id: \.id) { option in
                    Option(label: option.label, selected: selected.contains(option.id), multiple: poll.allowMultiple) {
                        pick(option.id)
                    }
                    .disabled(closed || sending)
                    if let state, showsResults { result(state, option.id) }
                }
            }
            if let state, showsResults {
                Text(text("poll_votes_count", Int(state.totalVotes))).font(.etCaption)
                    .foregroundStyle(Color.etTextMuted)
            } else if !poll.showResults {
                Note(key: "poll_results_hidden")
            }
            Note(key: "poll_anonymous_hint")
            if closed {
                Note(key: "poll_closed")
            } else {
                Button(text(vote.isEmpty ? "poll_vote" : "poll_change_vote"), action: send)
                    .buttonStyle(EtButtonStyle(kind: .primary))
                    .disabled(selected.isEmpty || sending || selected == vote)
                    .accessibilityIdentifier("vote")
                if saved { Note(key: "poll_vote_saved", color: .etPrimary) }
            }
            if offline { Note(key: "poll_offline_hint") }
            if failed { Note(key: "error_generic", color: .etError) }
        }
        // again when the connection comes back
        .task(id: model.online) { await load() }
    }

    private var showsResults: Bool { poll.showResults && state?.counts.isEmpty == false }

    private func result(_ state: PollState, _ optionId: String) -> some View {
        let count = state.counts[optionId]?.intValue ?? 0
        let share = state.totalVotes == 0 ? 0 : min(Double(count) / Double(state.totalVotes), 1)
        // in whole numbers: 0.29 * 100 is 28.999...
        let percent = state.totalVotes == 0 ? 0 : count * 100 / Int(state.totalVotes)
        return HStack(spacing: 8) {
            ProgressView(value: share).tint(.etPrimary)
            Text("\(count) (\(percent)%)").font(.etCaption)
                .foregroundStyle(Color.etTextMuted)
        }
        .padding(.leading, 34)
        .padding(.bottom, 6)
        .accessibilityElement(children: .combine)
    }

    private func pick(_ id: String) {
        saved = false
        if !poll.allowMultiple {
            selected = [id]
        } else if selected.remove(id) == nil {
            selected.insert(id)
        }
    }

    private func load() async {
        guard let loaded = try? await model.repository.pollState(pollId: poll.id) else { return }
        // a choice not sent yet stays
        let untouched = selected == vote
        state = loaded.value
        offline = !loaded.online
        if untouched { selected = vote }
    }

    private func send() {
        sending = true
        saved = false
        failed = false
        let picked = poll.options.map(\.id).filter(selected.contains)
        Task {
            let result = try? await model.repository.votePoll(pollId: poll.id, optionIds: picked)
            switch result {
            case is ActionResultDone:
                await load()
                saved = true
            case is ActionResultNoConnection: offline = true
            case let refused as ActionResultRefused where refused.code == ErrorCodes.shared.POLL_CLOSED:
                closedByServer = true
            default: failed = true
            }
            sending = false
        }
    }
}

/// A form each student sends once; what is typed stays on the phone until then.
struct FormCard: View {
    let form: PostForm
    @EnvironmentObject private var model: AppModel
    @State private var submission: FormSubmissionState?
    @State private var offline = false
    @State private var answers: [String: [String]] = [:]
    @State private var loaded = false
    @State private var closedByServer = false
    @State private var sending = false
    @State private var missing = false
    @State private var failed = false

    private var submitted: Bool { submission?.submitted == true }
    private var closed: Bool { closedByServer || (!submitted && isPast(form.closesAt)) }

    var body: some View {
        Card {
            Text(form.title.isEmpty ? text("form_title_default") : form.title).font(.etHeading)
                .accessibilityAddTraits(.isHeader)
            Note(key: form.anonymous ? "form_anonymous_hint" : "form_named_hint")
            if submitted { sent } else { questions }
        }
        .task(id: model.online) { await load() }
        .task(id: answers) {
            // after a pause in the typing; leaving the page saves at once
            guard loaded, !submitted, !closed, (try? await Task.sleep(for: .milliseconds(350))) != nil else { return }
            await saveDraft()
        }
        .onDisappear {
            // signing out has just cleared the drafts; the next student must not find this one
            if loaded, !submitted, !closed, model.state.signedIn { Task { await saveDraft() } }
        }
    }

    @ViewBuilder private var sent: some View {
        Text(text("form_submitted_title")).font(.etButton).foregroundStyle(Color.etPrimary)
        Note(key: "form_submitted_hint")
        ForEach(form.fields, id: \.id) { field in
            let answer = (submission?.answers[field.id] ?? []).joined(separator: ", ")
            VStack(alignment: .leading, spacing: 2) {
                Text(field.label).font(.etLabel)
                Text(answer.isEmpty ? "-" : answer).foregroundStyle(Color.etTextMuted)
            }
            .accessibilityElement(children: .combine)
        }
    }

    @ViewBuilder private var questions: some View {
        ForEach(form.fields, id: \.id) { field in
            Question(field: field, answer: answer(to: field)).disabled(closed || sending || !loaded)
        }
        if !closed, !answers.isEmpty { Note(key: "form_draft_saved") }
        if missing { Note(key: "form_required_error", color: .etError) }
        if closed {
            Note(key: "form_closed")
        } else {
            Button(form.submitLabel.isEmpty ? text("form_submit_default") : form.submitLabel, action: send)
                .buttonStyle(EtButtonStyle(kind: .primary))
                .disabled(sending || !loaded)
                .accessibilityIdentifier("send-form")
        }
        if offline { Note(key: "form_offline_hint") }
        if failed { Note(key: "error_generic", color: .etError) }
    }

    private func answer(to field: FormField) -> Binding<[String]> {
        Binding(
            get: { answers[field.id] ?? [] },
            set: {
                answers[field.id] = $0.isEmpty ? nil : $0
                missing = false
                failed = false
            }
        )
    }

    private func load() async {
        if !loaded, let draft = try? await model.repository.formDraft(formId: form.id) {
            answers = draft
            loaded = true
        }
        await refresh()
    }

    private func refresh() async {
        guard let fetched = try? await model.repository.formSubmission(formId: form.id) else { return }
        submission = fetched.value
        offline = !fetched.online
    }

    private func saveDraft() async {
        try? await model.repository.saveFormDraft(formId: form.id, answers: answers)
    }

    private func send() {
        let filled = answers.mapValues { given in
            given.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        }.filter { !$0.value.isEmpty }
        missing = form.fields.contains { $0.required && filled[$0.id] == nil }
        if missing { return }
        sending = true
        failed = false
        Task {
            await saveDraft()
            let result = try? await model.repository.submitForm(formId: form.id, answers: filled)
            let code = (result as? ActionResultRefused)?.code
            if result is ActionResultDone || code == ErrorCodes.shared.FORM_ALREADY_SUBMITTED {
                await refresh()
            } else if result is ActionResultNoConnection {
                offline = true
            } else if code == ErrorCodes.shared.FORM_CLOSED {
                closedByServer = true
            } else {
                failed = true
            }
            sending = false
        }
    }
}

private struct Question: View {
    let field: FormField
    @Binding var answer: [String]

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(field.required ? "\(field.label) *" : field.label).font(.etLabel)
            switch field.kind {
            case FormFieldKinds.shared.SINGLE_CHOICE, FormFieldKinds.shared.MULTI_CHOICE:
                let multiple = field.kind == FormFieldKinds.shared.MULTI_CHOICE
                ForEach(field.options, id: \.self) { option in
                    Option(label: option, selected: answer.contains(option), multiple: multiple) {
                        if !multiple {
                            answer = [option]
                        } else if answer.contains(option) {
                            answer.removeAll { $0 == option }
                        } else {
                            // in the form's order, not the order they were tapped
                            answer = field.options.filter { answer.contains($0) || $0 == option }
                        }
                    }
                }
            default:
                let long = field.kind == FormFieldKinds.shared.LONG_TEXT
                TextField(
                    "",
                    text: Binding(get: { answer.first ?? "" }, set: { answer = $0.isEmpty ? [] : [$0] }),
                    axis: long ? .vertical : .horizontal
                )
                .lineLimit(long ? 3...6 : 1...1)
                .padding(12)
                .background(Color.etBackground, in: RoundedRectangle(cornerRadius: 6))
                .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(Color.etBorder) }
                .accessibilityLabel(field.label)
            }
        }
    }
}
