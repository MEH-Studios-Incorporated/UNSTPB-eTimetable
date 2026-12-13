// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.http.withCharset
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import kotlinx.html.*
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.reports.ReportStatus
import net.mehstudios.etimetable.server.reports.TimetableReport
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

internal fun Route.reportRoutes(services: Services) {
    page("/reports", services) { admin -> reportsPage(services, admin, reportId(call.parameters["selected"])) }
    // the old address of one report, still in links and redirects
    page("/reports/{report}", services) { admin ->
        val id = reportId(call.parameters["report"]) ?: return@page call.respond(HttpStatusCode.NotFound)
        val report = services.reports.find(id) ?: return@page call.respond(HttpStatusCode.NotFound)
        reportsPage(services, admin, report.id, forceClosed = report.status != ReportStatus.OPEN)
    }
    page("/reports.csv", services) { admin ->
        val closed = call.parameters["status"] == "closed"
        val semester = call.parameters["semester"]?.takeIf { it.isNotBlank() }
        val text = call.parameters["q"].orEmpty()
        val seeStudent = admin.role != AdminRole.SUPPORT
        val total = services.reports.count(closed, semester, text, searchStudent = seeStudent)
        val rows = services.reports.page(closed, 0, total, semester, text, searchStudent = seeStudent)
            .map { it.hideStudent(admin.role) }
        call.response.header(
            HttpHeaders.ContentDisposition,
            "attachment; filename=\"probleme-de-orar-${if (closed) "inchise" else "deschise"}.csv\"",
        )
        call.respondText(reportsCsv(rows), ContentType.Text.CSV.withCharset(Charsets.UTF_8))
    }

    action("/reports/{report}/review", services) { admin ->
        val lang = admin.lang
        val form = call.receiveParameters()
        val expected = call.sessions.get<AdminCookie>()?.token?.let(::reportCsrf).orEmpty()
        val supplied = form["csrf"].orEmpty()
        if (expected.isEmpty() || !MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())) {
            return@action call.respond(HttpStatusCode.Forbidden)
        }
        val id = reportId(call.parameters["report"]) ?: return@action call.respond(HttpStatusCode.NotFound)
        val status = ReportStatus.entries.singleOrNull { it.value == form["status"] && it != ReportStatus.OPEN }
            ?: return@action call.respond(HttpStatusCode.UnprocessableEntity)
        if (services.reports.find(id) == null) return@action call.respond(HttpStatusCode.NotFound)
        if (!services.reports.review(id, status, admin.id)) {
            return@action call.respondHtml(HttpStatusCode.Conflict) {
                adminPage(lang.t("Sesizare deja închisă", "Report already closed"), admin, Section.REPORTS) {
                    p("notice") {
                        +lang.t(
                            "Alt editor a închis deja această sesizare. Starea nu a fost schimbată.",
                            "Another editor already closed this report. Its status was not changed.",
                        )
                    }
                    a(href = "/admin/reports/$id", classes = "btn secondary") {
                        +lang.t("Vezi sesizarea", "View report")
                    }
                }
            }
        }
        services.audit.record(
            admin,
            AuditCategory.REPORTS,
            "a marcat o problemă de orar ca ${status.label().lowercase()}",
        )
        call.respondRedirect(
            "/admin/reports?status=closed&selected=$id&${"msg=" + lang.t(
                "Problema a fost închisă.",
                "Report closed.",
            ).encodeURLParameter()}",
        )
    }
}

/**
 * The reports table, and the selected report in a panel beside it with the class as the
 * student saw it, what changed since, what they wrote and the actions.
 */
