// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.RoutingContext
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import net.mehstudios.etimetable.model.Activity
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Event
import net.mehstudios.etimetable.model.Parity
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.schedule.TeachingCalendar
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.schedule.meetsOn
import net.mehstudios.etimetable.schedule.shownWeekDay
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.reports.TimetableReport
import net.mehstudios.etimetable.server.timetable.TimetableSheet
import kotlin.time.Clock

private val MONTH_NAMES_RO = listOf(
    "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie",
    "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie",
)
private val MONTH_NAMES_EN = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)
private val SHORT_MONTHS_RO = listOf("ian", "feb", "mar", "apr", "mai", "iun", "iul", "aug", "sep", "oct", "nov", "dec")
private val SHORT_MONTHS_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** The start page: the week, what is happening now, what needs doing, and what changed. */
internal suspend fun RoutingContext.overview(services: Services, admin: Admin) {
    val lang = admin.lang
    val dataset = services.datasets.current()?.dataset
    val now = Clock.System.facultyNow()
    val reports = services.reports.page(closed = false, offset = 0, limit = 4)
    val openReports = services.reports.count(closed = false)
    val events = services.events.forApps().filter { it.over > Clock.System.now() }.take(3)
    val students = services.accounts.counts()
    val isAdmin = admin.role == AdminRole.ADMIN
    val audit = if (isAdmin) services.audit.page(AuditFilter(), 0, 6) else emptyList()
    val lastTimetableChange = services.audit.page(AuditFilter(category = AuditCategory.TIMETABLE), 0, 1).firstOrNull()
    val security = if (isAdmin) {
        SecurityFacts(
            signIns = services.admins.latestSignIns(3),
            accounts = services.admins.list(),
            sessions = services.admins.sessions(admin.id).size,
            failed = services.admins.failedLoginsToday(),
        )
    } else {
        null
    }
    call.respondHtml {
        adminPage(
            lang.t("Prezentare", "Overview"),
            admin,
            Section.OVERVIEW,
            context = { +"${dayName(now.date.dayOfWeek.ordinal + 1, lang)}, ${longDate(now.date, lang)}" },
            actions = {
                if (dataset != null) {
                    a(
                        href = "/admin/semesters/${dataset.semester.id.encodeURLParameter()}#import",
                        classes = "btn secondary",
                    ) {
                        +lang.t("Importă orarul", "Import timetable")
                    }
                }
                a(href = "/admin/events/new", classes = "btn secondary") { +lang.t("Eveniment nou", "New event") }
                a(href = "/admin/announcements/new", classes = "btn") { +lang.t("Anunț nou", "New announcement") }
            },
        ) {
            if (dataset == null) {
                div("card") {
                    h2 { +lang.t("Niciun semestru în aplicație", "No semester live in the app") }
                    p {
                        +lang.t(
                            "Aplicația nu are încă ce arăta. Creează semestrul, importă orarul, apoi fă-l curent. ",
                            "The app has nothing to display yet. Create a semester, import the timetable, then set it as current. ",
                        )
                        a(href = "/admin/semesters") { +lang.t("Mergi la semestre", "Go to semesters") }
                    }
                }
                return@adminPage
            }
            div("ov-top") {
                weekStrip(dataset, now.date, lastTimetableChange, students.total, lang)
                section("ov-card") {
                    div("ov-head") { h2 { +lang.t("De făcut", "To do") } }
                    todo(dataset, lang)
                }
            }
            div("overview") {
                div("ov-main") {
                    nowCard(dataset, now, lang)
                    reportsCard(reports, openReports, lang)
                    if (isAdmin) auditCard(audit, lang)
                }
                div("ov-side") {
                    eventsCard(events, lang)
                    if (security != null) securityCard(security, lang)
                }
            }
        }
    }
}

