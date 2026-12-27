// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// The hours shown: the ones with classes, plus the current hour on today, never less than four.
struct HourRange {
    let first: Int
    let last: Int

    init(_ occurrences: [Occurrence], now: LocalDateTime?) {
        let slots = occurrences.map(\.activity.slot)
        var first = slots.map { Int($0.start.hour) }.min() ?? 8
        var last = slots.map { Int($0.end.hour) + ($0.end.minute > 0 ? 1 : 0) }.max() ?? 12
        if let now {
            first = min(first, Int(now.hour))
            last = max(last, Int(now.hour) + 1)
        }
        last = min(max(last, first + 4), 24)
        self.first = min(first, last - 4)
        self.last = last
    }

    /// How many hours after the top of the scale.
    func position(_ time: LocalTime) -> CGFloat { CGFloat(time.toSecondOfDay()) / 3600 - CGFloat(first) }
}

/// One day on an hour scale with a line at the current time.
struct DayTimeline: View {
    let dataset: Dataset
    let occurrences: [Occurrence]
    let now: LocalDateTime
    let open: (Occurrence) -> Void
    @ScaledMetric(relativeTo: .body) private var hourHeight = 60

    var body: some View {
        let today = occurrences.first?.date == now.date
        let hours = HourRange(occurrences, now: today ? now : nil)
        HStack(alignment: .top, spacing: 0) {
            HourLabels(hours: hours, hourHeight: hourHeight, short: false)
            ZStack(alignment: .topLeading) {
                HourLines(hours: hours, hourHeight: hourHeight)
                ForEach(occurrences, id: \.self) { occurrence in
                    TimelineBlock(
                        dataset: dataset,
                        occurrence: occurrence,
                        now: now,
                        hours: hours,
                        hourHeight: hourHeight,
                        compact: false,
                        open: open
                    )
                    .padding(.leading, 6)
                }
                if today { NowLine(now: now, hours: hours, hourHeight: hourHeight) }
            }
        }
        .padding(.top, 10)
        .padding(.trailing, 16)
        .padding(.bottom, 24)
    }
}

/// A week as columns of hours.
struct WeekGrid: View {
    let dataset: Dataset
    let days: [LocalDate]
    let timetable: StudentTimetable
    let now: LocalDateTime
    let open: (Occurrence) -> Void
    @ScaledMetric(relativeTo: .caption) private var hourHeight = 46

    var body: some View {
        let classes = days.map { timetable.on(date: $0) }
        let hours = HourRange(Array(classes.joined()), now: days.contains(now.date) ? now : nil)
        HStack(alignment: .top, spacing: 0) {
            HourLabels(hours: hours, hourHeight: hourHeight, short: true)
            ZStack(alignment: .topLeading) {
                HourLines(hours: hours, hourHeight: hourHeight)
                HStack(alignment: .top, spacing: 3) {
                    ForEach(Array(days.enumerated()), id: \.element) { index, day in
                        ZStack(alignment: .topLeading) {
                            RoundedRectangle(cornerRadius: 6)
                                .fill(day == now.date ? Color.etPrimary.opacity(0.05) : .clear)
                            ForEach(classes[index], id: \.self) { occurrence in
                                TimelineBlock(
                                    dataset: dataset,
                                    occurrence: occurrence,
                                    now: now,
                                    hours: hours,
                                    hourHeight: hourHeight,
                                    compact: true,
                                    open: open
                                )
                            }
                            if day == now.date { NowLine(now: now, hours: hours, hourHeight: hourHeight) }
                        }
                    }
                }
            }
        }
        .padding(.top, 10)
        .padding(.trailing, 8)
        .padding(.bottom, 24)
    }
}

/// "Lu 26" over each column of a week, today's on a dark block.
struct WeekHeader: View {
    let days: [LocalDate]
    let today: LocalDate
    let leading: CGFloat

    var body: some View {
        HStack(spacing: 3) {
            ForEach(days, id: \.self) { day in
                Text(day.columnLabel)
                    .font(.etLabel)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .foregroundStyle(day == today ? Color.etSurface : Color.etTextMuted)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 5)
                    .background(day == today ? Color.etText : .clear, in: RoundedRectangle(cornerRadius: 6))
                    .accessibilityLabel(day.longLabel())
                    .accessibilityAddTraits(.isHeader)
            }
        }
        .padding(.leading, leading)
        .padding(.trailing, 8)
        .padding(.vertical, 6)
    }
}

