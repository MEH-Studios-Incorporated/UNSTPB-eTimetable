// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// The gallery, buttons, poll and form of an announcement or an event.
struct Attachments: View {
    let gallery: [PostImage]
    let buttons: [ActionButton]
    let poll: PostPoll?
    let form: PostForm?

    var body: some View {
        if !gallery.isEmpty { Gallery(images: gallery) }
        ForEach(Array(buttons.enumerated()), id: \.offset) { _, button in
            if let url = button.webAddress {
                Link(button.label.isEmpty ? text("event_open_link") : button.label, destination: url)
                    .buttonStyle(EtButtonStyle(kind: button.primary ? .primary : .secondary))
            }
        }
        if let poll { PollCard(poll: poll).id(poll.id) }
        if let form { FormCard(form: form).id(form.id) }
    }
}

private extension ActionButton {
    /// Only web pages open; nothing else a post says can start something on the phone.
    var webAddress: URL? {
        guard let url = URL(string: url.trimmingCharacters(in: .whitespacesAndNewlines)),
            ["http", "https"].contains(url.scheme?.lowercased()), url.host()?.isEmpty == false
        else { return nil }
        return url
    }
}

/// Says in a list that a post has a poll or a form.
struct AttachmentTags: View {
    let poll: PostPoll?
    let form: PostForm?

    var body: some View {
        if poll != nil || form != nil {
            HStack(spacing: 6) {
                if poll != nil { tag("post_has_poll") }
                if form != nil { tag("post_has_form") }
            }
        }
    }

    private func tag(_ key: String) -> some View {
        Text(text(key)).font(.etCaption).foregroundStyle(Color.etTextMuted)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Color.etSurfaceAlt, in: RoundedRectangle(cornerRadius: 4))
            .overlay { RoundedRectangle(cornerRadius: 4).strokeBorder(Color.etBorder) }
    }
}

/// Pictures to swipe through; a tap opens them over the whole screen.
private struct Gallery: View {
    let images: [PostImage]
    @State private var shown: Int? = 0
    @State private var fullScreen = false

    /// The first picture's, for all: a taller one further on would leave a gap under it.
    private var ratio: CGFloat { CGFloat(min(max(images[0].ratio, 0.6), 2.2)) }

    var body: some View {
        VStack(spacing: 8) {
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 12) {
                    ForEach(Array(images.enumerated()), id: \.offset) { index, image in
                        VStack(alignment: .leading, spacing: 6) {
                            Button {
                                fullScreen = true
                            } label: {
                                RemoteImage(path: image.path)
                                    .aspectRatio(ratio, contentMode: .fit)
                                    .clipShape(RoundedRectangle(cornerRadius: 8))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(image.label(index, of: images.count))
                            .accessibilityAddTraits(.isImage)
                            if let caption = image.shownCaption {
                                Text(caption).font(.etCaption).foregroundStyle(Color.etTextMuted)
                            }
                        }
                        .containerRelativeFrame(.horizontal)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollIndicators(.hidden)
            .scrollPosition(id: $shown)
            if images.count > 1 {
                HStack(spacing: 6) {
                    ForEach(images.indices, id: \.self) { index in
                        Circle().fill(index == shown ? Color.etPrimary : Color.etBorder)
                            .frame(width: 8, height: 8)
                    }
                }
                .accessibilityHidden(true)
            }
        }
        .fullScreenCover(isPresented: $fullScreen) { FullScreenGallery(images: images, shown: shown ?? 0) }
    }
}

extension PostImage {
    var shownCaption: String? {
        caption.flatMap { $0.trimmingCharacters(in: .whitespaces).isEmpty ? nil : $0 }
    }

    func label(_ index: Int, of count: Int) -> String {
        shownCaption ?? text("gallery_photo_desc", index + 1, count)
    }
}

/// Whole pictures on black.
struct FullScreenGallery: View {
    let images: [PostImage]
    @State var shown: Int
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.black.ignoresSafeArea()
            TabView(selection: $shown) {
                ForEach(Array(images.enumerated()), id: \.offset) { index, image in
                    VStack(spacing: 12) {
                        Spacer(minLength: 44)
                        RemoteImage(path: image.path)
                            .aspectRatio(CGFloat(image.ratio), contentMode: .fit)
                            .accessibilityElement()
                            .accessibilityLabel(image.label(index, of: images.count))
                            .accessibilityAddTraits(.isImage)
                        if let caption = image.shownCaption { Text(caption).foregroundStyle(.white) }
                        Spacer(minLength: 44)
                    }
                    .padding(.horizontal, 16)
                    .tag(index)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: images.count > 1 ? .always : .never))
            Button {
                dismiss()
            } label: {
                Image(systemName: "xmark").font(.body.weight(.semibold)).foregroundStyle(.white)
                    .frame(width: 44, height: 44)
                    .background(.white.opacity(0.2), in: Circle())
            }
            .accessibilityLabel(text("back"))
            .accessibilityIdentifier("close-gallery")
            .padding(12)
        }
        .font(.etBody)
    }
}
