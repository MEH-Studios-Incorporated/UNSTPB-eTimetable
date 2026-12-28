// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.CacheControl
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.http.content.staticResources
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import kotlinx.serialization.Serializable
import net.mehstudios.etimetable.model.ActivityType
import net.mehstudios.etimetable.model.Announcement
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Enrollment
import net.mehstudios.etimetable.model.Group
import net.mehstudios.etimetable.model.Semester
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.schedule.TeachingCalendar
import net.mehstudios.etimetable.schedule.baseActivities
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.schedule.shownWeekDay
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.timetable.TimetableSheet
import kotlin.time.Clock

@Serializable
data class AdminCookie(val token: String)

internal val DAY_NAMES = listOf("Luni", "Marți", "Miercuri", "Joi", "Vineri", "Sâmbătă", "Duminică")
internal val TYPE_NAMES = mapOf(
    ActivityType.COURSE to "Curs",
    ActivityType.SEMINAR to "Seminar",
    ActivityType.LAB to "Laborator",
    ActivityType.PROJECT to "Proiect",
)

fun Route.adminRoutes(services: Services) {
    route("/admin") {
        staticResources("/static", "admin") {
            cacheControl { url ->
                val maxAge = if (url.path.endsWith(".js")) 300 else 86_400
                listOf(CacheControl.MaxAge(maxAgeSeconds = maxAge))
            }
        }

        get {
            val admin = currentAdmin(services) ?: return@get call.respondRedirect("/admin/login")
            setupFirst(admin)?.let { return@get call.respondRedirect(it) }
            // IT has no overview of the faculty's work; its first page is the server's
            if (!Access.STAFF.allows(admin.role)) return@get call.respondRedirect("/admin/server")
            overview(services, admin)
        }

        // Site-wide language switch (RO / EN), available both signed in and signed out.
        post("/lang") {
            if (!sameOrigin()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val picked = if (form["lang"] == AdminLang.EN.code) AdminLang.EN else AdminLang.RO
            call.response.cookies.append(
                Cookie(
                    name = LANG_COOKIE,
                    value = picked.code,
                    maxAge = 31_536_000,
                    path = "/",
                    extensions = mapOf("SameSite" to "Lax"),
                ),
            )
            val refererTarget = call.request.header(HttpHeaders.Referrer)
                ?.substringAfter("://", "")
                ?.substringAfter('/', "")
                ?.let { "/$it" }
            val target = safeAdminRedirectTarget(
                form["next"]?.takeIf { it.isNotBlank() } ?: refererTarget,
                fallback = "/admin",
            )
            call.respondRedirect(target)
        }

        accountRoutes(services)
        semesterRoutes(services)
        announcementRoutes(services)
        previewRoutes(services)
        eventRoutes(services)
        responsesRoutes(services)
        editRoutes(services)
        reportRoutes(services)
        scheduleRoutes(services)
        importRoutes(services)
        apiTokenRoutes(services)
        serverRoutes(services)
    }
}

/** Romanian counts: 1 activitate, 2 activități, 20 de activități. */
internal fun plural(n: Int, one: String, many: String) = when {
    n == 1 -> one
    n % 100 in 1..19 -> many
    else -> "de $many"
}

/** The list with the new-semester form, which holds what was [typed] when it is sent back with an [error]. */
private suspend fun RoutingContext.semestersPage(
    services: Services,
    admin: Admin,
    typed: Parameters? = null,
    error: String? = null,
) {
    val status = if (error == null) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity
    val lang = admin.lang
    val semesters = services.datasets.semesters()
    call.respondHtml(status) {
        adminPage(
            lang.t("Semestre și orar", "Semesters & timetable"),
            admin,
            Section.SEMESTERS,
            context = {
                +lang.t("Aplicația arată semestrul marcat Curent.", "The app shows the semester marked Current.")
            },
        ) {
            notice(call.parameters["msg"])
            notice(call.parameters["err"] ?: error, error = true)
            if (semesters.isEmpty()) {
                p("notice") {
                    +lang.t(
                        "Nu există încă niciun semestru. Creează-l mai jos, apoi importă orarul.",
                        "There are no semesters yet. Create one below, then import the timetable.",
                    )
                }
            } else {
                div("scroll") {
                    table {
                        thead {
                            tr {
                                th { +lang.t("Semestru", "Semester") }
                                th { +lang.t("Perioadă", "Period") }
                                th(classes = "num") { +lang.t("Activități", "Activities") }
                                th { +lang.t("Stare", "Status") }
                                th { }
                            }
                        }
                        tbody {
                            semesters.forEach { s ->
                                tr {
                                    td {
                                        a(href = "/admin/semesters/${s.semester.id}") {
                                            +s.semester.name.get(lang.code)
                                        }
                                        div("hint") { +s.semester.id }
                                    }
                                    td("tnum") {
                                        +"${longDate(
                                            s.semester.firstDay,
                                            lang,
                                        )} - ${longDate(s.semester.lastDay, lang)}"
                                    }
                                    td("num") { +s.activityCount.toString() }
                                    td { if (s.isCurrent) span("tag current") { +lang.t("Curent", "Current") } }
                                    td("actions") {
                                        if (!s.isCurrent) {
                                            form(
                                                action = "/admin/semesters/${s.semester.id}/current",
                                                method = FormMethod.post,
                                            ) {
                                                button(classes = "secondary") {
                                                    +lang.t("Fă-l curent", "Set as current")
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
            details("card") {
                style = "margin-top: 24px"
                if (semesters.isEmpty() || typed != null) attributes["open"] = "open"
                summary { strong { +lang.t("Semestru nou", "New semester") } }
                form(action = "/admin/semesters", method = FormMethod.post) {
                    style = "margin-top: 16px"
                    field("id", lang.t("Cod", "Code")) {
                        textInput(name = "id") {
                            id = "id"
                            required = true
                            placeholder = "2026-1"
                            value = typed?.get("id").orEmpty()
                        }
                    }
                    p("hint") {
                        +lang.t(
                            "Rămâne același tot semestrul. Litere, cifre, - și _.",
                            "Stays the same for the whole semester. Letters, digits, - and _.",
                        )
                    }
                    calendarFields(null, lang, typed)
                    label("check") {
                        checkBoxInput(name = "copy_current") {
                            checked =
                                typed?.let { it["copy_current"] == "on" } ?: semesters.any { it.isCurrent }
                        }
                        +lang.t(
                            "Copiază grupele, materiile și orarul semestrului curent",
                            "Copy groups, subjects and schedule from the current semester",
                        )
                    }
                    div("form-actions") { button { +lang.t("Creează semestrul", "Create semester") } }
                }
            }
        }
    }
}

/** One semester; [typed] and [error] as in [semestersPage], for its calendar form. */
private suspend fun RoutingContext.semesterPage(
    services: Services,
    admin: Admin,
    typed: Parameters? = null,
    error: String? = null,
) {
    val status = if (error == null) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity
    val lang = admin.lang
    val dataset =
        services.datasets.dataset(call.parameters["id"].orEmpty())
            ?: return call.respond(HttpStatusCode.NotFound)
    val semester = dataset.semester
    val isCurrent = services.datasets.current()?.semesterId == semester.id
    val problems = TimetableSheet.doubleBookings(dataset, lang.isEn)
    call.respondHtml(status) {
        adminPage(
            semester.name.get(lang.code),
            admin,
            Section.SEMESTERS,
            context = {
                if (isCurrent) {
                    span("tag current") {
                        +lang.t("Curent", "Current")
                    }
                } else {
                    span("tag") { +lang.t("Nu este în aplicație", "Not live in app") }
                }
                +"  ${dataset.activities.size} ${plural(
                    dataset.activities.size,
                    "activitate",
                    "activități",
                    "activity",
                    "activities",
                    lang,
                )}, ${dataset.groups.size} ${plural(
                    dataset.groups.size,
                    "grupă",
                    "grupe",
                    "group",
                    "groups",
                    lang,
                )}, "
                +"${dataset.subjects.size} ${plural(
                    dataset.subjects.size,
                    "materie",
                    "materii",
                    "subject",
                    "subjects",
                    lang,
                )}, ${dataset.professors.size} ${plural(
                    dataset.professors.size,
                    "profesor",
                    "profesori",
                    "professor",
                    "professors",
                    lang,
                )}"
            },
            actions = {
                a(href = "/admin/semesters/${semester.id}/export.csv", classes = "btn secondary") {
                    +lang.t("Descarcă orarul (CSV)", "Download timetable (CSV)")
                }
                if (!isCurrent) {
                    form(
                        action = "/admin/semesters/${semester.id}/current",
                        method = FormMethod.post,
                        classes = "inline",
                    ) {
                        button { +lang.t("Fă-l curent", "Set as current") }
                    }
                }
            },
        ) {
            notice(call.parameters["msg"])
            notice(call.parameters["err"] ?: error, error = true)

            h2 {
                id = "groups"
                +lang.t("Grupe", "Groups")
            }
            if (dataset.groups.isEmpty()) {
                p("hint") { +lang.t("Grupele apar după primul import.", "Groups appear after the first import.") }
            } else {
                div("card") { groupsBySeries(dataset, lang) }
            }
            if (dataset.series.isNotEmpty()) newGroupForm(dataset, lang)

            h2 {
                id = "import"
                +lang.t("Importă orarul", "Import timetable")
            }
            form(
                action = "/admin/semesters/${semester.id}/import",
                method = FormMethod.post,
                encType = FormEncType.multipartFormData,
                classes = "card",
            ) {
                p {
                    +lang.t(
                        "Un fișier CSV sau Excel (.xlsx, prima foaie) cu un rând pe activitate, " +
                            "în formatul din ghidul de administrare. " +
                            "Cel mai simplu: descarcă orarul actual, modifică-l și importă-l înapoi.",
                        "A CSV or Excel (.xlsx, first sheet) file with one row per activity, " +
                            "in the format described in the administration guide. " +
                            "Simplest way: download the current timetable, edit it and import it back.",
                    )
                }
                fileInput(name = "sheet") {
                    attributes["aria-label"] = lang.t("Fișierul cu orarul", "Timetable file")
                    accept = ".csv,text/csv,.xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    required = true
                }
                p("hint") {
                    +lang.t(
                        "Importul înlocuiește tot orarul acestui semestru. Înainte de salvare vezi " +
                            "coloanele găsite și ce se schimbă; nimic nu se salvează până nu confirmi.",
                        "Importing replaces the entire timetable for this semester. Before saving, you will see " +
                            "matched columns and all changes; nothing is saved until you confirm.",
                    )
                }
                div("form-actions") { button { +lang.t("Încarcă și verifică", "Upload and review") } }
            }

            if (problems.isNotEmpty()) {
                h2 {
                    id = "problems"
                    +lang.t("De verificat", "To review")
                    span("count") { +problems.size.toString() }
                }
                details("card") {
                    summary {
                        +lang.t(
                            "Săli sau profesori cu două activități în același timp",
                            "Rooms or professors with overlapping activities",
                        )
                    }
                    ul("problems") { problems.forEach { li { +it } } }
                }
            }

            h2 { +lang.t("Calendar", "Calendar") }
            form(action = "/admin/semesters/${semester.id}/calendar", method = FormMethod.post, classes = "card") {
                shownItem(semester)
                calendarFields(semester, lang, typed)
                div("form-actions") { button { +lang.t("Salvează calendarul", "Save calendar") } }
            }
        }
    }
}

private fun Route.semesterRoutes(services: Services) {
    page("/semesters", services) { admin -> semestersPage(services, admin) }

    action("/semesters", services) { admin ->
        val lang = admin.lang
        val form = call.receiveParameters()
        val id = form["id"].orEmpty().trim()
        val semester = try {
            CalendarForm.parse(form, id, lang)
        } catch (e: AdminFormError) {
            return@action semestersPage(services, admin, form, e.message)
        }
        if (services.datasets.dataset(id) != null) {
            val error = lang.t("Există deja semestrul $id.", "Semester $id already exists.")
            return@action semestersPage(services, admin, form, error)
        }
        val copy = if (form["copy_current"] == "on") services.datasets.current()?.dataset else null
        services.datasets.replace(copy?.copy(semester = semester) ?: Dataset(semester), makeCurrent = false)
        services.audit.record(admin, AuditCategory.TIMETABLE, "a creat semestrul ${semester.name.ro}")
        call.respondRedirect(
            "/admin/semesters/$id?msg=${lang.t("Semestrul a fost creat.", "Semester created.").encodeURLParameter()}",
        )
    }

    action("/semesters/{id}/current", services) { admin ->
        val lang = admin.lang
        val id = call.parameters["id"].orEmpty()
        if (services.datasets.dataset(id) == null) return@action call.respond(HttpStatusCode.NotFound)
        services.datasets.makeCurrent(id)
        services.audit.record(admin, AuditCategory.TIMETABLE, "a făcut curent semestrul $id")
        call.respondRedirect(
            "/admin/semesters?msg=${lang.t(
                "Aplicația arată acum semestrul $id.",
                "The app now shows semester $id.",
            ).encodeURLParameter()}",
        )
    }

    page("/semesters/{id}", services) { admin -> semesterPage(services, admin) }

    action("/semesters/{id}/calendar", services) { admin ->
        val lang = admin.lang
        val id = call.parameters["id"].orEmpty()
        val now = services.datasets.dataset(id)?.semester ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val semester = try {
            requireUnchanged(form, now, lang)
            CalendarForm.parse(form, id, lang)
        } catch (e: AdminFormError) {
            return@action semesterPage(services, admin, form, e.message)
        }
        services.datasets.saveSemester(semester)
        services.audit.record(admin, AuditCategory.TIMETABLE, "a salvat calendarul semestrului $id")
        val message = lang.t("Calendarul a fost salvat.", "Calendar saved.").encodeURLParameter()
        call.respondRedirect("/admin/semesters/$id?msg=$message")
    }

    get("/semesters/{id}/export.csv") {
        val admin = currentAdmin(services) ?: return@get call.respondRedirect("/admin/login")
        if (!Access.STAFF.allows(admin.role)) return@get call.respond(HttpStatusCode.Forbidden)
        val dataset =
            services.datasets.dataset(call.parameters["id"].orEmpty())
                ?: return@get call.respond(HttpStatusCode.NotFound)
        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"orar-${dataset.semester.id}.csv\"")
        call.respondText(
            TimetableSheet.export(dataset),
            io.ktor.http.ContentType.Text.CSV.withParameter("charset", "utf-8"),
        )
    }

    // the group's settings; its week is edited in Gestionare orar, the one week view
    page("/semesters/{id}/groups/{group}", services) { admin ->
        val lang = admin.lang
        val dataset =
            services.datasets.dataset(call.parameters["id"].orEmpty())
                ?: return@page call.respond(HttpStatusCode.NotFound)
        val group =
            dataset.groupsById[call.parameters["group"].orEmpty()] ?: return@page call.respond(HttpStatusCode.NotFound)
        val series = dataset.series.firstOrNull { it.id == group.seriesId }
        val programme = dataset.programmes.firstOrNull { it.id == series?.programmeId }
        val classes = baseActivities(dataset, Enrollment.National(group.id)).size
        val path = "/admin/semesters/${dataset.semester.id}/groups/${group.id.encodeURLParameter()}"
        call.respondHtml {
            adminPage(
                lang.t("Grupa ${group.code}", "Group ${group.code}"),
                admin,
                Section.SEMESTERS,
                context = {
                    a(href = "/admin/semesters/${dataset.semester.id}") { +dataset.semester.name.get(lang.code) }
                    +listOfNotNull(
                        programme?.code,
                        series?.let {
                            lang.t("anul ${it.year}, seria ${it.name}", "year ${it.year}, series ${it.name}")
                        },
                    )
                        .joinToString(prefix = " · ", separator = ", ")
                    +" · $classes ${plural(classes, "activitate", "activități", "activity", "activities", lang)}"
                },
                actions = {
                    a(
                        href = "/admin/semesters/${dataset.semester.id}/schedule?view=week&group=" +
                            group.id.encodeURLParameter(),
                        classes = "btn",
                    ) { +lang.t("Vezi și editează săptămâna", "View and edit week") }
                },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                form(action = "$path/rename", method = FormMethod.post, classes = "card") {
                    field("code", lang.t("Codul grupei", "Group code")) {
                        textInput(name = "code") {
                            id = "code"
                            required = true
                            value = group.code
                        }
                    }
                    p("hint") {
                        +lang.t(
                            "Studenții și activitățile grupei rămân la ea.",
                            "Students and activities of this group stay attached to it.",
                        )
                    }
                    div("form-actions") { button { +lang.t("Redenumește", "Rename") } }
                }
                halvesCard(dataset, group, path, lang)
                form(action = "$path/delete", method = FormMethod.post, classes = "card") {
                    val confirmText = lang.t(
                        "Ștergi grupa ${group.code} și semigrupele ei?",
                        "Delete group ${group.code} and its half-groups?",
                    )
                    onSubmit = confirmScript(confirmText)
                    p {
                        +lang.t(
                            "O grupă se poate șterge doar când nu mai are activități proprii și niciun student " +
                                "nu a ales-o. Cursurile seriei nu contează.",
                            "A group can only be deleted when it has no remaining activities of its own " +
                                "and no student has picked it. Series lectures do not count.",
                        )
                    }
                    div("form-actions") { button(classes = "danger") { +lang.t("Șterge grupa", "Delete group") } }
                }
            }
        }
    }
}

/** A new group in an existing series, so a group the import did not have needs no new file. */
private fun FlowContent.newGroupForm(dataset: Dataset, lang: AdminLang) {
    form(action = "/admin/semesters/${dataset.semester.id}/groups", method = FormMethod.post, classes = "card") {
        p { strong { +lang.t("Adaugă o grupă", "Add a group") } }
        field("series", lang.t("Seria", "Series")) {
            select {
                id = "series"
                name = "series"
                dataset.series.forEach { series ->
                    val programme = dataset.programmes.firstOrNull { it.id == series.programmeId }?.code
                    option {
                        value = series.id
                        +"${programme ?: series.programmeId}, ${lang.t(
                            "anul ${series.year}, seria ${series.name}",
                            "year ${series.year}, series ${series.name}",
                        )}"
                    }
                }
            }
        }
        field("code", lang.t("Codul grupei", "Group code")) {
            textInput(name = "code") {
                id = "code"
                required = true
                placeholder = "1543E"
            }
        }
        p("hint") { +lang.t("Semigrupele se adaugă din pagina grupei.", "Half-groups are added on the group page.") }
        div("form-actions") { button { +lang.t("Adaugă grupa", "Add group") } }
    }
}

