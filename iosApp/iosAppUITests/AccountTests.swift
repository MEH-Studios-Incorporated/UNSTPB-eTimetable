// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// A new Erasmus student: the account, picks that may not overlap, and the app without its server.
final class AccountTests: AppTestCase {
    private func starting(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", label)).firstMatch
    }

    func testNewErasmusStudent() {
        launchSignedOut()
        app.buttons["Creează un cont"].tap()
        type("Lucia", into: app.textFields["Prenume"])
        type("Rossi", into: app.textFields["Nume"])
        // a new address each time, so the test can run again on the same server
        type("lucia.\(Int(Date().timeIntervalSince1970))@etimetable.test", into: app.textFields["Email"])
        type("0712345678", into: app.textFields["Telefon"])
        type("parola-ios-1", into: app.secureTextFields["Parolă"])
        type("parola-ios-2\n", into: app.secureTextFields["Repetă parola"])
        scrollAndTap(app.buttons["submit"])
        see("Cele două parole nu sunt la fel.")
        shoot("create-account-error")
        let repeated = app.secureTextFields["Repetă parola"]
        type(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 12) + "parola-ios-1\n", into: repeated)
        // the return key has sent the form

        XCTAssertTrue(starting("Erasmus").waitForExistence(timeout: 20))
        dismissPasswordOffer()
        starting("Erasmus").tap()
        starting("Microeconomie").tap()
        starting("Curs · Mi 08:00-10:00").tap()
        see("1 oră aleasă")
        // 09:00 is during the course: the pick is refused and the course named
        starting("Seminar · Mi 09:00-11:00").tap()
        let clash = starting("Seminar · Mi 09:00-11:00")
        XCTAssertTrue(clash.label.contains("Se suprapune cu Microeconomie, Mi 08:00-10:00"), clash.label)
        XCTAssertFalse(clash.isSelected)
        see("1 oră aleasă")
        shoot("erasmus-clash")
        // without the course nothing clashes any more
        starting("Curs · Mi 08:00-10:00").tap()
        see("0 ore alese")
        XCTAssertFalse(clash.label.contains("Se suprapune"), clash.label)
        starting("Curs · Mi 08:00-10:00").tap()
        see("1 oră aleasă")
        app.buttons["Salvează"].tap()
        see("Miercuri, 28 octombrie", timeout: 15)
        XCTAssertTrue(app.buttons["class-micro-c"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["class-contab-s"].exists)

        // nothing answers on this port: what was synced is still there, and a bar says how old it is
        app.terminate()
        launch("ro", "-APIBaseURL", "http://127.0.0.1:9")
        XCTAssertTrue(app.buttons["class-micro-c"].firstMatch.waitForExistence(timeout: 20))
        let bar = NSPredicate(format: "label BEGINSWITH 'Serverul nu răspunde. Datele sunt din'")
        XCTAssertTrue(app.staticTexts.matching(bar).firstMatch.waitForExistence(timeout: 40))
        shoot("server-down")
    }
}
