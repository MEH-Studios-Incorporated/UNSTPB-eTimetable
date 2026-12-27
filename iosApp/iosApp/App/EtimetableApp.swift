// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import BackgroundTasks
import SwiftUI

@main
struct EtimetableApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @StateObject private var model = AppModel.shared
    @StateObject private var settings = AppSettings()
    @Environment(\.scenePhase) private var scenePhase

    init() {
        registerFonts()
        RemoteImage.makeRoomInCache()
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(settings)
                .environment(\.locale, settings.locale)
                .font(.etBody)
                .foregroundStyle(Color.etText)
                .tint(.etPrimary)
                .task { await model.start() }
        }
        .onChange(of: settings.language) { model.updateWidget() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { model.refreshSoon() }
            if phase == .background { scheduleSync() }
        }
        .backgroundTask(.appRefresh(syncTask)) {
            await scheduleSync()
            await model.syncInBackground()
        }
    }
}

/// Also in Info.plist and xtool-Info.plist.
private let syncTask = "net.mehstudios.etimetable.sync"

/// Keeps the offline copy fresh while the app is closed. iOS decides when, not before 6 hours.
@MainActor
private func scheduleSync() {
    let request = BGAppRefreshTaskRequest(identifier: syncTask)
    request.earliestBeginDate = Date(timeIntervalSinceNow: 6 * 60 * 60)
    // fails where there is no background refresh: the simulator, or turned off by the student
    try? BGTaskScheduler.shared.submit(request)
}