/** The group's half-groups and a form for another one. */
private fun FlowContent.halvesCard(dataset: Dataset, group: Group, path: String, lang: AdminLang) {
    val halves = dataset.halfGroups.filter { it.groupId == group.id }.sortedBy { it.suffix }
    div("card") {
        p { strong { +lang.t("Semigrupe", "Half-groups") } }
        if (halves.isEmpty()) {
            p("hint") {
                +lang.t("Niciuna: grupa face laboratoarele împreună.", "None: the whole group attends labs together.")
            }
        }
        halves.forEach { half ->
            form(action = "$path/halves/delete", method = FormMethod.post, classes = "inline") {
                val confirmText = lang.t(
                    "Ștergi semigrupa ${group.code}/${half.suffix}?",
                    "Delete half-group ${group.code}/${half.suffix}?",
                )
                onSubmit = confirmScript(confirmText)
                hiddenInput(name = "half") { value = half.id }
                +"${group.code}/${half.suffix} "
                button(classes = "secondary small") { +lang.t("Șterge", "Delete") }
            }
        }
        form(action = "$path/halves", method = FormMethod.post) {
            field("suffix", lang.t("Semigrupă nouă", "New half-group")) {
                textInput(name = "suffix") {
                    id = "suffix"
                    required = true
                    placeholder = if (halves.isEmpty()) "A" else "B"
                }
            }
            p("hint") {
                +lang.t(
                    "Studenții grupei care nu și-au ales semigrupa văd laboratoarele tuturor semigrupelor.",
                    "Students in this group without a selected half-group see labs from all half-groups.",
                )
            }
            div("form-actions") { button { +lang.t("Adaugă semigrupa", "Add half-group") } }
        }
    }
}

