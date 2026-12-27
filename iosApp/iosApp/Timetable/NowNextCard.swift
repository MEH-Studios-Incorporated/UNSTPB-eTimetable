// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Above today: the class on now with the time left, and the next one under it. Without a
/// class on now, the next one alone with how long until it starts.
struct NowNextCard: View {
    let dataset: Dataset
    let timetable: StudentTimetable
    let now: LocalDateTime
    let open: (Occurrence) -> Void

    var body: some View {
        // as far ahead as Android looks, which is over the winter break
        let shown = timetable.nowAndNext(at: now, horizonDays: 21)
        if shown.current != nil || shown.next != nil {
            VStack(spacing: 0) {
                if let current = shown.current {
                    button(current) { currentClass(current) }
                    if let next = shown.next {
                        Color.etBorder.frame(height: 1)
                        button(next) { nextLine(next) }
                    }
                } else if let next = shown.next {
                    button(next) { nextClass(next) }
                }
            }
            .background(Color.etSurface)
            .clipShape(RoundedRectangle(cornerRadius: 8))
            .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(Color.etBorder) }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("now-next")
        }
    }

    private func button(_ occurrence: Occurrence, @ViewBuilder label: () -> some View) -> some View {
        Button {
            open(occurrence)
        } label: {
            label().contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
    }

    private func bar(_ occurrence: Occurrence) -> some View {
        dataset.color(ofSubject: occurrence.activity.subjectId).frame(width: 4)
            .clipShape(RoundedRectangle(cornerRadius: 2))
    }

    private func currentClass(_ occurrence: Occurrence) -> some View {
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        return HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Circle().frame(width: 8, height: 8)
                    Text(text("now_until", "\(occurrence.activity.slot.end)")).font(.etLabel).fontWeight(.semibold)
                }
                .foregroundStyle(Color.etNow)
                Text(texts.name).font(.etHeading).lineLimit(2).multilineTextAlignment(.leading)
                Text(joined(texts.type, texts.room, texts.professor)).font(.etCaption)
                    .foregroundStyle(Color.etTextMuted).lineLimit(1)
                ChangeTagFor(activity: occurrence.activity)
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 0) {
                Text(timeLeft(until: occurrence.activity.slot.end)).font(.etHeading).monospacedDigit()
                Text(text("time_left")).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            .fixedSize()
        }
        .padding(.leading, 16)
        .overlay(alignment: .leading) { bar(occurrence) }
        .padding(12)
    }

    /// "1 h 36" or "36 min", rounded up so the last minute does not read 0.
    private func timeLeft(until end: LocalTime) -> String {
        let minutes = (Int(end.toSecondOfDay() - now.time.toSecondOfDay()) + 59) / 60
        return minutes >= 60
            ? text("time_left_hours", minutes / 60, minutes % 60) : text("time_left_minutes", minutes)
    }

    private func nextLine(_ occurrence: Occurrence) -> some View {
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        return HStack(spacing: 10) {
            bar(occurrence).frame(height: 18)
            Text(text("next_label")).foregroundStyle(Color.etTextMuted).fixedSize()
            Text(joined(texts.name, texts.room)).lineLimit(1)
            Spacer(minLength: 0)
            ChangeDot(activity: occurrence.activity)
            Text(occurrence.date == now.date ? "\(occurrence.activity.slot.start)" : dayAndTime(occurrence))
                .font(.etTime).fixedSize()
        }
        .padding(.horizontal, 12)
        .frame(minHeight: 44)
    }

    private func nextClass(_ occurrence: Occurrence) -> some View {
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        let start = occurrence.activity.slot.start
        let minutes = Int(start.toSecondOfDay() - now.time.toSecondOfDay()) / 60
        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(
                    occurrence.date == now.date
                        ? text("next_in_minutes", minutes) : text("next_on", dayAndTime(occurrence))
                )
                .font(.etCaption).foregroundStyle(Color.etTextMuted)
                Text(texts.name).font(.etHeading).lineLimit(1)
                Text(joined(texts.type, texts.room)).font(.etLabel).foregroundStyle(Color.etTextMuted)
                ChangeTagFor(activity: occurrence.activity)
            }
            Spacer(minLength: 0)
            Text("\(start)").font(.etHeading).monospacedDigit()
        }
        .padding(.leading, 16)
        .overlay(alignment: .leading) { bar(occurrence) }
        .padding(12)
    }

    private func dayAndTime(_ occurrence: Occurrence) -> String {
        "\(weekdayName(occurrence.date.isoDay).capitalizedFirst), \(occurrence.activity.slot.start)"
    }
}
