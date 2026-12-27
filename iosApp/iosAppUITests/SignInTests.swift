// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

final class SignInTests: AppTestCase {
    func testSignInAndGroup() throws {
        launchSignedOut()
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
        dismissPasswordOffer()
        shoot("onboarding")

        let erasmus = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Erasmus'")).firstMatch
        erasmus.tap()
        shoot("onboarding-erasmus")

        national.tap()
        app.buttons["Anul 4"].tap()
        app.buttons["1541E"].tap()
        shoot("onboarding-group")
        app.buttons["Salvează"].tap()
        XCTAssertTrue(app.staticTexts["Miercuri, 28 octombrie"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["Săptămâna 5 · impară"].exists)
        try checkTimetable()

        // the session is in the keychain, so the app opens signed in
        app.terminate()
        launch("en")
        XCTAssertTrue(app.staticTexts["Wednesday, 28 October"].waitForExistence(timeout: 20))
        shoot("day-english")
        app.buttons["account"].firstMatch.tap()
        scrollAndTap(app.buttons["Sign out"].firstMatch)
        XCTAssertTrue(app.buttons["submit"].waitForExistence(timeout: 15))
        app.buttons["Create an account"].tap()
        XCTAssertTrue(app.textFields["Phone"].waitForExistence(timeout: 5))
        shoot("create-account")
    }

    private func checkTimetable() throws {
        // between classes: the seminar ended at 11:30, the lab or the project is next
        XCTAssertTrue(app.buttons["class-micro-c"].firstMatch.waitForExistence(timeout: 5))
        shoot("day-timeline")

        // a swipe goes to Thursday, "Azi" comes back
        app.buttons["class-micro-c"].firstMatch.swipeLeft()
        XCTAssertTrue(app.staticTexts["Joi, 29 octombrie"].waitForExistence(timeout: 5))
        app.buttons["Azi"].tap()
        XCTAssertTrue(app.staticTexts["Miercuri, 28 octombrie"].waitForExistence(timeout: 5))

        app.buttons["class-micro-c"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Miercuri, 28 octombrie, 08:00 - 10:00"].waitForExistence(timeout: 5))
        shoot("class-sheet")
        app.swipeUp()
        app.buttons["Semnalează o problemă cu orarul"].tap()
        XCTAssertFalse(app.buttons["Trimite sesizarea"].isEnabled)
        type("Cursul se tine de fapt in sala AN 010.", into: app.descendants(matching: .any)["report-description"])
        shoot("report")
        app.buttons["Trimite sesizarea"].tap()
        XCTAssertTrue(app.buttons["Gata"].waitForExistence(timeout: 15))
        app.buttons["Gata"].tap()

        app.buttons["Săptămână"].tap()
        XCTAssertTrue(app.staticTexts["26 - 30 octombrie"].waitForExistence(timeout: 5))
        shoot("week-timeline")
        app.buttons["Săptămâna următoare"].tap()
        XCTAssertTrue(app.staticTexts["2 - 6 noiembrie"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Săptămâna 6 · pară"].exists)

        for layout in ["list", "table"] {
            for span in ["day", "week"] {
                app.terminate()
                launch("ro", "-timetableLayout", layout, "-timetableOpensOn", span)
                XCTAssertTrue(app.buttons["class-micro-c"].firstMatch.waitForExistence(timeout: 20))
                shoot("\(span)-\(layout)")
            }
        }
        app.terminate()
        try phone(appearance: "dark")
        launch("ro")
        XCTAssertTrue(app.buttons["class-micro-c"].firstMatch.waitForExistence(timeout: 20))
        addTeardownBlock { try? self.phone(appearance: "light") }
        expectDark()
        shoot("day-timeline-dark")

        // the last class, until 18:00, scrolls clear of the tab bar
        app.swipeUp()
        let last = app.buttons["class-mkt-p-1541"].firstMatch
        XCTAssertTrue(last.waitForExistence(timeout: 5))
        sleep(1)
        shoot("day-timeline-end")
        XCTAssertLessThanOrEqual(last.frame.maxY, app.tabBars.firstMatch.frame.minY)
    }
}
