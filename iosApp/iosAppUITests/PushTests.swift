// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import XCTest

/// The permission, and a notification tapped from outside the app. tools/ios-ui-tests.sh delivers it.
final class PushTests: AppTestCase {
    func testNotification() throws {
        let folder = try XCTUnwrap(ProcessInfo.processInfo.environment["PHONE_DIR"], "run tools/ios-ui-tests.sh")
        openAsNewStudent("elena.ios@etimetable.test")
        let home = XCUIApplication(bundleIdentifier: "com.apple.springboard")

        app.terminate()
        launch("ro", "-fakePushToken", String(repeating: "0a", count: 32), askForPush: true)
        see("Primește anunțurile facultății", timeout: 20)
        shoot("push-step")
        app.buttons["Permite notificările"].tap()
        let allow = home.buttons["Allow"].firstMatch
        XCTAssertTrue(allow.waitForExistence(timeout: 10))
        allow.tap()
        see("Miercuri, 28 octombrie")

        let title = "Laboratorul de Managementul calității se mută"
        XCUIDevice.shared.press(.home)
        try deliver(title, id: id(of: title), in: folder)
        let banner = banner(title, on: home)
        XCTAssertTrue(banner.waitForExistence(timeout: 20))
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = "push-banner"
        shot.lifetime = .keepAlways
        add(shot)
        banner.tap()
        XCTAssertTrue(app.navigationBars["Anunț"].waitForExistence(timeout: 15))
        see(title)
        shoot("push-opened")
        // Back goes to the list of announcements
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.tabBars.buttons["Anunțuri"].isSelected)

        // one the faculty has deleted since: the list, not an empty page
        tab("Orar")
        XCUIDevice.shared.press(.home)
        try deliver("Anunț șters", id: "deleted", in: folder)
        let deleted = self.banner("Anunț șters", on: home)
        XCTAssertTrue(deleted.waitForExistence(timeout: 20))
        deleted.tap()
        see("Fixate", timeout: 15)
        XCTAssertFalse(app.navigationBars["Anunț"].exists)
        shoot("push-deleted")
    }

    private func banner(_ title: String, on home: XCUIApplication) -> XCUIElement {
        home.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", title)).firstMatch
    }

    private func id(of title: String) throws -> String {
        let list = try Data(contentsOf: URL(string: "http://127.0.0.1:8080/api/v1/announcements")!)
        return try XCTUnwrap(Self.id(of: title, in: JSONSerialization.jsonObject(with: list)))
    }

    /// What the server sends (`ApnsSender`).
    private func deliver(_ title: String, id: String, in folder: String) throws {
        let message: [String: Any] = [
            "aps": ["alert": ["title": title, "body": "Începând cu 4 noiembrie."], "content-available": 1],
            "kind": "announcement",
            "id": id,
        ]
        try JSONSerialization.data(withJSONObject: message)
            .write(to: URL(fileURLWithPath: folder).appendingPathComponent("push.apns"), options: .atomic)
    }

    private static func id(of title: String, in json: Any) -> String? {
        if let list = json as? [Any] { return list.lazy.compactMap { id(of: title, in: $0) }.first }
        guard let object = json as? [String: Any] else { return nil }
        if object["title"] as? String == title { return object["id"] as? String }
        return object.values.lazy.compactMap { id(of: title, in: $0) }.first
    }
}