/** One row per series ("IMA, anul 2, seria A") with its groups, in the order the sheet gave them. */
private fun FlowContent.groupsBySeries(dataset: Dataset, lang: AdminLang) {
    div("series") {
        dataset.series.forEach { series ->
            val groups = dataset.groups.filter { it.seriesId == series.id }
            if (groups.isEmpty()) return@forEach
            val programme = dataset.programmes.firstOrNull { it.id == series.programmeId }
            div("label") {
                strong { +(programme?.code ?: series.programmeId) }
                +", ${lang.t(
                    "anul ${series.year}, seria ${series.name}",
                    "year ${series.year}, series ${series.name}",
                )}"
            }
            div("chips") {
                groups.forEach { group ->
                    a(href = "/admin/semesters/${dataset.semester.id}/groups/${group.id.encodeURLParameter()}") {
                        +group.code
                    }
                }
            }
        }
    }
}

/** A label above its input. */
internal fun FlowContent.field(id: String, label: String, input: FlowContent.() -> Unit) {
    div("field") {
        label {
            htmlFor = id
            +label
        }
        input()
    }
}

private fun FlowContent.calendarFields(semester: Semester?, lang: AdminLang, typed: Parameters?) {
    div("cols") {
        style = "gap: 0 16px"
        field("name_ro", lang.t("Nume", "Name (Romanian)")) {
            textInput(name = "name_ro") {
                id = "name_ro"
                required = true
                value = typed?.get("name_ro") ?: semester?.name?.ro.orEmpty()
                placeholder = "Semestrul 1, 2026-2027"
            }
        }
        field("name_en", lang.t("Nume în engleză", "Name (English)")) {
            textInput(name = "name_en") {
                id = "name_en"
                value = typed?.get("name_en") ?: semester?.name?.en.orEmpty()
                placeholder = "Semester 1, 2026-2027"
            }
        }
        field("first_day", lang.t("Prima zi de cursuri", "First day of classes")) {
            dateInput(name = "first_day") {
                id = "first_day"
                required = true
                value = typed?.get("first_day") ?: semester?.firstDay?.toString().orEmpty()
            }
        }
        field("last_day", lang.t("Ultima zi de cursuri", "Last day of classes")) {
            dateInput(name = "last_day") {
                id = "last_day"
                required = true
                value = typed?.get("last_day") ?: semester?.lastDay?.toString().orEmpty()
            }
        }
    }
    field("breaks", lang.t("Vacanțe și zile libere", "Breaks and holidays")) {
        textArea {
            id = "breaks"
            name = "breaks"
            +(typed?.get("breaks") ?: semester?.let(CalendarForm::breaksText).orEmpty())
        }
        p("hint") {
            +lang.t(
                "Câte una pe rând: 2026-12-21 2027-01-03 Vacanța de iarnă | Winter break. " +
                    "Pentru o singură zi, o singură dată.",
                "One per line: 2026-12-21 2027-01-03 Vacanța de iarnă | Winter break. " +
                    "For a single day, enter only one date.",
            )
        }
    }
    field("overrides", lang.t("Săptămâni cu paritatea schimbată", "Weeks with overridden parity")) {
        textArea {
            id = "overrides"
            name = "overrides"
            +(typed?.get("overrides") ?: semester?.let { CalendarForm.overridesText(it, lang) }.orEmpty())
        }
        p("hint") {
            +lang.t(
                "Câte una pe rând: o zi din săptămână și pară sau impară, de exemplu 2026-11-30 pară.",
                "One per line: any day in that week plus odd or even, for example 2026-11-30 even.",
            )
        }
    }
}

