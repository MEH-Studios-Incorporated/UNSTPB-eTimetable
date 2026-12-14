// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.site

import io.ktor.http.CacheControl
import io.ktor.http.Cookie
import io.ktor.server.html.respondHtml
import io.ktor.server.http.content.staticResources
import io.ktor.server.request.header
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.html.*
import net.mehstudios.etimetable.model.Parity
import net.mehstudios.etimetable.model.Semester
import net.mehstudios.etimetable.schedule.TeachingCalendar
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.schedule.shownWeekDay
import net.mehstudios.etimetable.server.Downloads
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.admin.BASE_STYLES
import net.mehstudios.etimetable.server.admin.LANG_COOKIE
import net.mehstudios.etimetable.server.admin.svgIcon
import kotlin.time.Clock

/** The public page at "/": what the app is, where to get it, and the way to the dashboard. */
fun Route.siteRoutes(services: Services, downloads: Downloads) {
    staticResources("/static", "site") {
        cacheControl { _ -> listOf(CacheControl.MaxAge(maxAgeSeconds = 86_400)) }
    }
    get("/") {
        // Romanian unless the visitor picked English with the switch (stored in ett_lang).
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
        val english = (langParam ?: call.request.cookies[LANG_COOKIE]) == "en"
        val t = if (english) EN else RO
        val semester = services.datasets.current()?.dataset?.semester
        val ticket = semester?.let { weekTicket(it, Clock.System.facultyNow().date, english) }
        call.respondHtml { landing(t, ticket, semester?.name?.get(t.lang), downloads) }
    }
}

/** The teaching week as the app's top bar shows it: the number, if the week has one, and a line. */
internal data class WeekTicket(val number: Int?, val text: String)

/**
 * The ticket for [today] in [semester]: "Săptămâna impară · 9 - 13 noiembrie", or the break and
 * its days. On Saturday and Sunday it is already the coming week, as in the app. Null outside
 * the semester.
 */
internal fun weekTicket(semester: Semester, today: LocalDate, english: Boolean): WeekTicket? {
    val t = if (english) EN else RO
    val day = today.shownWeekDay()
    val calendar = TeachingCalendar(semester)
    calendar.weekOf(day)?.let { week ->
        val parity = if (week.parity == Parity.ODD) t.oddWeek else t.evenWeek
        return WeekTicket(week.number, "$parity · ${t.range(week.monday, week.monday.plus(4, DateTimeUnit.DAY))}")
    }
    val pause = calendar.breakOn(day) ?: return null
    return WeekTicket(null, "${pause.name.get(t.lang)} · ${t.range(pause.firstDay, pause.lastDay)}")
}

