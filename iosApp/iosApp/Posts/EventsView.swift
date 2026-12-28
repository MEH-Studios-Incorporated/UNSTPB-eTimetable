// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Cards with a picture, the coming events first, then the past ones folded.
struct EventsView: View {
    let now: LocalDateTime
    @EnvironmentObject private var model: AppModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var showPast = false

    var body: some View {
        let events = model.state.events
        let upcoming = events.filter { !$0.isOver(at: now) }
        // the latest first: the one students may still look for
        let past = events.filter { $0.isOver(at: now) }.reversed()
        Refreshable {
            LazyVStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(text("tab_events")).font(.etTitle).accessibilityAddTraits(.isHeader)
                    if let summary = summary(upcoming.count) {
                        Text(summary).font(.etCaption).foregroundStyle(Color.etTextMuted)
                    }
                }
                .padding(.top, 8)
                if upcoming.isEmpty { Text(text("events_none")).foregroundStyle(Color.etTextMuted) }
                ForEach(upcoming, id: \.id) { card($0) }
                if !past.isEmpty {
                    Button {
                        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.15)) { showPast.toggle() }
                    } label: {
                        HStack {
                            Text(text("events_past_count", past.count)).font(.etLabel)
                            Spacer()
                            Image(systemName: showPast ? "chevron.up" : "chevron.down").accessibilityHidden(true)
                        }
                        .foregroundStyle(Color.etTextMuted)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint(text(showPast ? "events_past_hide" : "events_past_show"))
                    .accessibilityIdentifier("past-events")
                    if showPast { ForEach(Array(past), id: \.id) { card($0).opacity(0.7) } }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
    }

    /// "2 urmează · actualizat azi la 10:20"
    private func summary(_ upcoming: Int) -> String? {
        let count = upcoming > 0 ? text("events_upcoming_count", upcoming) : nil
        let updated = model.state.checkedAt.map { checked in
            let at = facultyTime(at: checked.date)
            let today = facultyTime(at: .now).date
            let time = at.hourAndMinute
            if at.date == today { return text("updated_at", text("updated_today", time)) }
            if at.date == today.adding(days: -1) { return text("updated_at", text("updated_yesterday", time)) }
            return text("updated_at", text("updated_on", at.date.shortLabel, time))
        }
        let line = joined(count, updated)
        return line.isEmpty ? nil : line
    }

    private func card(_ event: Event) -> some View {
        NavigationLink(value: Page.event(event.id)) {
            VStack(alignment: .leading, spacing: 0) {
                RemoteImage(path: event.image, fills: true).aspectRatio(16 / 9, contentMode: .fit)
                    .accessibilityHidden(true)
                // one line each, so every card has the same height; the page has the rest
                VStack(alignment: .leading, spacing: 2) {
                    Text(event.title).font(.etHeading)
                    Text(joined(event.time, event.place)).foregroundStyle(Color.etTextMuted)
                    AttachmentTags(poll: event.poll, form: event.form).padding(.top, 4)
                }
                .lineLimit(1)
                .padding(14)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.etSurface)
            .clipShape(RoundedRectangle(cornerRadius: 8))
            .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(Color.etBorder) }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
    }
}

private extension Event {
    func isOver(at now: LocalDateTime) -> Bool { facultyTime(at: over.date).compareTo(other: now) < 0 }

    /// "Joi, 20 noiembrie, 10:00 - 12:00"
    var time: String {
        guard let endsAt else { return startsAt.dayAndHour }
        let end = facultyTime(at: endsAt.date)
        let sameDay = end.date == facultyTime(at: startsAt.date).date
        return "\(startsAt.dayAndHour) - \(sameDay ? end.hourAndMinute : endsAt.dayAndHour)"
    }
}

/// One event in full. The picture fills the top of the page and fades into the background,
/// where the title starts.
struct EventView: View {
    let id: String
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var fullScreen = false

    var body: some View {
        let event = model.state.events.first { $0.id == id }
        ScrollView {
            if let event {
                VStack(alignment: .leading, spacing: 0) {
                    Button {
                        fullScreen = true
                    } label: {
                        picture(event)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(text("gallery_photo_desc", 1, 1))
                    VStack(alignment: .leading, spacing: 12) {
                        Text(event.title).font(.etName).accessibilityAddTraits(.isHeader)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(event.time).font(.etButton)
                            if let place = event.place { Text(place).foregroundStyle(Color.etTextMuted) }
                        }
                        if !event.body.isEmpty { MarkdownText(source: event.body) }
                        Attachments(
                            gallery: event.gallery,
                            buttons: event.effectiveButtons,
                            poll: event.poll,
                            form: event.form
                        )
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 16)
                    // the title rises into the faded part of the picture
                    .padding(.top, -72)
                    .padding(.bottom, 32)
                }
                .fullScreenCover(isPresented: $fullScreen) {
                    FullScreenGallery(
                        images: [PostImage(path: event.image, ratio: event.imageRatio, caption: nil)],
                        shown: 0
                    )
                }
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .ignoresSafeArea(edges: .top)
        .toolbarBackground(.hidden, for: .navigationBar)
        // deleted by the faculty while it was open
        .onChange(of: event == nil) { _, gone in if gone { dismiss() } }
    }

    private func picture(_ event: Event) -> some View {
        // square for a photo, taller for a poster
        RemoteImage(path: event.image, fills: true)
            .aspectRatio(CGFloat(min(max(event.imageRatio, 0.75), 1)), contentMode: .fit)
            .overlay {
                LinearGradient(
                    stops: [
                        // the clock and the back button read on any picture
                        .init(color: .etBackground.opacity(0.85), location: 0),
                        .init(color: .etBackground.opacity(0), location: 0.35),
                        .init(color: .etBackground.opacity(0), location: 0.45),
                        .init(color: .etBackground.opacity(0.75), location: 0.8),
                        .init(color: .etBackground, location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
            }
    }
}
