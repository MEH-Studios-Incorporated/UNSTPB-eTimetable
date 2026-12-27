// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// The student, their group, the app's settings and the account.
struct ProfileView: View {
    let dataset: Dataset
    let profile: Profile
    @EnvironmentObject private var model: AppModel
    @State private var deleting = false

    var body: some View {
        MenuPage(title: text("profile")) {
            header
            MenuGroup(title: text("menu_studies")) {
                NavigationLink(value: Page.enrollment) {
                    MenuLabel(title: text("change_enrollment"), value: enrollment)
                }
                Divider()
                Button {
                    model.refreshSoon()
                } label: {
                    MenuLabel(title: text("sync_now"), subtitle: lastSync, chevron: false)
                }
                .disabled(model.state.syncing)
            }
            MenuGroup(title: text("menu_app")) {
                NavigationLink(value: Page.settings) {
                    MenuLabel(title: text("settings"), subtitle: text("settings_hint"))
                }
                Divider()
                NavigationLink(value: Page.about) { MenuLabel(title: text("about")) }
            }
            MenuGroup {
                Button {
                    Task { try? await model.repository.signOut() }
                } label: {
                    MenuLabel(title: text("sign_out"), danger: true, chevron: false)
                }
                Divider()
                Button {
                    deleting = true
                } label: {
                    MenuLabel(title: text("delete_account"), danger: true, chevron: false)
                }
            }
        }
        .sheet(isPresented: $deleting) { DeleteAccountSheet() }
    }

    private var header: some View {
        HStack(spacing: 14) {
            Text(profile.initials(orFrom: model.state.email)).font(.etHeading)
                .frame(width: 56, height: 56)
                .background(Color.etSurfaceAlt, in: Circle())
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(profile.fullName).font(.etTitle)
                ForEach([model.state.email ?? "", profile.phone].filter { !$0.isEmpty }, id: \.self) {
                    Text($0).foregroundStyle(Color.etTextMuted)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var enrollment: String? {
        switch profile.enrollment {
        case let national as EnrollmentNational:
            let group = dataset.groupsById[national.groupId]?.code ?? national.groupId
            let half = national.halfGroupId.flatMap { dataset.halfGroupsById[$0] }
            return half.map { "\(group)/\($0.suffix)" } ?? group
        case let erasmus as EnrollmentErasmus: return text("enrolled_erasmus", erasmus.activityIds.count)
        default: return nil
        }
    }

    private var lastSync: String {
        if model.state.profileUnsent { return text("unsent_changes") }
        guard let checked = model.state.checkedAt else { return text("never_synced") }
        let at = facultyTime(at: checked.date)
        return text("last_sync", "\(at.date.longLabel(capitalized: false)), \(at.hourAndMinute)")
    }
}

/// Asks once more; while the server is asked the sheet cannot be closed.
private struct DeleteAccountSheet: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var working = false
    @State private var error: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(text("delete_account_title")).font(.etTitle).accessibilityAddTraits(.isHeader)
                Text(text("delete_account_text"))
                if let error { Text(error).foregroundStyle(Color.etError) }
                HStack(spacing: 12) {
                    Button(text("cancel")) { dismiss() }.buttonStyle(EtButtonStyle(kind: .secondary))
                    Button(action: delete) {
                        if working { ProgressView() } else { Text(text("delete_account_confirm")) }
                    }
                    .buttonStyle(EtButtonStyle(kind: .danger))
                    .accessibilityIdentifier("confirm-delete")
                }
                .disabled(working)
            }
            .padding(24)
        }
        .font(.etBody)
        .foregroundStyle(Color.etText)
        .background(Color.etSurface)
        .presentationDetents([.medium, .large])
        .interactiveDismissDisabled(working)
    }

    private func delete() {
        working = true
        Task {
            // when it works the app goes to the sign-in page, and this sheet with it
            let result = try? await model.repository.deleteAccount()
            let refused = (result as? ActionResultRefused)?.code
            error = refused == ErrorCodes.shared.UNAUTHORIZED ? text("delete_account_sign_in") : result?.message
            working = false
        }
    }
}
