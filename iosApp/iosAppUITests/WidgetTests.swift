// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// When the widget changes and what it then shows, without the app.
final class WidgetMomentTests: XCTestCase {
    private func at(_ day: Int, _ hour: Int, _ minute: Int = 0) -> Date {
        facultyCalendar.date(from: DateComponents(year: 2026, month: 10, day: day, hour: hour, minute: minute))!
    }

    private func lesson(_ day: Int, _ from: Int, _ to: Int) -> TimetableSnapshot.Class {
        TimetableSnapshot.Class(
            start: at(day, from),
            end: at(day, to),
            startTime: "\(from):00",
            endTime: "\(to):00",
            subject: "Marketing",
            type: "Curs",
            room: nil,
            color: 0
        )
    }

    /// Friday 23 October 2026 with two classes, a free weekend in which the clocks change, and Monday.
    private var snapshot: TimetableSnapshot {
        let classes = [23: [lesson(23, 10, 12), lesson(23, 14, 16)], 26: [lesson(26, 8, 10)]]
        let days = (23...27).map { day in
            TimetableSnapshot.Day(date: at(day, 0), week: day < 26 ? "4" : "5", classes: classes[day] ?? [])
        }
        return TimetableSnapshot(language: "ro", days: days, shift: 0)
    }

    func testTheDay() {
        let early = WidgetMoment(snapshot, at: at(23, 8))
        XCTAssertEqual(early.focus?.startTime, "10:00")
        XCTAssertNil(early.minutesToNext)
        XCTAssertEqual(WidgetMoment(snapshot, at: at(23, 9, 35)).minutesToNext, 25)

        let during = WidgetMoment(snapshot, at: at(23, 10))
        XCTAssertTrue(during.isNow)
        XCTAssertEqual(during.today.count, 2)

        let between = WidgetMoment(snapshot, at: at(23, 12))
        XCTAssertFalse(between.isNow)
        XCTAssertEqual(between.focus?.startTime, "14:00")
        XCTAssertEqual(between.today.count, 1)
    }

    func testEveningAndWeekend() {
        let evening = WidgetMoment(snapshot, at: at(23, 16))
        XCTAssertTrue(evening.today.isEmpty)
        XCTAssertEqual(evening.focus?.startTime, "8:00")
        XCTAssertEqual(evening.nextDay?.date, at(26, 0))
        XCTAssertEqual(evening.week, "4")
        // on the weekend, the week that comes
        XCTAssertEqual(WidgetMoment(snapshot, at: at(24, 12)).week, "5")
        XCTAssertNil(WidgetMoment(snapshot, at: at(27, 12)).focus)
    }

    func testChanges() {
        let changes = snapshot.changes(after: at(23, 9, 30))
        XCTAssertEqual(Array(changes.prefix(3)), [at(23, 9, 35), at(23, 9, 40), at(23, 9, 45)])
        for moment in [at(23, 10), at(23, 12), at(23, 14), at(23, 16), at(24, 0)] {
            XCTAssertTrue(changes.contains(moment), "\(moment)")
        }
        XCTAssertEqual(changes, changes.sorted())
        XCTAssertTrue(changes.allSatisfy { $0 > at(23, 9, 30) && $0 <= at(24, 9, 30) })
    }
}

/// The widget on the simulator's home screen.
final class WidgetTests: AppTestCase {
    func testWidget() {
        openAsNewStudent("radu.ios@etimetable.test")
        XCUIDevice.shared.press(.home)
        let home = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        sleep(2)
        home.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)).press(forDuration: 3)
        // iOS 18 has "Add Widget" in the Edit menu, iOS 17 a plus button
        let edit = home.buttons["Edit"].firstMatch
        if edit.waitForExistence(timeout: 5) { edit.tap() }
        let add = home.buttons["Add Widget"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 5), home.debugDescription)
        add.tap()
        let search = home.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10), home.debugDescription)
        search.tap()
        search.typeText("eTimetable")
        let found = home.collectionViews.cells.matching(NSPredicate(format: "label CONTAINS 'eTimetable'")).firstMatch
        XCTAssertTrue(found.waitForExistence(timeout: 10), home.debugDescription)
        found.tap()
        sleep(3)
        for size in ["small", "medium", "large"] {
            shoot("widget-\(size)")
            if size != "large" { home.swipeLeft() }
            sleep(1)
        }
        home.buttons.matching(NSPredicate(format: "label CONTAINS 'Add Widget'")).firstMatch.tap()
        sleep(3)
        shoot("widget-home")
        // the class at 11:36, or the one after it: it has a room and a time, not "choose your group"
        XCTAssertFalse(home.staticTexts["Deschide eTimetable și alege-ți grupa."].exists)
    }
}
