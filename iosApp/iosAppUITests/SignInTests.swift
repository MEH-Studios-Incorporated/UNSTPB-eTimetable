// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// Runs against the development server and the account CI makes on it (tools/ios-ui-tests.sh).
final class SignInTests: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(_ language: String, keepSession: Bool = false) {
        app.launchArguments = ["-language", language]
        app.launch()
    }

    private func shoot(_ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    private func type(_ value: String, into field: XCUIElement) {
        field.tap()
        field.typeText(value)
    }

    private func signIn(password: String) {
        type(password, into: app.secureTextFields["Parolă"])
        app.buttons["submit"].tap()
    }

    func testSignInAndGroup() {
        launch("ro")
        XCTAssertTrue(app.buttons["submit"].waitForExistence(timeout: 20))
        shoot("sign-in")

        // empty fields are named, not refused silently
        app.buttons["submit"].tap()
        XCTAssertTrue(app.staticTexts["Completează: Email, Parolă."].waitForExistence(timeout: 5))
        shoot("sign-in-missing")

        type("ana.ios@etimetable.test", into: app.textFields["Email"])
        signIn(password: "gresita-1")
        XCTAssertTrue(app.staticTexts["Email sau parolă greșită."].waitForExistence(timeout: 15))

        app.secureTextFields["Parolă"].tap()
        app.secureTextFields["Parolă"].typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 12))
        signIn(password: "parola-ios-1")

        let national = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Într-o grupă'")).firstMatch
        XCTAssertTrue(national.waitForExistence(timeout: 20))
        // iOS may offer to save the password, over the app
        let notNow = app.buttons["Not Now"]
        if notNow.waitForExistence(timeout: 3) { notNow.tap() }
        shoot("onboarding")

        let erasmus = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Erasmus'")).firstMatch
        erasmus.tap()
        shoot("onboarding-erasmus")

        national.tap()
        app.buttons["Anul 4"].tap()
        app.buttons["1541E"].tap()
        shoot("onboarding-group")
        app.buttons["Salvează"].tap()
        XCTAssertTrue(app.staticTexts["1541E"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["Ana Pop"].exists)
        shoot("signed-in")

        // the session is in the keychain, so the app opens signed in
        app.terminate()
        launch("en")
        XCTAssertTrue(app.staticTexts["1541E"].waitForExistence(timeout: 20))
        app.buttons["Sign out"].tap()
        XCTAssertTrue(app.buttons["submit"].waitForExistence(timeout: 15))
        app.buttons["Create an account"].tap()
        XCTAssertTrue(app.textFields["Phone"].waitForExistence(timeout: 5))
        shoot("create-account")
    }
}