private fun FlowContent.weekStrip(
    dataset: Dataset,
    today: LocalDate,
    lastChange: AuditEntry?,
    students: Int,
    lang: AdminLang,
) {
    val calendar = TeachingCalendar(dataset.semester)
    // on a weekend the coming week, as in the apps and on the public page
    val week = calendar.weekOf(today.shownWeekDay())
    val pause = calendar.breakOn(today.shownWeekDay())
    val nextBreak = dataset.semester.breaks.filter { it.firstDay > today }.minByOrNull { it.firstDay }
    val shortMonths = if (lang.isEn) SHORT_MONTHS_EN else SHORT_MONTHS_RO
    val monthNames = if (lang.isEn) MONTH_NAMES_EN else MONTH_NAMES_RO
    section("weekstrip") {
        attributes["aria-label"] = lang.t("Săptămâna curentă", "Current week")
        div("num tnum") { +(week?.number?.toString() ?: "-") }
        div("part") {
            strong {
                +when {
                    week != null -> lang.t(
                        "Săptămâna ${week.number}, ${if (week.parity == Parity.ODD) "impară" else "pară"}",
                        "Week ${week.number}, ${if (week.parity == Parity.ODD) "odd" else "even"}",
                    )
                    pause != null -> pause.name.get(lang.code)
                    today < dataset.semester.firstDay -> lang.t(
                        "Semestrul începe pe ${longDate(dataset.semester.firstDay, lang)}",
                        "Semester starts on ${longDate(dataset.semester.firstDay, lang)}",
                    )
                    else -> lang.t("Semestrul s-a încheiat", "Semester ended")
                }
            }
            span {
                +listOfNotNull(
                    week?.let {
                        val friday = LocalDate.fromEpochDays(it.monday.toEpochDays() + 4)
                        "${it.monday.day} ${shortMonths[it.monday.month.ordinal]} - " +
                            "${friday.day} ${shortMonths[friday.month.ordinal]}"
                    },
                    week?.let {
                        lang.t(
                            "săptămâna ${it.number} din ${calendar.weeks.size}",
                            "week ${it.number} of ${calendar.weeks.size}",
                        )
                    },
                    nextBreak?.let {
                        val breakName = it.name.get(lang.code)
                        val renderedName = if (lang.isEn) breakName else breakName.lowercase()
                        lang.t(
                            "$renderedName începe pe ${it.firstDay.day} ${monthNames[it.firstDay.month.ordinal]}",
                            "$renderedName starts ${monthNames[it.firstDay.month.ordinal]} ${it.firstDay.day}",
                        )
                    },
                ).joinToString(" · ")
            }
            // the semester's teaching weeks as a ruler: the ones behind, this one, the ones ahead
            if (week != null) {
                div("weeks") {
                    attributes["aria-hidden"] = "true"
                    calendar.weeks.forEach {
                        span(
                            when {
                                it.number < week.number -> "past"
                                it.number == week.number -> "this"
                                else -> null
                            },
                        )
                    }
                }
            }
        }
        p("semester") {
            strong { +dataset.semester.name.get(lang.code) }
            +" · ${dataset.activities.size} ${plural(
                dataset.activities.size,
                "clasă",
                "clase",
                "class",
                "classes",
                lang,
            )} · ${dataset.groups.size} ${plural(dataset.groups.size, "grupă", "grupe", "group", "groups", lang)}"
            +" · $students ${plural(
                students,
                "cont de student",
                "conturi de studenți",
                "student account",
                "student accounts",
                lang,
            )}"
            if (lastChange != null) {
                +" · ${lang.t(
                    "ultima modificare",
                    "last edit",
                )} ${shortTime(lastChange.at, lang)}, ${lastChange.adminEmail}"
            }
        }
    }
}