private fun HTML.landing(t: Texts, ticket: WeekTicket?, semesterName: String?, downloads: Downloads) {
    lang = t.lang
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        meta(name = "color-scheme", content = "light")
        meta(name = "description", content = t.lead)
        title("eTimetable · FAIMA")
        link(rel = "icon", href = "/static/faima-icon.png") { attributes["type"] = "image/png" }
        link(rel = "apple-touch-icon", href = "/static/faima-icon.png")
        link(rel = "alternate", href = "/?lang=${t.other}") { attributes["hreflang"] = t.other }
        link(rel = "help", href = "/llms.txt") { attributes["type"] = "text/markdown" }
        style { unsafe { +(BASE_STYLES + SITE_STYLES) } }
    }
    body {
        header("top") {
            div("wrap") {
                a(href = t.self, classes = "brand") {
                    seal(dark = false)
                    span("name") {
                        strong { +"eTimetable" }
                        span { +"FAIMA · UNSTPB" }
                    }
                }
                span("spacer")
                nav("sections") {
                    attributes["aria-label"] = t.onThisPage
                    a(href = "#cum", classes = "lk") { +t.howTitle }
                    a(href = "#ce", classes = "lk") { +t.whatNav }
                    a(href = "#secretariat", classes = "lk") { +t.staffTitle }
                }
                a(href = "/?lang=${t.other}", classes = "lang") {
                    attributes["hreflang"] = t.other
                    attributes["lang"] = t.other
                    attributes["aria-label"] = t.otherName
                    +t.other.uppercase()
                }
                a(href = "#descarca", classes = "cta") { +t.download }
            }
        }
        main {
            section("hero") {
                id = "descarca"
                div("copy") {
                    if (ticket != null) {
                        p("now") {
                            span("ticket") {
                                if (ticket.number != null) {
                                    span("num tnum") {
                                        attributes["aria-hidden"] = "true"
                                        +ticket.number.toString()
                                    }
                                    span("sr") { +"${t.weekWord} ${ticket.number}: " }
                                }
                                span("text") { +ticket.text }
                            }
                            if (semesterName != null) span("semester") { +semesterName }
                        }
                    }
                    h1 { +t.headline }
                    p("lead") { +t.lead }
                    div("stores") {
                        store(downloads.android, t.android, "Android", t.soon, "android")
                        store(downloads.ios, t.ios, "iOS", t.soon, "ios")
                    }
                    ul("facts") { t.facts.forEach { li { +it } } }
                }
                div("stage") {
                    span("wreath") { attributes["aria-hidden"] = "true" }
                    div("pair") {
                        phone("big", t, SCREENS, described = true)
                        // the same three screens one step ahead, so the pair never shows one screen twice
                        phone("small", t, SCREENS.drop(1) + SCREENS.take(1), described = false)
                    }
                }
            }
            section("wrap how") {
                id = "cum"
                h2 { +t.howTitle }
                ol {
                    t.steps.forEach { (lead, rest) ->
                        li {
                            strong { +lead }
                            +rest
                        }
                    }
                }
            }
            section("what") {
                id = "ce"
                div("wrap") {
                    div("main") {
                        h2 { +t.whatTitle }
                        t.mainFeatures.forEach { (title, text) ->
                            h3 { +title }
                            p { +text }
                        }
                    }
                    dl {
                        t.features.forEach { (title, text) ->
                            dt { +title }
                            dd { +text }
                        }
                    }
                }
            }
            div("wrap notes") {
                section("staff") {
                    id = "secretariat"
                    h2 { +t.staffTitle }
                    p { +t.staffText }
                    a(href = "/admin", classes = "plain") { +t.staffButton }
                }
                section("privacy") {
                    id = "confidentialitate"
                    h2 { +t.privacyTitle }
                    p { +t.privacyText }
                    p {
                        a(href = "$DELETE_ACCOUNT_PATH?lang=${t.lang}") { +t.deleteAccount }
                    }
                }
            }
        }
        footer("foot") {
            div("wrap main") {
                a(href = "https://faima.upb.ro/", classes = "faculty") {
                    seal(dark = true)
                    span {
                        strong { +t.faculty }
                        span { +t.university }
                    }
                }
                a(href = "https://mehstudios.net/", classes = "meh") {
                    img(src = "/static/meh-mark.png", alt = "") {
                        attributes["width"] = "34"
                        attributes["height"] = "34"
                    }
                    span {
                        span { +t.developedBy }
                        strong { +"Multimedia Entertainment Hub LLC" }
                    }
                }
            }
            div("bottom") {
                div("wrap") {
                    p("rights") { +"© 2026 Multimedia Entertainment Hub LLC. ${t.rights} ${t.logos}" }
                    a(href = "#confidentialitate") { +t.privacyTitle }
                    a(href = "mailto:support@mehstudios.net") { +t.support }
                    a(href = "$DELETE_ACCOUNT_PATH?lang=${t.lang}") { +t.deleteAccount }
                    a(href = "/?lang=${t.other}") {
                        attributes["hreflang"] = t.other
                        attributes["lang"] = t.other
                        +t.otherName
                    }
                }
            }
        }
    }
}

/** The app screens the hero shows, in the order the larger phone turns through them. */
private val SCREENS = listOf("day", "week", "news")

/**
 * A phone with real screenshots of the Android app (site/app-<screen>-<lang>-<theme>.webp), all
 * stacked; the styles fade from one to the next. Only the [described] phone carries alt texts,
 * the other shows the same screens again.
 */