/** "3 noiembrie 2026, 20:42", in Bucharest time. */
private fun dateTime(a: Announcement, lang: AdminLang = AdminLang.RO): String {
    val local = a.publishedAt.toLocalDateTime(FacultyTimeZone)
    return "${longDate(local.date, lang)}, ${local.time.toString().take(5)}"
}

internal suspend fun RoutingContext.currentAdmin(services: Services): Admin? {
    val admin = call.sessions.get<AdminCookie>()?.let { services.admins.adminFor(it.token) } ?: return null
    return admin.copy(shell = shell(services))
}

/** The theme cookie admin.js sets; anything else means "follow the system". */
private const val THEME_COOKIE = "ett_theme"

private suspend fun RoutingContext.shell(services: Services): Shell {
    val theme = call.request.cookies[THEME_COOKIE]?.takeIf { it == "light" || it == "dark" }
    val lang = adminLang()
    val canSwitchLanguage = call.request.httpMethod == HttpMethod.Get
    val dataset = services.datasets.current()?.dataset
        ?: return Shell(
            openReports = services.reports.openCount(),
            theme = theme,
            lang = lang,
            canSwitchLanguage = canSwitchLanguage,
        )
    // on a weekend the coming week, as in the apps and on the public page
    val day = Clock.System.facultyNow().date.shownWeekDay()
    val calendar = TeachingCalendar(dataset.semester)
    val week = calendar.weekOf(day)
    val label = when {
        week != null -> parityName(week.parity, lang)
        else -> calendar.breakOn(day)?.name?.get(lang.code)
    }
    return Shell(
        week = week?.number,
        weekLabel = label,
        semester = dataset.semester.name.get(lang.code),
        openReports = services.reports.openCount(),
        theme = theme,
        lang = lang,
        canSwitchLanguage = canSwitchLanguage,
    )
}