private suspend fun RoutingContext.reportsPage(
    services: Services,
    admin: Admin,
    selectedId: UUID?,
    forceClosed: Boolean = false,
) {
    val lang = admin.lang
    val closed = forceClosed || call.parameters["status"] == "closed"
    val semester = call.parameters["semester"]?.takeIf { it.isNotBlank() }
    val text = call.parameters["q"].orEmpty().trim()
    val seeStudent = admin.role != AdminRole.SUPPORT
    val openCount = services.reports.count(false, semester, text, searchStudent = seeStudent)
    val closedCount = services.reports.count(true, semester, text, searchStudent = seeStudent)
    val paging = call.parameters.paging(if (closed) closedCount else openCount)
    val reports = services.reports.page(closed, paging.offset, paging.size, semester, text, searchStudent = seeStudent)
        .map { it.hideStudent(admin.role, lang) }
    val semesters = services.reports.semesters()
    val chosen = selectedId?.let { services.reports.find(it) }?.hideStudent(admin.role, lang)
    val dataset = chosen?.let { services.datasets.dataset(it.semesterId) }
    val others = chosen?.let { services.reports.openFor(it.semesterId, it.activityId, it.id) } ?: 0
    val csrf = call.sessions.get<AdminCookie>()?.token?.let(::reportCsrf).orEmpty()
    val query = call.request.queryParameters
    val status = if (closed) "closed" else null
    call.respondHtml {
        adminPage(
            lang.t("Probleme de orar", "Timetable reports"),
            admin,
            Section.REPORTS,
            context = {
                +lang.t(
                    "Trimise de studenți din aplicație, de pe pagina unei clase. " +
                        "Orarul nu se schimbă până nu corectezi clasa.",
                    "Submitted by students from a class screen in the app. " +
                        "The timetable does not change until you edit the class.",
                )
            },
            actions = {
                a(
                    href = linkTo(
                        "/admin/reports.csv",
                        query,
                        mapOf("page" to null, "size" to null, "selected" to null),
                    ),
                    classes = "btn secondary",
                ) {
                    +lang.t("Exportă CSV", "Export CSV")
                }
            },
        ) {
            notice(call.parameters["msg"])
            notice(call.parameters["err"], error = true)
            div(if (chosen != null) "split" else "split single") {
                div("main-col") {
                    tableCard(
                        filters = {
                            nav("tabs") {
                                attributes["aria-label"] = lang.t("Stare", "Status")
                                a(
                                    href = linkTo(
                                        "/admin/reports",
                                        query,
                                        mapOf(
                                            "status" to null,
                                            "page" to null,
                                            "selected" to null,
                                        ),
                                    ),
                                    classes = if (closed) null else "active",
                                ) {
                                    +lang.t("Deschise", "Open")
                                    span("n") { +openCount.toString() }
                                }
                                a(
                                    href = linkTo(
                                        "/admin/reports",
                                        query,
                                        mapOf(
                                            "status" to "closed",
                                            "page" to null,
                                            "selected" to null,
                                        ),
                                    ),
                                    classes = if (closed) "active" else null,
                                ) {
                                    +lang.t("Închise", "Closed")
                                    span("n") { +closedCount.toString() }
                                }
                            }
                            form(action = "/admin/reports", method = FormMethod.get, classes = "filters") {
                                if (status != null) hiddenInput(name = "status") { value = status }
                                searchInput(name = "q") {
                                    value = text
                                    placeholder = if (seeStudent) {
                                        lang.t("Materie, student sau text", "Subject, student or text")
                                    } else {
                                        lang.t("Materie sau text", "Subject or text")
                                    }
                                    attributes["aria-label"] = lang.t("Caută în probleme", "Search reports")
                                }
                                if (semesters.size > 1) {
                                    select {
                                        name = "semester"
                                        attributes["aria-label"] = lang.t("Semestru", "Semester")
                                        option {
                                            value = ""
                                            +lang.t("Toate semestrele", "All semesters")
                                        }
                                        semesters.forEach { (id, name) ->
                                            option {
                                                value = id
                                                selected = id == semester
                                                +name
                                            }
                                        }
                                    }
                                }
                                button(classes = "secondary") { +lang.t("Caută", "Search") }
                            }
                        },
                        footer = { pager(paging, "/admin/reports", query, lang) },
                    ) {
                        if (reports.isEmpty()) {
                            emptyState(
                                if (closed) {
                                    lang.t("Nicio problemă închisă", "No closed reports")
                                } else {
                                    lang.t("Nicio problemă deschisă", "No open reports")
                                },
                                if (text.isNotEmpty() || semester != null) {
                                    lang.t(
                                        "Niciun raport nu se potrivește cu căutarea. Șterge căutarea sau alege toate semestrele.",
                                        "No report matches this filter. Clear the search or choose all semesters.",
                                    )
                                } else if (!closed) {
                                    lang.t(
                                        "Studenții trimit problemele din aplicație, de pe pagina clasei.",
                                        "Students send timetable reports from a class detail screen in the app.",
                                    )
                                } else {
                                    null
                                },
                            )
                        } else {
                            reportTable(reports, chosen?.id, query, lang)
                        }
                    }
                }
                if (chosen != null) reportPanel(chosen, dataset, others, csrf, query, lang)
            }
        }
    }
}

