// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.util.AttributeKey
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import net.mehstudios.etimetable.model.Activity
import net.mehstudios.etimetable.model.ActivityType
import net.mehstudios.etimetable.model.Audience
import net.mehstudios.etimetable.model.Building
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Enrollment
import net.mehstudios.etimetable.model.Group
import net.mehstudios.etimetable.model.HalfGroup
import net.mehstudios.etimetable.model.LocalizedText
import net.mehstudios.etimetable.model.OfficeHour
import net.mehstudios.etimetable.model.Professor
import net.mehstudios.etimetable.model.Room
import net.mehstudios.etimetable.model.Subject
import net.mehstudios.etimetable.model.WeekRule
import net.mehstudios.etimetable.model.WeeklySlot
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.schedule.TeachingCalendar
import net.mehstudios.etimetable.server.ApiProblem
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.timetable.TimetableSheet
import java.util.UUID

/**
 * Editing a semester in place: subjects, professors and their office hours, single
 * activities, rooms and buildings, and the students' accounts. Every save stores the
 * whole semester again, which raises its version, so the apps take the change at their
 * next sync. A later CSV import replaces all of it.
 */
fun Route.editRoutes(services: Services) {
    // the sidebar's entries open the current semester
    listOf("subjects", "professors", "rooms").forEach { part ->
        page("/$part", services) { admin ->
            val lang = admin.lang
            val id = services.datasets.current()?.semesterId
                ?: return@page call.respondRedirect(
                    "/admin/semesters?err=${
                        lang.t(
                            "Niciun semestru nu este curent încă.",
                            "No semester is active yet.",
                        ).encodeURLParameter()
                    }",
                )
            call.respondRedirect(linkTo("/admin/semesters/$id/$part", call.request.queryParameters, emptyMap()))
        }
    }
    subjectRoutes(services)
    professorRoutes(services)
    activityRoutes(services)
    roomRoutes(services)
    studentRoutes(services)
    groupRoutes(services)
}

private fun Dataset.base() = "/admin/semesters/${semester.id}"

/** The version [semesterOrNull] read, which [save] expects to still be the stored one. */
private val VersionRead = AttributeKey<Long>("VersionRead")

private suspend fun RoutingContext.semesterOrNull(services: Services): Dataset? {
    val id = call.parameters["id"].orEmpty()
    // the version first: an edit saved between the two reads must look newer, not be overwritten
    call.attributes.put(VersionRead, services.datasets.version(id) ?: return null)
    return services.datasets.dataset(id)
}

/** Throws StaleTimetable, answered with a page that says so, when another edit was saved meanwhile. */
private suspend fun RoutingContext.save(services: Services, dataset: Dataset) =
    services.datasets.replace(dataset, makeCurrent = false, expectedVersion = call.attributes[VersionRead])

private fun RoutingContext.message() = call.parameters["msg"] to call.parameters["err"]

private fun msg(text: String) = "msg=${text.encodeURLParameter()}"

private fun err(text: String) = "err=${text.encodeURLParameter()}"

// ---- groups ------------------------------------------------------------------------------

/** Group and half-group codes go into audiences and CSV cells, so no spaces, slashes or separators. */
private val codePattern = Regex("[\\p{L}0-9-]+")

private fun Route.groupRoutes(services: Services) {
    action("/semesters/{id}/groups", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val code = form["code"].orEmpty().trim()
        val series = dataset.series.firstOrNull { it.id == form["series"] }
        val problem = when {
            series == null -> lang.t("Alege seria.", "Choose the series.")
            !codePattern.matches(code) -> lang.t(
                "Codul grupei are doar litere, cifre și cratimă, de exemplu 1543E.",
                "Group code may only use letters, digits, and hyphens, for example 1543E.",
            )
            // the import matches groups by code, so two that differ only in case would split one group
            dataset.groups.any { it.code.equals(code, ignoreCase = true) || it.id == code } ->
                lang.t("Grupa $code există deja.", "Group $code already exists.")
            else -> null
        }
        if (problem != null) return@action call.respondRedirect("${dataset.base()}?${err(problem)}#groups")
        save(services, dataset.copy(groups = dataset.groups + Group(code, series!!.id, code)))
        services.audit.record(admin, AuditCategory.TIMETABLE, "a adăugat grupa $code")
        call.respondRedirect(
            "${dataset.base()}/groups/${code.encodeURLParameter()}?${msg(
                lang.t("Grupa a fost adăugată.", "Group added."),
            )}",
        )
    }

    action("/semesters/{id}/groups/{group}/halves", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val group = dataset.groupsById[call.parameters["group"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val suffix = call.receiveParameters()["suffix"].orEmpty().trim()
        val id = "${group.id}/$suffix"
        val page = "${dataset.base()}/groups/${group.id.encodeURLParameter()}"
        val problem = when {
            !codePattern.matches(suffix) -> lang.t(
                "Semigrupa are doar litere, cifre și cratimă, de exemplu A.",
                "Half-group may only use letters, digits, and hyphens, for example A.",
            )
            dataset.halfGroups.any { it.groupId == group.id && it.suffix.equals(suffix, ignoreCase = true) } ||
                id in dataset.halfGroupsById ->
                lang.t(
                    "Semigrupa ${group.code}/$suffix există deja.",
                    "Half-group ${group.code}/$suffix already exists.",
                )
            else -> null
        }
        if (problem != null) return@action call.respondRedirect("$page?${err(problem)}")
        save(services, dataset.copy(halfGroups = dataset.halfGroups + HalfGroup(id, group.id, suffix)))
        services.audit.record(admin, AuditCategory.TIMETABLE, "a adăugat semigrupa ${group.code}/$suffix")
        call.respondRedirect("$page?${msg(lang.t("Semigrupa a fost adăugată.", "Half-group added."))}")
    }

    // only the code changes: activities and students keep pointing at the group's id
    action("/semesters/{id}/groups/{group}/rename", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val group = dataset.groupsById[call.parameters["group"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val code = call.receiveParameters()["code"].orEmpty().trim()
        val page = "${dataset.base()}/groups/${group.id.encodeURLParameter()}"
        val problem = when {
            !codePattern.matches(code) -> lang.t(
                "Codul grupei are doar litere, cifre și cratimă, de exemplu 1543E.",
                "Group code may only use letters, digits, and hyphens, for example 1543E.",
            )
            dataset.groups.any { it.id != group.id && (it.code.equals(code, ignoreCase = true) || it.id == code) } ->
                lang.t("Grupa $code există deja.", "Group $code already exists.")
            else -> null
        }
        if (problem != null) return@action call.respondRedirect("$page?${err(problem)}")
        save(
            services,
            dataset.copy(
                groups = dataset.groups.map {
                    if (it.id ==
                        group.id
                    ) {
                        it.copy(code = code)
                    } else {
                        it
                    }
                },
            ),
        )
        services.audit.record(admin, AuditCategory.TIMETABLE, "a redenumit grupa ${group.code} în $code")
        call.respondRedirect("$page?${msg(lang.t("Grupa se numește acum $code.", "Group renamed to $code."))}")
    }

    action("/semesters/{id}/groups/{group}/delete", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val group = dataset.groupsById[call.parameters["group"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val halves = dataset.halfGroups.filter { it.groupId == group.id }.mapTo(mutableSetOf()) { it.id }
        val page = "${dataset.base()}/groups/${group.id.encodeURLParameter()}"
        inUse(services, dataset, group.id, halves, lang)?.let { return@action call.respondRedirect("$page?${err(it)}") }
        save(
            services,
            dataset.copy(
                groups = dataset.groups.filterNot { it.id == group.id },
                halfGroups = dataset.halfGroups.filterNot { it.id in halves },
            ),
        )
        services.audit.record(admin, AuditCategory.TIMETABLE, "a șters grupa ${group.code}")
        call.respondRedirect(
            "${dataset.base()}?${msg(
                lang.t("Grupa ${group.code} a fost ștearsă.", "Group ${group.code} deleted."),
            )}#groups",
        )
    }

    // the half-group's id has a slash, so it comes in the form rather than the path
    action("/semesters/{id}/groups/{group}/halves/delete", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val group = dataset.groupsById[call.parameters["group"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val half = dataset.halfGroupsById[call.receiveParameters()["half"].orEmpty()]
            ?.takeIf { it.groupId == group.id }
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val page = "${dataset.base()}/groups/${group.id.encodeURLParameter()}"
        inUse(services, dataset, null, setOf(half.id), lang)?.let {
            return@action call.respondRedirect("$page?${err(it)}")
        }
        save(services, dataset.copy(halfGroups = dataset.halfGroups.filterNot { it.id == half.id }))
        services.audit.record(admin, AuditCategory.TIMETABLE, "a șters semigrupa ${group.code}/${half.suffix}")
        call.respondRedirect(
            "$page?${msg(
                lang.t(
                    "Semigrupa ${group.code}/${half.suffix} a fost ștearsă.",
                    "Half-group ${group.code}/${half.suffix} deleted.",
                ),
            )}",
        )
    }
}

/**
 * Why a group or half-groups cannot be deleted yet, or null. A student whose group
 * disappeared could not save their profile any more, and an activity would lose its students.
 */
private suspend fun inUse(
    services: Services,
    dataset: Dataset,
    groupId: String?,
    halves: Set<String>,
    lang: AdminLang = AdminLang.RO,
): String? {
    val activities = dataset.activities.count { a ->
        (groupId != null && groupId in a.audience.groupIds) || a.audience.halfGroupIds.any { it in halves }
    }
    if (activities > 0) {
        return lang.t(
            "Are încă $activities ${plural(
                activities,
                "activitate",
                "activități",
                "activity",
                "activities",
                lang,
            )}; mută-le sau șterge-le întâi.",
            "Still used by $activities ${plural(
                activities,
                "activitate",
                "activități",
                "activity",
                "activities",
                lang,
            )}; move or delete them first.",
        )
    }
    val students = services.accounts.timetableChoices().count { profile ->
        val national = profile.enrollment as? Enrollment.National
        national != null && (national.groupId == groupId || national.halfGroupId in halves)
    }
    if (students > 0) {
        return lang.t(
            "$students ${plural(
                students,
                "student și-a ales-o",
                "studenți și-au ales-o",
                "student",
                "students",
                lang,
            )}.",
            "$students ${plural(students, "student", "studenți", "student has", "students have", lang)} selected it.",
        )
    }
    return null
}

