// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// The pages over the tabs: subjects and professors.
final class PagesTests: AppTestCase {
    private func tap(_ identifier: String) {
        let button = app.buttons[identifier].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 10), identifier)
        // a save in progress disables the buttons
        wait(for: [expectation(for: NSPredicate(format: "isEnabled == true"), evaluatedWith: button)], timeout: 10)
        button.tap()
    }

    func testSubjectsAndProfessors() {
        openAsNewStudent("mihai.ios@etimetable.test")

        tab("Materii")
        see("Marketing")
        shoot("subjects")
        // without diacritics
        type("calitatii", into: app.textFields["Caută materii"])
        XCTAssertTrue(app.staticTexts["Marketing"].waitForNonExistence(timeout: 5))
        app.staticTexts["Managementul calității"].firstMatch.tap()

        // another group's lab, for one visit
        tap("add-calit-l-1542B")
        see("Adaugi laboratorul de vineri, 10:00?")
        shoot("subject-add")
        tap("add-once")
        see("Adăugat pe 30 oct.")
        tap("change-calit-l-1542B")

        // for the semester; then the group's own lab may go, and the added one is the last
        tap("add-calit-l-1542B")
        tap("Tot semestrul")
        see("Adăugat")
        tap("change-calit-l-1541A")
        see("Grupa ta, scoasă")
        see("Ultima rămasă")
        shoot("subject")

        tab("Orar")
        XCTAssertTrue(app.buttons["class-micro-c"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["class-calit-l-1541A"].exists)
        tab("Materii")
        tap("change-calit-l-1541A")
        see("Grupa ta")

        tab("Profesori")
        see("As. dr. Radu Ilie")
        shoot("professors")
        type("microeconomie", into: app.textFields["Caută după profesor, email sau materie"])
        XCTAssertTrue(app.staticTexts["As. dr. Radu Ilie"].waitForNonExistence(timeout: 5))
        app.staticTexts["Conf. dr. Ioana Marinescu"].firstMatch.tap()
        see("Ioana Marinescu")
        shoot("professor")

        // the names in the class sheet open the same pages
        tab("Orar")
        app.buttons["class-micro-c"].firstMatch.tap()
        tap("open-subject")
        XCTAssertTrue(app.navigationBars["Materie"].waitForExistence(timeout: 5))
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.buttons["class-micro-c"].firstMatch.waitForExistence(timeout: 5))
    }
}
