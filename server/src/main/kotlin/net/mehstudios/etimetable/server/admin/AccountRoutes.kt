// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.userAgent
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.server.Services
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant

/** Sign-in, the signed-in person's own account, the other accounts and the log. */
internal fun Route.accountRoutes(services: Services) {
    loginRoutes(services)
    ownAccountRoutes(services)
    adminListRoutes(services)
    auditRoutes(services)
}

internal fun RoutingContext.client() =
    Client(formatIpAddress(call.request.origin.remoteAddress), call.request.userAgent())

/**
 * Formats an IP address for display and storage: turns IPv4-mapped IPv6 addresses into IPv4 and
 * compresses IPv6 zeros according to RFC 5952 (for example `0:0:0:0:0:0:0:1` into `::1`).
 */
internal fun formatIpAddress(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val noBrackets = trimmed.removePrefix("[").substringBefore("]")
    val zoneIndex = noBrackets.indexOf('%')
    val addrPart = if (zoneIndex >= 0) noBrackets.take(zoneIndex) else noBrackets
    val zone = if (zoneIndex >= 0) noBrackets.substring(zoneIndex) else ""
    if (!addrPart.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
        return trimmed
    }
    if (':' !in addrPart && '.' !in addrPart) return trimmed
    val parsed = runCatching { java.net.InetAddress.getByName(addrPart) }.getOrNull() ?: return trimmed
    val bytes = parsed.address
    if (bytes.size == 4) {
        return bytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
    }
    if (bytes.size != 16) return trimmed
    val hextets = IntArray(8) { i -> ((bytes[i * 2].toInt() and 0xFF) shl 8) or (bytes[i * 2 + 1].toInt() and 0xFF) }
    var bestStart = -1
    var bestLen = 0
    var curStart = -1
    var curLen = 0
    for (i in 0..7) {
        if (hextets[i] == 0) {
            if (curStart < 0) curStart = i
            curLen++
            if (curLen > bestLen) {
                bestStart = curStart
                bestLen = curLen
            }
        } else {
            curStart = -1
            curLen = 0
        }
    }
    if (bestLen < 2) bestStart = -1
    val sb = StringBuilder()
    var i = 0
    while (i < 8) {
        if (i == bestStart) {
            sb.append("::")
            i += bestLen
        } else {
            if (i > 0 && i != bestStart + bestLen) sb.append(':')
            sb.append(hextets[i].toString(16))
            i++
        }
    }
    return sb.toString() + zone
}

