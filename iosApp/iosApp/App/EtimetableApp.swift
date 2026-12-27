// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI

@main
struct EtimetableApp: App {
    @StateObject private var model = AppModel()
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
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { model.refreshSoon() }
        }
    }
}
