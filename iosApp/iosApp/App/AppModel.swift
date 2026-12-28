// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import Network
import Shared

/// The shared Kotlin app as SwiftUI sees it. The logic is in shared/ (AppRepository).
@MainActor
final class AppModel: ObservableObject {
    /// One for the app; its delegate needs it too.
    static let shared = AppModel()

    @Published private(set) var state: AppState {
        didSet {
            updateWidget()
            if state.loaded, state.signedIn != followed {
                followed = state.signedIn
                push.follow(signedIn: state.signedIn)
            }
        }
    }
    /// The step before iOS's own question about notifications.
    @Published private(set) var askForPush = false
    /// The post whose notification was tapped, until the main screen opens it.
    @Published var tapped: Page?
    @Published private(set) var online = true
    @Published private(set) var tooOld = false
    @Published private(set) var passwordResetEnabled: Bool?

    private let app: IosApp
    private let connectivity = Connectivity()
    private let push = Push()
    private var followed: Bool?
    private var started = false
    private var keptPictures: Set<String> = []
    private var widget = WidgetWriter()

    var repository: AppRepository { app.repository }
    var serverAddress: String { app.address.current }

    func imageAddress(_ path: String) -> String { ServerAddressStoreKt.imageUrl(path: path) }

    private init() {
        let connectivity = connectivity
        let push = push
        app = IosApp(
            builtAddress: Self.builtAddress,
            appVersion: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.0.0",
            session: KeychainSession(),
            isOnline: { KotlinBoolean(bool: connectivity.online) },
            pushToken: { push.token },
            notifications: push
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
        updateWidget()
        await refresh()
    }

    /// iOS may start the app only for this, without a window, so nothing may be loaded yet.
    func syncInBackground() async {
        if started { await refresh() } else { await start() }
        await keepPictures()
    }

    func refresh() async {
        _ = try? await repository.refresh()
        // pull to refresh does not wait for them
        Task { await keepPictures() }
    }

    /// Downloads the posts' pictures into the phone's cache, so they show without a connection.
    private func keepPictures() async {
        let state = app.repository.state.value as! AppState
        let paths = Set(
            state.announcements.flatMap(\.announcement.images).map(\.path)
                + state.events.flatMap(\.allImages).map(\.path)
        )
        for path in paths.subtracting(keptPictures) {
            guard let url = URL(string: imageAddress(path)),
                let (_, response) = try? await URLSession.shared.data(from: url),
                (response as? HTTPURLResponse)?.statusCode == 200
            else { continue }
            keptPictures.insert(path)
        }
    }

    func refreshSoon() {
        guard started, !state.syncing else { return }
        Task { await refresh() }
    }

    func tokenArrived(_ token: String) {
        push.token = token
        Task {
            try? await repository.registerPush()
            askForPush = await push.shouldAsk()
        }
    }

    func askedForPush() {
        UserDefaults.standard.set(true, forKey: Push.asked)
        askForPush = false
    }

    func updateWidget() {
        // before it is loaded, no timetable does not mean there is none
        guard started else { return }
        widget.update(state)
    }

    /// Whether the server can send reset emails; nil when it did not answer.
    func refreshPasswordReset() async -> Bool? {
        (try? await app.refreshPasswordReset())?.boolValue
    }

    private func connectionChanged(_ now: Bool) {
        let cameBack = now && !online
        online = now
        // also when a sync is running: it started without a connection
        if cameBack, started { Task { await refresh() } }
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
