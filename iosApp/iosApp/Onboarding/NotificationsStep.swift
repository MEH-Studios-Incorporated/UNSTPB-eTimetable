// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI
import UserNotifications

/// Says what the notifications are for, before iOS asks: it asks only once.
struct NotificationsStep: View {
    let done: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Spacer()
            Image(systemName: "bell").font(.system(size: 40)).foregroundStyle(Color.etPrimary)
                .accessibilityHidden(true)
            Text(text("push_ask_title")).font(.etName).accessibilityAddTraits(.isHeader)
            Text(text("push_ask_text"))
            Text(text("push_ask_later")).font(.etCaption).foregroundStyle(Color.etTextMuted)
            Spacer()
            Button(text("push_allow")) {
                Task {
                    _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
                    done()
                }
            }
            .buttonStyle(EtButtonStyle(kind: .primary))
            Button(text("push_not_now"), action: done).buttonStyle(EtButtonStyle(kind: .secondary))
        }
        .padding(24)
    }
}
