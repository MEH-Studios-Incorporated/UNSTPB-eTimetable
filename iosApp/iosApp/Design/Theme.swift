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
    /// The file names only its thinnest weight; iOS makes up the other names
    /// ("LibreFranklin-Thin_SemiBold"), so they are looked up by their ending.
    private static func libreFranklin(_ weight: String, _ size: CGFloat, _ style: TextStyle) -> Font {
        let names = UIFont.fontNames(forFamilyName: "Libre Franklin")
        let name = names.first { $0.hasSuffix("-\(weight)") || $0.hasSuffix("_\(weight)") }
        assert(name != nil, "no Libre Franklin \(weight) among \(names)")
        return .custom(name ?? "", size: size, relativeTo: style)
    }

    static let etTitle = libreFranklin("SemiBold", 22, .title2)
    static let etHeading = libreFranklin("SemiBold", 17, .headline)
    static let etBody = libreFranklin("Regular", 15, .body)
    static let etLabel = libreFranklin("Medium", 13, .subheadline)
    static let etCaption = libreFranklin("Regular", 12, .caption)
    /// Times in the timetable; `TimeText` lines them up.
    static let etTime = libreFranklin("SemiBold", 13, .subheadline)
    static let etButton = libreFranklin("SemiBold", 15, .body)
    static let etName = libreFranklin("Bold", 26, .title)
}

/// "08:00", as wide as any other time. Libre Franklin has no tabular figures (its 0 is half as wide
/// again as its 1), so `monospacedDigit()` does nothing; 0 is its widest digit.
struct TimeText: View {
    let time: String

    init(_ time: String) { self.time = time }

    var body: some View {
        Text(String(time.map { $0.isNumber ? "0" : $0 })).hidden()
            .overlay(alignment: .leading) { Text(time).fixedSize() }
            .accessibilityElement()
            .accessibilityLabel(time)
    }
}

/// Registered from code, because the file is in another bundle when xtool builds the app.
func registerFonts() {
    guard let url = Bundle.app.url(forResource: "LibreFranklin", withExtension: "ttf") else { return }
    CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
}
