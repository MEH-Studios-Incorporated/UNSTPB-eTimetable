// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import SwiftUI

extension Bundle {
    /// Where the app's own files are: SwiftPM (xtool) puts them in a bundle of their own.
    static var app: Bundle {
        #if SWIFT_PACKAGE
            return .module
        #else
            return .main
        #endif
    }
}

/// "ro" or "en": the language picked in the app, else the phone's.
enum AppLanguage {
    static let supported = ["ro", "en"]
    fileprivate static let key = "language"

    static var picked: String? { UserDefaults.standard.string(forKey: key) }

    static var current: String {
        picked ?? (Locale.preferredLanguages.first?.hasPrefix("ro") == true ? "ro" : "en")
    }

    static var locale: Locale { Locale(identifier: current == "ro" ? "ro_RO" : "en_GB") }

    fileprivate static let bundles: [String: Bundle] = Dictionary(
        uniqueKeysWithValues: supported.compactMap { code in
            Bundle.app.path(forResource: code, ofType: "lproj").flatMap(Bundle.init(path:)).map { (code, $0) }
        }
    )
}

/// The app's settings kept on the phone.
@MainActor
final class AppSettings: ObservableObject {
    @Published private(set) var language = AppLanguage.current

    var locale: Locale { AppLanguage.locale }

    /// nil follows the phone.
    func pickLanguage(_ picked: String?) {
        UserDefaults.standard.set(picked, forKey: AppLanguage.key)
        language = AppLanguage.current
    }
}

/// A text in the app's language, from Resources (written by tools/ios-strings.py).
func text(_ key: String, _ arguments: CVarArg...) -> String {
    let format = AppLanguage.bundles[AppLanguage.current]?.localizedString(forKey: key, value: nil, table: nil) ?? key
    return arguments.isEmpty ? format : String(format: format, locale: AppLanguage.locale, arguments: arguments)
}
