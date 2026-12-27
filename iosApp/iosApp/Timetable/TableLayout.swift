// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Table layout, one day: dense rows of time, a letter for the type, the name and the room.
struct DayRows: View {
    let dataset: Dataset
    let occurrences: [Occurrence]
    let now: LocalDateTime
    let open: (Occurrence) -> Void

    var body: some View {
        VStack(spacing: 0) {
            ForEach(Array(occurrences.enumerated()), id: \.element) { index, occurrence in
                if index > 0 { Color.etBorder.frame(height: 1) }
                row(occurrence)
            }
        }
        .background(Color.etSurface)
        .clipShape(RoundedRectangle(cornerRadius: 8))
        .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(Color.etBorder) }
        .padding(.horizontal, 16)
        .padding(.top, 4)
        .padding(.bottom, 24)
    }

    private func row(_ occurrence: Occurrence) -> some View {
        let look = ClassLook(occurrence, in: dataset, now: now)
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        return ClassButton(occurrence: occurrence, dataset: dataset, open: open) {
            HStack(spacing: 10) {
                Text("\(occurrence.activity.slot.start)-\(occurrence.activity.slot.end)")
                    .font(.etTime).fontWeight(.medium).foregroundStyle(look.muted)
                    // the subject gives way to a large font, not the time
                    .fixedSize()
                Text(texts.type.prefix(1)).font(.etCaption).fontWeight(.bold).foregroundStyle(.white)
                    .frame(width: 20, height: 20)
                    .background(look.bar, in: Circle())
                Text(texts.name).fontWeight(.medium).foregroundStyle(look.text).lineLimit(1)
                Spacer(minLength: 0)
                ChangeDot(activity: occurrence.activity)
                if let room = texts.room {
                    Text(room).font(.etCaption).monospacedDigit().foregroundStyle(look.muted).fixedSize()
                }
            }
            .padding(.horizontal, 12)
            .frame(minHeight: 44)
        }
    }
}

/// Table layout, one week: a row for each starting time, a column for each day, like the faculty's sheet.
struct WeekTable: View {
    let dataset: Dataset
    let days: [LocalDate]
    let timetable: StudentTimetable
    let now: LocalDateTime
    let open: (Occurrence) -> Void

    var body: some View {
        let classes = days.map { timetable.on(date: $0) }
        let starts = Set(classes.joined().map { $0.activity.slot.start }).sorted { $0.compareTo(other: $1) < 0 }
        if starts.isEmpty {
            EmptyNote(message: text("nothing_week"))
        } else {
            VStack(spacing: 0) {
                ForEach(Array(starts.enumerated()), id: \.element) { index, start in
                    if index > 0 { Color.etBorder.frame(height: 1) }
                    HStack(alignment: .top, spacing: 0) {
                        Text("\(start)").font(.etTime).fontWeight(.medium).foregroundStyle(Color.etTextMuted)
                            .lineLimit(1).minimumScaleFactor(0.7)
                            .padding(.top, 6)
                            .frame(width: 44)
                        ForEach(Array(days.enumerated()), id: \.element) { column, _ in
                            VStack(spacing: 2) {
                                ForEach(classes[column].filter { $0.activity.slot.start == start }, id: \.self) {
                                    cell($0)
                                }
                            }
                            .padding(2)
                            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                        }
                    }
                    .frame(minHeight: 64)
                    .fixedSize(horizontal: false, vertical: true)
                }
            }
            .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(Color.etBorder) }
            .padding(.horizontal, 8)
            .padding(.bottom, 24)
        }
    }

    private func cell(_ occurrence: Occurrence) -> some View {
        let look = ClassLook(occurrence, in: dataset, now: now)
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        return ClassButton(occurrence: occurrence, dataset: dataset, open: open) {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 2) {
                    Text(texts.shortName).font(.etCaption).fontWeight(.bold).foregroundStyle(look.text).lineLimit(1)
                    ChangeDot(activity: occurrence.activity)
                }
                Text(joined(String(texts.type.prefix(1)), texts.room)).font(.etCaption).foregroundStyle(look.muted)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            .padding(4)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(look.tint, in: RoundedRectangle(cornerRadius: 4))
        }
    }
}

struct EmptyNote: View {
    let message: String

    var body: some View {
        Text(message).foregroundStyle(Color.etTextMuted).padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}
