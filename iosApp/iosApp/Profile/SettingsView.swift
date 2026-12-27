// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI

/// Language, theme and how the timetable looks.
struct SettingsView: View {
    @EnvironmentObject private var settings: AppSettings
    @AppStorage(TimetableLayout.key) private var layout = TimetableLayout.timeline
    @AppStorage(TimetableSpan.key) private var opensOn = TimetableSpan.day

    var body: some View {
        MenuPage(title: text("settings")) {
            MenuGroup(title: text("settings_general")) {
                row(
                    "language",
                    Binding(get: { settings.pickedLanguage }, set: { settings.pickLanguage($0) }),
                    [nil, "ro", "en"]
                ) { $0 == nil ? text("language_phone") : $0 == "ro" ? "Română" : "English" }
                Divider()
                row("theme", $settings.theme, AppTheme.allCases, name: \.label)
            }
            MenuGroup(title: text("timetable_section")) {
                row(
                    "timetable_layout",
                    $layout,
                    TimetableLayout.allCases,
                    hint: text("layout_\(layout.rawValue)_hint"),
                    name: \.label
                )
                Divider()
                row("timetable_opens_on", $opensOn, TimetableSpan.allCases, name: \.label)
            }
        }
    }

    private func row<Value: Hashable>(
        _ title: String,
        _ selection: Binding<Value>,
        _ options: [Value],
        hint: String? = nil,
        name: @escaping (Value) -> String
    ) -> some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(text(title))
                if let hint { Text(hint).font(.etCaption).foregroundStyle(Color.etTextMuted) }
            }
            .accessibilityHidden(true)
            Spacer(minLength: 0)
            Picker(text(title), selection: selection) {
                ForEach(options, id: \.self) { Text(name($0)).tag($0) }
            }
            .pickerStyle(.menu)
            .labelsHidden()
            .fixedSize()
            .accessibilityIdentifier(title)
        }
        .padding(.leading, 16)
        .padding(.trailing, 4)
        .padding(.vertical, 8)
        .frame(minHeight: 52)
    }
}
