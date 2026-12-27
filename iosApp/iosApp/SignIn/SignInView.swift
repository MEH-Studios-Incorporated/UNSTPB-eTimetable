// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Shared
import SwiftUI

struct SignInView: View {
    @EnvironmentObject private var model: AppModel
    @ObservedObject var form: SignInForm
    @FocusState private var focused: SignInForm.Field?
    @State private var resetProblem: String?

    var body: some View {
        GeometryReader { screen in
            ScrollView {
                VStack(spacing: 0) {
                    LanguageToggle().frame(maxWidth: .infinity, alignment: .trailing).padding(.top, 8)
                    header
                    fields.padding(.top, 28)
                    Spacer(minLength: 32)
                    MehFooter().padding(.vertical, 20)
                }
                .padding(.horizontal, 24)
                .frame(minHeight: screen.size.height)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .animation(.easeInOut(duration: 0.15), value: form.step)
        .task { _ = await model.refreshPasswordReset() }
        .alert(
            text("password_reset_unavailable_title"),
            isPresented: Binding(
                get: { resetProblem != nil },
                set: { if !$0 { resetProblem = nil } }
            )
        ) {
            Button(text("ok")) {}
        } message: {
            Text(resetProblem ?? "")
        }
    }

    private var header: some View {
        VStack(spacing: 0) {
            Logo(name: "faima_seal")
                .frame(width: form.step == .create ? 112 : 168)
                .accessibilityLabel(text("faima_seal"))
                .padding(.top, form.step == .create ? 4 : 16)
            Text(text("app_name")).font(.etName).padding(.top, 14).accessibilityAddTraits(.isHeader)
            Text(text("tagline")).foregroundStyle(Color.etTextMuted).multilineTextAlignment(.center)
        }
    }

    private var fields: some View {
        VStack(alignment: .leading, spacing: 14) {
            if form.step == .requestCode || form.step == .enterCode {
                Text(text("reset_password_title")).font(.etHeading)
            }
            if form.step == .enterCode {
                Text(text("reset_code_sent")).font(.etCaption).foregroundStyle(Color.etTextMuted)
            }
            if form.step == .create {
                HStack(alignment: .bottom, spacing: 12) {
                    field(.firstName, $form.firstName)
                    field(.lastName, $form.lastName)
                }
            }
            field(.email, $form.email)
            if form.step == .enterCode { field(.code, $form.code) }
            if form.step == .create { field(.phone, $form.phone) }
            if form.step != .requestCode { field(.password, $form.password) }
            if form.step == .create || form.step == .enterCode { field(.repeated, $form.repeated) }
            if form.step == .signIn || form.step == .create {
                Toggle(text("remember_me"), isOn: $form.remember).frame(minHeight: 44)
            }
            if let notice = form.notice {
                Text(notice).font(.etLabel).foregroundStyle(Color.etPrimary)
            }
            if let error = form.error {
                Text(error).font(.etLabel).foregroundStyle(Color.etError).accessibilityIdentifier("error")
            }
            buttons
        }
        .onChange(of: form.code) { _, typed in
            let digits = String(typed.filter(\.isNumber).prefix(6))
            if digits != typed { form.code = digits }
        }
        .onChange(of: form.error) { _, error in
            if let error { UIAccessibility.post(notification: .announcement, argument: error) }
        }
    }

    @ViewBuilder private var buttons: some View {
        Button(submitLabel, action: submit)
            .buttonStyle(EtButtonStyle(kind: .primary))
            .disabled(form.busy)
            .accessibilityIdentifier("submit")
        switch form.step {
        case .signIn:
            Button(text("create_account")) { form.go(to: .create) }
                .buttonStyle(EtButtonStyle(kind: .secondary))
                .disabled(form.busy)
            Button(text("forgot_password"), action: forgotPassword)
                .font(.etLabel)
                .frame(maxWidth: .infinity, minHeight: 44)
                .disabled(form.busy)
        case .create:
            Button(text("have_account")) { form.go(to: .signIn) }
                .buttonStyle(EtButtonStyle(kind: .secondary))
                .disabled(form.busy)
        case .requestCode, .enterCode:
            Button(text("back_to_sign_in")) { form.go(to: .signIn) }
                .buttonStyle(EtButtonStyle(kind: .secondary))
                .disabled(form.busy)
        }
    }

    private var submitLabel: String {
        switch form.step {
        case .signIn: return text("sign_in")
        case .create: return text("create_account")
        case .requestCode: return text("reset_send_code")
        case .enterCode: return text("reset_confirm_button")
        }
    }

    private func field(_ field: SignInForm.Field, _ value: Binding<String>) -> some View {
        LabeledField(
            label: form.label(field),
            value: value,
            isSecret: field == .password || field == .repeated,
            isError: form.showMissing && form.isMissing(field)
        )
        .focused($focused, equals: field)
        .submitLabel(field == form.fields.last ? .go : .next)
        .onSubmit {
            let fields = form.fields
            if let index = fields.firstIndex(of: field), index + 1 < fields.count {
                focused = fields[index + 1]
            } else {
                submit()
            }
        }
        .textContentType(contentType(field))
        .keyboardType(keyboard(field))
        .textInputAutocapitalization(field == .firstName || field == .lastName ? .words : .never)
        .autocorrectionDisabled()
    }

    private func contentType(_ field: SignInForm.Field) -> UITextContentType {
        switch field {
        case .firstName: return .givenName
        case .lastName: return .familyName
        case .email: return .username
        case .code: return .oneTimeCode
        case .phone: return .telephoneNumber
        case .password, .repeated: return form.step == .signIn ? .password : .newPassword
        }
    }

    private func keyboard(_ field: SignInForm.Field) -> UIKeyboardType {
        switch field {
        case .email: return .emailAddress
        case .code: return .numberPad
        case .phone: return .phonePad
        default: return .default
        }
    }

    private func submit() {
        focused = nil
        Task { await form.submit(model.repository) }
    }

    private func forgotPassword() {
        Task {
            await form.whileBusy {
                var enabled = model.passwordResetEnabled
                if enabled == nil { enabled = await model.refreshPasswordReset() }
                switch enabled {
                case true?: form.go(to: .requestCode)
                case false?: resetProblem = text("password_reset_unavailable_hint")
                case nil: resetProblem = text("password_reset_unknown_hint")
                }
            }
        }
    }
}

/// A text field with its name above it; a secret one has its own show and hide button.
private struct LabeledField: View {
    let label: String
    @Binding var value: String
    let isSecret: Bool
    let isError: Bool
    @State private var revealed = false

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.etLabel).accessibilityHidden(true)
            HStack(spacing: 0) {
                Group {
                    if isSecret && !revealed {
                        SecureField("", text: $value)
                    } else {
                        TextField("", text: $value)
                    }
                }
                .accessibilityLabel(label)
                .padding(.leading, 14)
                .frame(minHeight: 48)
                if isSecret {
                    Button {
                        revealed.toggle()
                    } label: {
                        Image(systemName: revealed ? "eye.slash" : "eye")
                            .foregroundStyle(Color.etTextMuted)
                            .frame(width: 48, height: 48)
                    }
                    .accessibilityLabel(text(revealed ? "hide_password" : "show_password"))
                }
            }
            .background(Color.etSurface, in: RoundedRectangle(cornerRadius: 6))
            .overlay {
                RoundedRectangle(cornerRadius: 6)
                    .strokeBorder(isError ? Color.etError : Color.etBorder, lineWidth: isError ? 2 : 1)
            }
        }
    }

}