private fun FlowContent.nowCard(dataset: Dataset, now: LocalDateTime, lang: AdminLang) {
    val calendar = TeachingCalendar(dataset.semester)
    val today = dataset.activities.filter { calendar.meetsOn(it.slot, now.date) }
    val running = today.filter { it.slot.start <= now.time && now.time < it.slot.end }
    val next = today.filter { it.slot.start > now.time }
    val nextStart = next.minOfOrNull { it.slot.start }
    val shown = (running.ifEmpty { next.filter { it.slot.start == nextStart } }).sortedWith(
        compareBy({ it.slot.start }, { dataset.subjectsById[it.subjectId]?.name?.get(lang.code).orEmpty() }),
    )
    val colours = subjectColours(dataset)
    section("ov-card") {
        div("ov-head") {
            h2 {
                if (running.isNotEmpty()) span("dot open")
                +(
                    if (running.isNotEmpty()) {
                        lang.t(
                            "Acum în facultate",
                            "Happening now",
                        )
                    } else {
                        lang.t("Următoarele clase", "Upcoming classes")
                    }
                    )
            }
            span("hint") {
                val time = now.time.toString().take(5)
                +when {
                    running.isNotEmpty() && nextStart != null ->
                        lang.t(
                            "$time · ${running.size} ${plural(running.size, "clasă", "clase")} în desfășurare, " +
                                "${next.count { it.slot.start == nextStart }} încep la $nextStart",
                            "$time · ${running.size} ${plural(
                                running.size,
                                "clasă",
                                "clase",
                                "class",
                                "classes",
                                lang,
                            )} in progress, " +
                                "${next.count { it.slot.start == nextStart }} start at $nextStart",
                        )
                    running.isNotEmpty() -> lang.t(
                        "$time · ${running.size} ${plural(running.size, "clasă", "clase")} în desfășurare",
                        "$time · ${running.size} ${plural(
                            running.size,
                            "clasă",
                            "clase",
                            "class",
                            "classes",
                            lang,
                        )} in progress",
                    )
                    nextStart != null -> lang.t(
                        "$time · nicio clasă acum; următoarele încep la $nextStart",
                        "$time · no class right now; next starts at $nextStart",
                    )
                    else -> lang.t("$time · nicio clasă azi", "$time · no classes today")
                }
            }
            a(href = "/admin/schedule?day=${now.date.dayOfWeek.ordinal + 1}", classes = "more") {
                +lang.t("Tot orarul de azi", "All classes today")
            }
        }
        if (shown.isEmpty()) {
            emptyState(
                if (now.date.dayOfWeek in
                    listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
                ) {
                    "Weekend"
                } else {
                    lang.t("Nicio clasă azi", "No classes today")
                },
                lang.t("Orarul de azi nu are alte clase.", "There are no more classes scheduled today."),
            )
            return@section
        }
        div("scroll") {
            table {
                thead {
                    tr {
                        th { +lang.t("Ora", "Time") }
                        th { +lang.t("Materie", "Subject") }
                        th { +lang.t("Tip", "Type") }
                        th { +lang.t("Grupe", "Groups") }
                        th { +lang.t("Sală", "Room") }
                        th { +lang.t("Cadru didactic", "Professor") }
                    }
                }
                tbody {
                    shown.take(8).forEach { a ->
                        tr {
                            td("tnum") {
                                style = "white-space: nowrap"
                                +"${a.slot.start} - ${a.slot.end}"
                            }
                            td {
                                span("bar") { style = "background: ${colours[a.subjectId] ?: SUBJECT_COLOURS[0]}" }
                                +(dataset.subjectsById[a.subjectId]?.name?.get(lang.code) ?: a.subjectId)
                            }
                            td { +typeName(a.type, lang) }
                            td { +audienceOf(dataset, a, lang) }
                            td {
                                val room = dataset.roomsById[a.roomId]?.code
                                if (room == null) span("missing") { +lang.t("Fără sală", "No room") } else +room
                            }
                            td { +(dataset.professorsById[a.professorId]?.displayName ?: "-") }
                        }
                    }
                }
            }
        }
        if (shown.size > 8) {
            p("ov-foot") {
                +lang.t(
                    "Încă ${shown.size - 8} ${plural(shown.size - 8, "clasă", "clase")}.",
                    "${shown.size - 8} more ${plural(shown.size - 8, "clasă", "clase", "class", "classes", lang)}.",
                )
            }
        }
    }
}

