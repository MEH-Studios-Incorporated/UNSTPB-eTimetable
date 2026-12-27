// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI
import UIKit

struct EtButtonStyle: ButtonStyle {
    enum Kind { case primary, secondary }

    let kind: Kind
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.etButton)
            .frame(maxWidth: .infinity, minHeight: 50)
            .foregroundStyle(kind == .primary ? Color.etOnPrimary : Color.etText)
            .background(kind == .primary ? Color.etPrimary : Color.etSurface, in: RoundedRectangle(cornerRadius: 6))
            .overlay {
                if kind == .secondary { RoundedRectangle(cornerRadius: 6).strokeBorder(Color.etBorder) }
            }
            .opacity(enabled ? (configuration.isPressed ? 0.7 : 1) : 0.5)
            .contentShape(Rectangle())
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
