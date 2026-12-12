// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.site

import io.ktor.http.HttpStatusCode
import io.ktor.server.html.respondHtml
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receiveParameters
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.html.ButtonType
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.header
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.lang
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.unsafe
import net.mehstudios.etimetable.server.AUTH_RATE_LIMIT
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.admin.BASE_STYLES

/** The address app stores ask for: deleting an account without the app. */
const val DELETE_ACCOUNT_PATH = "/sterge-contul"

/**
 * Deleting a student account from a browser, for someone who no longer has the app. The email
 * and password are the proof, so the page needs no session and the sign-in rate limit applies.
 */
fun Route.deleteAccountRoutes(services: Services) {
    get(DELETE_ACCOUNT_PATH) {
        val t = if (call.request.queryParameters["lang"] == "en") DEL_EN else DEL_RO
        call.respondHtml { deletePage(t, Outcome.FORM) }
    }
    rateLimit(AUTH_RATE_LIMIT) {
        post(DELETE_ACCOUNT_PATH) {
            val form = call.receiveParameters()
            val t = if (form["lang"] == "en") DEL_EN else DEL_RO
            val id = services.accounts.verify(form["email"].orEmpty(), form["password"].orEmpty())
            if (id == null) {
                call.respondHtml(HttpStatusCode.Unauthorized) { deletePage(t, Outcome.WRONG, form["email"]) }
                return@post
            }
            services.accounts.delete(id)
            call.respondHtml { deletePage(t, Outcome.DELETED) }
        }
    }
}

private enum class Outcome { FORM, WRONG, DELETED }

private fun HTML.deletePage(t: DeleteTexts, outcome: Outcome, email: String? = null) {
    lang = t.lang
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        meta(name = "color-scheme", content = "light")
        meta(name = "robots", content = "noindex")
        title("${t.title} · eTimetable")
        link(rel = "icon", href = "/static/faima-icon.png") { attributes["type"] = "image/png" }
        style { unsafe { +(BASE_STYLES + SITE_STYLES + DELETE_STYLES) } }
    }
    body {
        header("top") {
            div("wrap") {
                a(href = "/?lang=${t.lang}", classes = "brand") {
                    seal(dark = false)
                    span("name") {
                        strong { +"eTimetable" }
                        span { +"FAIMA · UNSTPB" }
                    }
                }
                span("spacer")
                a(href = "$DELETE_ACCOUNT_PATH?lang=${t.other}", classes = "lang") {
                    attributes["hreflang"] = t.other
                    attributes["lang"] = t.other
                    attributes["aria-label"] = t.otherName
                    +t.other.uppercase()
                }
            }
        }
        main("wrap delete") {
            h1 { +t.title }
            if (outcome == Outcome.DELETED) {
                p("done") {
                    attributes["role"] = "status"
                    +t.deleted
                }
                return@main
            }
            p { +t.what }
            p { +t.inApp }
            form(action = DELETE_ACCOUNT_PATH, method = FormMethod.post) {
                input(type = InputType.hidden, name = "lang") { value = t.lang }
                if (outcome == Outcome.WRONG) {
                    p("error") {
                        attributes["role"] = "alert"
                        +t.wrong
                    }
                }
                label {
                    span { +t.email }
                    input(type = InputType.email, name = "email") {
                        required = true
                        attributes["autocomplete"] = "email"
                        if (email != null) value = email
                    }
                }
                label {
                    span { +t.password }
                    input(type = InputType.password, name = "password") {
                        required = true
                        attributes["autocomplete"] = "current-password"
                    }
                }
                button(type = ButtonType.submit, classes = "danger") { +t.confirm }
            }
            p("help") {
                +t.help
                a(href = "mailto:support@mehstudios.net") { +"support@mehstudios.net" }
                +"."
            }
        }
    }
}

private class DeleteTexts(
    val lang: String,
    val other: String,
    val otherName: String,
    val title: String,
    val what: String,
    val inApp: String,
    val email: String,
    val password: String,
    val confirm: String,
    val wrong: String,
    val deleted: String,
    val help: String,
)

private val DEL_RO = DeleteTexts(
    lang = "ro",
    other = "en",
    otherName = "English",
    title = "Șterge contul eTimetable",
    what = "Contul se șterge de pe serverul facultății: numele, emailul, numărul de telefon, grupa sau orele " +
        "alese și sesizările despre orar. Nu poate fi anulat. Telefoanele conectate la cont se deconectează " +
        "la următoarea sincronizare.",
    inApp = "Din aplicație: Profil, apoi Șterge contul. Fără aplicație, scrie mai jos emailul și parola contului.",
    email = "Email",
    password = "Parolă",
    confirm = "Șterge contul definitiv",
    wrong = "Emailul sau parola nu se potrivesc. Contul nu a fost șters.",
    deleted = "Contul a fost șters. Poți face oricând un cont nou din aplicație.",
    help = "Ți-ai uitat parola? Secretariatul facultății îți poate da una nouă din panoul de administrare, " +
        "sau scrie-ne la ",
)

private val DEL_EN = DeleteTexts(
    lang = "en",
    other = "ro",
    otherName = "Română",
    title = "Delete your eTimetable account",
    what = "The account is deleted from the faculty's server: your name, email, phone number, group or picked " +
        "classes and your timetable reports. This cannot be undone. Phones signed in to the account are signed " +
        "out at their next sync.",
    inApp = "In the app: Profile, then Delete account. Without the app, enter the account's email and password below.",
    email = "Email",
    password = "Password",
    confirm = "Delete the account for good",
    wrong = "The email or password does not match. Nothing was deleted.",
    deleted = "The account has been deleted. You can make a new one in the app at any time.",
    help = "Forgot your password? The faculty's secretariat can give you a new one from the dashboard, " +
        "or write to us at ",
)

private val DELETE_STYLES = """
.delete { max-width: 560px; padding-top: 40px; padding-bottom: 64px; }
.delete h1 { font-size: 28px; line-height: 34px; margin: 0 0 16px; }
.delete p { color: var(--muted); margin: 0 0 12px; }
.delete form { display: grid; gap: 14px; margin: 24px 0; padding: 20px; background: var(--surface);
  border: 1px solid var(--border); border-radius: 8px; }
.delete label span { display: block; font-size: 13px; font-weight: 600; margin-bottom: 4px; color: var(--text); }
.delete input { width: 100%; padding: 9px 12px; border: 1px solid var(--strong); border-radius: 6px;
  font: inherit; color: var(--text); background: var(--surface); }
.delete button { justify-self: start; }
.delete .error { color: var(--now); margin: 0; font-weight: 500; }
.delete .done { color: var(--text); font-size: 17px; }
.delete .help { font-size: 14px; }
"""