private fun FlowContent.reportsCard(reports: List<TimetableReport>, open: Int, lang: AdminLang) {
    section("ov-card") {
        div("ov-head") {
            h2 {
                +lang.t("Probleme de orar deschise", "Open timetable reports")
                span("count") { +open.toString() }
            }
            a(href = "/admin/reports", classes = "more") { +lang.t("Toate problemele", "All reports") }
        }
        if (reports.isEmpty()) {
            emptyState(
                lang.t("Nicio problemă deschisă", "No open reports"),
                lang.t(
                    "Studenții raportează din aplicație, de pe pagina unei clase.",
                    "Students submit reports from a class detail screen in the app.",
                ),
            )
            return@section
        }
        ul("ov-list reports") {
            reports.forEach { r ->
                li {
                    a(href = "/admin/reports?selected=${r.id}") {
                        span("what") {
                            strong {
                                +"${r.snapshot.subjectName}, ${typeName(r.snapshot.activity.type, lang).lowercase()}"
                            }
                            span("hint") { +" · ${r.snapshot.audience.ifBlank { lang.t("fără grupe", "no groups") }}" }
                        }
                        span("text") { +r.description.take(140) }
                    }
                    span("when tnum") { +shortTime(r.createdAt, lang) }
                }
            }
        }
        if (open > reports.size) {
            p("ov-foot") {
                +lang.t(
                    "Încă ${open - reports.size} ${plural(
                        open - reports.size,
                        "problemă deschisă",
                        "probleme deschise",
                    )}.",
                    "${open - reports.size} more ${plural(
                        open - reports.size,
                        "problemă deschisă",
                        "probleme deschise",
                        "open report",
                        "open reports",
                        lang,
                    )}.",
                )
            }
        }
    }
}

private fun FlowContent.auditCard(entries: List<AuditEntry>, lang: AdminLang) {
    section("ov-card") {
        div("ov-head") {
            h2 { +lang.t("Activitate recentă", "Recent activity") }
            span("hint") { +lang.t("din jurnal", "from audit log") }
            a(href = "/admin/audit", classes = "more") { +lang.t("Tot jurnalul", "Full log") }
        }
        if (entries.isEmpty()) {
            emptyState(
                lang.t("Nicio modificare încă", "No changes yet"),
                lang.t("Aici apar ultimele schimbări făcute în panou.", "Recent dashboard changes will appear here."),
            )
            return@section
        }
        ul("ov-list audit") {
            entries.forEach { e ->
                li {
                    span("when tnum") { +shortTime(e.at, lang) }
                    span("who") { +e.adminEmail }
                    span("text") { +e.summary }
                }
            }
        }
    }
}

private fun FlowContent.eventsCard(events: List<Event>, lang: AdminLang) {
    val shortMonths = if (lang.isEn) SHORT_MONTHS_EN else SHORT_MONTHS_RO
    section("ov-card") {
        div("ov-head") {
            h2 { +lang.t("Evenimente următoare", "Upcoming events") }
            a(href = "/admin/events", classes = "more") { +lang.t("Toate", "All") }
        }
        if (events.isEmpty()) {
            emptyState(lang.t("Niciun eveniment programat", "No upcoming events")) {
                a(href = "/admin/events/new", classes = "btn secondary small") { +lang.t("Adaugă unul", "Add one") }
            }
            return@section
        }
        ul("ov-list events") {
            events.forEach { e ->
                val local = e.startsAt.toLocalDateTime(FacultyTimeZone)
                li {
                    a(href = "/admin/events/${e.id.encodeURLParameter()}") {
                        span("date") {
                            span("d tnum") { +local.date.day.toString() }
                            span("m") { +shortMonths[local.date.month.ordinal] }
                        }
                        span("what") {
                            strong { +e.title }
                            span("text") { +whenAndWhere(e, lang = lang) }
                        }
                    }
                }
            }
        }
    }
}