private struct HourLabels: View {
    let hours: HourRange
    let hourHeight: CGFloat
    let short: Bool

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.clear
            ForEach(hours.first..<hours.last, id: \.self) { hour in
                Text(String(format: short ? "%02d" : "%02d:00", hour))
                    .font(.etTime)
                    .fontWeight(.medium)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .foregroundStyle(Color.etTextMuted)
                    .frame(height: 16)
                    .offset(y: CGFloat(hour - hours.first) * hourHeight - 8)
            }
        }
        .padding(.trailing, 8)
        .frame(width: short ? 36 : 54, height: CGFloat(hours.last - hours.first) * hourHeight)
        .accessibilityHidden(true)
    }
}

private struct HourLines: View {
    let hours: HourRange
    let hourHeight: CGFloat

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.clear
            ForEach(hours.first..<hours.last, id: \.self) { hour in
                Color.etBorder.frame(height: 1).offset(y: CGFloat(hour - hours.first) * hourHeight)
            }
        }
        .frame(height: CGFloat(hours.last - hours.first) * hourHeight)
        .accessibilityHidden(true)
    }
}

private struct NowLine: View {
    let now: LocalDateTime
    let hours: HourRange
    let hourHeight: CGFloat

    var body: some View {
        HStack(spacing: 0) {
            Circle().frame(width: 9, height: 9)
            Rectangle().frame(height: 2)
        }
        .foregroundStyle(Color.etNow)
        .offset(y: hours.position(now.time) * hourHeight - 4.5)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// A class on the hour scale; it writes as much as its height allows.
private struct TimelineBlock: View {
    let dataset: Dataset
    let occurrence: Occurrence
    let now: LocalDateTime
    let hours: HourRange
    let hourHeight: CGFloat
    let compact: Bool
    let open: (Occurrence) -> Void

    var body: some View {
        let slot = occurrence.activity.slot
        let look = ClassLook(occurrence, in: dataset, now: now)
        ClassButton(occurrence: occurrence, dataset: dataset, open: open) {
            HStack(spacing: 0) {
                look.bar.frame(width: compact ? 3 : 4)
                VStack(alignment: .leading, spacing: compact ? 0 : 2) { content(look) }
                    .lineLimit(1)
                    .padding(.horizontal, compact ? 4 : 10)
                    .padding(.vertical, compact || slot.minutes < 90 ? 3 : 6)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
            .background(look.tint)
            .clipShape(RoundedRectangle(cornerRadius: compact ? 4 : 8))
        }
        .frame(height: CGFloat(slot.minutes) / 60 * hourHeight - 3)
        .offset(y: hours.position(slot.start) * hourHeight + 1)
    }

    @ViewBuilder private func content(_ look: ClassLook) -> some View {
        let texts = ClassTexts(occurrence: occurrence, dataset: dataset)
        let minutes = occurrence.activity.slot.minutes
        if compact {
            HStack(spacing: 2) {
                Text(texts.shortName).font(.etCaption).fontWeight(.bold).foregroundStyle(look.text)
                ChangeDot(activity: occurrence.activity)
            }
            if minutes >= 90 { line(texts.type, look) }
            if minutes >= 50, let room = texts.room { line(room, look) }
        } else if minutes >= 90 {
            line(joined(texts.type, texts.weeks), look)
            Text(texts.name).font(.etHeading).foregroundStyle(look.text).lineLimit(2)
            line(joined(occurrence.activity.slot.hours, texts.room, texts.professor), look)
            ChangeTagFor(activity: occurrence.activity)
        } else {
            HStack(spacing: 6) {
                Text(texts.name).font(.etButton).foregroundStyle(look.text)
                ChangeDot(activity: occurrence.activity)
            }
            if minutes >= 50 { line(joined(occurrence.activity.slot.hours, texts.type, texts.room), look) }
        }
    }

    private func line(_ value: String, _ look: ClassLook) -> some View {
        Text(value).font(.etCaption).monospacedDigit().foregroundStyle(look.muted)
    }
}