private fun FlowContent.phone(size: String, t: Texts, screens: List<String>, described: Boolean) {
    div("phone $size") {
        if (!described) attributes["aria-hidden"] = "true"
        div("screen") {
            screens.forEach { screen ->
                picture {
                    img(
                        src = "/static/app-$screen-${t.lang}-light.webp",
                        alt = if (described) t.shots.getValue(screen) else "",
                    ) {
                        attributes["width"] = "720"
                        attributes["height"] = "1616"
                    }
                }
            }
        }
    }
}

/** The FAIMA seal: black, or white on the dark footer ([dark]). */
internal fun FlowContent.seal(dark: Boolean) {
    picture {
        attributes["class"] = "seal"
        img(src = if (dark) "/static/faima-seal-white.png" else "/static/faima-seal.png", alt = "")
    }
}

/** A download button, or the platform's name and "coming soon" while the deployment has no link for it. */
private fun FlowContent.store(url: String?, label: String, platform: String, soon: String, kind: String) {
    val download = "M12 4v11M7 11l5 5 5-5M5 20h14"
    if (url != null) {
        a(href = url, classes = "store $kind") {
            unsafe { +svgIcon(download) }
            span { +label }
        }
    } else {
        span("store off") {
            +platform
            span("soon") { +soon }
        }
    }
}

private class Texts(
    val lang: String,
    val other: String,
    val otherName: String,
    val self: String,
    val onThisPage: String,
    val download: String,
    val headline: String,
    val lead: String,
    val android: String,
    val ios: String,
    val soon: String,
    val facts: List<String>,
    /** Alt texts of the screenshots, by screen. */
    val shots: Map<String, String>,
    val howTitle: String,
    /** Each step as its opening words, set in bold, and the rest of the sentence. */
    val steps: List<Pair<String, String>>,
    val whatNav: String,
    val whatTitle: String,
    /** The two things the app is for, set larger than [features]. */
    val mainFeatures: List<Pair<String, String>>,
    val features: List<Pair<String, String>>,
    val staffTitle: String,
    val staffText: String,
    val staffButton: String,
    val privacyTitle: String,
    val privacyText: String,
    val faculty: String,
    val university: String,
    val developedBy: String,
    val rights: String,
    val logos: String,
    val support: String,
    val deleteAccount: String,
    val weekWord: String,
    val oddWeek: String,
    val evenWeek: String,
    val months: List<String>,
) {
    /** "9 - 13 noiembrie", or "30 noiembrie - 4 decembrie" across a month. */
    fun range(first: LocalDate, last: LocalDate): String = when {
        first == last -> date(last)
        first.month == last.month -> "${first.day} - ${date(last)}"
        else -> "${date(first)} - ${date(last)}"
    }

    private fun date(d: LocalDate) = "${d.day} ${months[d.month.ordinal]}"
}

