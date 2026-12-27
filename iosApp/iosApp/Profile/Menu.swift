// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI

/// Rows in one white box, with a heading over them.
struct MenuGroup<Content: View>: View {
    var title: String?
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let title {
                Text(title).font(.etLabel).foregroundStyle(Color.etTextMuted).accessibilityAddTraits(.isHeader)
            }
            VStack(alignment: .leading, spacing: 0) { content }
                .frame(maxWidth: .infinity, alignment: .leading)
                .modifier(Outlined(selected: false))
        }
    }
}

/// A row's label: what it is, a line about it, its value and what a tap does.
struct MenuLabel: View {
    let title: String
    var subtitle: String?
    var value: String?
    var danger = false
    var chevron = true

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundStyle(danger ? Color.etError : Color.etText)
                if let subtitle { Text(subtitle).font(.etCaption).foregroundStyle(Color.etTextMuted) }
            }
            .multilineTextAlignment(.leading)
            Spacer(minLength: 0)
            if let value { Text(value).foregroundStyle(Color.etTextMuted).multilineTextAlignment(.trailing) }
            if chevron { Chevron() }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .frame(minHeight: 52)
        .contentShape(Rectangle())
    }
}

/// A page made of menu groups.
struct MenuPage<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) { content }.buttonStyle(.plain).padding(16)
        }
        .navigationTitle(title)
    }
}