/**
 * The session cookie is SameSite=Lax, so other sites cannot post with it. On top of that a
 * post must say it comes from this host: browsers send Origin on every form post, and
 * Referer where an older one does not. A post with neither, or one the browser marks as
 * coming from another site, is refused.
 */
internal fun RoutingContext.sameOrigin(): Boolean {
    val fetchSite = call.request.header("Sec-Fetch-Site")
    if (fetchSite != null && fetchSite != "same-origin" && fetchSite != "none") return false
    val host = call.request.header(HttpHeaders.Host) ?: call.request.local.serverHost
    val source = call.request.header(HttpHeaders.Origin)?.takeIf { it != "null" }
        ?: call.request.header(HttpHeaders.Referrer)
        ?: return false
    return withoutDefaultPort(source.substringAfter("://").substringBefore('/')) == withoutDefaultPort(host)
}

/** Origin leaves out :80 and :443, a Host header may carry them. */
private fun withoutDefaultPort(host: String) = host.removeSuffix(":80").removeSuffix(":443")

/** Pages a person with a temporary password may still open: the one where they change it. */
private val FIRST_SIGN_IN_PAGES = setOf("/admin/account", "/admin/account/password", "/admin/lang")

/** Pages open to an account that still has to set up the required two-step sign-in. */
private val TWO_STEP_SETUP_PAGES = FIRST_SIGN_IN_PAGES + "/admin/account/two-step"