private val RO = Texts(
    lang = "ro",
    other = "en",
    otherName = "English",
    self = "/?lang=ro",
    onThisPage = "Pe această pagină",
    download = "Descarcă",
    headline = "Orarul tău de la FAIMA, la zi, pe telefon",
    lead = "Grupa ta, sălile, profesorii și anunțurile facultății, într-o aplicație pentru Android și iOS. " +
        "Alegi grupa o singură dată și vezi ce ai azi, în ce sală și cu cine.",
    android = "Descarcă pentru Android",
    ios = "Descarcă pentru iOS",
    soon = "în curând",
    facts = listOf(
        "Gratuită pentru studenții FAIMA",
        "Merge fără internet după prima sincronizare",
        "În română și engleză",
    ),
    shots = mapOf(
        "day" to "Captură din aplicație: orarul unei zile de marți, cu cinci ore și ora curentă marcată",
        "week" to "Captură din aplicație: săptămâna unei grupe, de luni până vineri",
        "news" to "Captură din aplicație: lista anunțurilor facultății",
    ),
    howTitle = "Cum funcționează",
    steps = listOf(
        "Îți faci cont" to
            " din aplicație, cu numele, adresa de email și telefonul. Nimeni nu verifică ce introduci: " +
            "aplicația e un instrument, nu o evidență oficială.",
        "Alegi grupa" to
            ": specializarea, anul, grupa și semigrupa. Dacă ești la Erasmus, îți alegi materiile și orele " +
            "din contractul de studii.",
        "Vezi orarul" to
            " pe zi sau pe săptămână, cu ora curentă marcată și cu săptămânile pare și impare deja socotite.",
        "Afli ce e nou" to
            ": anunțurile și evenimentele facultății ajung la toți studenții, iar schimbările de orar ajung în " +
            "aplicație la următoarea sincronizare.",
    ),
    whatNav = "Ce face",
    whatTitle = "Ce face aplicația",
    mainFeatures = listOf(
        "Orarul grupei tale" to
            "Alegi o dată grupa și semigrupa. Vezi ziua, săptămâna sau un tabel ca cel de la avizier, " +
            "cu sala și profesorul fiecărei ore.",
        "Săptămâni pare și impare" to
            "Aplicația știe în ce săptămână a semestrului ești și arată doar orele care se țin atunci. " +
            "Vacanțele sunt marcate.",
    ),
    features = listOf(
        "Săli și clădiri" to "Fiecare oră își arată sala și clădirea, cu legătură spre hartă.",
        "Profesori" to
            "Unde predă un profesor chiar acum, ce ore are săptămâna aceasta, când ține consultații " +
            "și adresa lui de email.",
        "Recuperări" to
            "Găsești laboratorul altei grupe care nu se suprapune cu orarul tău și îl adaugi o singură dată " +
            "sau pentru tot semestrul.",
        "Studenți Erasmus" to
            "Îți alegi materiile și orele din contractul de studii. O oră care se suprapune cu alta " +
            "este refuzată pe loc, cu numele celei cu care se suprapune.",
        "Anunțuri" to
            "Anunțurile secretariatului ajung la toți studenții, cu notificare pe telefon, și rămân în " +
            "aplicație și fără internet.",
        "Evenimente" to "Ce organizează facultatea, cu data, ora, locul și descrierea.",
        "Probleme de orar" to
            "Dacă o oră pare greșită, o semnalezi din fișa ei și ajunge la cei care se ocupă de orar.",
    ),
    staffTitle = "Pentru secretariat",
    staffText = "Orarul, calendarul semestrului, anunțurile și evenimentele se administrează dintr-un panou " +
        "în browser. Orarul se importă dintr-un fișier CSV și se previzualizează înainte să ajungă la " +
        "studenți; problemele de orar semnalate din aplicație apar într-o singură listă.",
    staffButton = "Intră în panoul de administrare",
    privacyTitle = "Confidențialitate",
    privacyText = "Serverul păstrează emailul, un hash al parolei, numele, numărul de telefon, grupa sau orele " +
        "alese, limba și, cât timp ești conectat, tokenul de notificări al telefonului. Anunțurile și " +
        "evenimentele noi ajung pe telefon prin Firebase Cloud Messaging de la Google, care transmite titlul " +
        "și primele rânduri. Păstrează și voturile din sondaje și răspunsurile la formulare. Dacă semnalezi " +
        "o problemă cu orarul, personalul autorizat poate vedea numele, emailul, descrierea ta și detaliile " +
        "orei; dacă răspunzi la un formular care nu e anonim, personalul vede numele și emailul tău lângă " +
        "răspunsuri. Nu păstrează locația, contactele sau date despre utilizare. " +
        "Contul se poate șterge oricând, din aplicație sau de pe această pagină, și odată cu el se șterg " +
        "sesizările, voturile din sondaje și răspunsurile la formulare.",
    faculty = "Facultatea de Antreprenoriat, Ingineria și Managementul Afacerilor",
    university = "Universitatea Națională de Știință și Tehnologie POLITEHNICA București",
    developedBy = "Dezvoltată de",
    rights = "Toate drepturile rezervate.",
    logos = "Numele și siglele FAIMA și UNSTPB aparțin universității.",
    support = "Asistență",
    deleteAccount = "Șterge contul",
    weekWord = "Săptămâna",
    oddWeek = "Săptămâna impară",
    evenWeek = "Săptămâna pară",
    months = listOf(
        "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie",
        "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie",
    ),
)