// ---- subjects ---------------------------------------------------------------------------

private fun Route.subjectRoutes(services: Services) {
    page("/semesters/{id}/subjects", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val query = call.parameters["q"].orEmpty().trim()
        val programme = call.parameters["programme"].orEmpty()
        val year = call.parameters["year"]?.toIntOrNull()
        val subjects = dataset.subjects.filter { s ->
            (programme.isEmpty() || s.programmeId == programme) &&
                (year == null || s.year == year) &&
                (
                    query.isEmpty() ||
                        TimetableSheet.fold(
                            s.name.ro + " " + s.name.en + " " + s.code,
                        ).contains(TimetableSheet.fold(query))
                    )
        }
        val paging = call.parameters.paging(subjects.size)
        call.respondHtml {
            adminPage(lang.t("Materii", "Subjects"), admin, Section.SUBJECTS, context = {
                semesterLink(dataset, lang)
            }) {
                tableCard(
                    filters = { subjectFilters(dataset, query, programme, year, lang) },
                    footer = { pager(paging, "${dataset.base()}/subjects", call.request.queryParameters, lang) },
                ) {
                    if (subjects.isEmpty()) {
                        emptyState(
                            lang.t("Nicio materie", "No subjects"),
                            if (dataset.subjects.isEmpty()) {
                                lang.t(
                                    "Materiile apar după importul orarului.",
                                    "Subjects appear after importing the timetable.",
                                )
                            } else {
                                lang.t("Schimbă filtrele.", "Adjust the filters.")
                            },
                        )
                    } else {
                        subjectTable(dataset, paging.slice(subjects), lang)
                    }
                }
            }
        }
    }
    page("/semesters/{id}/subjects/{subject}", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val subject = dataset.subjectsById[call.parameters["subject"].orEmpty()]
            ?: return@page call.respond(HttpStatusCode.NotFound)
        val (msg, err) = message()
        val activities = dataset.activities.filter { it.subjectId == subject.id }
        call.respondHtml {
            adminPage(
                subject.name.get(lang.code),
                admin,
                Section.SUBJECTS,
                context = {
                    a(href = "${dataset.base()}/subjects") { +lang.t("Materii", "Subjects") }
                    +" · ${dataset.programmes.firstOrNull {
                        it.id == subject.programmeId
                    }?.code}, ${lang.t("anul", "year")} ${subject.year}"
                },
                actions = {
                    a(
                        href = "${dataset.base()}/activities/new?subject=${subject.id.encodeURLParameter()}",
                        classes = "btn",
                    ) { +lang.t("Adaugă activitate", "Add activity") }
                },
            ) {
                notice(msg)
                notice(err, error = true)
                div("cols") {
                    form(
                        action = "${dataset.base()}/subjects/${subject.id.encodeURLParameter()}",
                        method = FormMethod.post,
                        classes = "card",
                    ) {
                        h2 {
                            style = "margin-top: 0"
                            +lang.t("Numele materiei", "Subject name")
                        }
                        field("name_ro", lang.t("În română", "In Romanian")) {
                            textInput(name = "name_ro") {
                                id = "name_ro"
                                required = true
                                value = subject.name.ro
                            }
                        }
                        field("name_en", lang.t("În engleză", "In English")) {
                            textInput(name = "name_en") {
                                id = "name_en"
                                value = subject.name.en
                            }
                        }
                        field("code", lang.t("Cod", "Code")) {
                            textInput(name = "code") {
                                id = "code"
                                required = true
                                value = subject.code
                            }
                        }
                        div("form-actions") { button { +lang.t("Salvează", "Save") } }
                    }
                    form(
                        action = "${dataset.base()}/subjects/${subject.id.encodeURLParameter()}/assign",
                        method = FormMethod.post,
                        classes = "card",
                    ) {
                        h2 {
                            style = "margin-top: 0"
                            +lang.t("Profesor pentru mai multe activități", "Professor for multiple activities")
                        }
                        p("hint") {
                            +lang.t(
                                "De exemplu asistentul tuturor laboratoarelor, când orarul facultății nu îl trece.",
                                "For example the lab assistant for all labs, when the faculty sheet omits them.",
                            )
                        }
                        field("type", lang.t("Activitățile de tip", "Activities of type")) {
                            select {
                                id = "type"
                                name = "type"
                                ActivityType.entries.forEach { type ->
                                    option {
                                        value = type.name
                                        selected = type == ActivityType.LAB
                                        +typeName(type, lang)
                                    }
                                }
                            }
                        }
                        field("professor", lang.t("Profesor", "Professor")) {
                            professorSelect(dataset, null, "professor", lang)
                        }
                        label("check") {
                            checkBoxInput(name = "only_empty") { checked = true }
                            +lang.t("Doar unde nu e trecut nimeni", "Only where none is set")
                        }
                        div("form-actions") {
                            button(classes = "secondary") { +lang.t("Trece profesorul", "Assign professor") }
                        }
                    }
                }
                h2 {
                    +lang.t("Activități", "Activities")
                    span("count") { +activities.size.toString() }
                }
                activityTable(dataset, activities, showSubject = false, lang = lang)
            }
        }
    }

    action("/semesters/{id}/subjects/{subject}", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val subject = dataset.subjectsById[call.parameters["subject"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val ro = form["name_ro"].orEmpty().trim()
        val en = form["name_en"].orEmpty().trim().ifEmpty { ro }
        val code = form["code"].orEmpty().trim()
        val back = "${dataset.base()}/subjects/${subject.id.encodeURLParameter()}"
        if (ro.isEmpty() ||
            code.isEmpty()
        ) {
            return@action call.respondRedirect(
                "$back?${err(lang.t("Numele și codul sunt obligatorii.", "Name and code are required."))}",
            )
        }
        save(
            services,
            dataset.copy(
                subjects = dataset.subjects.map {
                    if (it.id ==
                        subject.id
                    ) {
                        it.copy(name = LocalizedText(ro, en), code = code)
                    } else {
                        it
                    }
                },
            ),
        )
        services.audit.record(admin, AuditCategory.TIMETABLE, "a modificat materia $code, $ro")
        call.respondRedirect("$back?${msg(lang.t("Materia a fost salvată.", "Subject saved."))}")
    }

    action("/semesters/{id}/subjects/{subject}/assign", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val subject = dataset.subjectsById[call.parameters["subject"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val type = ActivityType.entries.firstOrNull { it.name == form["type"] }
        val professorId = form["professor"].orEmpty().ifEmpty { null }?.takeIf { it in dataset.professorsById }
        val onlyEmpty = form["only_empty"] == "on"
        val back = "${dataset.base()}/subjects/${subject.id.encodeURLParameter()}"
        if (type == null) return@action call.respond(HttpStatusCode.BadRequest)
        var changed = 0
        val activities = dataset.activities.map {
            if (it.subjectId == subject.id && it.type == type && (!onlyEmpty || it.professorId == null)) {
                changed++
                it.copy(professorId = professorId)
            } else {
                it
            }
        }
        save(services, dataset.copy(activities = activities))
        services.audit.record(
            admin,
            AuditCategory.TIMETABLE,
            "a schimbat profesorul la $changed activități de ${TYPE_NAMES[type]?.lowercase()}, ${subject.name.ro}",
        )
        val doneMsg = lang.t(
            "Am schimbat profesorul la $changed ${if (changed == 1) "activitate" else "activități"}.",
            "Assigned professor to $changed ${if (changed == 1) "activity" else "activities"}.",
        )
        call.respondRedirect("$back?${msg(doneMsg)}")
    }
}

// ---- professors -------------------------------------------------------------------------

private fun Route.professorRoutes(services: Services) {
    page("/semesters/{id}/professors", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val query = call.parameters["q"].orEmpty().trim()
        val (msg, err) = message()
        val noEmail = call.parameters["no_email"] == "on"
        val idle = call.parameters["idle"] == "on"
        val teaching = dataset.activities.mapNotNull { it.professorId }.toSet()
        val professors = dataset.professors
            .filter {
                query.isEmpty() ||
                    TimetableSheet.fold(it.displayName + " " + it.email.orEmpty()).contains(TimetableSheet.fold(query))
            }
            .filter { !noEmail || it.email == null }
            .filter { !idle || it.id !in teaching }
            .sortedBy { TimetableSheet.fold(it.name) }
        val paging = call.parameters.paging(professors.size)
        call.respondHtml {
            adminPage(lang.t("Profesori", "Professors"), admin, Section.PROFESSORS, context = {
                semesterLink(dataset, lang)
            }) {
                notice(msg)
                notice(err, error = true)
                tableCard(
                    filters = {
                        form(action = "${dataset.base()}/professors", method = FormMethod.get, classes = "filters") {
                            searchInput(name = "q") {
                                value = query
                                val ph = lang.t("Caută după nume sau email", "Search by name or email")
                                placeholder = ph
                                attributes["aria-label"] = ph
                            }
                            label("check") {
                                checkBoxInput(name = "no_email") { checked = noEmail }
                                +lang.t("Fără email", "No email")
                            }
                            label("check") {
                                checkBoxInput(name = "idle") { checked = idle }
                                +lang.t("Fără activități", "No activities")
                            }
                            button(classes = "secondary") { +lang.t("Filtrează", "Filter") }
                        }
                    },
                    footer = { pager(paging, "${dataset.base()}/professors", call.request.queryParameters, lang) },
                ) {
                    if (professors.isEmpty()) {
                        emptyState(
                            lang.t("Niciun profesor", "No professors"),
                            if (query.isEmpty()) {
                                lang.t(
                                    "Adaugă unul mai jos sau importă orarul.",
                                    "Add one below or import the timetable.",
                                )
                            } else {
                                lang.t("Nimeni nu se potrivește căutării.", "Nobody matches your search.")
                            },
                        )
                    } else {
                        professorTable(dataset, paging.slice(professors), lang)
                    }
                }
                h2 { +lang.t("Profesor nou", "New professor") }
                form(action = "${dataset.base()}/professors", method = FormMethod.post, classes = "card") {
                    div("cols") {
                        style = "gap: 0 16px"
                        field("title", lang.t("Titlu", "Title")) {
                            textInput(name = "title") {
                                id = "title"
                                placeholder = "As. dr. ing."
                            }
                        }
                        field("name", lang.t("Nume", "Name")) {
                            textInput(name = "name") {
                                id = "name"
                                required = true
                                placeholder = "Ioana Marinescu"
                            }
                        }
                        field("email", "Email") {
                            emailInput(name = "email") { id = "email" }
                        }
                    }
                    div("form-actions") { button { +lang.t("Adaugă profesorul", "Add professor") } }
                }
            }
        }
    }

    action("/semesters/{id}/professors", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val name = form["name"].orEmpty().trim()
        val list = "${dataset.base()}/professors"
        if (name.isEmpty()) {
            return@action call.respondRedirect("$list?${err(lang.t("Numele este obligatoriu.", "Name is required."))}")
        }
        val base = TimetableSheet.slug(name).ifEmpty { "profesor" }
        val id = generateSequence(1) { it + 1 }.map {
            if (it ==
                1
            ) {
                base
            } else {
                "$base-$it"
            }
        }.first { it !in dataset.professorsById }
        val professor =
            Professor(id, form["title"].orEmpty().trim(), name, form["email"].orEmpty().trim().ifEmpty { null })
        save(services, dataset.copy(professors = dataset.professors + professor))
        services.audit.record(admin, AuditCategory.TIMETABLE, "a adăugat profesorul $name")
        call.respondRedirect(
            "$list/${id.encodeURLParameter()}?${msg(lang.t("Profesorul a fost adăugat.", "Professor added."))}",
        )
    }

    page("/semesters/{id}/professors/{professor}", services) { admin ->
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val professor = dataset.professorsById[call.parameters["professor"].orEmpty()]
            ?: return@page call.respond(HttpStatusCode.NotFound)
        call.respondHtml { professorPage(admin, dataset, professor, call.parameters, null) }
    }

    action("/semesters/{id}/professors/{professor}", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val professor = dataset.professorsById[call.parameters["professor"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val name = form["name"].orEmpty().trim()
        try {
            if (name.isEmpty()) throw AdminFormError(lang.t("Numele este obligatoriu.", "Name is required."))
            requireUnchanged(form, professor, lang)
            var next = dataset
            val officeRoom = form["office"].orEmpty().let { text ->
                next.withRoom(text).also { next = it.first }.second
            }
            val hours = form["office_hours"].orEmpty().lines().filter { it.isNotBlank() }.mapIndexed { i, line ->
                try {
                    val (hour, withRoom) = parseOfficeHour(next, line, lang)
                    next = withRoom
                    hour
                } catch (e: IllegalArgumentException) {
                    throw AdminFormError(
                        lang.t(
                            "Consultații, rândul ${i + 1}: ${e.message}",
                            "Office hours, line ${i + 1}: ${translateAdminError(e.message.orEmpty(), lang)}",
                        ),
                    )
                }
            }
            val changed = professor.copy(
                title = form["title"].orEmpty().trim(),
                name = name,
                email = form["email"].orEmpty().trim().ifEmpty { null },
                officeRoomId = officeRoom,
                officeHours = hours,
            )
            save(services, next.copy(professors = next.professors.map { if (it.id == professor.id) changed else it }))
            services.audit.record(admin, AuditCategory.TIMETABLE, "a modificat profesorul ${changed.name}")
            call.respondRedirect(
                "${dataset.base()}/professors/${professor.id.encodeURLParameter()}?${
                    msg(lang.t("Profesorul a fost salvat.", "Professor saved."))
                }",
            )
        } catch (e: AdminFormError) {
            call.respondHtml(HttpStatusCode.UnprocessableEntity) {
                professorPage(admin, dataset, professor, form, e.message)
            }
        }
    }

    action("/semesters/{id}/professors/{professor}/delete", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val id = call.parameters["professor"].orEmpty()
        val list = "${dataset.base()}/professors"
        if (dataset.activities.any { it.professorId == id }) {
            return@action call.respondRedirect(
                "$list/${id.encodeURLParameter()}?${
                    err(lang.t("Profesorul are încă activități.", "The professor still has activities."))
                }",
            )
        }
        save(services, dataset.copy(professors = dataset.professors.filterNot { it.id == id }))
        services.audit.record(
            admin,
            AuditCategory.TIMETABLE,
            "a șters profesorul ${dataset.professorsById[id]?.name ?: id}",
        )
        call.respondRedirect("$list?${msg(lang.t("Profesorul a fost șters.", "Professor deleted."))}")
    }
}

private fun HTML.professorPage(admin: Admin, dataset: Dataset, professor: Professor, form: Parameters, error: String?) {
    val lang = admin.lang
    val activities = dataset.activities.filter { it.professorId == professor.id }
    val path = "${dataset.base()}/professors/${professor.id.encodeURLParameter()}"
    adminPage(
        professor.displayName,
        admin,
        Section.PROFESSORS,
        context = { a(href = "${dataset.base()}/professors") { +lang.t("Profesori", "Professors") } },
    ) {
        notice(form["msg"])
        notice(form["err"] ?: error, error = true)
        form(action = path, method = FormMethod.post, classes = "card") {
            shownItem(professor)
            div("cols") {
                style = "gap: 0 16px"
                field("title", lang.t("Titlu", "Title")) {
                    textInput(name = "title") {
                        id = "title"
                        value = form["title"] ?: professor.title
                    }
                }
                field("name", lang.t("Nume", "Name")) {
                    textInput(name = "name") {
                        id = "name"
                        required = true
                        value = form["name"] ?: professor.name
                    }
                }
                field("email", "Email") {
                    emailInput(name = "email") {
                        id = "email"
                        value = form["email"] ?: professor.email.orEmpty()
                    }
                }
                field("office", lang.t("Birou", "Office")) {
                    roomInput(
                        dataset,
                        "office",
                        form["office"] ?: dataset.roomsById[professor.officeRoomId]?.code.orEmpty(),
                        lang,
                    )
                }
            }
            field("office_hours", lang.t("Consultații", "Office hours")) {
                textArea {
                    id = "office_hours"
                    name = "office_hours"
                    style = "min-height: 90px"
                    +(
                        form["office_hours"]
                            ?: professor.officeHours.joinToString("\n") { officeHourText(dataset, it, lang) }
                        )
                }
                p("hint") {
                    +lang.t(
                        "Câte una pe rând: ziua, orele, sala și, dacă e cazul, săptămânile. De exemplu: " +
                            "Miercuri 14:00-16:00 EC210 impare sau Joi 10:00-12:00 EC210 săptămânile 1-7, 9",
                        "One per line: day, hours, room and, if applicable, the weeks. For example: " +
                            "Wednesday 14:00-16:00 EC210 odd or Thursday 10:00-12:00 EC210 weeks 1-7, 9",
                    )
                }
            }
            div("form-actions") { button { +lang.t("Salvează", "Save") } }
        }
        h2 {
            +lang.t("Activități", "Activities")
            span("count") { +activities.size.toString() }
        }
        val colours = subjectColours(dataset)
        val query = Parameters.build { form[WeekFilter.PARAM]?.let { append(WeekFilter.PARAM, it) } }
        val back = linkTo(path, query, emptyMap())
        weekGrid(
            activities.map { a ->
                classEntry(
                    dataset,
                    colours,
                    a,
                    activityHref(dataset, a, back),
                    who = audience(dataset, a, lang),
                    lang = lang,
                )
            } + professor.officeHours.mapIndexed { i, hour ->
                officeEntry(dataset, professor, hour, i, lang.t("Consultații", "Office hours"), lang)
            },
            TeachingCalendar(dataset.semester),
            path,
            query,
            lang = lang,
        )
        if (activities.isEmpty()) {
            form(action = "$path/delete", method = FormMethod.post) {
                style = "margin-top: 16px"
                onSubmit = "return confirm('${lang.t("Ștergi profesorul?", "Delete this professor?")}')"
                button(classes = "danger") { +lang.t("Șterge profesorul", "Delete professor") }
            }
        }
    }
}

/** "Miercuri 14:00-16:00 EC210 impare" */
private fun officeHourText(dataset: Dataset, hour: OfficeHour, lang: AdminLang = AdminLang.RO): String = listOfNotNull(
    dayName(hour.slot.isoDay, lang),
    "${hour.slot.start}-${hour.slot.end}",
    dataset.roomsById[hour.roomId]?.code,
    when (hour.slot.weeks) {
        WeekRule.All -> null
        // a bare "5" after the room would read as part of the room
        is WeekRule.Only -> "${lang.t("săptămânile", "weeks")} ${weeksInputText(hour.slot.weeks, lang)}"
        else -> weeksInputText(hour.slot.weeks, lang)
    },
).joinToString(" ")

private fun parseOfficeHour(
    dataset: Dataset,
    line: String,
    lang: AdminLang = AdminLang.RO,
): Pair<OfficeHour, Dataset> {
    val normalized = line.trim().replace(
        Regex("(\\d{1,2}:\\d{2}|\\d{1,2})\\s*-\\s*(\\d{1,2}:\\d{2}|\\d{1,2})"),
        "$1-$2",
    )
    val words = normalized.split(Regex("\\s+"))
    require(words.size >= 2) {
        lang.t(
            "scrie ziua și orele, de exemplu Miercuri 14:00-16:00",
            "write day and hours, for example Wednesday 14:00-16:00",
        )
    }
    val day = TimetableSheet.parseDay(words[0])
    val times = words[1].split('-')
    require(times.size == 2) { lang.t("orele se scriu 14:00-16:00", "write hours as 14:00-16:00") }
    val start = TimetableSheet.parseTime(times[0])
    val end = TimetableSheet.parseTime(times[1])
    require(start < end) {
        lang.t("ora de sfârșit este înaintea celei de început", "end time is before start time")
    }
    val rest = words.drop(2)
    val at = weeksStart(rest)
    val weeks = TimetableSheet.parseWeeks(
        rest.drop(at).filterNot { WEEKS_LABEL.matches(TimetableSheet.fold(it)) }.joinToString(" "),
    )
    val (withRoom, roomId) = dataset.withRoom(rest.take(at).joinToString(" ").trimEnd(','))
    return OfficeHour(WeeklySlot(day, start, end, weeks), roomId) to
        withRoom
}

/**
 * Where the weeks start in [words], what follows the hours of an office-hours line: "impare",
 * "săptămânile 5" or numbers with a comma or a hyphen, "1-7, 9". Anything else is the room.
 */
private fun weeksStart(words: List<String>): Int {
    val label = words.indexOfFirst { WEEKS_LABEL.matches(TimetableSheet.fold(it)) }
    if (label >= 0) return label
    if (words.lastOrNull()?.let { TimetableSheet.fold(it) in WEEK_WORDS } == true) return words.size - 1
    var at = words.size
    while (at > 0 && WEEK_NUMBERS.matches(words[at - 1]) && (at == words.size || words[at - 1].endsWith(','))) at--
    return if (words.drop(at).any { ',' in it || '-' in it }) at else words.size
}

private val WEEKS_LABEL = Regex("sapt(amana|amani|amanile)?\\.?|weeks?")
private val WEEK_NUMBERS = Regex("\\d{1,2}(-\\d{1,2})?(,\\d{1,2}(-\\d{1,2})?)*,?")

private val WEEK_WORDS = setOf("pare", "impare", "par", "impar", "toate", "odd", "even", "all")

// ---- activities -------------------------------------------------------------------------

/** Set on a form sent back because of a clash, so it shows the box that confirms it. */
private const val ASK_CLASHES = "ask_clashes"

private fun Route.activityRoutes(services: Services) {
    page("/semesters/{id}/activities/new", services) { admin ->
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        call.respondHtml { activityPage(admin, dataset, null, call.parameters, null) }
    }
    action("/semesters/{id}/activities", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        try {
            val (activity, next) = activityFrom(dataset, "a-" + UUID.randomUUID().toString().take(8), form, lang)
            checkClashes(next.copy(activities = next.activities + activity), activity, form, lang)
            save(services, next.copy(activities = next.activities + activity))
            services.audit.record(
                admin,
                AuditCategory.TIMETABLE,
                "a adăugat activitatea ${activityLabel(next, activity)}",
            )
            call.respondRedirect(
                withParam(
                    backFor(dataset, form, activity),
                    msg(lang.t("Activitatea a fost adăugată.", "Activity added.")),
                ),
            )
        } catch (e: AdminFormError) {
            call.respondHtml(HttpStatusCode.UnprocessableEntity) {
                activityPage(admin, dataset, null, e.form ?: form, e.message)
            }
        }
    }
    page("/semesters/{id}/activities/{activity}", services) { admin ->
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val activity = dataset.activitiesById[call.parameters["activity"].orEmpty()]
            ?: return@page call.respond(HttpStatusCode.NotFound)
        call.respondHtml { activityPage(admin, dataset, activity, call.parameters, null) }
    }
    action("/semesters/{id}/activities/{activity}", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val old = dataset.activitiesById[call.parameters["activity"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        try {
            requireUnchanged(form, old, lang)
            val (activity, next) = activityFrom(dataset, old.id, form, lang)
            val changed = next.copy(activities = next.activities.map { if (it.id == old.id) activity else it })
            checkClashes(changed, activity, form, lang)
            save(services, changed)
            services.audit.record(
                admin,
                AuditCategory.TIMETABLE,
                "a modificat activitatea ${activityLabel(next, activity)}",
            )
            call.respondRedirect(
                withParam(
                    backFor(dataset, form, activity),
                    msg(lang.t("Activitatea a fost salvată.", "Activity saved.")),
                ),
            )
        } catch (e: AdminFormError) {
            call.respondHtml(HttpStatusCode.UnprocessableEntity) {
                activityPage(admin, dataset, old, e.form ?: form, e.message)
            }
        }
    }
    action("/semesters/{id}/activities/{activity}/delete", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val old = dataset.activitiesById[call.parameters["activity"].orEmpty()]
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        save(services, dataset.copy(activities = dataset.activities.filterNot { it.id == old.id }))
        services.audit.record(admin, AuditCategory.TIMETABLE, "a șters activitatea ${activityLabel(dataset, old)}")
        call.respondRedirect(
            withParam(backFor(dataset, form, old), msg(lang.t("Activitatea a fost ștearsă.", "Activity deleted."))),
        )
    }
}

/**
 * Stops a save that puts [activity] at the same time as another class of its room, its
 * professor or its students, naming each, until the form comes back with `clashes_ok`.
 * Some overlaps are on purpose (two halves sharing a room), so it asks instead of refusing.
 */
private fun checkClashes(dataset: Dataset, activity: Activity, form: Parameters, lang: AdminLang = AdminLang.RO) {
    if (form["clashes_ok"] == "on") return
    val clashes = clashesOf(dataset, TeachingCalendar(dataset.semester), activity, lang)
    if (clashes.isEmpty()) return
    val details = clashes.joinToString("; ") { (other, shared) -> "${activityLabel(dataset, other, lang)} ($shared)" }
    throw AdminFormError(
        lang.t(
            "Se suprapune cu $details. Bifează \"Salvează și cu suprapunerea\" dacă este voit.",
            "Overlaps with $details. Tick \"Save with overlap anyway\" if this is intentional.",
        ),
        Parameters.build {
            appendAll(form)
            set(ASK_CLASHES, "1")
        },
    )
}

/**
 * Where to go after a save: the page the form was opened from, or the subject's page. The
 * page may have a query of its own, such as the week view of Gestionare orar with the class
 * selected, so the message is added with [withParam].
 */
private fun backFor(dataset: Dataset, form: Parameters, activity: Activity): String =
    form["back"]?.takeIf { it.startsWith("/admin/") && !it.contains("//") }
        ?: "${dataset.base()}/subjects/${activity.subjectId.encodeURLParameter()}"

/** [url] with [param] added to its query, before any fragment. */
internal fun withParam(url: String, param: String): String {
    val hash = url.indexOf('#').takeIf { it >= 0 } ?: url.length
    val base = url.substring(0, hash)
    return base + (if ('?' in base) "&" else "?") + param + url.substring(hash)
}

/** Reads the activity form with the importer's rules; a new room code adds the room. */
private fun activityFrom(
    dataset: Dataset,
    id: String,
    form: Parameters,
    lang: AdminLang = AdminLang.RO,
): Pair<Activity, Dataset> {
    val subject = dataset.subjectsById[form["subject"].orEmpty()]
        ?: throw AdminFormError(lang.t("Alege materia.", "Choose the subject."))
    val type = ActivityType.entries.firstOrNull { it.name == form["type"] }
        ?: throw AdminFormError(lang.t("Alege tipul.", "Choose the type."))
    val slot = try {
        val day = TimetableSheet.parseDay(form["day"].orEmpty())
        val start = TimetableSheet.parseTime(form["start"].orEmpty())
        val end = TimetableSheet.parseTime(form["end"].orEmpty())
        if (start >= end) {
            throw AdminFormError(
                lang.t("Ora de sfârșit trebuie să fie după cea de început.", "End time must be after start time."),
            )
        }
        WeeklySlot(day, start, end, TimetableSheet.parseWeeks(form["weeks"].orEmpty()))
    } catch (e: IllegalArgumentException) {
        throw AdminFormError(
            lang.t(
                "Ziua, orele sau săptămânile: ${e.message}",
                "Day, hours, or weeks: ${translateAdminError(e.message.orEmpty(), lang)}",
            ),
        )
    }
    val professorId = form["professor"].orEmpty().ifEmpty { null }
    if (professorId != null && professorId !in dataset.professorsById) {
        throw AdminFormError(lang.t("Profesorul nu există.", "Professor does not exist."))
    }
    val (next, roomId) = dataset.withRoom(form["room"].orEmpty())
    val audience = dataset.parseAudience(form["audience"].orEmpty(), lang)
    return Activity(id, subject.id, type, slot, professorId, roomId, audience, form["erasmus"] == "on") to next
}

private fun Dataset.parseAudience(text: String, lang: AdminLang = AdminLang.RO): Audience {
    val tokens = text.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) {
        throw AdminFormError(
            lang.t(
                "Scrie cel puțin o grupă, de exemplu 1521A sau 1521A/A.",
                "Enter at least one group, for example 1521A or 1521A/A.",
            ),
        )
    }
    fun find(token: String, ids: Collection<String>) = ids.firstOrNull { it.equals(token, ignoreCase = true) }
    val series = mutableSetOf<String>()
    val groups = mutableSetOf<String>()
    val halves = mutableSetOf<String>()
    tokens.forEach { token ->
        // codes before ids: a renamed group keeps an id that a newer group may have as its code
        (
            this.halfGroups.firstOrNull { h ->
                val g = groupsById[h.groupId]
                g != null && "${g.code}/${h.suffix}".equals(token, ignoreCase = true)
            }?.id ?: find(token, halfGroupsById.keys)
            )?.let {
            halves += it
            return@forEach
        }
        (this.groups.firstOrNull { it.code.equals(token, ignoreCase = true) }?.id ?: find(token, groupsById.keys))
            ?.let {
                groups += it
                return@forEach
            }
        find(token, this.series.map { it.id })?.let {
            series += it
            return@forEach
        }
        throw AdminFormError(lang.t("Nu există grupa sau seria $token.", "Group or series $token does not exist."))
    }
    return Audience(series, groups, halves)
}

private fun audienceText(dataset: Dataset, audience: Audience): String = (
    audience.seriesIds + audience.groupIds.map {
        dataset.groupsById[it]?.code ?: it
    } + audience.halfGroupIds.map { id ->
        val half = dataset.halfGroupsById[id]
        val group = half?.let { dataset.groupsById[it.groupId] }
        if (half != null && group != null) "${group.code}/${half.suffix}" else id
    }
    ).joinToString(" ")

/** The room for a text such as "BN 212 b", added with its building when it is new; null for an empty text. */
private fun Dataset.withRoom(text: String): Pair<Dataset, String?> {
    if (text.isBlank()) return this to null
    val (code, buildingCode) = TimetableSheet.roomCode(text)
    val roomId = TimetableSheet.slug(code)
    val buildingId = TimetableSheet.slug(buildingCode)
    var next = this
    if (buildingId !in
        buildingsById
    ) {
        next = next.copy(buildings = next.buildings + Building(buildingId, buildingCode, buildingCode))
    }
    if (roomId !in roomsById) next = next.copy(rooms = next.rooms + Room(roomId, buildingId, code))
    return next to roomId
}

private fun HTML.activityPage(admin: Admin, dataset: Dataset, activity: Activity?, form: Parameters, error: String?) {
    val lang = admin.lang
    val subject = dataset.subjectsById[(form["subject"] ?: activity?.subjectId).orEmpty()]
    val back = form["back"] ?: subject?.let { "${dataset.base()}/subjects/${it.id.encodeURLParameter()}" }
    adminPage(
        if (activity ==
            null
        ) {
            lang.t("Activitate nouă", "New activity")
        } else {
            lang.t("Editează activitatea", "Edit activity")
        },
        admin,
        Section.SUBJECTS,
        context = {
            if (subject !=
                null
            ) {
                a(href = "${dataset.base()}/subjects/${subject.id.encodeURLParameter()}") {
                    +subject.name.get(lang.code)
                }
            } else {
                semesterLink(dataset, lang)
            }
        },
    ) {
        notice(error, error = true)
        activityForm(dataset, activity, form, back, lang = lang)
    }
}

/**
 * The activity form and, for an existing activity, its delete button. Both return to [back]
 * after saving; [cancel] is where "Renunță" goes. Fields not in [form] come from [activity].
 */
internal fun FlowContent.activityForm(
    dataset: Dataset,
    activity: Activity?,
    form: Parameters,
    back: String?,
    cancel: String? = back,
    lang: AdminLang = AdminLang.RO,
) {
    val subjectId = form["subject"] ?: activity?.subjectId
    val action = if (activity ==
        null
    ) {
        "${dataset.base()}/activities"
    } else {
        "${dataset.base()}/activities/${activity.id.encodeURLParameter()}"
    }
    form(action = action, method = FormMethod.post, classes = "card") {
        if (back != null) hiddenInput(name = "back") { value = back }
        if (activity != null) shownItem(activity)
        div("cols") {
            style = "gap: 0 16px"
            field("subject", lang.t("Materia", "Subject")) {
                select {
                    id = "subject"
                    name = "subject"
                    required = true
                    option {
                        value = ""
                        +lang.t("Alege", "Choose")
                    }
                    dataset.subjects.sortedWith(
                        compareBy({
                            it.programmeId
                        }, { it.year }, { TimetableSheet.fold(it.name.get(lang.code)) }),
                    ).forEach { s ->
                        option {
                            value = s.id
                            selected = s.id == subjectId
                            +"${s.name.get(lang.code)} (${dataset.programmes.firstOrNull {
                                it.id == s.programmeId
                            }?.code} ${s.year})"
                        }
                    }
                }
            }
            field("type", lang.t("Tipul", "Type")) {
                select {
                    id = "type"
                    name = "type"
                    ActivityType.entries.forEach { type ->
                        option {
                            value = type.name
                            selected = type.name == (form["type"] ?: activity?.type?.name ?: ActivityType.LAB.name)
                            +typeName(type, lang)
                        }
                    }
                }
            }
            field("day", lang.t("Ziua", "Day")) {
                select {
                    id = "day"
                    name = "day"
                    (1..7).forEach { day ->
                        option {
                            value = day.toString()
                            selected = day.toString() == (form["day"] ?: activity?.slot?.isoDay?.toString() ?: "1")
                            +dayName(day, lang)
                        }
                    }
                }
            }
            div("pair") {
                field("start", lang.t("De la", "From")) {
                    timeInput(name = "start") {
                        id = "start"
                        required = true
                        value = form["start"] ?: activity?.slot?.start?.toString() ?: "08:00"
                    }
                }
                field("end", lang.t("Până la", "To")) {
                    timeInput(name = "end") {
                        id = "end"
                        required = true
                        value = form["end"] ?: activity?.slot?.end?.toString() ?: "10:00"
                    }
                }
            }
            field("weeks", lang.t("Săptămâni", "Weeks")) {
                textInput(name = "weeks") {
                    id = "weeks"
                    value =
                        form["weeks"] ?: activity?.slot?.weeks?.let { weeksInputText(it, lang) }
                            ?: lang.t("toate", "all")
                    attributes["list"] = "weeks-list"
                }
                dataList {
                    id = "weeks-list"
                    listOf(lang.t("toate", "all"), lang.t("pare", "even"), lang.t("impare", "odd")).forEach {
                        option { value = it }
                    }
                }
                p("hint") {
                    +lang.t(
                        "toate, pare, impare sau numerele lor, de exemplu 1-7, 9",
                        "all, even, odd, or week numbers, for example 1-7, 9",
                    )
                }
            }
            field("professor", lang.t("Profesor sau asistent", "Professor or assistant")) {
                professorSelect(dataset, form["professor"] ?: activity?.professorId, "professor", lang)
            }
            field("room", lang.t("Sala", "Room")) {
                roomInput(dataset, "room", form["room"] ?: dataset.roomsById[activity?.roomId]?.code.orEmpty(), lang)
            }
            field("audience", lang.t("Grupe", "Groups")) {
                textInput(name = "audience") {
                    id = "audience"
                    required = true
                    value = form["audience"] ?: activity?.audience?.let { audienceText(dataset, it) }
                        ?: form["group"].orEmpty()
                    placeholder = lang.t("1521A 1522A sau 1521A/A", "1521A 1522A or 1521A/A")
                    attributes["list"] = "audience-list"
                }
                dataList {
                    id = "audience-list"
                    dataset.series.forEach { s ->
                        val prog = dataset.programmes.firstOrNull { it.id == s.programmeId }?.code ?: s.programmeId
                        option {
                            value = s.id
                            +"$prog ${lang.t("an", "year")} ${s.year}, ${lang.t("Seria", "Series")} ${s.name}"
                        }
                    }
                    dataset.groups.sortedBy { it.code }.forEach { g ->
                        option { value = g.code }
                        dataset.halfGroups.filter { it.groupId == g.id }.sortedBy { it.suffix }.forEach { h ->
                            option { value = "${g.code}/${h.suffix}" }
                        }
                    }
                }
                p("hint") {
                    +lang.t(
                        "Grupele sau semigrupele, despărțite prin spațiu.",
                        "Groups or half-groups, separated by spaces.",
                    )
                    dataset.series.firstOrNull()?.let {
                        +lang.t(
                            " Pentru toată seria, codul ei, de exemplu ${it.id}.",
                            " For an entire series, use its code, for example ${it.id}.",
                        )
                    }
                }
            }
        }
        label("check") {
            checkBoxInput(name = "erasmus") {
                // a sent form has a type; without "erasmus" it means the box was cleared
                checked = if (form["type"] != null) form["erasmus"] == "on" else activity?.openToErasmus == true
            }
            +lang.t("Deschisă studenților Erasmus", "Open to Erasmus students")
        }
        if (form[ASK_CLASHES] != null) {
            hiddenInput(name = ASK_CLASHES) { value = "1" }
            label("check") {
                checkBoxInput(name = "clashes_ok")
                +lang.t("Salvează și cu suprapunerea", "Save with overlap anyway")
            }
        }
        div("form-actions") {
            button {
                +(if (activity == null) lang.t("Adaugă activitatea", "Add activity") else lang.t("Salvează", "Save"))
            }
            if (cancel != null) a(href = cancel, classes = "btn secondary") { +lang.t("Renunță", "Cancel") }
        }
    }
    if (activity != null) {
        form(action = "$action/delete", method = FormMethod.post) {
            onSubmit = "return confirm('${
                lang.t(
                    "Ștergi activitatea? Dispare din orarul tuturor grupelor ei.",
                    "Delete this activity? It will disappear from the timetable of all its groups.",
                )
            }')"
            if (back != null) hiddenInput(name = "back") { value = back }
            button(classes = "danger") { +lang.t("Șterge activitatea", "Delete activity") }
        }
    }
}

