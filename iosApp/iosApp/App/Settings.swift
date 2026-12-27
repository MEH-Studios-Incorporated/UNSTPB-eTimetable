// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI
import UIKit

enum AppTheme: String, CaseIterable {
    case system, light, dark

    fileprivate static let key = "theme"

    fileprivate var style: UIUserInterfaceStyle {
        switch self {
        case .system: return .unspecified
        case .light: return .light
        case .dark: return .dark
        }
    }

    var label: String {
        switch self {
        case .system: return text("language_phone")
        case .light: return text("theme_light")
        case .dark: return text("theme_dark")
        }
    }
}

/// The app's settings kept on the phone.
@MainActor
final class AppSettings: ObservableObject {
    @Published private(set) var language = AppLanguage.current

    /// nil follows the phone.
    var pickedLanguage: String? { AppLanguage.picked }
    @Published var theme = AppTheme(rawValue: UserDefaults.standard.string(forKey: AppTheme.key) ?? "") ?? .system {
        didSet {
            UserDefaults.standard.set(theme.rawValue, forKey: AppTheme.key)
            applyTheme()
        }
    }

    var locale: Locale { AppLanguage.locale }

    /// Set on the windows, because `preferredColorScheme` leaves open sheets in the old theme.
    func applyTheme() {
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            scene.windows.forEach { $0.overrideUserInterfaceStyle = theme.style }
        }
    }

    /// nil follows the phone.
    func pickLanguage(_ picked: String?) {
        UserDefaults.standard.set(picked, forKey: AppLanguage.key)
        language = AppLanguage.current
    }
}