private val EN = Texts(
    lang = "en",
    other = "ro",
    otherName = "Română",
    self = "/?lang=en",
    onThisPage = "On this page",
    download = "Download",
    headline = "Your FAIMA timetable, up to date, on your phone",
    lead = "Your group, rooms, professors and the faculty's announcements, in one app for Android and iOS. " +
        "Pick your group once and see what you have today, in which room and with whom.",
    android = "Get it for Android",
    ios = "Get it for iOS",
    soon = "coming soon",
    facts = listOf(
        "Free for FAIMA students",
        "Works offline after the first sync",
        "In Romanian and English",
    ),
    shots = mapOf(
        "day" to "A screen of the app: a Tuesday's timetable with five classes and the current time marked",
        "week" to "A screen of the app: a group's week, Monday to Friday",
        "news" to "A screen of the app: the list of the faculty's announcements",
    ),
    howTitle = "How it works",
    steps = listOf(
        "Create an account" to
            " in the app, with your name, email address and phone number. Nobody checks what you enter: " +
            "the app is a tool, not an official record.",
        "Pick your group" to
            ": your programme, year, group and half-group. As an Erasmus student you pick your subjects and " +
            "slots from your learning agreement.",
        "See your timetable" to
            " by day or by week, with the current time marked and odd and even weeks already worked out.",
        "Stay up to date" to
            ": the faculty's announcements and events reach every student, and timetable changes reach the " +
            "app at its next sync.",
    ),
    whatNav = "What it does",
    whatTitle = "What the app does",
    mainFeatures = listOf(
        "Your group's timetable" to
            "Pick your group and half-group once. See the day, the week, or a table like the one " +
            "on the notice board, with the room and professor of every class.",
        "Odd and even weeks" to
            "The app knows which week of the semester it is and only shows the classes held that week. " +
            "Breaks are marked.",
    ),
    features = listOf(
        "Rooms and buildings" to "Every class shows its room and building, with a link to the map.",
        "Professors" to
            "Where a professor is teaching right now, their classes this week, their office hours and " +
            "their email address.",
        "Catching up" to
            "Find another group's lab that does not clash with your timetable and add it once, or for the " +
            "whole semester.",
        "Erasmus students" to
            "Pick the subjects and slots from your learning agreement. A slot that overlaps another " +
            "is refused on the spot, naming the one it clashes with.",
        "Announcements" to
            "The secretariat's announcements reach every student with a notification on the phone, and " +
            "stay in the app, offline too.",
        "Events" to "What the faculty organises, with the date, time, place and description.",
        "Timetable problems" to
            "If a class looks wrong, report it from its sheet and it reaches the people who manage the timetable.",
    ),
    staffTitle = "For the secretariat",
    staffText = "The timetable, the semester calendar, the announcements and the events are managed in a " +
        "dashboard in the browser. The timetable is imported from a CSV file and previewed before it reaches " +
        "students; timetable problems reported from the app arrive in one list.",
    staffButton = "Open the dashboard",
    privacyTitle = "Privacy",
    privacyText = "The server keeps your email, a hash of your password, your name, your phone number, your " +
        "group or picked subjects, your language and, while you are signed in, this phone's notification " +
        "token. New announcements and events reach your phone through Google's Firebase Cloud Messaging, " +
        "which carries their title and first lines. It also keeps your poll votes and form answers. If you " +
        "report a timetable problem, authorized timetable staff can see your name, email, description and " +
        "the class details; if you answer a form that is not anonymous, staff see your name and email next " +
        "to your answers. It keeps no location, contacts " +
        "or usage tracking. You can delete your account at any time, in the app or from this page, and your " +
        "reports, poll votes and form responses go with it.",
    faculty = "Faculty of Entrepreneurship, Business Engineering and Management",
    university = "National University of Science and Technology POLITEHNICA Bucharest",
    developedBy = "Developed by",
    rights = "All rights reserved.",
    logos = "The FAIMA and UNSTPB names and logos belong to the university.",
    support = "Support",
    deleteAccount = "Delete your account",
    weekWord = "Week",
    oddWeek = "Odd week",
    evenWeek = "Even week",
    months = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    ),
)