private fun Route.loginRoutes(services: Services) {
    get("/login") {
        val lang = adminLang()
        call.respondHtml { loginPage(error = null, lang = lang) }
    }
    post("/login") {
        if (!sameOrigin()) return@post call.respond(HttpStatusCode.Forbidden)
        val lang = adminLang()
        val form = call.receiveParameters()
        val email = form["email"].orEmpty()
        when (val result = services.admins.login(email, form["password"].orEmpty(), client())) {
            is LoginResult.Ok -> {
                call.sessions.set(AdminCookie(result.token))
                call.respondRedirect(if (result.needsCode) "/admin/login/code" else "/admin")
            }
            LoginResult.Wrong -> call.respondHtml(HttpStatusCode.Unauthorized) {
                loginPage(
                    error = lang.t("Email sau parolă greșită.", "Wrong email or password."),
                    email = email,
                    lang = lang,
                    allowLangSwitch = false,
                )
            }
            LoginResult.Disabled -> call.respondHtml(HttpStatusCode.Unauthorized) {
                loginPage(
                    error = lang.t(
                        "Contul este dezactivat. Cere unui administrator să îl reactiveze.",
                        "This account is disabled. Ask an administrator to re-enable it.",
                    ),
                    email = email,
                    lang = lang,
                    allowLangSwitch = false,
                )
            }
            is LoginResult.Locked -> call.respondHtml(HttpStatusCode.TooManyRequests) {
                loginPage(error = lockedText(result.minutes, lang), email = email, lang = lang, allowLangSwitch = false)
            }
        }
    }
    get("/login/code") {
        val lang = adminLang()
        val token = call.sessions.get<AdminCookie>()?.token
        if (token == null || services.admins.pendingFor(token) == null) return@get call.respondRedirect("/admin/login")
        call.respondHtml { codePage(error = null, lang = lang) }
    }
    post("/login/code") {
        if (!sameOrigin()) return@post call.respond(HttpStatusCode.Forbidden)
        val lang = adminLang()
        val token = call.sessions.get<AdminCookie>()?.token ?: return@post call.respondRedirect("/admin/login")
        val code = call.receiveParameters()["code"].orEmpty()
        when (val result = services.admins.verifySecondStep(token, code, client())) {
            is LoginResult.Ok -> call.respondRedirect("/admin")
            is LoginResult.Locked -> call.respondHtml(HttpStatusCode.TooManyRequests) {
                codePage(lockedText(result.minutes, lang), lang = lang, allowLangSwitch = false)
            }
            else -> {
                if (services.admins.pendingFor(token) == null) return@post call.respondRedirect("/admin/login")
                call.respondHtml(HttpStatusCode.Unauthorized) {
                    codePage(
                        lang.t("Codul nu este corect sau a expirat.", "The code is invalid or expired."),
                        lang = lang,
                        allowLangSwitch = false,
                    )
                }
            }
        }
    }
    post("/logout") {
        if (!sameOrigin()) return@post call.respond(HttpStatusCode.Forbidden)
        call.sessions.get<AdminCookie>()?.let { services.admins.logout(it.token) }
        call.sessions.clear<AdminCookie>()
        call.respondRedirect("/admin/login")
    }
}

private fun lockedText(minutes: Int, lang: AdminLang) = lang.t(
    "Prea multe încercări greșite. Contul este blocat încă $minutes ${plural(minutes, "minut", "minute")}.",
    "Too many wrong attempts. Account is locked for $minutes more ${plural(
        minutes,
        "minut",
        "minute",
        "minute",
        "minutes",
        lang,
    )}.",
)

