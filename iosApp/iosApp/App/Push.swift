// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import UIKit
import UserNotifications

/// Apple's push service: the phone's token, the permission and the notifications already shown.
/// Tokens need the push entitlement, which xtool's builds do not have; those get no push.
final class Push: PostedNotifications, @unchecked Sendable {
    static let asked = "askedForPush"

    private let lock = NSLock()
    private var value: String?

    /// Kotlin asks from its own threads, so it is locked.
    var token: String? {
        get { lock.withLock { value } }
        set { lock.withLock { value = newValue } }
    }

    /// Registered only while signed in: iOS shows what arrives by itself, also to a phone that signed
    /// out without a connection and that the server does not know about yet.
    @MainActor
    func follow(signedIn: Bool) {
        guard signedIn else {
            token = nil
            UIApplication.shared.unregisterForRemoteNotifications()
            return
        }
        #if DEBUG
            // UI tests: Apple gives a simulator on a build machine no token
            if let given = UserDefaults.standard.string(forKey: "fakePushToken") {
                AppModel.shared.tokenArrived(given)
                return
            }
        #endif
        UIApplication.shared.registerForRemoteNotifications()
    }

    /// Whether to show the step before iOS's own question: once, and only when push can reach the phone.
    func shouldAsk() async -> Bool {
        guard token != nil, !UserDefaults.standard.bool(forKey: Self.asked) else { return false }
        return await UNUserNotificationCenter.current().notificationSettings().authorizationStatus == .notDetermined
    }

    // the server names an announcement's notification after its id (`ApnsSender`)
    func cancel(id: String) {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [id])
    }

    func cancelAll() {
        UNUserNotificationCenter.current().removeAllDeliveredNotifications()
    }
}

/// What iOS tells only the app's delegate.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken token: Data) {
        AppModel.shared.tokenArrived(token.map { String(format: "%02x", $0) }.joined())
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        NSLog("%@", "No push token: \(error)")
    }

    /// The post is then on the phone when the notification is tapped, even offline.
    func application(
        _ application: UIApplication,
        didReceiveRemoteNotification userInfo: [AnyHashable: Any]
    ) async -> UIBackgroundFetchResult {
        await AppModel.shared.syncInBackground()
        return .newData
    }

    /// Shown over the open app too.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions { [.banner, .list, .sound] }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        let data = response.notification.request.content.userInfo
        guard let id = data[PushFields.shared.ID] as? String else { return }
        let isEvent = data[PushFields.shared.KIND] as? String == PushFields.shared.KIND_EVENT
        await MainActor.run { AppModel.shared.tapped = isEvent ? .event(id) : .announcement(id) }
    }
}
