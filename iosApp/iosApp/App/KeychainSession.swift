// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import Security
import Shared
import UIKit

/// The student's session in the keychain, on this phone only (not in iCloud or backups).
final class KeychainSession: SessionStore, @unchecked Sendable {
    private struct Stored: Codable {
        var token: String?
        var email: String?
        var remember = false
        var pushToken: String?
        var ended: String?
    }

    private let lock = NSLock()
    private let query: [CFString: Any] = [
        kSecClass: kSecClassGenericPassword,
        kSecAttrService: "net.mehstudios.etimetable",
        kSecAttrAccount: "session",
    ]

    @MainActor
    init() {
        // the keychain outlives the app: a session from before it was deleted must not come back.
        // After a restart the settings read as empty until the passcode is entered, so that waits.
        let installed = "session.installed"
        if UIApplication.shared.isProtectedDataAvailable, !UserDefaults.standard.bool(forKey: installed) {
            SecItemDelete(query as CFDictionary)
            UserDefaults.standard.set(true, forKey: installed)
        }
    }

    func token() async throws -> String? { read().token }

    func email() async throws -> String? { read().email }

    func remember() async throws -> KotlinBoolean { KotlinBoolean(bool: read().remember) }

    func save(token: String, email: String, remember: Bool) async throws {
        change {
            $0.token = token
            $0.email = email
            $0.remember = remember
        }
    }

    func pushToken() async throws -> String? { read().pushToken }

    func savePushToken(token: String) async throws { change { $0.pushToken = token } }

    func endedSession() async throws -> String? { read().ended }

    func forgetEndedSession() async throws { change { $0.ended = nil } }

    func clear(ended: String?) async throws { change { $0 = Stored(ended: ended) } }

    private func read() -> Stored { lock.withLock { load() } }

    private func change(_ edit: (inout Stored) -> Void) {
        lock.withLock {
            var stored = load()
            edit(&stored)
            guard let data = try? JSONEncoder().encode(stored) else { return }
            let values: [CFString: Any] = [
                kSecValueData: data,
                // a background refresh reads it while the phone is locked
                kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ]
            var status = SecItemUpdate(query as CFDictionary, values as CFDictionary)
            if status == errSecItemNotFound {
                status = SecItemAdd(query.merging(values) { $1 } as CFDictionary, nil)
            }
            if status != errSecSuccess { NSLog("Saving the session failed: %d", status) }
        }
    }

    private func load() -> Stored {
        var result: CFTypeRef?
        let read = query.merging([kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]) { $1 }
        guard SecItemCopyMatching(read as CFDictionary, &result) == errSecSuccess, let data = result as? Data
        else { return Stored() }
        return (try? JSONDecoder().decode(Stored.self, from: data)) ?? Stored()
    }
}