/** Where a signed-in admin has to go before anything else, or null. */
internal fun RoutingContext.setupFirst(admin: Admin): String? {
    val path = call.request.path()
    return when {
        admin.mustChangePassword && path !in FIRST_SIGN_IN_PAGES -> "/admin/account"
        admin.needsTwoStep && path !in TWO_STEP_SETUP_PAGES -> "/admin/account/two-step"
        else -> null
    }
}

/** Which roles may open a dashboard page. */
enum class Access(private val roles: Set<AdminRole>) {
    /** Anyone signed in: their own account. */
    ANYONE(AdminRole.entries.toSet()),

    /** The faculty's work: semesters, timetable, announcements, events, problem reports. */
    STAFF(setOf(AdminRole.ADMIN, AdminRole.EDITOR, AdminRole.SUPPORT)),

    /** Dashboard accounts and API tokens. */
    ACCOUNTS(setOf(AdminRole.ADMIN, AdminRole.SUPPORT)),

    /** The students' personal data: the one thing support cannot reach. */
    STUDENTS(setOf(AdminRole.ADMIN)),

    /** The server's state and the audit log, for IT and support. */
    SERVER(setOf(AdminRole.ADMIN, AdminRole.IT, AdminRole.SUPPORT)),
    ;

    fun allows(role: AdminRole) = role in roles
}

internal fun Route.page(
    path: String,
    services: Services,
    access: Access = Access.STAFF,
    body: suspend RoutingContext.(Admin) -> Unit,
) = get(path) {
    val admin = currentAdmin(services) ?: return@get call.respondRedirect("/admin/login")
    setupFirst(admin)?.let { return@get call.respondRedirect(it) }
    if (!access.allows(admin.role)) return@get call.respond(HttpStatusCode.Forbidden)
    body(admin)
}

internal fun Route.action(
    path: String,
    services: Services,
    access: Access = Access.STAFF,
    body: suspend RoutingContext.(Admin) -> Unit,
) = post(path) {
    if (!sameOrigin()) return@post call.respond(HttpStatusCode.Forbidden)
    val admin = currentAdmin(services) ?: return@post call.respondRedirect("/admin/login")
    setupFirst(admin)?.let { return@post call.respondRedirect(it) }
    if (!access.allows(admin.role)) return@post call.respond(HttpStatusCode.Forbidden)
    body(admin)
}