private fun FlowContent.reportTable(
    reports: List<TimetableReport>,
    selected: UUID?,
    query: io.ktor.http.Parameters,
    lang: AdminLang,
) {
    table {
        thead {
            tr {
                th { +lang.t("Stare", "Status") }
                th { +lang.t("Clasă", "Class") }
                th(classes = "wide") { +lang.t("Grupe", "Groups") }
                th { +lang.t("Când", "When") }
                th { +lang.t("Raportat de", "Reported by") }
                th(classes = "wide") { +lang.t("Primită", "Received") }
            }
        }
        tbody {
            reports.forEach { r ->
                tr(if (r.id == selected) "selected" else null) {
                    td {
                        style = "white-space: nowrap"
                        span(if (r.status == ReportStatus.OPEN) "dot open" else "dot ok")
                        +r.status.label(lang)
                    }
                    td {
                        a(href = linkTo("/admin/reports", query, mapOf("selected" to r.id.toString()))) {
                            +r.snapshot.subjectName
                        }
                        div("hint") { +r.description.preview(70) }
                    }
                    td("wide") { +r.snapshot.audience.ifBlank { "-" } }
                    td("tnum") {
                        style = "white-space: nowrap"
                        +classTime(r, lang)
                    }
                    td {
                        +r.studentName.ifBlank { r.studentEmail }
                        div("hint") { +r.studentEmail }
                    }
                    td("tnum wide") {
                        style = "white-space: nowrap"
                        +shortTime(r.createdAt, lang)
                    }
                }
            }
        }
    }
}

private fun FlowContent.reportPanel(
    report: TimetableReport,
    dataset: net.mehstudios.etimetable.model.Dataset?,
    others: Int,
    csrf: String,
    query: io.ktor.http.Parameters,
    lang: AdminLang,
) {
    val current = dataset?.activitiesById?.get(report.activityId)
    aside("panel") {
        attributes["aria-label"] = lang.t("Problema selectată", "Selected report")
        div("panel-head") {
            div {
                strong { +report.snapshot.subjectName }
                div("hint") {
                    +"${report.snapshot.semesterName} · ${lang.t(
                        "primită",
                        "received",
                    )} ${shortTime(report.createdAt, lang)}"
                }
            }
            a(href = linkTo("/admin/reports", query, mapOf("selected" to null)), classes = "close") {
                attributes["aria-label"] = lang.t("Închide panoul", "Close panel")
                unsafe { +svgIcon("M6 6l12 12M18 6L6 18", 16) }
            }
        }
        h3 { +lang.t("Clasa, cum o vedea studentul", "Class as seen by the student") }
        dl("facts") {
            dt { +lang.t("Când", "When") }
            dd { +classTime(report, lang) }
            dt { +lang.t("Săptămâni", "Weeks") }
            dd { +(weeksLabel(report.snapshot.activity.slot.weeks, lang) ?: lang.t("toate", "all")) }
            dt { +lang.t("Sală", "Room") }
            dd { +(report.snapshot.room ?: lang.t("nespecificată", "unspecified")) }
            dt { +lang.t("Profesor", "Professor") }
            dd { +(report.snapshot.professorName ?: lang.t("nespecificat", "unspecified")) }
            dt { +lang.t("Grupe", "Groups") }
            dd { +report.snapshot.audience.ifBlank { lang.t("nespecificate", "unspecified") } }
        }
        val changes = if (current != null) changesSince(report, current, dataset!!, lang) else null
        when {
            current == null -> p("notice") {
                +lang.t(
                    "Clasa nu mai există în orar. Raportul păstrează datele de atunci.",
                    "The class is no longer in the timetable. The report keeps the original snapshot.",
                )
            }
            changes.isNullOrEmpty() -> p("hint") {
                +lang.t(
                    "Clasa nu a fost modificată de la raportare.",
                    "The class has not been edited since this report.",
                )
            }
            else -> div("notice change") {
                strong { +lang.t("Clasa s-a schimbat de atunci:", "The class changed since then:") }
                ul { changes.forEach { li { +it } } }
            }
        }
        h3 { +lang.t("Ce a scris studentul", "What the student wrote") }
        blockQuote("said") { +report.description }
        p("hint") {
            +listOfNotNull(report.studentName.ifBlank { "Student" }, report.studentEmail.ifBlank { null })
                .joinToString(" · ")
        }
        if (others > 0) {
            p("notice") {
                +lang.t(
                    "Încă $others ${plural(others, "raport deschis", "rapoarte deschise")} pentru aceeași clasă.",
                    "$others more open ${plural(
                        others,
                        "raport deschis",
                        "rapoarte deschise",
                        "report",
                        "reports",
                        lang,
                    )} for the same class.",
                )
            }
        }
        if (report.status == ReportStatus.OPEN) {
            div("form-actions") {
                if (current != null) {
                    val back = linkTo(
                        "/admin/reports",
                        query,
                        mapOf("selected" to report.id.toString()),
                    ).encodeURLParameter()
                    a(
                        href = "/admin/semesters/${report.semesterId.encodeURLParameter()}/activities/" +
                            "${report.activityId.encodeURLParameter()}?back=$back",
                        classes = "btn",
                    ) { +lang.t("Corectează clasa", "Edit class") }
                }
                form(action = "/admin/reports/${report.id}/review", method = FormMethod.post, classes = "inline") {
                    hiddenInput(name = "csrf") { value = csrf }
                    button(classes = "secondary") {
                        name = "status"
                        value = ReportStatus.FIXED.value
                        +lang.t("Marchează corectată", "Mark fixed")
                    }
                    +" "
                    button(classes = "danger") {
                        name = "status"
                        value = ReportStatus.DISMISSED.value
                        +lang.t("Respinge", "Dismiss")
                    }
                }
            }
            p("hint") {
                +lang.t(
                    "Corectează clasa, salvează, apoi marchează problema corectată.",
                    "Fix the class, save it, then mark the report as fixed.",
                )
            }
        } else {
            p("notice") {
                +listOfNotNull(
                    report.status.label(lang),
                    report.reviewedAt?.let { shortTime(it, lang) },
                    report.reviewedBy ?: lang.t("cont de administrator șters", "deleted admin account"),
                ).joinToString(" · ")
            }
        }
    }
}

