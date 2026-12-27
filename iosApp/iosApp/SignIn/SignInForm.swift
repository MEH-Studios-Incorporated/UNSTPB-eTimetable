// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import Foundation
import Shared

/// What the sign-in screen holds: signing in, creating an account and resetting a password.
@MainActor
final class SignInForm: ObservableObject {
    enum Step { case signIn, create, requestCode, enterCode }
    enum Field: Hashable { case firstName, lastName, email, code, phone, password, repeated }

    @Published private(set) var step = Step.signIn
    @Published var firstName = ""
    @Published var lastName = ""
    @Published var email = ""
    @Published var phone = ""
    @Published var code = ""
    @Published var password = ""
    @Published var repeated = ""
    @Published var remember = true
    @Published private(set) var busy = false
    @Published private(set) var error: String?
    @Published private(set) var notice: String?
    /// Set by a tap on the button with empty fields, so the form does not start out red.
    @Published private(set) var showMissing = false

    /// The fields this step asks for, in the form's order.
    var fields: [Field] {
        switch step {
        case .signIn: return [.email, .password]
        case .create: return [.firstName, .lastName, .email, .phone, .password, .repeated]
        case .requestCode: return [.email]
        case .enterCode: return [.email, .code, .password, .repeated]
        }
    }

    func label(_ field: Field) -> String {
        switch field {
        case .firstName: return text("first_name")
        case .lastName: return text("last_name")
        case .email: return text("email")
        case .code: return text("reset_code")
        case .phone: return text("phone")
        case .password: return text(step == .enterCode ? "reset_new_password" : "password")
        case .repeated: return text("password_repeat")
        }
    }

    func isMissing(_ field: Field) -> Bool {
        value(field).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    func go(to next: Step) {
        // a password typed for signing in is not the new one
        if next == .enterCode || step == .enterCode || step == .requestCode {
            password = ""
            repeated = ""
        }
        if next != .enterCode { code = "" }
        step = next
        error = nil
        notice = nil
        showMissing = false
    }

    /// Runs `action` with the button off, so a second tap does nothing.
    func whileBusy(_ action: () async -> Void) async {
        guard !busy else { return }
        busy = true
        await action()
        busy = false
    }

    func submit(_ repository: AppRepository) async {
        guard !busy else { return }
        notice = nil
        error = problem
        guard error == nil else { return }
        await whileBusy {
            // only a cancelled task throws; the repository turns every failure into a result
            guard let result = try? await send(repository) else { return }
            error = result.message
            guard result is ActionResultDone else { return }
            switch step {
            case .requestCode: go(to: .enterCode)
            case .enterCode:
                go(to: .signIn)
                notice = text("reset_success")
            case .signIn, .create:
                // the form outlives the session: the next student must not find it filled in
                clear()
            }
        }
    }

    /// The server checks these too; checking here saves a round trip.
    private var problem: String? {
        let missing = fields.filter(isMissing)
        showMissing = !missing.isEmpty
        if !missing.isEmpty { return text("error_fields_missing", missing.map(label).joined(separator: ", ")) }
        guard step == .create || step == .enterCode else { return nil }
        // Kotlin's length, which the server checks, counts UTF-16 units
        if password.utf16.count < minPasswordLength { return text("error_weak_password", minPasswordLength) }
        if password != repeated { return text("error_passwords_differ") }
        if step == .create, !AccountsKt.isValidPhone(phone: phone) { return text("error_invalid_phone") }
        return nil
    }

    private func send(_ repository: AppRepository) async throws -> ActionResult {
        switch step {
        case .signIn:
            return try await repository.signIn(email: email, password: password, remember: remember)
        case .create:
            let form = SignupRequest(
                email: trimmed(email),
                password: password,
                firstName: trimmed(firstName),
                lastName: trimmed(lastName),
                phone: trimmed(phone)
            )
            return try await repository.signUp(form: form, remember: remember)
        case .requestCode:
            return try await repository.requestPasswordReset(email: email)
        case .enterCode:
            return try await repository.confirmPasswordReset(email: email, code: code, newPassword: password)
        }
    }

    private func clear() {
        firstName = ""
        lastName = ""
        email = ""
        phone = ""
        password = ""
        repeated = ""
        step = .signIn
    }

    private func trimmed(_ value: String) -> String { value.trimmingCharacters(in: .whitespacesAndNewlines) }

    private func value(_ field: Field) -> String {
        switch field {
        case .firstName: return firstName
        case .lastName: return lastName
        case .email: return email
        case .code: return code
        case .phone: return phone
        case .password: return password
        case .repeated: return repeated
        }
    }
}
