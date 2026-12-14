// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.html.respondHtml
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostPoll
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.interactions.AdminFormResponseRow
import net.mehstudios.etimetable.server.interactions.AdminPollResults

internal fun Route.responsesRoutes(services: Services) {
    page("/announcements/{id}/responses", services) { admin ->
        val id = call.parameters["id"].orEmpty()
        val a = services.announcements.byId(id) ?: return@page call.respond(HttpStatusCode.NotFound)
        responsesPage(
            services = services,
            admin = admin,
            section = Section.ANNOUNCEMENTS,
            backHref = "/admin/announcements",
            backLabel = admin.lang.t("Anunțuri", "Announcements"),
            editHref = "/admin/announcements/$id",
            basePath = "/admin/announcements/$id/responses",
            title = a.title,
            poll = a.poll,
            form = a.form,
        )
    }

    page("/announcements/{id}/responses.csv", services) { admin ->
        val id = call.parameters["id"].orEmpty()
        val a = services.announcements.byId(id) ?: return@page call.respond(HttpStatusCode.NotFound)
        responsesCsv(services, admin, a.form, "raspunsuri-anunt-$id.csv")
    }

    page("/events/{id}/responses", services) { admin ->
        val id = call.parameters["id"].orEmpty()
        val e = services.events.byId(id) ?: return@page call.respond(HttpStatusCode.NotFound)
        responsesPage(
            services = services,
            admin = admin,
            section = Section.EVENTS,
            backHref = "/admin/events",
            backLabel = admin.lang.t("Evenimente", "Events"),
            editHref = "/admin/events/$id",
            basePath = "/admin/events/$id/responses",
            title = e.title,
            poll = e.poll,
            form = e.form,
        )
    }

    page("/events/{id}/responses.csv", services) { admin ->
        val id = call.parameters["id"].orEmpty()
        val e = services.events.byId(id) ?: return@page call.respond(HttpStatusCode.NotFound)
        responsesCsv(services, admin, e.form, "raspunsuri-eveniment-$id.csv")
    }
}