private class SecurityFacts(
    val signIns: List<Pair<String, LoginAttempt>>,
    val accounts: List<AdminAccount>,
    val sessions: Int,
    val failed: Int,
)

private fun FlowContent.securityCard(facts: SecurityFacts, lang: AdminLang) {
    section("ov-card") {
        div("ov-head") {
            h2 { +lang.t("Securitate", "Security") }
        }
        if (facts.signIns.isNotEmpty()) {
            div("ov-sub") { +lang.t("Ultimele autentificări", "Recent sign-ins") }
            ul("ov-list signins") {
                facts.signIns.forEach { (email, attempt) ->
                    li {
                        span("what") {
                            +email
                            span("hint") { +" · ${describeAgent(attempt.userAgent, lang)}" }
                        }
                        span("when tnum") { +shortTime(attempt.at, lang) }
                    }
                }
            }
        }
        val active = facts.accounts.filter { !it.disabled }
        ul("ov-list facts") {
            li {
                span("what") {
                    +lang.t("Sesiunile tale active: ${facts.sessions}", "Your active sessions: ${facts.sessions}")
                }
                a(href = "/admin/account", classes = "more") { +lang.t("Vezi și închide", "View and manage") }
            }
            li {
                span("what") {
                    +lang.t(
                        "Autentificare în doi pași: ${active.count {
                            it.twoStep
                        }} din ${active.size} ${plural(active.size, "cont", "conturi")}",
                        "Two-step sign-in: ${active.count {
                            it.twoStep
                        }} of ${active.size} ${plural(active.size, "cont", "conturi", "account", "accounts", lang)}",
                    )
                }
                a(href = "/admin/admins", classes = "more") { +lang.t("Conturi", "Accounts") }
            }
        }
        p("ov-foot") {
            +lang.t(
                "${facts.failed} ${plural(
                    facts.failed,
                    "încercare greșită",
                    "încercări greșite",
                )} în ultimele 24 de ore. " +
                    "După 5 la rând, contul se blochează 15 minute.",
                "${facts.failed} ${plural(
                    facts.failed,
                    "încercare greșită",
                    "încercări greșite",
                    "failed attempt",
                    "failed attempts",
                    lang,
                )} in the last 24 hours. " +
                    "After 5 in a row, the account locks for 15 minutes.",
            )
        }
    }
}

