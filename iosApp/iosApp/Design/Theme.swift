// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import CoreText
import SwiftUI
import UIKit

// Tokens from docs/design.md. Change them there first.

extension Color {
    static let etBackground = Color(light: 0xFAFAF9, dark: 0x0A0A0A)
    static let etSurface = Color(light: 0xFFFFFF, dark: 0x141414)
    static let etSurfaceAlt = Color(light: 0xF2F2F0, dark: 0x1E1E1E)
    static let etBorder = Color(light: 0xE3E3E0, dark: 0x2A2A2A)
    static let etText = Color(light: 0x292929, dark: 0xEDEDED)
    static let etTextMuted = Color(light: 0x5C5C5A, dark: 0x9A9A9A)
    static let etPrimary = Color(light: 0x1D6FA5, dark: 0x2EBFF6)
    static let etOnPrimary = Color(light: 0xFFFFFF, dark: 0x0A0A0A)
    static let etNow = Color(light: 0xD92A21, dark: 0xF0564C)
    static let etError = etNow
    static let etChange = Color(light: 0xF5C753, dark: 0xF5C753)

    /// Text on `etChange`, in either theme.
    static let etOnChange = Color(light: 0x292929, dark: 0x292929)

    static let etSubjects: [Color] = [
        0x4C6A92, 0x2F7F7A, 0x6F7F2F, 0xB07A1F, 0xA84B3A, 0x7A4C7F, 0x4B4F9E, 0x3F7A4F,
    ].map { Color(light: $0, dark: $0) }

    /// `first` with that share of `second` in it, a share for each theme.
    static func mixed(_ first: Color, _ second: Color, light: CGFloat, dark: CGFloat) -> Color {
        let (first, second) = (UIColor(first), UIColor(second))
        return Color(
            uiColor: UIColor { traits in
                let share = traits.userInterfaceStyle == .dark ? dark : light
                let (a, b) = (first.resolvedColor(with: traits).rgb, second.resolvedColor(with: traits).rgb)
                let mix = { (x: CGFloat, y: CGFloat) in x + (y - x) * share }
                return UIColor(red: mix(a.r, b.r), green: mix(a.g, b.g), blue: mix(a.b, b.b), alpha: 1)
            }
        )
    }

    private init(light: UInt32, dark: UInt32) {
        self.init(uiColor: UIColor { UIColor(rgb: $0.userInterfaceStyle == .dark ? dark : light) })
    }
}

private extension UIColor {
    convenience init(rgb: UInt32) {
        self.init(
            red: CGFloat(rgb >> 16 & 0xFF) / 255,
            green: CGFloat(rgb >> 8 & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: 1
        )
    }

    var rgb: (r: CGFloat, g: CGFloat, b: CGFloat) {
        var (r, g, b): (CGFloat, CGFloat, CGFloat) = (0, 0, 0)
        getRed(&r, green: &g, blue: &b, alpha: nil)
        return (r, g, b)
    }
}

// The sizes grow with the phone's text size setting.
extension Font {
    static let etTitle = Font.custom("LibreFranklin-SemiBold", size: 22, relativeTo: .title2)
    static let etHeading = Font.custom("LibreFranklin-SemiBold", size: 17, relativeTo: .headline)
    static let etBody = Font.custom("LibreFranklin-Regular", size: 15, relativeTo: .body)
    static let etLabel = Font.custom("LibreFranklin-Medium", size: 13, relativeTo: .subheadline)
    static let etCaption = Font.custom("LibreFranklin-Regular", size: 12, relativeTo: .caption)
    /// Times in the timetable: tabular figures, so hours line up.
    static let etTime = Font.custom("LibreFranklin-SemiBold", size: 13, relativeTo: .subheadline).monospacedDigit()
    static let etButton = Font.custom("LibreFranklin-SemiBold", size: 15, relativeTo: .body)
    static let etName = Font.custom("LibreFranklin-Bold", size: 26, relativeTo: .title)
}

/// Registered from code, because the file is in another bundle when xtool builds the app.
func registerFonts() {
    guard let url = Bundle.app.url(forResource: "LibreFranklin", withExtension: "ttf") else { return }
    CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
}
