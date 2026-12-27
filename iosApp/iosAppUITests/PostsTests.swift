// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// Announcements and events, on the sample posts of the development server.
final class PostsTests: AppTestCase {
    private func openPost() {
        tab("Anunțuri")
        see("Alege data vizitei la fabrică")
        app.staticTexts["Alege data vizitei la fabrică"].firstMatch.tap()
        XCTAssertTrue(app.navigationBars["Anunț"].waitForExistence(timeout: 5))
    }

    func testAnnouncementsAndEvents() {
        openAsNewStudent("ioana.ios@etimetable.test")
        // the posts are dated from today, not from the day of the mockups
        app.terminate()
        app.launchArguments = ["-language", "ro"]
        app.launch()

        tab("Anunțuri")
        see("Fixate")
        see("Orarul semestrului 1 este publicat")
        shoot("announcements")
        type("calitatii", into: app.textFields["Caută anunțuri"])
        XCTAssertTrue(app.staticTexts["Orarul semestrului 1 este publicat"].waitForNonExistence(timeout: 5))
        see("Laboratorul de Managementul calității se mută")
        app.terminate()
        app.launch()

        openPost()
        // the pictures come from the server
        sleep(2)
        shoot("announcement")
        app.buttons["Hala de producție"].firstMatch.tap()
        XCTAssertTrue(app.buttons["close-gallery"].waitForExistence(timeout: 5))
        shoot("gallery")
        app.buttons["close-gallery"].tap()

        scrollAndTap(app.buttons["Joi"].firstMatch)
        scrollAndTap(app.buttons["vote"])
        see("Votul tău a fost înregistrat. Îl poți schimba cât timp sondajul este deschis.")
        shoot("poll")

        // a required answer is asked for; what was typed is still there after a restart
        scrollAndTap(app.buttons["Prânz"].firstMatch)
        scrollAndTap(app.buttons["send-form"])
        see("Completează toate întrebările obligatorii.")
        shoot("form")
        sleep(1)
        app.terminate()
        app.launch()
        openPost()
        let name = app.textFields["Numele pe legitimație"]
        scrollAndTap(name)
        name.typeText("Ioana Pop\n")
        XCTAssertTrue(app.buttons["Prânz"].firstMatch.isSelected)
        scrollAndTap(app.buttons["send-form"])
        see("Răspuns trimis")
        shoot("form-sent")

        tab("Evenimente")
        see("Evenimente")
        let event = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Ziua carierei'")).firstMatch
        XCTAssertTrue(event.waitForExistence(timeout: 5))
        sleep(2)
        shoot("events")
        app.buttons["past-events"].tap()
        let past = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Balul bobocilor'")).firstMatch
        XCTAssertTrue(past.waitForExistence(timeout: 5))
        event.tap()
        see("Aula BN")
        sleep(1)
        shoot("event")

        tab("Anunțuri")
        app.navigationBars.buttons.firstMatch.tap()
        app.buttons["Marchează toate ca citite"].tap()
        let button = app.buttons["Marchează toate ca citite"]
        wait(for: [expectation(for: NSPredicate(format: "isEnabled == false"), evaluatedWith: button)], timeout: 5)
    }
}