private fun Route.ownAccountRoutes(services: Services) {
    // the old address, still linked from bookmarks
    page("/password", services, Access.ANYONE) { _ -> call.respondRedirect("/admin/account") }

    page("/account", services, Access.ANYONE) { admin ->
        val lang = admin.lang
        val sessions = services.admins.sessions(admin.id)
        val logins = services.admins.recentLogins(admin.id)
        val twoStep = services.admins.twoStepEnabled(admin.id)
        val codesLeft = if (twoStep) services.admins.recoveryCodesLeft(admin.id) else 0
        val (msg, err) = message()
        call.respondHtml {
            adminPage(lang.t("Contul meu", "My account"), admin, null, context = { +admin.email }) {
                if (admin.needsTwoStep && !admin.mustChangePassword) {
                    notice(
                        lang.t(
                            "Administratorii cer autentificarea în doi pași pentru toate conturile. Pornește-o mai jos.",
                            "Administrators require two-step sign-in for all accounts. Turn it on below.",
                        ),
                    )
                }
                if (admin.mustChangePassword) {
                    notice(
                        lang.t(
                            "Alege o parolă nouă înainte de a continua. Parola de acum a fost dată de un administrator.",
                            "Choose a new password before continuing. The current password is a temporary or initial setup password.",
                        ),
                    )
                }
                notice(msg)
                notice(err, error = true)
                div("cols") {
                    passwordCard(lang)
                    twoStepCard(twoStep, codesLeft, lang)
                }
                h2 { +lang.t("Sesiuni active", "Active sessions") }
                sessionTable(sessions, admin.sessionId, lang)
                h2 { +lang.t("Ultimele autentificări", "Recent sign-ins") }
                loginTable(logins, lang)
            }
        }
    }

    action("/account/password", services, Access.ANYONE) { admin ->
        val lang = admin.lang
        val form = call.receiveParameters()
        val password = form["password"].orEmpty()
        val result = try {
            if (password != form["confirm"]) {
                throw AdminFormError(lang.t("Parolele nu se potrivesc.", "Passwords do not match."))
            }
            services.admins.changePassword(admin.id, form["current"].orEmpty(), password, keepSession = admin.sessionId)
            services.audit.record(admin, AuditCategory.ACCOUNTS, "și-a schimbat parola")
            msg(
                lang.t(
                    "Parola a fost schimbată. Celelalte sesiuni s-au închis.",
                    "Password changed. Other sessions have been signed out.",
                ),
            )
        } catch (e: AdminFormError) {
            err(translateAdminError(e.message.orEmpty(), lang))
        }
        call.respondRedirect("/admin/account?$result")
    }

    page("/account/two-step", services, Access.ANYONE) { admin ->
        if (services.admins.twoStepEnabled(admin.id)) return@page call.respondRedirect("/admin/account")
        val secret = services.admins.newTotpSecret()
        call.respondHtml { twoStepSetupPage(admin, secret, error = null) }
    }
    action("/account/two-step", services, Access.ANYONE) { admin ->
        val lang = admin.lang
        val form = call.receiveParameters()
        val secret = runCatching { base32Decode(form["secret"].orEmpty()) }.getOrNull()
            ?: return@action call.respondRedirect("/admin/account/two-step")
        try {
            val codes = services.admins.enableTotp(
                admin.id,
                secret,
                form["code"].orEmpty(),
                keepSession = admin.sessionId,
            )
            services.audit.record(admin, AuditCategory.ACCOUNTS, "a pornit autentificarea în doi pași")
            call.respondHtml { recoveryCodesPage(admin, codes) }
        } catch (e: AdminFormError) {
            call.respondHtml(HttpStatusCode.UnprocessableEntity) {
                twoStepSetupPage(admin, secret, translateAdminError(e.message.orEmpty(), lang))
            }
        }
    }
    action("/account/two-step/off", services, Access.ANYONE) { admin ->
        val lang = admin.lang
        val result = try {
            services.admins.disableTotp(admin.id, password = call.receiveParameters()["password"].orEmpty())
            services.audit.record(admin, AuditCategory.ACCOUNTS, "a oprit autentificarea în doi pași")
            msg(lang.t("Autentificarea în doi pași este oprită.", "Two-step sign-in is turned off."))
        } catch (e: AdminFormError) {
            err(translateAdminError(e.message.orEmpty(), lang))
        }
        call.respondRedirect("/admin/account?$result")
    }

    action("/account/sessions/{session}/end", services, Access.ANYONE) { admin ->
        val lang = admin.lang
        val id = uuid(call.parameters["session"]) ?: return@action call.respond(HttpStatusCode.NotFound)
        if (services.admins.endSession(admin.id, id)) {
            services.audit.record(admin, AuditCategory.ACCOUNTS, "a închis una dintre sesiunile sale")
        }
        if (id == admin.sessionId) return@action call.respondRedirect("/admin/login")
        call.respondRedirect("/admin/account?${msg(lang.t("Sesiunea a fost închisă.", "Session ended."))}")
    }
    action("/account/sessions/end-others", services, Access.ANYONE) { admin ->
        val lang = admin.lang
        val ended = services.admins.endSessions(admin.id, keep = admin.sessionId)
        if (ended >
            0
        ) {
            services.audit.record(
                admin,
                AuditCategory.ACCOUNTS,
                "a închis celelalte $ended ${plural(ended, "sesiune", "sesiuni")}",
            )
        }
        call.respondRedirect(
            "/admin/account?${msg(lang.t("Celelalte sesiuni au fost închise.", "Other sessions ended."))}",
        )
    }
}