private suspend fun RoutingContext.responsesPage(
    services: Services,
    admin: Admin,
    section: Section,
    backHref: String,
    backLabel: String,
    editHref: String,
    basePath: String,
    title: String,
    poll: PostPoll?,
    form: PostForm?,
) {
    val lang = admin.lang
    val pollResults: AdminPollResults? = poll?.let { services.interactions.pollResultsForAdmin(it.id) }
    val responseCount = form?.let { services.interactions.formResponseCount(it.id) } ?: 0
    val hideIndividual = admin.role == AdminRole.SUPPORT
    val paging = call.parameters.paging(responseCount, defaultSize = 25)
    val responses: List<AdminFormResponseRow> = if (form != null && !hideIndividual) {
        services.interactions.formResponsesPage(form.id, form.anonymous, paging.offset, paging.size)
    } else {
        emptyList()
    }
    call.respondHtml {
        adminPage(
            "${lang.t("Rezultate", "Results")} · $title",
            admin,
            section,
            context = {
                a(href = backHref) { +backLabel }
                +" · "
                a(href = editHref) { +lang.t("Editează", "Edit") }
            },
            actions = {
                if (form != null && !hideIndividual && responseCount > 0) {
                    a(href = "$basePath.csv", classes = "btn secondary") { +lang.t("Exportă CSV", "Export CSV") }
                }
            },
        ) {
            if (poll == null && form == null) {
                emptyState(
                    lang.t("Fără sondaj sau formular", "No poll or form"),
                    lang.t(
                        "Această postare nu are sondaj sau formular atașat.",
                        "This post has no attached poll or form.",
                    ),
                )
                return@adminPage
            }
            if (poll != null && pollResults != null) {
                h2 { +"${lang.t("Sondaj", "Poll")}: ${poll.question}" }
                div("card") {
                    p("hint") {
                        val n = pollResults.totalVoters
                        +lang.t(
                            "$n ${plural(n, "vot înregistrat", "voturi înregistrate")}. Voturile sunt anonime.",
                            "$n ${plural(
                                n,
                                "vot înregistrat",
                                "voturi înregistrate",
                                "vote recorded",
                                "votes recorded",
                                lang,
                            )}. Votes are anonymous.",
                        )
                    }
                    poll.options.forEach { opt ->
                        val count = pollResults.counts[opt.id] ?: 0
                        val pct = if (pollResults.totalVoters == 0) 0 else (count * 100) / pollResults.totalVoters
                        div("poll-bar-row") {
                            div("poll-bar-head") {
                                span { +opt.label }
                                span("tnum") { +"$count ($pct%)" }
                            }
                            div("poll-bar-track") {
                                div("poll-bar-fill") { style = "width: $pct%" }
                            }
                        }
                    }
                }
            }
            if (form != null) {
                h2 {
                    +(form.title.ifBlank { lang.t("Formular", "Form") })
                    span("count") { +responseCount.toString() }
                }
                if (hideIndividual) {
                    div("card") {
                        p {
                            +lang.t("Total răspunsuri trimise: $responseCount.", "Total submissions: $responseCount.")
                        }
                        p("hint") {
                            +lang.t(
                                "Răspunsurile individuale ale studenților sunt ascunse pentru contul de suport.",
                                "Individual student responses are hidden for the support account.",
                            )
                        }
                    }
                } else {
                    tableCard(footer = { pager(paging, basePath, call.request.queryParameters, lang) }) {
                        if (responses.isEmpty()) {
                            emptyState(
                                lang.t("Niciun răspuns încă", "No responses yet"),
                                lang.t(
                                    "Răspunsurile trimise de studenți din aplicație apar aici.",
                                    "Responses submitted by students from the app appear here.",
                                ),
                            )
                        } else {
                            table {
                                thead {
                                    tr {
                                        th { +lang.t("Trimis", "Submitted") }
                                        th { +"Student" }
                                        form.fields.forEach { f -> th { +f.label } }
                                    }
                                }
                                tbody {
                                    responses.forEach { row ->
                                        tr {
                                            td("tnum") {
                                                style = "white-space: nowrap"
                                                +shortTime(row.submittedAt, lang)
                                            }
                                            td {
                                                +if (form.anonymous) lang.t("Anonim", "Anonymous") else row.studentName
                                                if (!form.anonymous && row.studentEmail.isNotBlank()) {
                                                    div("hint") { +row.studentEmail }
                                                }
                                            }
                                            form.fields.forEach { f ->
                                                td { +row.answers[f.id].orEmpty().joinToString(", ").ifEmpty { "-" } }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun RoutingContext.responsesCsv(services: Services, admin: Admin, form: PostForm?, fileName: String) {
    if (admin.role == AdminRole.SUPPORT) return call.respond(HttpStatusCode.Forbidden)
    if (form == null) return call.respond(HttpStatusCode.NotFound)
    val total = services.interactions.formResponseCount(form.id)
    val rows = services.interactions.formResponsesPage(form.id, form.anonymous, 0, total.coerceAtLeast(1))
    val header = listOf("trimis", "student", "email") + form.fields.map { it.label }
    val csv = buildString {
        append('\uFEFF')
        append(header.joinToString(",", postfix = "\r\n") { csvCell(it) })
        rows.forEach { row ->
            val cols = listOf(
                csvTime(row.submittedAt),
                row.studentName,
                row.studentEmail,
            ) + form.fields.map { f -> row.answers[f.id].orEmpty().joinToString("; ") }
            append(cols.joinToString(",", postfix = "\r\n") { csvCell(it) })
        }
    }
    call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"$fileName\"")
    call.respondText(csv, ContentType.Text.CSV.withCharset(Charsets.UTF_8))
}

/**
 * One quoted CSV cell. Text a student wrote that starts like a formula (=, +, -, @, tab or
 * carriage return) gets a leading apostrophe, so Excel and LibreOffice show it instead of running it.
 */
internal fun csvCell(text: String): String {
    val safe = if (text.isNotEmpty() && text[0] in "=+-@\t\r") "'$text" else text
    return "\"" + safe.replace("\"", "\"\"") + "\""
}

/** A time in a CSV export, in faculty time as the dashboard shows it: `2026-12-14 20:37:54`. */
internal fun csvTime(at: kotlin.time.Instant): String {
    val local = at.toLocalDateTime(FacultyTimeZone)
    return "%s %02d:%02d:%02d".format(local.date, local.hour, local.minute, local.second)
}
