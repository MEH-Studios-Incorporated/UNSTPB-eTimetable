// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// List layout, one day: a card for each class, the breaks between them written out.
struct DayList: View {
    let dataset: Dataset
    let occurrences: [Occurrence]
    let now: LocalDateTime
    let open: (Occurrence) -> Void

    var body: some View {
        VStack(spacing: 8) {
            ForEach(Array(occurrences.enumerated()), id: \.element) { index, occurrence in
                let gap = index == 0 ? 0 : minutes(from: occurrences[index - 1], to: occurrence)
                if gap >= 15 { breakLine(gap) }
                card(occurrence)
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 4)
        .padding(.bottom, 24)
    }

    private func minutes(from: Occurrence, to: Occurrence) -> Int {
        Int(to.activity.slot.start.toSecondOfDay() - from.activity.slot.end.toSecondOfDay()) / 60
    }

    private func breakLine(_ minutes: Int) -> some View {
        let hours = minutes >= 60 ? "\(minutes / 60) h" : nil
        let rest = minutes % 60 > 0 ? "\(minutes % 60) min" : nil
        return HStack(spacing: 10) {
            Color.etBorder.frame(height: 1)
            Text(text("break_for", [hours, rest].compactMap { $0 }.joined(separator: " ")))
                .font(.etLabel)
                .foregroundStyle(Color.etTextMuted)
                .fixedSize()
            Color.etBorder.frame(height: 1)
        }
        .padding(.vertical, 2)
    }

    private func card(_ occurrence: Occurrence) -> some View {
        let look = ClassLook(occurrence, in: dataset, now: now)
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        return ClassButton(occurrence: occurrence, dataset: dataset, open: open) {
            HStack(alignment: .top, spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    TimeText("\(occurrence.activity.slot.start)").font(.etTime).foregroundStyle(look.text)
                    TimeText("\(occurrence.activity.slot.end)").font(.etTime).fontWeight(.regular)
                        .foregroundStyle(look.muted)
                }
                VStack(alignment: .leading, spacing: 2) {
                    HStack {
                        Text(joined(texts.type, texts.weeks)).font(.etCaption).foregroundStyle(look.muted)
                        Spacer()
                        if occurrence.isOn(at: now) { nowTag }
                    }
                    Text(texts.name).font(.etHeading).foregroundStyle(look.text).lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(joined(texts.room, texts.professor)).font(.etCaption).foregroundStyle(look.muted).lineLimit(1)
                    ChangeTagFor(activity: occurrence.activity)
                }
            }
            .padding(12)
            .padding(.leading, 4)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(alignment: .leading) { look.bar.frame(width: 4) }
            .background(look.tint)
            .clipShape(RoundedRectangle(cornerRadius: 8))
        }
    }

    private var nowTag: some View {
        Text(text("now")).font(.etCaption).fontWeight(.semibold).foregroundStyle(Color.etOnPrimary)
            .padding(.horizontal, 6).padding(.vertical, 1)
            .background(Color.etNow, in: RoundedRectangle(cornerRadius: 4))
    }
}

/// List layout, one week: each day as a heading with its classes under it.
struct WeekAgenda: View {
    let dataset: Dataset
    let days: [LocalDate]
    let timetable: StudentTimetable
    let now: LocalDateTime
    let open: (Occurrence) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ForEach(days, id: \.self) { day in
                heading(day).padding(.top, 10).padding(.bottom, 2)
                RemovedClasses(dataset: dataset, calendar: timetable.calendar, days: [day])
                let occurrences = timetable.on(date: day)
                if occurrences.isEmpty { Text(text("day_free")).foregroundStyle(Color.etTextMuted) }
                ForEach(occurrences, id: \.self) { row($0) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16)
        .padding(.bottom, 24)
    }

    private func heading(_ day: LocalDate) -> some View {
        HStack {
            Text(day.longLabel()).font(.etButton).foregroundStyle(day == now.date ? Color.etPrimary : Color.etText)
                .accessibilityAddTraits(.isHeader)
            Spacer()
            if let name = timetable.calendar.breakOn(date: day)?.name.shown {
                Text(name).font(.etLabel).foregroundStyle(Color.etTextMuted)
            }
        }
    }

    private func row(_ occurrence: Occurrence) -> some View {
        let look = ClassLook(occurrence, in: dataset, now: now)
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        return ClassButton(occurrence: occurrence, dataset: dataset, open: open) {
            HStack(spacing: 10) {
                TimeText("\(occurrence.activity.slot.start)").font(.etTime).foregroundStyle(look.text)
                Circle().fill(look.bar).frame(width: 8, height: 8)
                VStack(alignment: .leading, spacing: 0) {
                    Text(texts.name).fontWeight(.medium).foregroundStyle(look.text).lineLimit(1)
                    Text(joined(texts.type, occurrence.activity.slot.hours, texts.room))
                        .font(.etCaption).foregroundStyle(look.muted)
                    ChangeTagFor(activity: occurrence.activity)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .background(look.tint, in: RoundedRectangle(cornerRadius: 6))
        }
    }
}
