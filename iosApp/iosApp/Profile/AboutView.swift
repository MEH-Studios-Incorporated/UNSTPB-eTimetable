// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI
import UIKit

private let supportEmail = "support@mehstudios.net"

/// The app, its privacy note and terms, FAIMA and Multimedia Entertainment Hub.
struct AboutView: View {
    private var version: String { Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "" }

    /// An email with what we need to know already in it.
    private var report: URL {
        var model = utsname()
        uname(&model)
        let machine = withUnsafeBytes(of: model.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        var link = URLComponents()
        link.scheme = "mailto"
        link.path = supportEmail
        link.queryItems = [
            URLQueryItem(name: "subject", value: text("report_problem_subject", version)),
            URLQueryItem(
                name: "body",
                value: text("report_problem_body", version, UIDevice.current.systemVersion, machine)
            ),
        ]
        return link.url!
    }

    var body: some View {
        MenuPage(title: text("about")) {
            VStack(spacing: 4) {
                Logo(name: "faima_seal").frame(width: 96, height: 96).padding(.bottom, 8)
                    .accessibilityElement()
                    .accessibilityLabel(text("faima_seal"))
                Text(text("app_name")).font(.etTitle)
                Text(text("version", version)).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            .frame(maxWidth: .infinity)
            MenuGroup(title: text("privacy_title")) { note("privacy_text") }
            MenuGroup(title: text("terms_title")) { note("terms_text") }
            MenuGroup {
                Link(destination: report) { MenuLabel(title: text("report_problem"), subtitle: supportEmail) }
                Divider()
                NavigationLink(value: Page.licenses) { MenuLabel(title: text("licenses")) }
                Divider()
                Link(destination: URL(string: "https://faima.upb.ro/")!) {
                    MenuLabel(title: text("faima_site"), value: "faima.upb.ro")
                }
            }
            MenuGroup {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 14) {
                        Logo(name: "meh_mark").frame(width: 34, height: 34).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(text("copyright_owner")).font(.etHeading)
                            Text(text("copyright_rights")).font(.etCaption).foregroundStyle(Color.etTextMuted)
                        }
                    }
                    HStack(spacing: 20) {
                        Link(text("meh_site"), destination: URL(string: "https://mehstudios.net/")!)
                        Link(supportEmail, destination: URL(string: "mailto:\(supportEmail)")!)
                    }
                    .foregroundStyle(Color.etPrimary)
                    .frame(minHeight: 44)
                    Text(text("commissioned")).font(.etCaption).foregroundStyle(Color.etTextMuted)
                }
                .padding(16)
            }
        }
    }

    private func note(_ key: String) -> some View {
        Text(text(key)).foregroundStyle(Color.etTextMuted).padding(16)
    }
}

/// The open source parts of the app, with their licenses.
struct LicensesView: View {
    private static let apache = "Apache-2.0"

    // What the shared framework is built from (shared/build.gradle.kts), and the font. Libraries
    // these bring along are from the same projects, under the same license.
    private static let parts = [
        ("Kotlin", apache), ("kotlinx-atomicfu", apache), ("kotlinx-datetime", apache), ("kotlinx-io", apache),
        ("kotlinx.coroutines", apache), ("kotlinx.serialization", apache), ("Ktor", apache),
        ("Libre Franklin", "LibreFranklin-OFL"), ("SQLDelight", apache), ("SQLiter", apache), ("Stately", apache),
    ]

    var body: some View {
        MenuPage(title: text("licenses")) {
            Text(text("licenses_intro")).foregroundStyle(Color.etTextMuted)
            MenuGroup {
                ForEach(Self.parts, id: \.0) { name, license in
                    if name != Self.parts.first?.0 { Divider() }
                    NavigationLink(value: Page.license(license)) {
                        MenuLabel(
                            title: name,
                            subtitle: license == Self.apache ? "Apache License 2.0" : "SIL Open Font License 1.1"
                        )
                    }
                }
            }
        }
    }
}

struct LicenseView: View {
    let file: String

    var body: some View {
        let source = Bundle.app.url(forResource: file, withExtension: "txt").flatMap {
            try? String(contentsOf: $0, encoding: .utf8)
        }
        ScrollView { Text(source ?? "").font(.system(.caption, design: .monospaced)).padding(16) }
            .navigationTitle(text("licenses"))
    }
}
