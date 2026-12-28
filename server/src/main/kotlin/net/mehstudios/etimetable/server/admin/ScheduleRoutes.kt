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
import kotlinx.datetime.LocalTime
import kotlinx.html.*
import net.mehstudios.etimetable.model.Activity
import net.mehstudios.etimetable.model.Audience
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.schedule.TeachingCalendar
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.timetable.TimetableSheet

internal fun Route.scheduleRoutes(services: Services) {
    page("/schedule", services) { _ ->
        val id = services.datasets.current()?.semesterId ?: return@page call.respondRedirect("/admin/semesters")
        call.respondRedirect(
            linkTo("/admin/semesters/${id.encodeURLParameter()}/schedule", call.request.queryParameters, emptyMap()),
        )
    }
    page("/semesters/{id}/schedule", services) { admin ->
        val lang = admin.lang
        val id = call.parameters["id"].orEmpty()
        // Read the revision before the dataset, so a concurrent edit cannot be silently overwritten.
        val version = services.datasets.version(id) ?: return@page call.respond(HttpStatusCode.NotFound)
        val dataset = services.datasets.dataset(id) ?: return@page call.respond(HttpStatusCode.NotFound)
        if (call.parameters["view"] == "week") return@page scheduleWeek(admin, dataset)
        val q = TimetableSheet.fold(call.parameters["q"].orEmpty())
        val day = call.parameters["day"]?.toIntOrNull()
        val incomplete = call.parameters["incomplete"] == "on"
        val activities = dataset.activities.filter { a ->
            (day == null || a.slot.isoDay == day) &&
                (!incomplete || a.roomId == null || a.professorId == null) &&
                (q.isEmpty() || TimetableSheet.fold(searchText(dataset, a)).contains(q))
        }.sortedWith(compareBy({ it.slot.isoDay }, { it.slot.start }, { it.subjectId }))
        val paging = call.parameters.paging(activities.size, defaultSize = 25)
        val path = "/admin/semesters/${id.encodeURLParameter()}/schedule"
        call.respondHtml {
            adminPage(
                lang.t("Gestionare orar", "Manage schedule"),
                admin,
                Section.SCHEDULE,
                context = { +dataset.semester.name.get(lang.code) },
                actions = {
                    a(href = "/admin/semesters/${id.encodeURLParameter()}/activities/new", classes = "btn") {
                        +lang.t("Adaugă activitate", "Add activity")
                    }
                },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                scheduleTabs(path, week = false, lang = lang)
                tableCard(
                    filters = {
                        form(action = path, method = FormMethod.get, classes = "filters") {
                            searchInput(name = "q") {
                                value = call.parameters["q"].orEmpty()
                                placeholder = lang.t(
                                    "Materie, profesor, sală sau grupă",
                                    "Subject, professor, room or group",
                                )
                                attributes["aria-label"] = lang.t("Caută activități", "Search activities")
                            }
                            select {
                                name = "day"
                                attributes["aria-label"] = lang.t("Ziua", "Day")
                                option {
                                    value = ""
                                    +lang.t("Toate zilele", "All days")
                                }
                                dayNames(lang).forEachIndexed { index, label ->
                                    option {
                                        value = (index + 1).toString()
                                        selected = day == index + 1
                                        +label
                                    }
                                }
                            }
                            label("check") {
                                checkBoxInput(name = "incomplete") { checked = incomplete }
                                +lang.t("Fără sală sau profesor", "Missing room or professor")
                            }
                            button(classes = "secondary") { +lang.t("Filtrează", "Filter") }
                        }
                    },
                    footer = { pager(paging, path, call.request.queryParameters, lang) },
                ) {
                    if (activities.isEmpty()) {
                        emptyState(
                            lang.t("Nicio activitate", "No activities"),
                            if (dataset.activities.isEmpty()) {
                                lang.t(
                                    "Importă orarul sau adaugă o activitate.",
                                    "Import the timetable or add an activity.",
                                )
                            } else {
                                lang.t("Schimbă căutarea sau filtrele.", "Change your search or filters.")
                            },
                        )
                    } else {
                        table {
                            thead {
                                tr {
                                    th {
                                        checkBoxInput {
                                            attributes["data-select-all"] = "activity"
                                            attributes["aria-label"] = lang.t(
                                                "Selectează toate rândurile de pe pagină",
                                                "Select all rows on this page",
                                            )
                                            attributes["hidden"] = "hidden"
                                        }
                                    }
                                    listOf(
                                        lang.t("Activitate", "Activity"),
                                        lang.t("Când", "When"),
                                        lang.t("Profesor / sală", "Professor / room"),
                                        lang.t("Grupe", "Groups"),
                                    ).forEach { th { +it } }
                                }
                            }
                            tbody {
                                paging.slice(activities).forEach { a ->
                                    val subjectName =
                                        dataset.subjectsById[a.subjectId]?.name?.get(lang.code) ?: a.subjectId
                                    tr {
                                        td {
                                            checkBoxInput(name = "activity") {
                                                value = a.id
                                                attributes["form"] = "schedule-bulk"
                                                attributes["aria-label"] = lang.t(
                                                    "Selectează $subjectName, ${dayName(
                                                        a.slot.isoDay,
                                                        lang,
                                                    )} ${a.slot.start}",
                                                    "Select $subjectName, ${dayName(
                                                        a.slot.isoDay,
                                                        lang,
                                                    )} ${a.slot.start}",
                                                )
                                            }
                                        }
                                        td {
                                            a(
                                                href =
                                                "/admin/semesters/${id.encodeURLParameter()}/activities/" +
                                                    a.id.encodeURLParameter(),
                                            ) {
                                                +subjectName
                                            }
                                            div("hint") { +typeName(a.type, lang) }
                                        }
                                        td("tnum") {
                                            style = "white-space: nowrap"
                                            +"${dayName(a.slot.isoDay, lang)} ${a.slot.start} - ${a.slot.end}"
                                            div("hint") { +weeksInputText(a.slot.weeks, lang) }
                                        }
                                        td {
                                            +(
                                                dataset.professorsById[a.professorId]?.displayName
                                                    ?: lang.t("Fără profesor", "No professor")
                                                )
                                            div("hint") {
                                                +(
                                                    dataset.roomsById[a.roomId]?.code
                                                        ?: lang.t("Fără sală", "No room")
                                                    )
                                            }
                                        }
                                        td { +audience(dataset, a, lang) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (activities.isNotEmpty()) {
                    // the address keeps the filters, so they are still set after the change
                    val here = linkTo(path, call.request.queryParameters, emptyMap())
                    form(action = here, method = FormMethod.post) {
                        this.id = "schedule-bulk"
                        hiddenInput(name = "version") { value = version.toString() }
                        p("hint") {
                            +lang.t(
                                "Bifează rândurile de modificat, apoi alege ce se schimbă și verifică previzualizarea.",
                                "Select rows to edit, pick what to change below, then check the preview.",
                            )
                        }
                        div("card") {
                            h2 { +lang.t("Modifică selecția", "Edit selected") }
                            div("field") {
                                label {
                                    htmlFor = "bulk-room"
                                    +lang.t("Sala", "Room")
                                }
                                select {
                                    this.id = "bulk-room"
                                    name = "room"
                                    option {
                                        value = ""
                                        +lang.t("Păstrează", "Keep")
                                    }
                                    option {
                                        value =
                                            "none"
                                        +lang.t("Fără sală", "No room")
                                    }
                                    dataset.rooms.forEach {
                                        option {
                                            value = it.id
                                            +it.code
                                        }
                                    }
                                }
                            }
                            div("field") {
                                label {
                                    htmlFor = "bulk-professor"
                                    +lang.t("Profesor", "Professor")
                                }
                                select {
                                    this.id = "bulk-professor"
                                    name = "professor"
                                    option {
                                        value = ""
                                        +lang.t("Păstrează", "Keep")
                                    }
                                    option {
                                        value =
                                            "none"
                                        +lang.t("Fără profesor", "No professor")
                                    }
                                    dataset.professors.forEach {
                                        option {
                                            value = it.id
                                            +it.displayName
                                        }
                                    }
                                }
                            }
                            div("field") {
                                label {
                                    htmlFor = "bulk-shift"
                                    +lang.t("Mută ora (în minute)", "Shift time (minutes)")
                                }
                                numberInput(name = "shift") {
                                    this.id = "bulk-shift"
                                    value =
                                        "0"
                                    min = "-720"
                                    max = "720"
                                }
                                p("hint") {
                                    +lang.t(
                                        "De exemplu 60 pentru o oră mai târziu sau -30 pentru 30 de minute " +
                                            "mai devreme. Lasă 0 dacă nu schimbi ora.",
                                        "For example 60 for one hour later, or -30 for 30 minutes " +
                                            "earlier. Leave 0 to keep times unchanged.",
                                    )
                                }
                            }
                            div("form-actions") {
                                button { +lang.t("Previzualizează modificările", "Preview changes") }
                                span("hint") {
                                    attributes["data-selected-count"] = ""
                                    attributes["aria-live"] = "polite"
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    action("/semesters/{id}/schedule", services) { admin ->
        val lang = admin.lang
        val id = call.parameters["id"].orEmpty()
        val dataset = services.datasets.dataset(id) ?: return@action call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val back =
            linkTo("/admin/semesters/${id.encodeURLParameter()}/schedule", call.request.queryParameters, emptyMap())
        try {
            val version = requireNotNull(form["version"]?.toLongOrNull()) {
                lang.t("Lipsește versiunea orarului.", "Timetable version is missing.")
            }
            check(services.datasets.version(id) == version) {
                lang.t(
                    "Orarul a fost modificat. Reîncarcă pagina.",
                    "The timetable changed meanwhile. Reload the page.",
                )
            }
            val next = applyScheduleChange(dataset, form, lang)
            if (form["confirm"] == "yes") {
                services.datasets.replace(next, makeCurrent = false, expectedVersion = version)
                val changed = form.getAll("activity").orEmpty().size
                services.audit.record(
                    admin,
                    AuditCategory.TIMETABLE,
                    "a modificat $changed ${plural(changed, "activitate", "activități")} din Gestionare orar",
                )
                val saved = lang.t("Modificările au fost salvate.", "Changes saved.").encodeURLParameter()
                return@action call.respondRedirect(withParam(back, "msg=$saved"))
            }
            val selected = form.getAll("activity").orEmpty().toSet()
            val warnings = newClashes(dataset, next, selected, lang)
            call.respondHtml {
                adminPage(lang.t("Verifică modificările", "Review changes"), admin, Section.SCHEDULE) {
                    p {
                        +if (lang.isEn) {
                            "${activityCount(selected.size, lang)} will be updated. Groups and weeks stay unchanged."
                        } else {
                            val verb = if (selected.size == 1) "va fi modificată" else "vor fi modificate"
                            "${activityCount(selected.size, lang)} $verb. Grupele și săptămânile rămân aceleași."
                        }
                    }
                    tableCard {
                        table("diff") {
                            thead {
                                tr {
                                    th { +lang.t("Activitate", "Activity") }
                                    th { +lang.t("Grupe", "Groups") }
                                    th { +lang.t("Zi și oră", "Day & time") }
                                    th { +lang.t("Sală", "Room") }
                                    th { +lang.t("Profesor", "Professor") }
                                }
                            }
                            tbody {
                                next.activities.filter { it.id in selected }.forEach { after ->
                                    val before = dataset.activitiesById.getValue(after.id)
                                    val oldTime =
                                        "${dayName(before.slot.isoDay, lang)} ${before.slot.start} - ${before.slot.end}"
                                    val newTime =
                                        "${dayName(after.slot.isoDay, lang)} ${after.slot.start} - ${after.slot.end}"
                                    val noRoom = lang.t("fără sală", "no room")
                                    val noProf = lang.t("fără profesor", "no professor")
                                    val oldRoom = dataset.roomsById[before.roomId]?.code ?: noRoom
                                    val newRoom = dataset.roomsById[after.roomId]?.code ?: noRoom
                                    val oldProf =
                                        dataset.professorsById[before.professorId]?.displayName ?: noProf
                                    val newProf =
                                        dataset.professorsById[after.professorId]?.displayName ?: noProf
                                    tr {
                                        td {
                                            +(
                                                dataset.subjectsById[after.subjectId]?.name?.get(lang.code)
                                                    ?: after.subjectId
                                                )
                                            div("hint") { +typeName(after.type, lang) }
                                        }
                                        td { +audience(dataset, after, lang) }
                                        td("tnum") { diffCell(oldTime, newTime) }
                                        td { diffCell(oldRoom, newRoom) }
                                        td { diffCell(oldProf, newProf) }
                                    }
                                }
                            }
                        }
                    }
                    warnings.take(50).forEach { p("notice error") { +it } }
                    if (warnings.size > 50) {
                        p {
                            +lang.t(
                                "${warnings.size} suprapuneri noi; sunt afișate primele 50.",
                                "${warnings.size} new overlaps; showing first 50.",
                            )
                        }
                    }
                    if (warnings.isNotEmpty()) {
                        p {
                            +lang.t(
                                "Confirmă numai dacă aceste suprapuneri sunt intenționate.",
                                "Confirm only if these overlaps are intentional.",
                            )
                        }
                    }
                    form(method = FormMethod.post) {
                        form.entries().forEach { (key, values) ->
                            values.forEach { v ->
                                hiddenInput(name = key) {
                                    value =
                                        v
                                }
                            }
                        }
                        hiddenInput(name = "confirm") { value = "yes" }
                        button { +lang.t("Confirmă și salvează", "Confirm and save") }
                        +" "
                        a(href = back, classes = "btn secondary") { +lang.t("Renunță", "Cancel") }
                    }
                }
            }
        } catch (e: IllegalArgumentException) {
            call.respondRedirect(withParam(back, "err=${e.message.orEmpty().encodeURLParameter()}"))
        } catch (e: IllegalStateException) {
            call.respondRedirect(withParam(back, "err=${e.message.orEmpty().encodeURLParameter()}"))
        }
    }
}

/** What the classes in [changed] clash with in [after] and did not in [before], one line for each pair. */
internal fun newClashes(before: Dataset, after: Dataset, changed: Set<String>, lang: AdminLang): List<String> {
    val calendar = TeachingCalendar(after.semester)
    val seen = mutableSetOf<Set<String>>()
    return changed.flatMap { id ->
        val old = clashesOf(before, calendar, before.activitiesById.getValue(id), lang)
            .associate { (other, shared) -> other.id to shared }
        val activity = after.activitiesById.getValue(id)
        clashesOf(after, calendar, activity, lang)
            .filter { (other, shared) -> old[other.id] != shared && seen.add(setOf(id, other.id)) }
            .map { (other, shared) ->
                val names = listOf(activity, other).map { activityLabel(after, it, lang) }
                lang.t(
                    "${names[0]} se suprapune cu ${names[1]} ($shared)",
                    "${names[0]} overlaps with ${names[1]} ($shared)",
                )
            }
    }
}

internal fun applyScheduleChange(dataset: Dataset, form: Parameters, lang: AdminLang = AdminLang.RO): Dataset {
    val ids = form.getAll("activity").orEmpty().toSet()
    require(ids.isNotEmpty() && ids.size <= 200) {
        lang.t("Selectează între 1 și 200 de activități.", "Select between 1 and 200 activities.")
    }
    require(ids.all { it in dataset.activitiesById }) {
        lang.t("Selecția conține o activitate necunoscută.", "Selection contains an unknown activity.")
    }
    val room = form["room"].orEmpty()
    val professor = form["professor"].orEmpty()
    require(room in setOf("", "none") || room in dataset.roomsById) { lang.t("Sala nu există.", "Room not found.") }
    require(professor in setOf("", "none") || professor in dataset.professorsById) {
        lang.t("Profesorul nu există.", "Professor not found.")
    }
    val shift = requireNotNull(form["shift"]?.toIntOrNull()) {
        lang.t("Deplasarea trebuie să fie un număr.", "Time shift must be a number.")
    }
    require(shift in -720..720 && (shift != 0 || room.isNotEmpty() || professor.isNotEmpty())) {
        lang.t("Alege o modificare validă.", "Choose a valid change.")
    }
    fun shifted(time: LocalTime): LocalTime {
        val seconds = time.toSecondOfDay() + shift * 60
        require(seconds in 0..86399) {
            lang.t("O activitate ar trece în altă zi.", "An activity would cross into another day.")
        }
        return LocalTime.fromSecondOfDay(seconds)
    }
    return dataset.copy(
        activities = dataset.activities.map { a ->
            if (a.id !in ids) {
                a
            } else {
                a.copy(
                    roomId = if (room.isEmpty()) a.roomId else room.takeUnless { it == "none" },
                    professorId = if (professor.isEmpty()) a.professorId else professor.takeUnless { it == "none" },
                    slot = a.slot.copy(start = shifted(a.slot.start), end = shifted(a.slot.end)),
                )
            }
        },
    )
}

private fun FlowContent.diffCell(before: String, after: String) {
    if (before == after) {
        +after
    } else {
        s { +before }
        +" "
        mark { +after }
    }
}

private fun activityCount(n: Int, lang: AdminLang) =
    "$n ${plural(n, "activitate", "activități", "activity", "activities", lang)}"

internal fun formatAudience(
    dataset: Dataset,
    audience: Audience,
    separator: String = ", ",
    lang: AdminLang = AdminLang.RO,
): String {
    val seriesCounts = dataset.series.groupingBy { it.name }.eachCount()
    val seriesLabels = audience.seriesIds.map { id ->
        val s = dataset.series.firstOrNull { it.id == id }
        val seriesWord = lang.t("Seria", "Series")
        val yearWord = lang.t("an", "year")
        if (s == null) {
            "$seriesWord $id"
        } else if ((seriesCounts[s.name] ?: 0) > 1) {
            val prog = dataset.programmes.firstOrNull { it.id == s.programmeId }?.code ?: s.programmeId
            "$prog $yearWord ${s.year}, $seriesWord ${s.name}"
        } else {
            "$seriesWord ${s.name}"
        }
    }
    val groupLabels = audience.groupIds.map { dataset.groupsById[it]?.code ?: it }
    val halfLabels = audience.halfGroupIds.map { id ->
        val half = dataset.halfGroupsById[id]
        val group = half?.let { dataset.groupsById[it.groupId] }
        if (half != null && group != null) "${group.code}/${half.suffix}" else id
    }
    return (seriesLabels + groupLabels + halfLabels).joinToString(separator)
}

internal fun audience(dataset: Dataset, a: Activity, lang: AdminLang = AdminLang.RO): String =
    formatAudience(dataset, a.audience, " ", lang)

private fun searchText(dataset: Dataset, a: Activity) = listOfNotNull(
    dataset.subjectsById[a.subjectId]?.name?.ro,
    dataset.subjectsById[a.subjectId]?.name?.en,
    dataset.professorsById[a.professorId]?.displayName,
    dataset.roomsById[a.roomId]?.code,
    audience(dataset, a),
    dataset.groups.filter { it.seriesId in a.audience.seriesIds }.joinToString(" ") { it.code },
).joinToString(" ")