/** What differs between the class as reported and as it is now, in words. */
private fun changesSince(
    report: TimetableReport,
    now: net.mehstudios.etimetable.model.Activity,
    dataset: net.mehstudios.etimetable.model.Dataset,
    lang: AdminLang,
): List<String> {
    val then = report.snapshot.activity
    val out = mutableListOf<String>()
    if (then.slot.isoDay != now.slot.isoDay || then.slot.start != now.slot.start || then.slot.end != now.slot.end) {
        val day = dayName(now.slot.isoDay, lang)
        out +=
            "${lang.t(
                "Ora",
                "Time",
            )}: ${classTime(report, lang).substringAfter(" · ")} → $day, ${now.slot.start} - ${now.slot.end}"
    }
    if (then.slot.weeks != now.slot.weeks) {
        val all = lang.t("toate", "all")
        out +=
            "${lang.t(
                "Săptămâni",
                "Weeks",
            )}: ${weeksLabel(then.slot.weeks, lang) ?: all} → ${weeksLabel(now.slot.weeks, lang) ?: all}"
    }
    if (then.roomId != now.roomId) {
        val none = lang.t("fără", "none")
        out +=
            "${lang.t(
                "Sala",
                "Room",
            )}: ${report.snapshot.room ?: none} → ${dataset.roomsById[now.roomId]?.code ?: none}"
    }
    if (then.professorId != now.professorId) {
        val none = lang.t("fără", "none")
        out += "${lang.t("Profesor", "Professor")}: ${report.snapshot.professorName ?: none} → " +
            (dataset.professorsById[now.professorId]?.displayName ?: none)
    }
    if (then.type != now.type) {
        out += "${lang.t("Tip", "Type")}: ${typeName(then.type, lang)} → ${typeName(now.type, lang)}"
    }
    if (then.audience != now.audience) out += lang.t("Grupele s-au schimbat", "Groups changed")
    return out
}

