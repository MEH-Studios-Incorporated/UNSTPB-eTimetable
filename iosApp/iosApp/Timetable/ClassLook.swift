// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// The colours of one class. All opaque, so hour lines never show through; a class that is
/// over is mixed with the page.
struct ClassLook {
    let tint: Color
    let bar: Color
    let text: Color
    let muted: Color

    init(_ occurrence: Occurrence, in dataset: Dataset, now: LocalDateTime) {
        let fade = occurrence.isOver(at: now) ? 0.45 : 0
        let subject = dataset.color(ofSubject: occurrence.activity.subjectId)
        tint = .mixed(.etBackground, subject, light: 0.13 * (1 - fade), dark: 0.22 * (1 - fade))
        bar = .mixed(subject, .etBackground, light: fade, dark: fade)
        text = .mixed(.etText, .etBackground, light: fade, dark: fade)
        muted = .mixed(.etTextMuted, .etBackground, light: fade, dark: fade)
    }
}

/// What every layout writes about a class.
struct ClassTexts {
    let occurrence: Occurrence
    let dataset: Dataset

    private var activity: Activity { occurrence.activity }
    var name: String { dataset.name(ofSubject: activity.subjectId) }
    var type: String { activity.type.label }
    var room: String? { activity.roomId.flatMap { dataset.roomsById[$0]?.code } }
    var professor: String? { activity.professorId.flatMap { dataset.professorsById[$0]?.displayName } }
    var weeks: String? { activity.slot.weeks is WeekRuleAll ? nil : activity.slot.weeks.label }

    /// "Micro" for "Microeconomie": room for a narrow week column.
    var shortName: String {
        let word = name.split(separator: " ").first.map(String.init) ?? name
        return word.count <= 7 ? word : word.prefix(6) + "."
    }

    /// Everything, for VoiceOver, whatever the layout has room for.
    func spoken(_ changes: [String: [ChangeNote]]) -> String {
        [name, type, activity.slot.hours, room, professor, weeks, changes.summary(for: activity)]
            .compactMap { $0 }.joined(separator: ", ")
    }
}

func joined(_ parts: String?...) -> String { parts.compactMap { $0 }.joined(separator: " · ") }

/// A class as a button; every layout draws its own label.
struct ClassButton<Label: View>: View {
    let occurrence: Occurrence
    let dataset: Dataset
    let open: (Occurrence) -> Void
    @ViewBuilder let label: Label
    @Environment(\.changeNotes) private var changes

    var body: some View {
        Button {
            open(occurrence)
        } label: {
            label.contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(ClassTexts(occurrence: occurrence, dataset: dataset).spoken(changes))
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("class-\(occurrence.activity.id)")
    }
}
