// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Previews, pinned ones on top, then newest first under a heading per day.
struct AnnouncementsView: View {
    let now: LocalDateTime
    @EnvironmentObject private var model: AppModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var query = ""
    @State private var unreadOnly = false

    private var sections: [(heading: String, items: [StoredAnnouncement])] {
        let visible = model.state.announcements.filter { stored in
            let post = stored.announcement
            return (!unreadOnly || !stored.read)
                && [post.title, Markdown.preview(post.body), post.author].contains { $0.matches(query) }
        }
        let pinned = visible.filter(\.announcement.pinned)
        var result = pinned.isEmpty ? [] : [(text("announcements_pinned"), pinned)]
        // the store keeps them newest first, so the days come out in order
        for stored in visible where !stored.announcement.pinned {
            let heading = heading(facultyTime(at: stored.announcement.publishedAt.date).date)
            if result.last?.0 == heading {
                result[result.count - 1].1.append(stored)
            } else {
                result.append((heading, [stored]))
            }
        }
        return result
    }

    var body: some View {
        let sections = sections
        VStack(spacing: 0) {
            SearchField(prompt: text("announcements_search"), query: $query)
                .padding(.horizontal, 16).padding(.vertical, 8)
            HStack {
                Toggle(text("announcements_unread"), isOn: $unreadOnly).toggleStyle(.button).buttonStyle(.bordered)
                Spacer()
                Button(text("announcements_mark_all")) { Task { try? await model.repository.markAllRead() } }
                    .disabled(model.state.announcements.allSatisfy(\.read))
            }
            .font(.etLabel)
            .frame(minHeight: 44)
            .padding(.horizontal, 16)
            Refreshable {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if sections.isEmpty {
                        let none = model.state.announcements.isEmpty
                        EmptyNote(message: text(none ? "announcements_empty" : "announcements_no_matches"))
                    }
                    ForEach(sections, id: \.heading) { section in
                        Text(section.heading).font(.etLabel).foregroundStyle(Color.etTextMuted)
                            .accessibilityAddTraits(.isHeader)
                            .padding(.horizontal, 16).padding(.top, 16).padding(.bottom, 2)
                        ForEach(section.items, id: \.announcement.id) { stored in
                            NavigationLink(value: Page.announcement(stored.announcement.id)) { row(stored) }
                                .buttonStyle(.plain)
                            Divider().padding(.horizontal, 16)
                        }
                    }
                }
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.15), value: shownIds(sections))
                .padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.immediately)
        }
    }

    private func shownIds(_ sections: [(heading: String, items: [StoredAnnouncement])]) -> [String] {
        sections.flatMap(\.items).map(\.announcement.id)
    }

    /// "Azi", "Ieri", then "Luni, 9 noiembrie".
    private func heading(_ day: LocalDate) -> String {
        if day == now.date { return text("today") }
        return day == now.date.adding(days: -1) ? text("yesterday") : day.longLabel()
    }

    private func row(_ stored: StoredAnnouncement) -> some View {
        let post = stored.announcement
        return HStack(alignment: .top, spacing: 10) {
            Circle().fill(stored.read ? .clear : Color.etNow).frame(width: 8, height: 8).padding(.top, 7)
                .accessibilityElement()
                .accessibilityLabel(stored.read ? "" : text("popup_to_read", 1))
                .accessibilityHidden(stored.read)
            VStack(alignment: .leading, spacing: 4) {
                Text(post.title).font(.etHeading)
                Text(Markdown.preview(post.body)).foregroundStyle(Color.etTextMuted).lineLimit(2)
                Text(post.meta).font(.etCaption).foregroundStyle(Color.etTextMuted)
                AttachmentTags(poll: post.poll, form: post.form)
            }
            .multilineTextAlignment(.leading)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

extension KotlinInstant {
    var date: Date { Date(timeIntervalSince1970: TimeInterval(epochSeconds)) }

    /// "Luni, 9 noiembrie, 10:20" at the faculty.
    var dayAndHour: String {
        let at = facultyTime(at: date)
        return "\(at.date.longLabel()), \(at.hourAndMinute)"
    }
}

extension LocalDateTime {
    var hourAndMinute: String { String(format: "%02d:%02d", hour, minute) }
}

private extension Announcement {
    var meta: String { text("announcement_from", publishedAt.dayAndHour, author) }
}

/// One announcement in full; opening it marks it read.
struct AnnouncementView: View {
    let id: String
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let stored = model.state.announcements.first { $0.announcement.id == id }
        ScrollView {
            if let post = stored?.announcement {
                VStack(alignment: .leading, spacing: 12) {
                    if post.pinned {
                        Label(text("pinned"), systemImage: "pin").font(.etLabel).foregroundStyle(Color.etTextMuted)
                    }
                    Text(post.title).font(.etTitle).accessibilityAddTraits(.isHeader)
                    Text(post.meta).font(.etCaption).foregroundStyle(Color.etTextMuted)
                    Divider()
                    MarkdownText(source: post.body)
                    Attachments(gallery: post.images, buttons: post.buttons, poll: post.poll, form: post.form)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .navigationTitle(text("page_announcement"))
        // deleted by the faculty while it was open
        .onChange(of: stored == nil) { _, gone in if gone { dismiss() } }
        // again when an edit from the faculty makes it unread while it is open
        .task(id: stored?.read) {
            if stored?.read == false { try? await model.repository.markRead(announcementId: id) }
        }
    }
}