private fun FlowContent.professorSelect(
    dataset: Dataset,
    selectedId: String?,
    fieldName: String,
    lang: AdminLang = AdminLang.RO,
) {
    select {
        id = fieldName
        name = fieldName
        option {
            value = ""
            +lang.t("Nimeni", "None")
        }
        dataset.professors.sortedBy { TimetableSheet.fold(it.name) }.forEach { p ->
            option {
                value = p.id
                selected = p.id == selectedId
                +p.displayName.trim()
            }
        }
    }
}

private fun FlowContent.roomInput(
    dataset: Dataset,
    fieldName: String,
    current: String,
    lang: AdminLang = AdminLang.RO,
) {
    textInput(name = fieldName) {
        id = fieldName
        value = current
        placeholder = "BN212b"
        attributes["list"] = "rooms-list"
    }
    dataList {
        id = "rooms-list"
        dataset.rooms.sortedBy { it.code }.forEach { option { value = it.code } }
    }
    p("hint") { +lang.t("O sală nouă se adaugă singură.", "A new room is created automatically.") }
}

/** One row per activity, with a link to edit it. */
private fun FlowContent.activityTable(
    dataset: Dataset,
    activities: List<Activity>,
    showSubject: Boolean,
    showProfessor: Boolean = true,
    lang: AdminLang = AdminLang.RO,
) {
    if (activities.isEmpty()) {
        p("hint") { +lang.t("Nicio activitate.", "No activities.") }
        return
    }
    div("scroll") {
        table {
            thead {
                tr {
                    th { +lang.t("Ziua și ora", "Day and time") }
                    th { +lang.t("Tip", "Type") }
                    if (showSubject) th { +lang.t("Materie", "Subject") }
                    th { +lang.t("Grupe", "Groups") }
                    if (showProfessor) th { +lang.t("Profesor", "Professor") }
                    th { +lang.t("Sala", "Room") }
                    th { }
                }
            }
            tbody {
                activities.sortedWith(compareBy({ it.slot.isoDay }, { it.slot.start }, { it.type })).forEach { a ->
                    tr {
                        td("tnum") {
                            +"${dayName(a.slot.isoDay, lang)}, ${a.slot.start} - ${a.slot.end}"
                            weeksLabel(a.slot.weeks, lang)?.let { div("hint") { +it } }
                        }
                        td { +typeName(a.type, lang) }
                        if (showSubject) {
                            td {
                                a(href = "${dataset.base()}/subjects/${a.subjectId.encodeURLParameter()}") {
                                    +(dataset.subjectsById[a.subjectId]?.name?.get(lang.code) ?: a.subjectId)
                                }
                            }
                        }
                        td { +formatAudience(dataset, a.audience, lang = lang) }
                        if (showProfessor) {
                            td {
                                val p = dataset.professorsById[a.professorId]
                                if (p != null) {
                                    a(href = "${dataset.base()}/professors/${p.id.encodeURLParameter()}") {
                                        +p.displayName.trim()
                                    }
                                } else {
                                    span("tag") { +lang.t("lipsește", "missing") }
                                }
                            }
                        }
                        td { +(dataset.roomsById[a.roomId]?.code ?: "") }
                        td("actions") {
                            a(
                                href = "${dataset.base()}/activities/${a.id.encodeURLParameter()}",
                                classes = "btn secondary",
                            ) {
                                +lang.t("Editează", "Edit")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun FlowContent.semesterLink(dataset: Dataset, lang: AdminLang = AdminLang.RO) {
    a(href = dataset.base()) { +dataset.semester.name.get(lang.code) }
}

// ---- rooms ------------------------------------------------------------------------------

private fun Route.roomRoutes(services: Services) {
    page("/semesters/{id}/rooms", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val (msg, err) = message()
        val buildings = call.parameters["view"] == "buildings"
        val query = call.parameters["q"].orEmpty().trim()
        val folded = TimetableSheet.fold(query)
        val path = "${dataset.base()}/rooms"
        call.respondHtml {
            adminPage(
                lang.t("Săli", "Rooms"),
                admin,
                Section.ROOMS,
                context = {
                    semesterLink(dataset, lang)
                    +" · ${dataset.rooms.size} ${plural(
                        dataset.rooms.size,
                        "sală",
                        "săli",
                        "room",
                        "rooms",
                        lang,
                    )} ${lang.t("în", "in")} ${dataset.buildings.size} ${plural(
                        dataset.buildings.size,
                        "corp",
                        "corpuri",
                        "building",
                        "buildings",
                        lang,
                    )}"
                },
            ) {
                notice(msg)
                notice(err, error = true)
                if (buildings) {
                    val rows = dataset.buildings
                        .filter {
                            folded.isEmpty() ||
                                TimetableSheet.fold("${it.code} ${it.name} ${it.address.orEmpty()}").contains(folded)
                        }
                        .sortedBy { TimetableSheet.fold(it.code) }
                    val paging = call.parameters.paging(rows.size)
                    tableCard(
                        filters = {
                            roomTabs(dataset, path, buildings = true, lang = lang)
                            form(action = path, method = FormMethod.get, classes = "filters") {
                                hiddenInput(name = "view") { value = "buildings" }
                                searchInput(name = "q") {
                                    value = query
                                    placeholder =
                                        lang.t("Caută după cod, nume sau adresă", "Search by code, name, or address")
                                    attributes["aria-label"] = lang.t("Caută corpuri", "Search buildings")
                                }
                                button(classes = "secondary") { +lang.t("Caută", "Search") }
                            }
                        },
                        footer = { pager(paging, path, call.request.queryParameters, lang) },
                    ) {
                        if (rows.isEmpty()) {
                            emptyState(
                                lang.t("Niciun corp", "No buildings"),
                                lang.t(
                                    "Corpurile apar după importul orarului, din codurile sălilor.",
                                    "Buildings appear after importing the timetable, inferred from room codes.",
                                ),
                            )
                        } else {
                            buildingTable(dataset, paging.slice(rows), lang)
                        }
                    }
                } else {
                    val building = call.parameters["building"].orEmpty()
                    val rows = dataset.rooms
                        .filter { building.isEmpty() || it.buildingId == building }
                        .filter {
                            folded.isEmpty() ||
                                TimetableSheet.fold(
                                    "${it.code} ${dataset.buildingsById[it.buildingId]?.name.orEmpty()}",
                                )
                                    .contains(folded)
                        }
                        .sortedWith(compareBy({ TimetableSheet.fold(it.buildingId) }, { TimetableSheet.fold(it.code) }))
                    val paging = call.parameters.paging(rows.size)
                    tableCard(
                        filters = {
                            roomTabs(dataset, path, buildings = false, lang = lang)
                            form(action = path, method = FormMethod.get, classes = "filters") {
                                searchInput(name = "q") {
                                    value = query
                                    placeholder = lang.t("Caută o sală", "Search a room")
                                    attributes["aria-label"] = lang.t("Caută săli", "Search rooms")
                                }
                                select {
                                    name = "building"
                                    attributes["aria-label"] = lang.t("Corp", "Building")
                                    option {
                                        value = ""
                                        +lang.t("Toate corpurile", "All buildings")
                                    }
                                    dataset.buildings.sortedBy { it.code }.forEach { b ->
                                        option {
                                            value = b.id
                                            selected = b.id == building
                                            +b.code
                                        }
                                    }
                                }
                                button(classes = "secondary") { +lang.t("Filtrează", "Filter") }
                            }
                        },
                        footer = { pager(paging, path, call.request.queryParameters, lang) },
                    ) {
                        if (rows.isEmpty()) {
                            emptyState(
                                lang.t("Nicio sală", "No rooms"),
                                if (dataset.rooms.isEmpty()) {
                                    lang.t(
                                        "Sălile apar după importul orarului.",
                                        "Rooms appear after importing the timetable.",
                                    )
                                } else {
                                    lang.t("Schimbă căutarea sau corpul.", "Adjust the search or building.")
                                },
                            )
                        } else {
                            roomTable(dataset, paging.slice(rows), lang)
                        }
                    }
                }
            }
        }
    }

    page("/semesters/{id}/buildings/{building}", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val building = dataset.buildingsById[call.parameters["building"].orEmpty()]
            ?: return@page call.respond(HttpStatusCode.NotFound)
        val rooms = dataset.rooms.filter { it.buildingId == building.id }.sortedBy { TimetableSheet.fold(it.code) }
        call.respondHtml {
            adminPage(
                lang.t("Corpul ${building.code}", "Building ${building.code}"),
                admin,
                Section.ROOMS,
                context = {
                    a(href = "${dataset.base()}/rooms?view=buildings") { +lang.t("Corpuri", "Buildings") }
                },
            ) {
                form(
                    action = "${dataset.base()}/buildings/${building.id.encodeURLParameter()}",
                    method = FormMethod.post,
                    classes = "card",
                ) {
                    field("name", lang.t("Nume", "Name")) {
                        textInput(name = "name") {
                            id = "name"
                            required = true
                            value = building.name
                        }
                    }
                    field("address", lang.t("Adresă", "Address")) {
                        textInput(name = "address") {
                            id = "address"
                            value = building.address.orEmpty()
                            placeholder = "Splaiul Independenței 313"
                        }
                        p("hint") {
                            +lang.t(
                                "Studenții o văd pe pagina sălii, cu un link spre hartă.",
                                "Students see this on the room page, with a link to maps.",
                            )
                        }
                    }
                    div("form-actions") {
                        button { +lang.t("Salvează", "Save") }
                        a(href = "${dataset.base()}/rooms?view=buildings", classes = "btn secondary") {
                            +lang.t("Înapoi", "Back")
                        }
                    }
                }
                h2 {
                    +lang.t("Săli", "Rooms")
                    span("count") { +rooms.size.toString() }
                }
                tableCard { roomTable(dataset, rooms, lang) }
            }
        }
    }

    action("/semesters/{id}/buildings/{building}", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@action call.respond(HttpStatusCode.NotFound)
        val id = call.parameters["building"].orEmpty()
        val form = call.receiveParameters()
        val name = form["name"].orEmpty().trim()
        val list = "${dataset.base()}/rooms?view=buildings"
        if (id !in dataset.buildingsById ||
            name.isEmpty()
        ) {
            return@action call.respondRedirect(
                "$list&${err(lang.t("Numele corpului este obligatoriu.", "Building name is required."))}",
            )
        }
        save(
            services,
            dataset.copy(
                buildings = dataset.buildings.map {
                    if (it.id ==
                        id
                    ) {
                        it.copy(name = name, address = form["address"].orEmpty().trim().ifEmpty { null })
                    } else {
                        it
                    }
                },
            ),
        )
        services.audit.record(admin, AuditCategory.TIMETABLE, "a modificat corpul $id")
        call.respondRedirect("$list&${msg(lang.t("Corpul a fost salvat.", "Building saved."))}")
    }

    page("/semesters/{id}/rooms/{room}", services) { admin ->
        val lang = admin.lang
        val dataset = semesterOrNull(services) ?: return@page call.respond(HttpStatusCode.NotFound)
        val room =
            dataset.roomsById[call.parameters["room"].orEmpty()] ?: return@page call.respond(HttpStatusCode.NotFound)
        val activities = dataset.activities.filter { it.roomId == room.id }
        val office = dataset.professors.flatMap { p -> p.officeHours.filter { it.roomId == room.id }.map { p to it } }
        call.respondHtml {
            adminPage(
                lang.t("Sala ${room.code}", "Room ${room.code}"),
                admin,
                Section.ROOMS,
                context = {
                    a(href = "${dataset.base()}/rooms") { +lang.t("Săli", "Rooms") }
                    +" · ${dataset.buildingsById[room.buildingId]?.name ?: room.buildingId}"
                },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                p("hint") {
                    +lang.t(
                        "Golurile din săptămână sunt orele în care sala e liberă după orar.",
                        "Empty spaces in the week are hours when the room is free according to the timetable.",
                    )
                }
                val colours = subjectColours(dataset)
                val path = "${dataset.base()}/rooms/${room.id.encodeURLParameter()}"
                val back = linkTo(path, call.request.queryParameters, emptyMap())
                weekGrid(
                    activities.map { a ->
                        classEntry(
                            dataset,
                            colours,
                            a,
                            activityHref(dataset, a, back),
                            showRoom = false,
                            who = listOfNotNull(
                                audience(dataset, a, lang),
                                dataset.professorsById[a.professorId]?.displayName?.trim(),
                            ).joinToString(" · "),
                            lang = lang,
                        )
                    } + office.mapIndexed { i, (p, hour) -> officeEntry(dataset, p, hour, i, lang = lang) },
                    TeachingCalendar(dataset.semester),
                    path,
                    call.request.queryParameters,
                    lang = lang,
                )
            }
        }
    }
}

// ---- students ---------------------------------------------------------------------------

private fun Route.studentRoutes(services: Services) {
    page("/students", services, Access.STUDENTS) { admin ->
        val lang = admin.lang
        val dataset = services.datasets.current()?.dataset
        val query = call.parameters["q"].orEmpty()
        val (msg, err) = message()
        val paging = call.parameters.paging(services.accounts.count(query))
        val students = services.accounts.list(query, paging.offset, paging.size)
        val counts = services.accounts.counts()
        call.respondHtml {
            adminPage(
                lang.t("Studenți", "Students"),
                admin,
                Section.STUDENTS,
                context = {
                    +"${counts.total} ${plural(
                        counts.total,
                        "cont",
                        "conturi",
                        "account",
                        "accounts",
                        lang,
                    )}: ${counts.national} ${lang.t("în grupe", "in groups")}, ${counts.erasmus} Erasmus"
                },
            ) {
                notice(msg)
                notice(err, error = true)
                p("hint") {
                    +lang.t(
                        "Datele sunt cele scrise de studenți; nimic nu este verificat. " +
                            "O parolă nouă îi deconectează de pe toate telefoanele.",
                        "Details are self-reported by students; nothing is verified. " +
                            "Setting a new password signs them out on all phones.",
                    )
                }
                tableCard(
                    filters = {
                        form(action = "/admin/students", method = FormMethod.get, classes = "filters") {
                            searchInput(name = "q") {
                                value = query
                                val ph = lang.t("Caută după email sau nume", "Search by email or name")
                                placeholder = ph
                                attributes["aria-label"] = ph
                            }
                            button(classes = "secondary") { +lang.t("Caută", "Search") }
                        }
                    },
                    footer = { pager(paging, "/admin/students", call.request.queryParameters, lang) },
                ) {
                    if (students.isEmpty()) {
                        emptyState(
                            if (query.isBlank()) {
                                lang.t("Niciun cont de student", "No student accounts")
                            } else {
                                lang.t("Niciun student găsit", "No students found")
                            },
                            if (query.isBlank()) {
                                lang.t(
                                    "Conturile apar când studenții se înscriu în aplicație.",
                                    "Accounts appear when students sign up in the app.",
                                )
                            } else {
                                lang.t("Caută după altă adresă sau alt nume.", "Try another email or name.")
                            },
                        )
                    } else {
                        table {
                            thead {
                                tr {
                                    th { +lang.t("Student", "Student") }
                                    th { +lang.t("Telefon", "Phone") }
                                    th { +lang.t("Înscriere", "Enrollment") }
                                    th { +lang.t("Cont creat", "Created") }
                                    th { }
                                }
                            }
                            tbody {
                                students.forEach { s ->
                                    tr {
                                        td("student") {
                                            +s.profile.fullName.ifBlank { lang.t("(fără nume)", "(no name)") }
                                            div("hint") { +s.email }
                                        }
                                        td("tnum") { +s.profile.phone }
                                        td {
                                            +when (val e = s.profile.enrollment) {
                                                is Enrollment.National -> {
                                                    val half = e.halfGroupId?.let { dataset?.halfGroupsById?.get(it) }
                                                    val group = dataset?.groupsById?.get(e.groupId)
                                                    when {
                                                        half != null && group != null -> "${group.code}/${half.suffix}"
                                                        group != null -> group.code
                                                        else -> listOfNotNull(e.groupId, e.halfGroupId).last()
                                                    }
                                                }
                                                is Enrollment.Erasmus ->
                                                    "Erasmus, ${e.activityIds.size} " +
                                                        plural(
                                                            e.activityIds.size,
                                                            "clasă aleasă",
                                                            "clase alese",
                                                            "class picked",
                                                            "classes picked",
                                                            lang,
                                                        )
                                                null -> lang.t("nu a ales", "not set")
                                            }
                                        }
                                        td("tnum") {
                                            val local = s.createdAt.toLocalDateTime(FacultyTimeZone)
                                            +longDate(local.date, lang)
                                        }
                                        td("actions") {
                                            form(
                                                action = "/admin/students/${s.id}/password",
                                                method = FormMethod.post,
                                                classes = "inline-form",
                                            ) {
                                                passwordInput(name = "password") {
                                                    placeholder = lang.t("Parolă nouă", "New password")
                                                    minLength = "8"
                                                    required = true
                                                    attributes["autocomplete"] = "new-password"
                                                    attributes["aria-label"] = lang.t(
                                                        "Parolă nouă pentru ${s.email}",
                                                        "New password for ${s.email}",
                                                    )
                                                }
                                                button(classes = "secondary") { +lang.t("Schimbă", "Change") }
                                            }
                                            form(
                                                action = "/admin/students/${s.id}/delete",
                                                method = FormMethod.post,
                                                classes = "inline",
                                            ) {
                                                askFirst(
                                                    lang.t(
                                                        "Ștergi contul ${s.email}? Nu se poate anula.",
                                                        "Delete account ${s.email}? This cannot be undone.",
                                                    ),
                                                )
                                                button(classes = "danger") { +lang.t("Șterge", "Delete") }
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

    action("/students/{student}/password", services, Access.STUDENTS) { admin ->
        val lang = admin.lang
        val id = runCatching { UUID.fromString(call.parameters["student"]) }.getOrNull()
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val email = services.accounts.email(id) ?: return@action call.respond(HttpStatusCode.NotFound)
        val result = try {
            services.accounts.setPassword(id, call.receiveParameters()["password"].orEmpty())
            services.audit.record(admin, AuditCategory.STUDENTS, "a dat o parolă nouă contului $email")
            msg(
                lang.t(
                    "Parola a fost schimbată; studentul se conectează din nou cu ea.",
                    "Password changed; the student must sign in again with it.",
                ),
            )
        } catch (e: ApiProblem) {
            err(
                lang.t(
                    "Parola trebuie să aibă cel puțin 8 caractere.",
                    "Password must be at least 8 characters.",
                ),
            )
        }
        call.respondRedirect("/admin/students?$result")
    }

    action("/students/{student}/delete", services, Access.STUDENTS) { admin ->
        val lang = admin.lang
        val id = runCatching { UUID.fromString(call.parameters["student"]) }.getOrNull()
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val email = services.accounts.email(id) ?: return@action call.respond(HttpStatusCode.NotFound)
        services.audit.record(admin, AuditCategory.STUDENTS, "a șters contul de student $email")
        services.accounts.delete(id)
        call.respondRedirect("/admin/students?${msg(lang.t("Contul a fost șters.", "Account deleted."))}")
    }
}

private fun FlowContent.subjectFilters(
    dataset: Dataset,
    query: String,
    programme: String,
    year: Int?,
    lang: AdminLang = AdminLang.RO,
) {
    form(action = "${dataset.base()}/subjects", method = FormMethod.get, classes = "filters") {
        searchInput(name = "q") {
            value = query
            val ph = lang.t("Caută după nume sau cod", "Search by name or code")
            placeholder = ph
            attributes["aria-label"] = ph
        }
        select {
            name = "programme"
            attributes["aria-label"] = lang.t("Specializare", "Programme")
            option {
                value = ""
                +lang.t("Toate specializările", "All programmes")
            }
            dataset.programmes.forEach { p ->
                option {
                    value = p.id
                    selected = p.id == programme
                    +p.code
                }
            }
        }
        select {
            name = "year"
            attributes["aria-label"] = lang.t("An", "Year")
            option {
                value = ""
                +lang.t("Toți anii", "All years")
            }
            dataset.subjects.map { it.year }.distinct().sorted().forEach { y ->
                option {
                    value = y.toString()
                    selected = y == year
                    +"${lang.t("Anul", "Year")} $y"
                }
            }
        }
        button(classes = "secondary") { +lang.t("Filtrează", "Filter") }
    }
}

private fun FlowContent.subjectTable(dataset: Dataset, rows: List<Subject>, lang: AdminLang = AdminLang.RO) {
    val bySubject = dataset.activities.groupBy { it.subjectId }
    table {
        thead {
            tr {
                th { +lang.t("Materie", "Subject") }
                th { +lang.t("Specializare", "Programme") }
                th(classes = "num") { +lang.t("An", "Year") }
                th { +lang.t("Activități", "Activities") }
                th { +lang.t("Profesori", "Professors") }
                th(classes = "num") { +lang.t("Ore pe săptămână", "Hours per week") }
                th(classes = "num") { +lang.t("Fără profesor", "No professor") }
            }
        }
        tbody {
            rows.forEach { s ->
                val activities = bySubject[s.id].orEmpty()
                val teachers = activities.mapNotNull { it.professorId }.distinct()
                    .mapNotNull { dataset.professorsById[it]?.name }.sorted()
                tr {
                    td {
                        a(href = "${dataset.base()}/subjects/${s.id.encodeURLParameter()}") { +s.name.get(lang.code) }
                        div("hint") { +s.code }
                    }
                    td { +(dataset.programmes.firstOrNull { it.id == s.programmeId }?.code ?: s.programmeId) }
                    td("num") { +s.year.toString() }
                    td {
                        // "1 Curs · 4 Laborator", in the order of the activity types
                        +activities.groupingBy { it.type }.eachCount().entries.sortedBy { it.key.ordinal }
                            .joinToString(" · ") { (type, n) -> "$n ${typeName(type, lang)}" }
                            .ifEmpty { "-" }
                    }
                    td { shortList(teachers, lang) }
                    td("num") { +weeklyHours(activities, lang) }
                    td("num") {
                        val missing = activities.count { it.professorId == null }
                        if (missing > 0) span("tag") { +missing.toString() } else +"-"
                    }
                }
            }
        }
    }
}

private fun FlowContent.professorTable(dataset: Dataset, rows: List<Professor>, lang: AdminLang = AdminLang.RO) {
    val byProfessor = dataset.activities.groupBy { it.professorId }
    table {
        thead {
            tr {
                th { +lang.t("Profesor", "Professor") }
                th { +"Email" }
                th { +lang.t("Materii", "Subjects") }
                th(classes = "num") { +lang.t("Activități", "Activities") }
                th(classes = "num") { +lang.t("Ore pe săptămână", "Hours per week") }
                th { +lang.t("Birou", "Office") }
                th(classes = "num") { +lang.t("Consultații", "Office hours") }
            }
        }
        tbody {
            rows.forEach { p ->
                val activities = byProfessor[p.id].orEmpty()
                val subjects = activities.map { it.subjectId }.distinct()
                    .mapNotNull { dataset.subjectsById[it]?.name?.get(lang.code) }.sorted()
                tr {
                    td {
                        a(href = "${dataset.base()}/professors/${p.id.encodeURLParameter()}") { +p.name }
                        div("hint") { +p.title }
                    }
                    td { if (p.email != null) +p.email.orEmpty() else span("tag") { +lang.t("lipsește", "missing") } }
                    td { shortList(subjects, lang) }
                    td("num") { +activities.size.toString() }
                    td("num") { +weeklyHours(activities, lang) }
                    td { +(p.officeRoomId?.let { dataset.roomsById[it]?.code ?: it } ?: "-") }
                    td("num") { +p.officeHours.size.toString() }
                }
            }
        }
    }
}

/** "Microeconomie, seminar, Luni 10:00", for the log. */
internal fun activityLabel(dataset: Dataset, activity: Activity, lang: AdminLang = AdminLang.RO): String {
    val subject = dataset.subjectsById[activity.subjectId]?.name?.get(lang.code) ?: activity.subjectId
    val type = typeName(activity.type, lang).lowercase()
    val day = dayNames(lang).getOrNull(activity.slot.isoDay - 1)
    return listOfNotNull(subject, type, day?.let { "$it ${activity.slot.start}" }).joinToString(", ")
}

/** The first two names, then how many more. */
private fun FlowContent.shortList(names: List<String>, lang: AdminLang = AdminLang.RO) {
    if (names.isEmpty()) {
        span("hint") { +"-" }
        return
    }
    +names.take(2).joinToString(", ")
    if (names.size >
        2
    ) {
        span("hint") { +" ${lang.t("și încă", "and")} ${names.size - 2} ${lang.t("", "more")}".trimEnd() }
    }
}

private fun FlowContent.roomTabs(dataset: Dataset, path: String, buildings: Boolean, lang: AdminLang = AdminLang.RO) {
    nav("tabs") {
        attributes["aria-label"] = lang.t("Vizualizare", "View")
        a(href = path, classes = if (buildings) null else "active") {
            +lang.t("Săli", "Rooms")
            span("n") { +dataset.rooms.size.toString() }
        }
        a(href = "$path?view=buildings", classes = if (buildings) "active" else null) {
            +lang.t("Corpuri", "Buildings")
            span("n") { +dataset.buildings.size.toString() }
        }
    }
}

private fun FlowContent.roomTable(dataset: Dataset, rows: List<Room>, lang: AdminLang = AdminLang.RO) {
    val use = dataset.activities.groupBy { it.roomId }
    table {
        thead {
            tr {
                th { +lang.t("Sală", "Room") }
                th { +lang.t("Corp", "Building") }
                th(classes = "num") { +lang.t("Locuri", "Capacity") }
                th(classes = "num") { +lang.t("Activități", "Activities") }
                th(classes = "num") { +lang.t("Ore pe săptămână", "Hours per week") }
            }
        }
        tbody {
            rows.forEach { room ->
                val activities = use[room.id].orEmpty()
                tr {
                    td { a(href = "${dataset.base()}/rooms/${room.id.encodeURLParameter()}") { +room.code } }
                    td {
                        val building = dataset.buildingsById[room.buildingId]
                        +(building?.code ?: room.buildingId)
                        if (building != null && building.name != building.code) div("hint") { +building.name }
                    }
                    td("num") { +(room.capacity?.toString() ?: "-") }
                    td("num") { +activities.size.toString() }
                    td("num") { +weeklyHours(activities, lang) }
                }
            }
        }
    }
}

private fun FlowContent.buildingTable(dataset: Dataset, rows: List<Building>, lang: AdminLang = AdminLang.RO) {
    val rooms = dataset.rooms.groupingBy { it.buildingId }.eachCount()
    table {
        thead {
            tr {
                th { +lang.t("Corp", "Building") }
                th { +lang.t("Adresă", "Address") }
                th(classes = "num") { +lang.t("Săli", "Rooms") }
            }
        }
        tbody {
            rows.forEach { b ->
                tr {
                    td {
                        a(href = "${dataset.base()}/buildings/${b.id.encodeURLParameter()}") { +b.code }
                        if (b.name != b.code) div("hint") { +b.name }
                    }
                    td {
                        if (b.address !=
                            null
                        ) {
                            +b.address.orEmpty()
                        } else {
                            span("tag") { +lang.t("lipsește", "missing") }
                        }
                    }
                    td("num") {
                        a(href = "${dataset.base()}/rooms?building=${b.id.encodeURLParameter()}") {
                            +(rooms[b.id] ?: 0).toString()
                        }
                    }
                }
            }
        }
    }
}

/** Hours a room is taught in a week, counting an odd- or even-week class as half. */
private fun weeklyHours(activities: List<Activity>, lang: AdminLang = AdminLang.RO): String {
    val minutes = activities.sumOf { a ->
        val length = (a.slot.end.toSecondOfDay() - a.slot.start.toSecondOfDay()) / 60.0
        when (a.slot.weeks) {
            net.mehstudios.etimetable.model.WeekRule.Odd, net.mehstudios.etimetable.model.WeekRule.Even -> length / 2
            else -> length
        }
    }
    val hours = minutes / 60
    return if (hours % 1.0 ==
        0.0
    ) {
        hours.toInt().toString()
    } else {
        "%.1f".format(java.util.Locale.ROOT, hours).let { if (lang.isEn) it else it.replace('.', ',') }
    }
}
