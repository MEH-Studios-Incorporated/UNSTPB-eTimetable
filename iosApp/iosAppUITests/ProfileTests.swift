// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// The profile, the settings, about, and deleting the account.
final class ProfileTests: AppTestCase {
    private func back() { app.navigationBars.buttons.firstMatch.tap() }

    private func row(_ start: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", start)).firstMatch
    }

    private func pick(_ option: String, in setting: String) {
        app.buttons[setting].firstMatch.tap()
        let choice = app.buttons[option].firstMatch
        XCTAssertTrue(choice.waitForExistence(timeout: 5), option)
        choice.tap()
    }

    func testProfile() {
        openAsNewStudent("vlad.ios@etimetable.test")
        app.buttons["account"].firstMatch.tap()
        XCTAssertTrue(app.navigationBars["Profil"].waitForExistence(timeout: 5))
        shoot("profile")

        // the page starts from the group the student has
        row("Schimbă grupa").tap()
        XCTAssertTrue(app.buttons["1541E"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["1541E"].isSelected)
        XCTAssertTrue(app.buttons["A"].isSelected)
        app.buttons["1542E"].tap()
        shoot("change-group")
        app.buttons["Salvează"].tap()
        XCTAssertTrue(app.navigationBars["Profil"].waitForExistence(timeout: 10))
        XCTAssertTrue(row("Schimbă grupa").label.contains("1542E"), row("Schimbă grupa").label)

        scrollAndTap(row("Setări"))
        XCTAssertTrue(app.navigationBars["Setări"].waitForExistence(timeout: 5))
        shoot("settings")
        pick("Întunecată", in: "theme")
        expectDark()
        shoot("settings-dark")
        pick("Ca telefonul", in: "theme")
        back()

        scrollAndTap(row("Despre aplicație"))
        shoot("about")
        scrollAndTap(row("Licențe open source"))
        shoot("licenses")
        scrollAndTap(row("Libre Franklin"))
        let license = NSPredicate(format: "label CONTAINS 'SIL OPEN FONT LICENSE'")
        XCTAssertTrue(app.staticTexts.matching(license).firstMatch.waitForExistence(timeout: 5))
        back()
        back()
        back()

        scrollAndTap(app.buttons["Șterge contul"].firstMatch)
        see("Ștergi contul?")
        shoot("delete-account")
        scrollAndTap(app.buttons["confirm-delete"])
        XCTAssertTrue(app.buttons["submit"].waitForExistence(timeout: 20))
        type("vlad.ios@etimetable.test", into: app.textFields["Email"])
        signIn(password: "parola-ios-1")
        see("Email sau parolă greșită.", timeout: 15)
    }

    func testLanguageKeepsThePage() {
        openAsNewStudent("dana.ios@etimetable.test")
        // without -language, which would win over what is picked; the simulator is in English
        app.terminate()
        app.launchArguments = ["-askedForPush", "YES"]
        app.launch()
        XCTAssertTrue(app.buttons["account"].firstMatch.waitForExistence(timeout: 20))
        app.buttons["account"].firstMatch.tap()
        scrollAndTap(row("Settings"))
        pick("Română", in: "language")
        XCTAssertTrue(app.navigationBars["Setări"].waitForExistence(timeout: 5))
        shoot("settings-language")
        pick("Ca telefonul", in: "language")
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
    }
}