private fun reportsCsv(rows: List<TimetableReport>): String {
    fun cell(text: String) = "\"" + text.replace("\"", "\"\"") + "\""
    val header =
        listOf(
            "primita", "stare", "semestru", "materie", "cand", "sala",
            "profesor", "grupe", "student", "email", "text",
        )
    return (
        listOf(header.joinToString(",")) + rows.map { r ->
            listOf(
                r.createdAt.toString(),
                r.status.value,
                r.semesterId,
                r.snapshot.subjectName,
                classTime(r),
                r.snapshot.room.orEmpty(),
                r.snapshot.professorName.orEmpty(),
                r.snapshot.audience,
                r.studentName,
                r.studentEmail,
                r.description,
            ).joinToString(",") { cell(it) }
        }
        ).joinToString("\r\n", postfix = "\r\n")
}

internal val REPORT_STYLES = """
.split { display: grid; grid-template-columns: minmax(0, 1fr) minmax(320px, 420px); gap: 16px; align-items: start; }
.split.single { grid-template-columns: minmax(0, 1fr); }
.split .main-col { min-width: 0; }
tbody tr.selected { background: var(--primary-soft); }
.panel { background: var(--surface); border: 1px solid var(--border); border-radius: 8px; padding: 16px 18px;
  position: sticky; top: 16px; animation: slide 180ms ease-out both; }
@keyframes slide { from { opacity: 0; transform: translateX(8px); } to { opacity: 1; transform: none; } }
.panel-head { display: flex; gap: 12px; align-items: flex-start; justify-content: space-between; margin-bottom: 8px; }
.panel-head strong { font-size: 17px; line-height: 22px; }
.panel .close { color: var(--muted); padding: 6px; border-radius: 6px; display: inline-flex; }
.panel .close:hover { background: var(--alt); color: var(--text); }
.panel h3 { font-size: 13px; line-height: 18px; font-weight: 600; color: var(--muted); margin: 16px 0 6px; }
dl.facts { display: grid; grid-template-columns: max-content 1fr; gap: 4px 12px; margin: 0; font-size: 14px; }
dl.facts dt { color: var(--muted); }
dl.facts dd { margin: 0; }
blockquote.said { margin: 0 0 6px; padding: 10px 12px; background: var(--alt); border-radius: 6px; white-space: pre-wrap;
  overflow-wrap: anywhere; }
.notice.change { background: color-mix(in srgb, var(--change) 28%, var(--surface)); border-left-color: var(--change); color: var(--text); }
.notice.change ul { margin: 6px 0 0; padding-left: 18px; }
@media (max-width: 1600px) { .split:not(.single) .wide { display: none; } }
@media (max-width: 1100px) { .split { grid-template-columns: minmax(0, 1fr); } .panel { position: static; } }
"""

/** Cut by code points, so an emoji or other surrogate pair is never split. */
private fun String.preview(limit: Int): String {
    if (codePointCount(0, length) <= limit) return this
    return substring(0, offsetByCodePoints(0, limit)).trimEnd() + "..."
}

/**
 * Hides the student who sent a report from the support role (AGENTS.md, section 1): the problem
 * and the class stay, the name and email go. Everyone else sees the report whole.
 */
private fun TimetableReport.hideStudent(role: AdminRole, lang: AdminLang = AdminLang.RO): TimetableReport =
    if (role == AdminRole.SUPPORT) {
        copy(
            studentName = lang.t("Student (ascuns pentru suport)", "Student (hidden for support)"),
            studentEmail = "",
        )
    } else {
        this
    }

private fun reportId(value: String?): UUID? = runCatching { UUID.fromString(value) }.getOrNull()

private fun reportCsrf(token: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(
    MessageDigest.getInstance("SHA-256").digest("timetable-report:$token".toByteArray()),
)

private fun ReportStatus.label(lang: AdminLang = AdminLang.RO): String = when (this) {
    ReportStatus.OPEN -> lang.t("Deschisă", "Open")
    ReportStatus.FIXED -> lang.t("Rezolvată", "Fixed")
    ReportStatus.DISMISSED -> lang.t("Respinsă", "Dismissed")
}

private fun classTime(report: TimetableReport, lang: AdminLang = AdminLang.RO): String {
    val activity = report.snapshot.activity
    val day = dayName(activity.slot.isoDay, lang)
    return "${typeName(activity.type, lang)} · $day, ${activity.slot.start} - ${activity.slot.end}"
}
