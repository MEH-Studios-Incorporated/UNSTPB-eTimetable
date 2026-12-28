// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.site

import io.ktor.http.Cookie
import io.ktor.http.HttpStatusCode
import io.ktor.server.html.respondHtml
import io.ktor.server.plugins.origin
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
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.unsafe
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.admin.BASE_STYLES
import net.mehstudios.etimetable.server.admin.LANG_COOKIE

/** The address app stores ask for: deleting an account without the app. */
const val DELETE_ACCOUNT_PATH = "/sterge-contul"

/**
 * Deleting a student account from a browser, for someone who no longer has the app. The email
 * and password are the proof, so the page needs no session and the sign-in rate limit applies.
 */
fun Route.deleteAccountRoutes(services: Services) {
    get(DELETE_ACCOUNT_PATH) {
        val langParam = call.request.queryParameters["lang"]?.takeIf { it == "en" || it == "ro" }
        if (langParam != null) {
            call.response.cookies.append(
                Cookie(
                    name = LANG_COOKIE,
                    value = langParam,
                    maxAge = 31_536_000,
                    path = "/",
                    extensions = mapOf("SameSite" to "Lax"),
                ),
            )
        }
        val t = if ((langParam ?: call.request.cookies[LANG_COOKIE]) == "en") DEL_EN else DEL_RO
        call.respondHtml { deletePage(t, Outcome.FORM) }
    }
    post(DELETE_ACCOUNT_PATH) {
        val form = call.receiveParameters()
        val t = if ((form["lang"] ?: call.request.cookies[LANG_COOKIE]) == "en") DEL_EN else DEL_RO
        val email = form["email"].orEmpty()
        if (!services.signInLimits.allow(call.request.origin.remoteAddress, email)) {
            return@post call.respondHtml(HttpStatusCode.TooManyRequests) { deletePage(t, Outcome.TOO_MANY, email) }
        }
        val id = services.accounts.verify(email, form["password"].orEmpty())
        if (id == null) {
            call.respondHtml(HttpStatusCode.Unauthorized) { deletePage(t, Outcome.WRONG, email) }
            return@post
        }
        services.accounts.delete(id)
        call.respondHtml { deletePage(t, Outcome.DELETED) }
    }
}

private enum class Outcome { FORM, WRONG, TOO_MANY, DELETED }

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
                if (outcome == Outcome.WRONG || outcome == Outcome.TOO_MANY) {
                    p("error") {
                        attributes["role"] = "alert"
                        +(if (outcome == Outcome.WRONG) t.wrong else t.tooMany)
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
                    span("pw-wrap") {
                        input(type = InputType.password, name = "password") {
                            required = true
                            attributes["autocomplete"] = "current-password"
                        }
                        button(type = ButtonType.button, classes = "pw-toggle") {
                            attributes["hidden"] = ""
                            attributes["data-pw-toggle"] = ""
                            attributes["data-show"] = t.showPassword
                            attributes["data-hide"] = t.hidePassword
                            attributes["aria-pressed"] = "false"
                            attributes["aria-label"] = t.showPassword
                            title = t.showPassword
                            unsafe { +EYE_OPEN_SVG }
                        }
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
        script { unsafe { +DELETE_PW_SCRIPT } }
    }
}

private const val EYE_OPEN_SVG =
    """<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" """ +
        """stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">""" +
        """<path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6-10-6-10-6z"/><circle cx="12" cy="12" r="2.8"/></svg>"""

private const val EYE_OFF_SVG =
    """<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" """ +
        """stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">""" +
        """<path d="M3 3l18 18"/>""" +
        """<path d="M10.6 6.2A10.6 10.6 0 0 1 12 6c6.5 0 10 6 10 6a17.6 17.6 0 0 1-4.3 4.8"/>""" +
        """<path d="M6.6 6.6C4 8.3 2 12 2 12s3.5 6 10 6c1.5 0 2.9-.3 4.2-.8"/>""" +
        """<path d="M9.9 9.9a3 3 0 0 0 4.2 4.2"/></svg>"""

private val DELETE_PW_SCRIPT = """
(function () {
  var eyeOpen = '$EYE_OPEN_SVG';
  var eyeOff = '$EYE_OFF_SVG';
  document.querySelectorAll("[data-pw-toggle]").forEach(function (btn) {
    var wrap = btn.closest(".pw-wrap");
    var input = wrap && wrap.querySelector("input");
    if (!input) return;
    btn.hidden = false;
    var showLabel = btn.getAttribute("data-show") || "Show password";
    var hideLabel = btn.getAttribute("data-hide") || "Hide password";
    btn.addEventListener("click", function () {
      var reveal = input.type === "password";
      input.type = reveal ? "text" : "password";
      btn.setAttribute("aria-pressed", reveal ? "true" : "false");
      var label = reveal ? hideLabel : showLabel;
      btn.setAttribute("aria-label", label);
      btn.title = label;
      btn.innerHTML = reveal ? eyeOff : eyeOpen;
    });
    if (input.form) {
      input.form.addEventListener("submit", function () {
        input.type = "password";
        btn.setAttribute("aria-pressed", "false");
        btn.setAttribute("aria-label", showLabel);
        btn.title = showLabel;
        btn.innerHTML = eyeOpen;
      });
    }
  });
})();
"""

private class DeleteTexts(
    val lang: String,
    val other: String,
    val otherName: String,
    val title: String,
    val what: String,
    val inApp: String,
    val email: String,
    val password: String,
    val showPassword: String,
    val hidePassword: String,
    val confirm: String,
    val wrong: String,
    val tooMany: String,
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
    showPassword = "Arată parola",
    hidePassword = "Ascunde parola",
    confirm = "Șterge contul definitiv",
    wrong = "Emailul sau parola nu se potrivesc. Contul nu a fost șters.",
    tooMany = "Prea multe încercări. Contul nu a fost șters; așteaptă un minut și încearcă din nou.",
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
    showPassword = "Show password",
    hidePassword = "Hide password",
    confirm = "Delete the account for good",
    wrong = "The email or password does not match. Nothing was deleted.",
    tooMany = "Too many tries. Nothing was deleted; wait a minute and try again.",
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
.delete label > span:not(.pw-wrap) { display: block; font-size: 13px; font-weight: 600; margin-bottom: 4px; color: var(--text); }
.delete input { width: 100%; padding: 9px 12px; border: 1px solid var(--strong); border-radius: 6px;
  font: inherit; color: var(--text); background: var(--surface); }
.delete .pw-wrap input { padding-right: 40px; }
.delete button:not(.pw-toggle) { justify-self: start; }
.delete .error { color: var(--now); margin: 0; font-weight: 500; }
.delete .done { color: var(--text); font-size: 17px; }
.delete .help { font-size: 14px; }
"""