/** What the current semester still lacks, from the data itself. */
private fun FlowContent.todo(dataset: Dataset, lang: AdminLang) {
    val noTeacher = dataset.activities.count { it.professorId == null }
    val noRoom = dataset.activities.count { it.roomId == null }
    val clashes = TimetableSheet.doubleBookings(dataset).size
    val noEmail = dataset.professors.count { it.email == null }
    val semester = "/admin/semesters/${dataset.semester.id.encodeURLParameter()}"
    ul("ov-list tasks") {
        if (dataset.activities.isEmpty()) {
            todoItem(
                "bad",
                lang.t("Semestrul nu are încă orar", "The semester has no timetable yet"),
                lang.t("Importă fișierul cu orarul.", "Import the timetable file."),
                "$semester#import",
            )
        }
        if (noTeacher > 0) {
            todoItem(
                "warn",
                lang.t(
                    "$noTeacher ${plural(noTeacher, "clasă fără", "clase fără")} profesor",
                    "$noTeacher ${plural(
                        noTeacher,
                        "clasă fără",
                        "clase fără",
                        "class",
                        "classes",
                        lang,
                    )} without a professor",
                ),
                lang.t("Studenții nu văd cine ține clasa.", "Students cannot see who teaches the class."),
                "/admin/schedule?incomplete=on",
            )
        }
        if (noRoom > 0) {
            todoItem(
                "warn",
                lang.t(
                    "$noRoom ${plural(noRoom, "clasă fără", "clase fără")} sală",
                    "$noRoom ${plural(noRoom, "clasă fără", "clase fără", "class", "classes", lang)} without a room",
                ),
                lang.t("Aplicația arată \"Fără sală\".", "The app shows \"No room\"."),
                "/admin/schedule?incomplete=on",
            )
        }
        if (clashes > 0) {
            todoItem(
                "warn",
                lang.t(
                    "$clashes ${plural(clashes, "suprapunere", "suprapuneri")} de săli sau profesori",
                    "$clashes room or professor ${plural(
                        clashes,
                        "suprapunere",
                        "suprapuneri",
                        "conflict",
                        "conflicts",
                        lang,
                    )}",
                ),
                lang.t(
                    "Aceeași sală sau același profesor, la aceeași oră.",
                    "Same room or same professor scheduled at the same time.",
                ),
                "$semester#problems",
            )
        }
        if (noEmail > 0) {
            todoItem(
                "warn",
                lang.t(
                    "$noEmail ${plural(noEmail, "profesor fără", "profesori fără")} email",
                    "$noEmail ${plural(
                        noEmail,
                        "profesor fără",
                        "profesori fără",
                        "professor",
                        "professors",
                        lang,
                    )} without email",
                ),
                lang.t(
                    "Studenții nu au cum să le scrie din aplicație.",
                    "Students have no way to email them from the app.",
                ),
                "/admin/professors?no_email=on",
            )
        }
        if (dataset.activities.isNotEmpty() && noTeacher == 0 && noRoom == 0 && clashes == 0) {
            todoItem(
                "ok",
                lang.t("Orarul nu are probleme cunoscute", "No known timetable issues"),
                lang.t("Toate clasele au profesor și sală.", "Every class has a professor and a room."),
                null,
            )
        }
    }
}

private fun UL.todoItem(kind: String, title: String, note: String, href: String?) {
    li {
        val body: FlowContent.() -> Unit = {
            span("mark $kind")
            span("what") {
                strong { +title }
                span("text") { +note }
            }
        }
        if (href != null) a(href = href) { body() } else div { body() }
    }
}

private fun audienceOf(dataset: Dataset, a: Activity, lang: AdminLang): String =
    formatAudience(dataset, a.audience, lang = lang).ifBlank { "-" }