internal val SITE_STYLES = """
/* Always light. FAIMA's own colours from faima.upb.ro: ink #292929, red #ED5B52, lilac #CED4F8, yellow #F5C753. */
:root { --onp: #FFFFFF; --foot: #292929; --foot-line: #3A3A3A; --foot-text: #D6D6D2; --foot-muted: #A3A39F;
  --screen: #FAFAF9; --faima-red: #ED5B52; --faima-lilac: #CED4F8; --faima-yellow: #F5C753; color-scheme: light; }
@media (prefers-reduced-motion: no-preference) { html { scroll-behavior: smooth; } }
body { line-height: 21px; }
:focus-visible { outline: 2px solid var(--primary); outline-offset: 2px; }
.sr { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
.wrap { max-width: 1168px; margin: 0 auto; padding-left: 24px; padding-right: 24px; }
section[id] { scroll-margin-top: 16px; }
h2 { font-size: 34px; line-height: 38px; font-weight: 700; letter-spacing: -0.02em; margin: 0; }
.seal { display: block; flex: none; }
.seal img { display: block; width: 100%; height: 100%; object-fit: contain; }

.top { background: var(--surface); border-bottom: 1px solid var(--border); }
.top .wrap { display: flex; flex-wrap: wrap; align-items: center; gap: 12px 28px; padding-top: 14px; padding-bottom: 14px; }
.brand { display: flex; align-items: center; gap: 10px; color: var(--text); text-decoration: none; border-radius: 6px; }
.brand .seal { width: 44px; height: 36px; }
.brand .name strong { display: block; font-size: 17px; line-height: 22px; font-weight: 700; }
.brand .name span { display: block; font-size: 12px; line-height: 16px; color: var(--muted); white-space: nowrap; }
.top .spacer { flex: 1; }
.sections { display: flex; flex-wrap: wrap; gap: 4px 24px; font-size: 14px; line-height: 20px; font-weight: 500; }
.lk { color: var(--text); text-decoration: none; padding: 6px 0; border-radius: 4px; transition: color 150ms; }
.lk:hover { color: var(--primary); }
.lang { color: var(--muted); font-size: 13px; line-height: 18px; font-weight: 600; text-decoration: none;
  border: 1px solid var(--border); border-radius: 6px; padding: 7px 10px; transition: color 150ms, border-color 150ms; }
.lang:hover { color: var(--text); border-color: var(--muted); }
.cta, .store { display: inline-flex; align-items: center; gap: 10px; border: 1px solid var(--primary); border-radius: 6px;
  background: var(--primary); color: var(--onp); font-weight: 600; text-decoration: none; white-space: nowrap;
  transition: opacity 150ms, transform 150ms, border-color 150ms; }
.cta { padding: 7px 14px; font-size: 14px; line-height: 20px; }
.cta:hover, a.store:hover { opacity: 0.9; transform: translateY(-1px); }
.cta:active, a.store:active { transform: none; }

.hero { display: grid; grid-template-columns: minmax(24px, 1fr) minmax(0, 584px) minmax(0, 536px) minmax(24px, 1fr); }
.hero .copy { grid-column: 2; align-self: center; min-width: 0; padding: 72px 64px 80px 0; }
.now { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; margin: 0 0 28px; font-size: 13px; line-height: 18px; }
/* The teaching week as a ribbon in FAIMA's yellow, its tail cut in a V. */
.ticket { display: inline-flex; align-items: stretch; background: var(--faima-yellow); color: var(--text);
  clip-path: polygon(0 0, 100% 0, calc(100% - 10px) 50%, 100% 100%, 0 100%); }
.ticket .num { background: var(--text); color: #FFFFFF; font-weight: 700; padding: 4px 9px; }
.ticket .text { padding: 4px 22px 4px 10px; font-weight: 600; }
.now .semester { color: var(--muted); }
.hero h1 { font-size: 56px; line-height: 58px; font-weight: 700; letter-spacing: -0.03em; margin: 0; text-wrap: balance; }
.lead { font-size: 18px; line-height: 28px; color: var(--muted); margin: 24px 0 0; max-width: 30em; }
.stores { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 32px; }
.store { padding: 12px 20px; font-size: 15px; line-height: 21px; }
.store.ios { background: var(--text); border-color: var(--text); color: var(--bg); }
.store.off { background: none; border: 1px dashed var(--strong); color: var(--muted); cursor: default; gap: 0; }
.store .soon { font-weight: 500; }
.store .soon::before { content: "·"; margin: 0 6px; }
.facts { list-style: none; margin: 28px 0 0; padding: 0; font-size: 14px; line-height: 22px; color: var(--muted); }
.facts li { display: block; }

/* The ink block the phones stand on, cut at 45 degrees like the Multimedia Entertainment Hub mark. */
.stage { position: relative; overflow: hidden; grid-column: 3 / -1; background: var(--foot); padding: 56px 40px 64px;
  clip-path: polygon(0 0, 100% 0, 100% 100%, 72px 100%, 0 calc(100% - 72px)); }
/* The laurel wreath of the FAIMA seal, in lilac, framing the phones as it frames the name on the seal. */
.wreath { position: absolute; left: 50%; top: 50%; width: min(780px, 150%); aspect-ratio: 1; transform: translate(-50%, -50%);
  background: var(--faima-lilac); opacity: 0.3; -webkit-mask: url("/static/laurel.svg") center / contain no-repeat;
  mask: url("/static/laurel.svg") center / contain no-repeat; }
.pair { z-index: 1; position: relative; width: min(100%, 472px); margin: 0 auto; container-type: inline-size; }
.phone { background: #050505; box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.16); }
.phone.big { width: 62%; margin-left: 38%; padding: 6px; border-radius: 34px; padding: 1.4cqw; border-radius: 7.6cqw; }
.phone.small { position: absolute; left: 0; top: 15%; width: 45%; padding: 5px; border-radius: 26px; padding: 1.1cqw;
  border-radius: 5.8cqw; box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.16), 0 20px 44px rgba(0, 0, 0, 0.5); }
.screen { position: relative; overflow: hidden; aspect-ratio: 720 / 1616; background: var(--screen); }
.big .screen { border-radius: 29px; border-radius: 6.2cqw; }
.small .screen { border-radius: 21px; border-radius: 4.7cqw; }
.screen picture { position: absolute; inset: 0; opacity: 0; }
.screen picture:first-child { opacity: 1; }
.screen img { display: block; width: 100%; height: 100%; }
/* Each screen stays 5 s; the next one fades in over it during the last second, so nothing shows through. */
@keyframes turn { 0%, 33.33% { opacity: 1; } 40%, 93.33% { opacity: 0; } 100% { opacity: 1; } }
@media (prefers-reduced-motion: no-preference) {
  .screen picture { animation: turn 15s linear infinite; animation-delay: -1s; }
  .screen picture:nth-child(2) { animation-delay: -11s; }
  .screen picture:nth-child(3) { animation-delay: -6s; }
}

/* A band in FAIMA's lilac. */
.how { display: grid; grid-template-columns: 4fr 8fr; gap: 24px 48px; padding-top: 104px; padding-bottom: 104px;
  max-width: none; background: var(--faima-lilac);
  padding-left: max(24px, calc((100% - 1120px) / 2)); padding-right: max(24px, calc((100% - 1120px) / 2)); }
.how ol { list-style: none; margin: 0; padding: 0; max-width: 34em; font-size: 21px; line-height: 32px; color: #45475A; }
.how li + li { margin-top: 20px; }
.how strong { color: var(--text); font-weight: 600; }

.what { background: var(--surface); border-bottom: 1px solid var(--border); }
.what .wrap { display: grid; grid-template-columns: 5fr 7fr; gap: 40px 72px; padding-top: 80px; padding-bottom: 88px; }
.what .main h3 { font-size: 22px; line-height: 28px; margin: 40px 0 0; }
.what .main p { font-size: 16px; line-height: 25px; color: var(--muted); margin: 8px 0 0; max-width: 26em; }
.what dl { display: grid; grid-template-columns: 168px minmax(0, 1fr); align-content: start; margin: 6px 0 0;
  border-top: 2px solid var(--faima-red); }
.what dt, .what dd { margin: 0; padding: 15px 0; border-bottom: 1px solid var(--border); }
.what dt { font-weight: 600; padding-right: 24px; }
.what dd { color: var(--muted); }

.notes { display: grid; grid-template-columns: 5fr 7fr; gap: 48px 72px; padding-top: 80px; padding-bottom: 96px; }
.notes h2 { font-size: 22px; line-height: 28px; font-weight: 600; letter-spacing: -0.01em; }
.staff p { font-size: 17px; line-height: 27px; margin: 12px 0 0; }
.plain { display: inline-flex; margin-top: 24px; border: 1px solid var(--text); border-radius: 6px; color: var(--text);
  padding: 10px 18px; font-size: 14px; line-height: 20px; font-weight: 600; text-decoration: none;
  transition: background-color 150ms, color 150ms; }
.plain:hover { background: var(--text); color: var(--bg); }
.privacy p { margin: 12px 0 0; color: var(--muted); max-width: 40em; font-size: 14px; line-height: 22px; }

.foot { background: var(--foot); border-top: 1px solid var(--foot-line); color: var(--foot-text); }
.foot :focus-visible { outline-color: #2EBFF6; }
.foot a { color: var(--foot-text); text-decoration: none; transition: color 150ms; }
.foot a:hover { color: #FFFFFF; }
.foot .main { display: flex; flex-wrap: wrap; align-items: center; gap: 24px 56px; padding-top: 36px; padding-bottom: 28px; }
.foot .faculty { flex: 1 1 380px; min-width: 0; display: flex; align-items: center; gap: 16px; }
.foot .faculty .seal { width: 64px; height: 64px; }
.foot strong { display: block; color: #FFFFFF; font-size: 15px; line-height: 21px; font-weight: 600; }
.foot .faculty span span, .foot .meh span span { display: block; color: var(--foot-muted); font-size: 13px; line-height: 18px; }
.foot .faculty:hover strong, .foot .meh:hover strong { text-decoration: underline; text-underline-offset: 2px; }
.foot .meh { display: flex; align-items: center; gap: 12px; }
.foot .meh img { flex: none; width: 34px; height: 34px; object-fit: contain; }
.foot .bottom { border-top: 1px solid var(--foot-line); }
.foot .bottom .wrap { display: flex; flex-wrap: wrap; gap: 6px 24px; padding-top: 14px; padding-bottom: 20px; font-size: 13px;
  line-height: 18px; color: var(--foot-muted); }
.foot .rights { flex: 1 1 300px; margin: 0; }
.foot .bottom a { color: var(--foot-muted); }
.foot .bottom a:hover { color: #FFFFFF; }

@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after { transition: none !important; }
  .cta:hover, a.store:hover { transform: none; }
}
@media (max-width: 1100px) {
  .hero h1 { font-size: 44px; line-height: 47px; }
  .hero .copy { padding-right: 40px; }
  .stage { padding-left: 24px; padding-right: 24px; }
}
@media (max-width: 860px) {
  .top .wrap { gap: 8px 12px; padding-top: 10px; padding-bottom: 6px; }
  .sections { order: 10; flex-basis: 100%; gap: 0 16px; }
  .hero { grid-template-columns: minmax(0, 1fr); }
  .hero .copy { grid-column: 1; padding: 40px 24px 48px; }
  .stage { grid-column: 1; padding: 40px 24px 48px; clip-path: polygon(0 0, 100% 0, 100% 100%, 40px 100%, 0 calc(100% - 40px)); }
  .pair { margin: 0 auto; width: min(100%, 400px); }
  h2 { font-size: 28px; line-height: 32px; }
  .how, .what .wrap, .notes { grid-template-columns: minmax(0, 1fr); }
  .how { padding-top: 64px; padding-bottom: 64px; }
  .how ol { font-size: 18px; line-height: 28px; }
  .what .wrap { padding-top: 56px; padding-bottom: 56px; gap: 32px; }
  .what .main h3 { margin-top: 28px; }
  .notes { padding-top: 56px; padding-bottom: 64px; }
}
@media (max-width: 520px) {
  .wrap { padding-left: 16px; padding-right: 16px; }
  .hero .copy { padding: 32px 16px 40px; }
  .hero h1 { font-size: 36px; line-height: 39px; }
  .lead { font-size: 17px; line-height: 26px; }
  .stores > * { flex: 1 1 100%; justify-content: center; }
  .stage { padding: 32px 16px 40px; }
  .what dl { grid-template-columns: minmax(0, 1fr); }
  .what dt { padding-bottom: 0; border-bottom: 0; }
  .what dd { padding-top: 2px; }
}
"""