private fun FlowContent.passwordCard(lang: AdminLang) {
    form(action = "/admin/account/password", method = FormMethod.post, classes = "card") {
        h2 {
            style = "margin-top: 0"
            +lang.t("Parola", "Password")
        }
        field("current", lang.t("Parola actuală", "Current password")) {
            passwordInput(name = "current") {
                id = "current"
                required = true
                attributes["autocomplete"] = "current-password"
            }
        }
        field("password", lang.t("Parola nouă", "New password")) {
            passwordInput(name = "password") {
                id = "password"
                required = true
                minLength = ADMIN_MIN_PASSWORD_LENGTH.toString()
                attributes["autocomplete"] = "new-password"
            }
            p("hint") {
                +lang.t(
                    "Cel puțin $ADMIN_MIN_PASSWORD_LENGTH caractere, fără adresa de email în ea. " +
                        "O frază de câteva cuvinte e ușor de ținut minte.",
                    "At least $ADMIN_MIN_PASSWORD_LENGTH characters, without your email address in it. " +
                        "A multi-word passphrase is easy to remember.",
                )
            }
        }
        field("confirm", lang.t("Parola nouă, încă o dată", "Confirm new password")) {
            passwordInput(name = "confirm") {
                id = "confirm"
                required = true
                attributes["autocomplete"] = "new-password"
            }
        }
        div("form-actions") { button { +lang.t("Schimbă parola", "Change password") } }
    }
}

private fun FlowContent.twoStepCard(enabled: Boolean, codesLeft: Int, lang: AdminLang) {
    div("card") {
        h2 {
            style = "margin-top: 0"
            +lang.t("Autentificare în doi pași", "Two-step sign-in")
        }
        if (enabled) {
            p {
                span("dot ok")
                +lang.t(
                    "Pornită. La conectare, după parolă, panoul cere codul din aplicația de autentificare.",
                    "Enabled. When signing in, after your password, the dashboard asks for a code from your authenticator app.",
                )
            }
            p("hint") {
                +lang.t(
                    "Coduri de rezervă nefolosite: $codesLeft din 10. " +
                        "Dacă rămân puține, oprește și pornește din nou autentificarea ca să primești altele.",
                    "Unused recovery codes: $codesLeft of 10. " +
                        "If you run low, turn two-step sign-in off and back on to generate new ones.",
                )
            }
            form(action = "/admin/account/two-step/off", method = FormMethod.post) {
                field("off-password", lang.t("Parola, ca să o oprești", "Password to turn it off")) {
                    passwordInput(name = "password") {
                        id = "off-password"
                        required = true
                        attributes["autocomplete"] = "current-password"
                    }
                }
                button(classes = "danger") {
                    +lang.t("Oprește autentificarea în doi pași", "Turn off two-step sign-in")
                }
            }
        } else {
            p {
                span("dot")
                +lang.t(
                    "Oprită. Cu ea pornită, o parolă aflată de altcineva nu ajunge pentru a intra în panou.",
                    "Off. With it enabled, a leaked password alone is not enough to enter the dashboard.",
                )
            }
            p("hint") {
                +lang.t(
                    "Ai nevoie de o aplicație de autentificare pe telefon, de exemplu Google Authenticator, " +
                        "Microsoft Authenticator sau Aegis.",
                    "You need an authenticator app on your phone, such as Google Authenticator, " +
                        "Microsoft Authenticator or Aegis.",
                )
            }
            div("form-actions") {
                a(href = "/admin/account/two-step", classes = "btn") { +lang.t("Pornește", "Turn on") }
            }
        }
    }
}