internal val OVERVIEW_STYLES = """
.ov-top { display: grid; grid-template-columns: minmax(0, 7fr) minmax(0, 5fr); gap: 32px 48px; align-items: start; margin-bottom: 40px; }
.weekstrip { display: grid; grid-template-columns: auto minmax(0, 1fr); gap: 4px 20px; align-items: center; }
.weekstrip .num { font-size: 72px; line-height: 72px; font-weight: 700; letter-spacing: -0.04em; }
.weekstrip .part { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.weekstrip .part strong { font-size: 20px; line-height: 26px; font-weight: 600; letter-spacing: -0.01em; }
.weekstrip .part > span { color: var(--muted); }
.weekstrip .weeks { display: flex; gap: 3px; max-width: 420px; margin-top: 10px; }
.weekstrip .weeks span { flex: 1; height: 6px; border-radius: 1px; background: var(--border); }
.weekstrip .weeks .past { background: var(--muted); }
.weekstrip .weeks .this { background: var(--now); }
.weekstrip .semester { grid-column: 1 / -1; margin: 14px 0 0; padding-top: 12px; border-top: 1px solid var(--border);
  font-size: 14px; line-height: 20px; color: var(--muted); }
.weekstrip .semester strong { color: var(--text); font-weight: 600; }
.overview { display: grid; grid-template-columns: minmax(0, 7fr) minmax(0, 5fr); gap: 40px 48px; align-items: start; }
.ov-main, .ov-side { min-width: 0; display: flex; flex-direction: column; gap: 40px; }
.ov-card { min-width: 0; }
.ov-card table { border: 0; border-radius: 0; background: none; }
.ov-card th:first-child, .ov-card td:first-child { padding-left: 0; }
.ov-card th:last-child, .ov-card td:last-child { padding-right: 0; }
.ov-card tr:last-child td { border-bottom: 1px solid var(--border); }
.ov-card .empty { padding: 14px 0; border-bottom: 1px solid var(--border); }
.ov-head { display: flex; flex-wrap: wrap; align-items: baseline; gap: 2px 12px; padding-bottom: 8px; border-bottom: 2px solid var(--text); }
.ov-head h2 { margin: 0; font-size: 17px; line-height: 22px; display: flex; align-items: center; gap: 8px; }
.ov-head h2 .dot { margin: 0; }
.ov-head .hint { margin: 0; }
.ov-card a.more, .ov-head .more { margin-left: auto; font-size: 13px; line-height: 18px; font-weight: 500; text-decoration: none; }
.ov-card a.more:hover { text-decoration: underline; }
.ov-sub { padding: 12px 0 0; font-size: 13px; line-height: 18px; font-weight: 600; color: var(--muted); }
.ov-foot { margin: 0; padding: 10px 0 0; font-size: 13px; line-height: 18px; color: var(--muted); }
.ov-card .bar { display: inline-block; width: 4px; height: 18px; border-radius: 2px; margin-right: 10px; vertical-align: -4px; }
.ov-card .missing { color: var(--now); font-weight: 600; }
ul.ov-list { list-style: none; margin: 0; padding: 0; }
ul.ov-list > li { display: flex; gap: 12px; align-items: flex-start; padding: 10px 0; border-bottom: 1px solid var(--border);
  font-size: 14px; line-height: 20px; }
ul.ov-list > li > a:not(.more), ul.ov-list > li > div { display: flex; gap: 12px; flex: 1; min-width: 0; color: var(--text); text-decoration: none; }
ul.ov-list > li > a:not(.more):hover strong { color: var(--primary); text-decoration: underline; text-underline-offset: 2px; }
ul.ov-list .what { flex: 1; min-width: 0; }
ul.ov-list .what > strong, ul.ov-list .what > .text { display: block; }
ul.ov-list.reports > li > a { display: block; }
ul.ov-list.reports .what > strong { display: inline; }
ul.ov-list.reports .text { display: block; margin-top: 2px; }
ul.ov-list .what .hint { display: inline; margin: 0; }
ul.ov-list .text { color: var(--muted); font-size: 13px; line-height: 18px; overflow: hidden; text-overflow: ellipsis; }
ul.ov-list .value { flex: none; max-width: 60%; color: var(--muted); font-size: 13px; line-height: 20px; text-align: right; overflow-wrap: anywhere; }
ul.ov-list .when { flex: none; color: var(--muted); font-size: 13px; white-space: nowrap; }
ul.ov-list.audit > li { display: grid; grid-template-columns: 84px minmax(0, 1fr); gap: 0 12px; }
ul.ov-list.audit .who { grid-column: 2; color: var(--muted); font-size: 13px; line-height: 18px; overflow: hidden; text-overflow: ellipsis; }
ul.ov-list.audit .text { grid-column: 2; grid-row: 1; color: var(--text); font-size: 14px; line-height: 20px; }
ul.ov-list.audit .when { grid-row: 1; }
ul.ov-list .mark { flex: none; width: 8px; height: 8px; margin-top: 6px; border-radius: 50%; background: var(--change); }
ul.ov-list .mark.bad { background: var(--now); } ul.ov-list .mark.ok { background: var(--ok); }
ul.ov-list .date { flex: none; width: 40px; display: flex; flex-direction: column; }
ul.ov-list .date .d { font-size: 22px; line-height: 24px; font-weight: 700; letter-spacing: -0.02em; }
ul.ov-list .date .m { font-size: 12px; line-height: 16px; color: var(--muted); }
@media (max-width: 1100px) { .ov-top, .overview { grid-template-columns: minmax(0, 1fr); } }
@media (max-width: 520px) { .weekstrip .num { font-size: 56px; line-height: 56px; } }
"""
