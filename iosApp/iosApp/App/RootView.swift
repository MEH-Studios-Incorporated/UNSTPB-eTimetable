// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

/// Picks the screen from the app's state: sign-in, waiting for data, choosing a group, or the app.
struct RootView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var settings: AppSettings
    // kept here, so what was typed survives a change of language
    @StateObject private var signInForm = SignInForm()

    private enum Phase { case loading, signIn, waiting, onboarding, main }

    private var phase: Phase {
        let state = model.state
        if !state.loaded { return .loading }
        if !state.signedIn { return .signIn }
        if state.dataset == nil { return .waiting }
        return state.profile?.enrollment == nil ? .onboarding : .main
    }

    var body: some View {
        ZStack {
            Color.etBackground.ignoresSafeArea()
            Group {
                switch phase {
                case .loading: Color.clear
                case .signIn: SignInView(form: signInForm)
                case .waiting: WaitingView()
                case .onboarding: OnboardingView(dataset: model.state.dataset!, profile: model.state.profile)
                case .main: SignedInView()
                }
            }
            .frame(maxWidth: 600)
            .transition(.opacity)
        }
        .animation(.easeInOut(duration: 0.25), value: phase)
        // text() is not observed, so a new language draws everything again
        .id(settings.language)
        // the server keeps the language for notifications; follow the app's
        .task(id: languageToSend) {
            guard let language = languageToSend, let profile = model.state.profile else { return }
            _ = try? await model.repository.saveProfile(profile: profile.with(language: language))
        }
    }

    private var languageToSend: String? {
        guard model.state.signedIn, let profile = model.state.profile, profile.enrollment != nil,
            profile.language != settings.language
        else { return nil }
        return settings.language
    }
}

/// Signed in, but the timetable has not reached this phone yet.
private struct WaitingView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(text("app_name")).font(.etTitle)
            Text(message)
            Button(text("retry")) { model.refreshSoon() }
                .buttonStyle(EtButtonStyle(kind: .primary))
                .disabled(model.state.syncing)
            Button(text("sign_out")) { Task { try? await model.repository.signOut() } }
                .buttonStyle(EtButtonStyle(kind: .secondary))
        }
        .padding(24)
        .frame(maxHeight: .infinity, alignment: .top)
    }

    private var message: String {
        if model.state.noSemester { return text("no_semester") }
        return text(!model.online || model.state.lastSyncFailed ? "error_no_connection" : "offline_never")
    }
}

/// Stands in for the timetable until that screen exists.
private struct SignedInView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            BrandBar { LanguageToggle() }
            VStack(alignment: .leading, spacing: 4) {
                Text(model.state.profile?.fullName ?? "").font(.etTitle)
                Text(model.state.email ?? "").foregroundStyle(Color.etTextMuted)
                Text(enrollment)
            }
            Button(text("sign_out")) { Task { try? await model.repository.signOut() } }
                .buttonStyle(EtButtonStyle(kind: .secondary))
        }
        .padding(.horizontal, 16)
        .frame(maxHeight: .infinity, alignment: .top)
    }

    private var enrollment: String {
        switch model.state.profile?.enrollment {
        case let national as EnrollmentNational: return national.groupId
        case let erasmus as EnrollmentErasmus: return text("enrolled_erasmus", erasmus.activityIds.count)
        default: return ""
        }
    }
}
