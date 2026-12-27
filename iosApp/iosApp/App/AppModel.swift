// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import Network
import Shared

/// The shared Kotlin app as SwiftUI sees it. The logic is in shared/ (AppRepository).
@MainActor
final class AppModel: ObservableObject {
    @Published private(set) var state: AppState
    @Published private(set) var online = true
    @Published private(set) var tooOld = false
    @Published private(set) var passwordResetEnabled: Bool?

    private let app: IosApp
    private let connectivity = Connectivity()
    private var started = false

    var repository: AppRepository { app.repository }
    var serverAddress: String { app.address.current }

    init() {
        let connectivity = connectivity
        app = IosApp(
            builtAddress: Self.builtAddress,
            appVersion: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.0.0",
            session: KeychainSession(),
            isOnline: { KotlinBoolean(bool: connectivity.online) }
        )
        state = app.repository.state.value as! AppState
        app.watchState { [weak self] in self?.state = $0 }
        app.watchTooOld { [weak self] in self?.tooOld = $0.boolValue }
        app.watchPasswordReset { [weak self] in self?.passwordResetEnabled = $0?.boolValue }
        connectivity.start { [weak self] online in
            Task { @MainActor in self?.connectionChanged(online) }
        }
    }

    /// The server from Info.plist; a debug build also takes `-APIBaseURL http://...` when launched.
    private static var builtAddress: String {
        #if DEBUG
            if let given = UserDefaults.standard.string(forKey: "APIBaseURL") { return given }
        #endif
        return Bundle.main.infoDictionary?["APIBaseURL"] as? String ?? "http://127.0.0.1:8080"
    }

    func start() async {
        guard !started else { return }
        try? await repository.load()
        started = true
        await refresh()
    }

    func refresh() async {
        _ = try? await repository.refresh()
    }

    func refreshSoon() {
        guard started, !state.syncing else { return }
        Task { await refresh() }
    }

    /// Whether the server can send reset emails; nil when it did not answer.
    func refreshPasswordReset() async -> Bool? {
        (try? await app.refreshPasswordReset())?.boolValue
    }

    private func connectionChanged(_ now: Bool) {
        let cameBack = now && !online
        online = now
        if cameBack { refreshSoon() }
    }
}

/// Whether the phone has a connection. Kotlin asks from its own threads, so the value is locked.
final class Connectivity: @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let lock = NSLock()
    private var value = true

    var online: Bool { lock.withLock { value } }

    func start(onChange: @escaping @Sendable (Bool) -> Void) {
        monitor.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            let now = path.status == .satisfied
            self.lock.withLock { self.value = now }
            onChange(now)
        }
        monitor.start(queue: DispatchQueue(label: "connectivity"))
    }
}