private fun FlowContent.sessionTable(sessions: List<AdminSession>, current: UUID?, lang: AdminLang) {
    tableCard(
        footer = {
            if (sessions.size > 1) {
                div("pager") {
                    form(action = "/admin/account/sessions/end-others", method = FormMethod.post) {
                        button(classes = "secondary small") {
                            +lang.t("Închide celelalte sesiuni", "Sign out other sessions")
                        }
                    }
                }
            }
        },
    ) {
        table {
            thead {
                tr {
                    th { +"Browser" }
                    th { +lang.t("Adresă", "Address") }
                    th { +lang.t("Conectat", "Signed in") }
                    th { +lang.t("Ultima activitate", "Last active") }
                    th { }
                }
            }
            tbody {
                sessions.forEach { s ->
                    tr {
                        td {
                            +describeAgent(s.userAgent, lang)
                            if (s.id == current) {
                                +" "
                                span("tag current") { +lang.t("Aceasta", "Current") }
                            }
                        }
                        td("tnum") { +(formatIpAddress(s.ip) ?: "-") }
                        td("tnum") { +shortTime(s.createdAt, lang) }
                        td("tnum") { +shortTime(s.lastSeenAt, lang) }
                        td("actions") {
                            form(
                                action = "/admin/account/sessions/${s.id}/end",
                                method = FormMethod.post,
                                classes = "inline",
                            ) {
                                button(classes = "secondary") {
                                    +(if (s.id == current) lang.t("Ieșire", "Sign out") else lang.t("Închide", "End"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun FlowContent.loginTable(logins: List<LoginAttempt>, lang: AdminLang) {
    tableCard {
        if (logins.isEmpty()) {
            emptyState(lang.t("Nicio autentificare înregistrată", "No sign-ins recorded"))
            return@tableCard
        }
        table {
            thead {
                tr {
                    th { +lang.t("Când", "When") }
                    th { +lang.t("Rezultat", "Result") }
                    th { +"Browser" }
                    th { +lang.t("Adresă", "Address") }
                }
            }
            tbody {
                logins.forEach { l ->
                    tr {
                        td("tnum") { +shortTime(l.at, lang) }
                        td {
                            span(if (l.ok) "dot ok" else "dot open")
                            +(
                                if (l.ok) {
                                    lang.t(
                                        "Reușită",
                                        "Succeeded",
                                    )
                                } else {
                                    lang.t("Parolă sau cod greșit", "Wrong password or code")
                                }
                                )
                        }
                        td { +describeAgent(l.userAgent, lang) }
                        td("tnum") { +(formatIpAddress(l.ip) ?: "-") }
                    }
                }
            }
        }
    }
}

private fun HTML.twoStepSetupPage(admin: Admin, secret: ByteArray, error: String?) {
    val lang = admin.lang
    val uri = Totp.uri(secret, admin.email)
    adminPage(
        lang.t("Autentificare în doi pași", "Two-step sign-in"),
        admin,
        null,
        context = { a(href = "/admin/account") { +lang.t("Contul meu", "My account") } },
    ) {
        if (admin.needsTwoStep) {
            notice(
                lang.t(
                    "Administratorii cer autentificarea în doi pași pentru toate conturile. Pornește-o ca să poți continua.",
                    "Administrators require two-step sign-in for all accounts. Turn it on to continue.",
                ),
            )
        }
        notice(error, error = true)
        div("cols") {
            div("card") {
                h2 {
                    style = "margin-top: 0"
                    +lang.t("1. Scanează codul", "1. Scan the QR code")
                }
                p {
                    +lang.t(
                        "Deschide aplicația de autentificare de pe telefon, adaugă un cont nou și scanează codul.",
                        "Open your authenticator app, add a new account and scan the code.",
                    )
                }
                div("qr") { unsafe { +Totp.qrSvg(uri) } }
                p("hint") {
                    +lang.t(
                        "Nu poți scana? Scrie în aplicație cheia de mai jos, ca cheie bazată pe timp.",
                        "Cannot scan? Enter the key below in your app as a time-based key.",
                    )
                }
                p("secret tnum") { +Totp.base32(secret, grouped = true) }
            }
            form(action = "/admin/account/two-step", method = FormMethod.post, classes = "card") {
                h2 {
                    style = "margin-top: 0"
                    +lang.t("2. Scrie codul din aplicație", "2. Enter the app code")
                }
                hiddenInput(name = "secret") { value = Totp.base32(secret) }
                field("code", lang.t("Codul de 6 cifre", "6-digit code")) {
                    textInput(name = "code") {
                        id = "code"
                        required = true
                        attributes["inputmode"] = "numeric"
                        attributes["autocomplete"] = "one-time-code"
                        attributes["pattern"] = "[0-9 ]{6,7}"
                        attributes["maxlength"] = "7"
                    }
                }
                p("hint") {
                    +lang.t(
                        "Codul se schimbă la 30 de secunde. După pornire, celelalte sesiuni ale tale se închid.",
                        "The code changes every 30 seconds. After enabling, your other sessions will be signed out.",
                    )
                }
                div("form-actions") {
                    button { +lang.t("Pornește autentificarea", "Enable two-step") }
                    a(href = "/admin/account", classes = "btn secondary") { +lang.t("Renunță", "Cancel") }
                }
            }
        }
    }
}

private fun HTML.recoveryCodesPage(admin: Admin, codes: List<String>) {
    val lang = admin.lang
    adminPage(
        lang.t("Coduri de rezervă", "Recovery codes"),
        admin,
        null,
        context = { a(href = "/admin/account") { +lang.t("Contul meu", "My account") } },
    ) {
        notice(lang.t("Autentificarea în doi pași este pornită.", "Two-step sign-in is enabled."))
        div("card") {
            p {
                +lang.t(
                    "Dacă pierzi telefonul, te poți conecta cu unul dintre aceste coduri " +
                        "în locul codului din aplicație. " +
                        "Fiecare merge o singură dată. Păstrează-le într-un loc sigur: " +
                        "nu le mai poți vedea după ce pleci de pe pagină.",
                    "If you lose your phone, you can sign in with one of these codes " +
                        "instead of the app code. Each works once. Save them in a safe place: " +
                        "you cannot view them again after leaving this page.",
                )
            }
            ul("codes tnum") { codes.forEach { li { +it } } }
            div("form-actions") {
                a(href = "/admin/account", classes = "btn") { +lang.t("Le-am salvat", "I saved them") }
            }
        }
    }
}

private fun HTML.loginPage(
    error: String?,
    email: String = "",
    lang: AdminLang = AdminLang.RO,
    allowLangSwitch: Boolean = true,
) {
    adminPage(
        lang.t("Administrare eTimetable", "eTimetable Administration"),
        null,
        null,
        pageLang = lang,
        allowLangSwitch = allowLangSwitch,
    ) {
        div("login") {
            seal(lang)
            h1 { +lang.t("Administrare eTimetable", "eTimetable Administration") }
            p("sub") { +lang.t("Orarul și anunțurile FAIMA", "FAIMA timetable and announcements") }
            notice(error, error = true)
            form(action = "/admin/login", method = FormMethod.post) {
                field("email", "Email") {
                    emailInput(name = "email") {
                        id = "email"
                        required = true
                        value = email
                        attributes["autocomplete"] = "username"
                    }
                }
                field("password", lang.t("Parolă", "Password")) {
                    passwordInput(name = "password") {
                        id = "password"
                        required = true
                        attributes["autocomplete"] = "current-password"
                    }
                }
                button { +lang.t("Conectează-te", "Sign in") }
            }
            a(href = "/", classes = "back") { +lang.t("Înapoi la pagina aplicației", "Back to app page") }
            p("hint") {
                style = "text-align: center"
                +lang.t(
                    "Agenții AI nu se conectează aici: folosesc un token API, ",
                    "AI agents do not sign in here: they use an API token, ",
                )
                a(href = "/llms.txt") { +lang.t("vezi /llms.txt", "see /llms.txt") }
                +"."
            }
        }
    }
}

private fun HTML.codePage(error: String?, lang: AdminLang = AdminLang.RO, allowLangSwitch: Boolean = true) {
    adminPage(
        lang.t("Codul de autentificare", "Verification code"),
        null,
        null,
        pageLang = lang,
        allowLangSwitch = allowLangSwitch,
    ) {
        div("login") {
            seal(lang)
            h1 { +lang.t("Codul de autentificare", "Verification code") }
            p("sub") {
                +lang.t(
                    "Scrie codul de 6 cifre din aplicația de pe telefon.",
                    "Enter the 6-digit code from your phone's authenticator app.",
                )
            }
            notice(error, error = true)
            form(action = "/admin/login/code", method = FormMethod.post) {
                field("code", lang.t("Cod", "Code")) {
                    textInput(name = "code") {
                        id = "code"
                        required = true
                        attributes["autocomplete"] = "one-time-code"
                        attributes["autofocus"] = "autofocus"
                    }
                }
                button { +lang.t("Continuă", "Continue") }
            }
            p("hint") {
                style = "text-align: center"
                +lang.t(
                    "Ai pierdut telefonul? Scrie unul dintre codurile de rezervă, de forma ABCDE-FGHJK.",
                    "Lost your phone? Enter one of your recovery codes, shaped like ABCDE-FGHJK.",
                )
            }
            form(action = "/admin/logout", method = FormMethod.post, classes = "back") {
                button(classes = "link") { +lang.t("Renunță", "Cancel") }
            }
        }
    }
}

/** Browser and system from a user agent, enough to recognise one's own devices. */
internal fun describeAgent(agent: String?, lang: AdminLang = AdminLang.RO): String {
    if (agent.isNullOrBlank()) return lang.t("Necunoscut", "Unknown")
    val browser = when {
        "Edg/" in agent -> "Edge"
        "OPR/" in agent -> "Opera"
        "Firefox/" in agent -> "Firefox"
        "Chrome/" in agent -> "Chrome"
        "Safari/" in agent -> "Safari"
        else -> lang.t("Alt browser", "Other browser")
    }
    val system = when {
        "Android" in agent -> "Android"
        "iPhone" in agent || "iPad" in agent -> "iOS"
        "Windows" in agent -> "Windows"
        "Mac OS X" in agent || "Macintosh" in agent -> "macOS"
        "Linux" in agent -> "Linux"
        else -> null
    }
    return listOfNotNull(browser, system).joinToString(", ")
}

/** "azi 08:51", "ieri 14:55" or "3 noiembrie 2026, 14:55", in Bucharest time. */
internal fun shortTime(at: Instant, lang: AdminLang = AdminLang.RO): String {
    val local = at.toLocalDateTime(FacultyTimeZone)
    val today = Clock.System.facultyNow().date
    val time = local.time.toString().take(5)
    return when (local.date) {
        today -> "${lang.t("azi", "today")} $time"
        today.minusDays(1) -> "${lang.t("ieri", "yesterday")} $time"
        else -> "${longDate(local.date, lang)}, $time"
    }
}

private fun kotlinx.datetime.LocalDate.minusDays(n: Int) = kotlinx.datetime.LocalDate.fromEpochDays(toEpochDays() - n)

internal fun uuid(text: String?): UUID? = runCatching { UUID.fromString(text) }.getOrNull()

private fun base32Decode(text: String): ByteArray {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    val clean = text.uppercase().filter { it in alphabet }
    var buffer = 0
    var bits = 0
    val out = java.io.ByteArrayOutputStream()
    for (ch in clean) {
        buffer = (buffer shl 5) or alphabet.indexOf(ch)
        bits += 5
        if (bits >= 8) {
            out.write((buffer shr (bits - 8)) and 0xff)
            bits -= 8
        }
    }
    val bytes = out.toByteArray()
    require(bytes.size == 20)
    return bytes
}

private fun RoutingContext.message(): Pair<String?, String?> = call.parameters["msg"] to call.parameters["err"]

private fun msg(text: String) = "msg=${text.encodeURLParameter()}"

private fun err(text: String) = "err=${text.encodeURLParameter()}"
