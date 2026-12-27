// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI
import UIKit

struct EtButtonStyle: ButtonStyle {
    enum Kind { case primary, secondary, danger }

    let kind: Kind
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.etButton)
            .frame(maxWidth: .infinity, minHeight: 50)
            .foregroundStyle(kind == .secondary ? Color.etText : Color.etOnPrimary)
            .background(background, in: RoundedRectangle(cornerRadius: 6))
            .overlay {
                if kind == .secondary { RoundedRectangle(cornerRadius: 6).strokeBorder(Color.etBorder) }
            }
            .opacity(enabled ? (configuration.isPressed ? 0.7 : 1) : 0.5)
            .contentShape(Rectangle())
    }

    private var background: Color {
        switch kind {
        case .primary: return .etPrimary
        case .secondary: return .etSurface
        case .danger: return .etError
        }
    }
}

/// A black logo from Resources, white in the dark theme.
struct Logo: View {
    let name: String

    var body: some View {
        if let image = UIImage(named: name, in: .app, compatibleWith: nil) {
            Image(uiImage: image).renderingMode(.template).resizable().scaledToFit()
                .foregroundStyle(Color(uiColor: .label))
        }
    }
}

/// The seal and the app's name at the top of the main screens.
struct BrandBar<Trailing: View>: View {
    @ViewBuilder let trailing: Trailing

    var body: some View {
        HStack(spacing: 10) {
            Logo(name: "faima_seal").frame(width: 36, height: 36).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(text("app_name")).font(.etHeading)
                Text(text("brand_subtitle")).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            .lineLimit(1)
            Spacer()
            trailing
        }
        .padding(.top, 12)
        .padding(.bottom, 4)
    }
}

/// RO and EN, where there is no settings page to open yet.
struct LanguageToggle: View {
    @EnvironmentObject private var settings: AppSettings

    var body: some View {
        Picker(
            text("language"),
            selection: Binding(
                get: { settings.language },
                set: { settings.pickLanguage($0) }
            )
        ) {
            ForEach(AppLanguage.supported, id: \.self) { Text($0.uppercased()).tag($0) }
        }
        .pickerStyle(.segmented)
        .frame(width: 96)
    }
}

/// The quiet Multimedia Entertainment Hub footer.
struct MehFooter: View {
    var body: some View {
        HStack(spacing: 8) {
            Logo(name: "meh_mark").frame(width: 20, height: 20).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(text("copyright_owner")).font(.etLabel)
                Text(text("copyright_rights")).font(.etCaption)
            }
        }
        .foregroundStyle(Color.etTextMuted)
        .accessibilityElement(children: .combine)
    }
}

/// A white box with a border, blue when it is the one picked.
struct Outlined: ViewModifier {
    let selected: Bool

    func body(content: Content) -> some View {
        content
            .background(Color.etSurface, in: RoundedRectangle(cornerRadius: 8))
            .overlay {
                RoundedRectangle(cornerRadius: 8)
                    .strokeBorder(selected ? Color.etPrimary : Color.etBorder, lineWidth: selected ? 2 : 1)
            }
    }
}

struct SearchField: View {
    let prompt: String
    @Binding var query: String

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(Color.etTextMuted).accessibilityHidden(true)
            TextField(prompt, text: $query).autocorrectionDisabled().submitLabel(.search)
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 48)
        .modifier(Outlined(selected: false))
    }
}

/// Says that a row opens a page.
struct Chevron: View {
    var body: some View {
        Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.etTextMuted)
            .accessibilityHidden(true)
    }
}

/// Scrolls up and down, and syncs when pulled.
struct Refreshable<Content: View>: View {
    @ViewBuilder let content: Content
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ScrollView {
            VStack(spacing: 0) { content }.padding(.top, 4)
        }
        .refreshable { await model.refresh() }
    }
}
