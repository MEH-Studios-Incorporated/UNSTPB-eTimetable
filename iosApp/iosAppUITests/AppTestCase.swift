// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// Runs against the development server and the accounts tools/ios-ui-tests.sh makes on it.
class AppTestCase: XCTestCase {
    let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = false
    }

    /// At the time of the mockups: Wednesday 28 October 2026, 11:36 at the faculty.
    /// The step about notifications is left out unless the test is about it.
    func launch(_ language: String, _ more: String..., askForPush: Bool = false) {
        app.launchArguments =
            ["-language", language, "-now", "2026-10-28T09:36:00Z", "-askedForPush", askForPush ? "NO" : "YES"] + more
        app.launch()
    }

    /// "dark" or "light", for the whole phone; tools/ios-ui-tests.sh sets it, a test cannot.
    func phone(appearance: String) throws {
        let folder = try XCTUnwrap(ProcessInfo.processInfo.environment["PHONE_DIR"], "run tools/ios-ui-tests.sh")
        let file = URL(fileURLWithPath: folder).appendingPathComponent("appearance")
        try Data(appearance.utf8).write(to: file, options: .atomic)
    }

    func shoot(_ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    /// Waits until the screen is mostly dark: the phone changes the appearance a moment later.
    func expectDark(line: UInt = #line) {
        for _ in 0..<10 {
            if brightness(app.screenshot()) < 90 { return }
            sleep(1)
        }
        XCTFail("still light", line: line)
    }

    /// The average of the screen, from 0 (black) to 255.
    private func brightness(_ shot: XCUIScreenshot) -> UInt8 {
        var pixel: UInt8 = 255
        let context = CGContext(
            data: &pixel,
            width: 1,
            height: 1,
            bitsPerComponent: 8,
            bytesPerRow: 1,
            space: CGColorSpaceCreateDeviceGray(),
            bitmapInfo: CGImageAlphaInfo.none.rawValue
        )
        context?.interpolationQuality = .medium
        context?.draw(shot.image.cgImage!, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return pixel
    }

    func type(_ value: String, into field: XCUIElement) {
        field.tap()
        field.typeText(value)
    }

    func signIn(password: String) {
        type(password, into: app.secureTextFields["Parolă"])
        app.buttons["submit"].tap()
    }

    func tab(_ name: String) { app.tabBars.buttons[name].tap() }

    func see(_ label: String, timeout: TimeInterval = 10, line: UInt = #line) {
        XCTAssertTrue(app.staticTexts[label].firstMatch.waitForExistence(timeout: timeout), label, line: line)
    }

    /// The app at the sign-in page, whatever account an earlier test left in the keychain.
    func launchSignedOut() {
        launch("ro")
        var signedIn = app.buttons["account"].firstMatch.waitForExistence(timeout: 5)
        // a test that stopped before choosing a group: that page has no way to sign out
        if !signedIn, app.staticTexts["Cum studiezi la FAIMA?"].exists {
            app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Într-o grupă'")).firstMatch.tap()
            for choice in ["Anul 4", "1541E", "Salvează"] { app.buttons[choice].tap() }
            signedIn = app.buttons["account"].firstMatch.waitForExistence(timeout: 15)
        }
        if signedIn {
            app.buttons["account"].firstMatch.tap()
            scrollAndTap(app.buttons["Deconectează-te"].firstMatch)
        }
        XCTAssertTrue(app.buttons["submit"].waitForExistence(timeout: 20))
    }

    /// Scrolls until the element can be tapped, then taps it.
    func scrollAndTap(_ element: XCUIElement, line: UInt = #line) {
        for _ in 0..<8 where !(element.exists && element.isHittable) { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(element.exists && element.isHittable, "\(element)", line: line)
        element.tap()
    }

    /// iOS may offer to save the password, over the app.
    func dismissPasswordOffer() {
        let notNow = app.buttons["Not Now"]
        if notNow.waitForExistence(timeout: 3) { notNow.tap() }
    }

    /// Signed in as a new student of group 1541E, half A.
    func openAsNewStudent(_ email: String) {
        launchSignedOut()
        type(email, into: app.textFields["Email"])
        signIn(password: "parola-ios-1")
        let national = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Într-o grupă'")).firstMatch
        XCTAssertTrue(national.waitForExistence(timeout: 20))
        dismissPasswordOffer()
        national.tap()
        for choice in ["Anul 4", "1541E", "A", "Salvează"] { app.buttons[choice].tap() }
        see("Miercuri, 28 octombrie", timeout: 15)
    }
}
