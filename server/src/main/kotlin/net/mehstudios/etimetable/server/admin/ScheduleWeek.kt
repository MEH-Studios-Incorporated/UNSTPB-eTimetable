// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.RoutingContext
import kotlinx.datetime.LocalTime
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.SELECT
import kotlinx.html.a
import kotlinx.html.aside
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.noScript
import kotlinx.html.optGroup
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.style
import kotlinx.html.ul
import net.mehstudios.etimetable.model.Activity
import net.mehstudios.etimetable.model.Audience
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Enrollment
import net.mehstudios.etimetable.model.WeeklySlot
import net.mehstudios.etimetable.schedule.TeachingCalendar
import net.mehstudios.etimetable.schedule.baseActivities
import net.mehstudios.etimetable.schedule.overlaps
import net.mehstudios.etimetable.server.timetable.TimetableSheet

/** Whose week the view shows: a group or half-group, a room or a professor, from the query. */
internal sealed interface WeekSelection {
    val title: String

    data class OfGroup(val groupId: String, val halfGroupId: String?, override val title: String) : WeekSelection
    data class OfRoom(val roomId: String, override val title: String) : WeekSelection
    data class OfProfessor(val professorId: String, override val title: String) : WeekSelection

    companion object {
        /** `group` (a group or half-group id), `room` or `professor`; the first group when none is given. */
        fun of(dataset: Dataset, query: Parameters, lang: AdminLang = AdminLang.RO): WeekSelection? {
            val key = query["group"].orEmpty()
            dataset.halfGroupsById[key]?.let { half ->
                val group = dataset.groupsById[half.groupId] ?: return@let null
                return OfGroup(group.id, half.id, "${lang.t("Semigrupa", "Half-group")} ${group.code}/${half.suffix}")
            }
            dataset.groupsById[key]?.let { return OfGroup(it.id, null, "${lang.t("Grupa", "Group")} ${it.code}") }
            dataset.roomsById[query["room"].orEmpty()]?.let {
                return OfRoom(it.id, "${lang.t("Sala", "Room")} ${it.code}")
            }
            dataset.professorsById[query["professor"].orEmpty()]?.let {
                return OfProfessor(it.id, it.displayName.trim())
            }
            return dataset.groups.minByOrNull { it.code }?.let {
                OfGroup(it.id, null, "${lang.t("Grupa", "Group")} ${it.code}")
            }
        }
    }
}

/** The blocks of [selection]'s week; each class links to [href]. */
internal fun weekEntries(
    dataset: Dataset,
    selection: WeekSelection,
    lang: AdminLang = AdminLang.RO,
    href: (Activity) -> String,
): List<GridEntry> {
    val colours = subjectColours(dataset)
    val calendar = TeachingCalendar(dataset.semester)
    fun professor(a: Activity) = dataset.professorsById[a.professorId]?.displayName?.trim()
    val entries = when (selection) {
        is WeekSelection.OfGroup -> {
            val group = dataset.groupsById.getValue(selection.groupId)
            baseActivities(dataset, Enrollment.National(group.id, selection.halfGroupId)).map { a ->
                classEntry(dataset, colours, a, href(a), halvesOf(dataset, group, a), who = professor(a), lang = lang)
            }
        }
        is WeekSelection.OfRoom ->
            dataset.activities.filter { it.roomId == selection.roomId }.map { a ->
                val who = listOfNotNull(audience(dataset, a, lang), professor(a)).joinToString(" · ")
                classEntry(dataset, colours, a, href(a), showRoom = false, who = who, lang = lang)
            } + dataset.professors.flatMap { p ->
                p.officeHours.withIndex().filter { it.value.roomId == selection.roomId }
                    .map { (i, hour) -> officeEntry(dataset, p, hour, i, lang = lang) }
            }
        is WeekSelection.OfProfessor -> {
            val professor = dataset.professorsById.getValue(selection.professorId)
            dataset.activities.filter { it.professorId == professor.id }.map { a ->
                classEntry(dataset, colours, a, href(a), who = audience(dataset, a, lang), lang = lang)
            } + professor.officeHours.mapIndexed { i, hour ->
                officeEntry(dataset, professor, hour, i, lang.t("Consultații", "Office hours"), lang = lang)
            }
        }
    }
    return entries.map { e ->
        val activity = dataset.activitiesById[e.id] ?: return@map e
        e.copy(clash = clashesOf(dataset, calendar, activity, lang).isNotEmpty())
    }
}

/**
 * The other activities that meet at the same time as [activity] in at least one week and
 * share its room, its professor or some of its students, each with what they share.
 */
internal fun clashesOf(
    dataset: Dataset,
    calendar: TeachingCalendar,
    activity: Activity,
    lang: AdminLang = AdminLang.RO,
): List<Pair<Activity, String>> {
    val students = students(dataset, activity.audience)
    return dataset.activities.filter { it.id != activity.id && calendar.overlaps(it.slot, activity.slot) }
        .mapNotNull { other ->
            val shared = listOfNotNull(
                lang.t("aceeași sală", "same room").takeIf {
                    activity.roomId != null && other.roomId == activity.roomId
                },
                lang.t("același profesor", "same professor").takeIf {
                    activity.professorId != null && other.professorId == activity.professorId
                },
                lang.t("aceleași grupe", "same groups").takeIf {
                    students(dataset, other.audience).any { it in students }
                },
            )
            if (shared.isEmpty()) null else other to shared.joinToString(", ")
        }
}

/** An audience as the smallest units it covers: half-groups, or whole groups that have no halves. */
private fun students(dataset: Dataset, audience: Audience): Set<String> {
    val groups = dataset.groups.filter { it.seriesId in audience.seriesIds || it.id in audience.groupIds }
    val halves = dataset.halfGroups.groupBy { it.groupId }
    return groups.flatMapTo(mutableSetOf()) { g -> halves[g.id]?.map { it.id } ?: listOf(g.id) } + audience.halfGroupIds
}

/** "Tabel" and "Săptămână", the two views of Gestionare orar. */
internal fun FlowContent.scheduleTabs(path: String, week: Boolean, lang: AdminLang = AdminLang.RO) {
    div("tabs") {
        style = "margin-bottom: 16px"
        a(href = path, classes = if (week) null else "active") {
            if (!week) attributes["aria-current"] = "page"
            +lang.t("Tabel", "Table")
        }
        a(href = "$path?view=week", classes = if (week) "active" else null) {
            if (week) attributes["aria-current"] = "page"
            +lang.t("Săptămână", "Week")
        }
    }
}

/** Gestionare orar as a week: pick whose, click a class to edit it in the panel beside the grid. */
internal suspend fun RoutingContext.scheduleWeek(admin: Admin, dataset: Dataset) {
    val lang = admin.lang
    val query = call.request.queryParameters
    val base = "/admin/semesters/${dataset.semester.id.encodeURLParameter()}"
    val path = "$base/schedule"
    val selection = WeekSelection.of(dataset, query, lang)
    val selected = query["activity"]?.let { dataset.activitiesById[it] }
    // "new=3-10:00": the empty hour clicked on the grid, Wednesday at 10:00
    val newAt = query["new"]?.let { text ->
        val day = text.substringBefore('-').toIntOrNull()?.takeIf { it in 1..7 }
        val time = runCatching { LocalTime.parse(text.substringAfter('-')) }.getOrNull()
        if (day != null && time != null) day to time else null
    }
    val calendar = TeachingCalendar(dataset.semester)
    val current = when (selection) {
        is WeekSelection.OfGroup -> mapOf("group" to (selection.halfGroupId ?: selection.groupId))
        is WeekSelection.OfRoom -> mapOf("room" to selection.roomId)
        is WeekSelection.OfProfessor -> mapOf("professor" to selection.professorId)
        null -> emptyMap()
    }
    // links and the panel's return address carry the selection even when it was the default
    val viewQuery = Parameters.build {
        append("view", "week")
        current.forEach { (k, v) -> append(k, v) }
        query[WeekFilter.PARAM]?.let { append(WeekFilter.PARAM, it) }
    }
    val entries = selection?.let { s ->
        weekEntries(dataset, s, lang) { linkTo(path, viewQuery, mapOf("activity" to it.id)) }
    }
        .orEmpty()
    val classes = entries.filter { it.colour != null }
    val roomless = classes.count { it.roomless }
    val clashing = classes.count { it.clash }
    call.respondHtml {
        adminPage(
            lang.t("Gestionare orar", "Manage schedule"),
            admin,
            Section.SCHEDULE,
            context = {
                +listOfNotNull(
                    selection?.title,
                    dataset.semester.name.get(lang.code),
                    "${classes.size} ${plural(
                        classes.size,
                        "activitate",
                        "activități",
                        "activity",
                        "activities",
                        lang,
                    )}" +
                        (if (roomless > 0) ", $roomless ${lang.t("fără sală", "without room")}" else "") +
                        (if (clashing > 0) ", $clashing ${lang.t("cu suprapuneri", "with overlaps")}" else ""),
                ).joinToString(" · ")
            },
            actions = {
                val prefill = when (selection) {
                    is WeekSelection.OfGroup ->
                        "group" to (selection.halfGroupId ?: dataset.groupsById.getValue(selection.groupId).code)
                    is WeekSelection.OfRoom -> "room" to dataset.roomsById.getValue(selection.roomId).code
                    is WeekSelection.OfProfessor -> "professor" to selection.professorId
                    null -> null
                }
                val back = linkTo(path, viewQuery, emptyMap())
                a(
                    href = "$base/activities/new?" + listOfNotNull(prefill, "back" to back)
                        .joinToString("&") { (k, v) -> "$k=${v.encodeURLParameter()}" },
                    classes = "btn",
                ) { +lang.t("Adaugă activitate", "Add activity") }
            },
        ) {
            notice(query["msg"])
            notice(query["err"], error = true)
            scheduleTabs(path, week = true, lang = lang)
            if (selection == null) {
                emptyState(
                    lang.t("Nicio grupă", "No groups"),
                    lang.t(
                        "Importă orarul semestrului ca să apară grupele, sălile și profesorii.",
                        "Import the semester timetable so groups, rooms and professors appear.",
                    ),
                )
                return@adminPage
            }
            val newCells = NewCells(newAt?.takeIf { selected == null }) { day, time ->
                linkTo(path, viewQuery, mapOf("new" to "$day-$time"))
            }
            div("wg-layout") {
                weekGrid(entries, calendar, path, viewQuery, selected?.id, newCells, lang) {
                    pickers(dataset, path, viewQuery, current, lang)
                }
                if (selected == null && newAt != null) {
                    newPanel(
                        dataset,
                        calendar,
                        selection,
                        newAt,
                        back = linkTo(path, viewQuery, emptyMap()),
                        lang = lang,
                    )
                }
                if (selected != null) {
                    panel(
                        dataset,
                        calendar,
                        selected,
                        back = linkTo(path, viewQuery, mapOf("activity" to selected.id)),
                        close = linkTo(path, viewQuery, emptyMap()),
                        lang = lang,
                    )
                }
            }
        }
    }
}

/** Three small forms, one per kind, so picking one replaces the others. */
private fun FlowContent.pickers(
    dataset: Dataset,
    path: String,
    query: Parameters,
    current: Map<String, String>,
    lang: AdminLang,
) {
    picker(path, query, "group", lang.t("Grupă", "Group"), current["group"], lang) {
        dataset.series.forEach { series ->
            val programme = dataset.programmes.firstOrNull { it.id == series.programmeId }?.code
            optGroup(
                listOfNotNull(
                    programme,
                    lang.t("anul ${series.year}", "year ${series.year}"),
                    lang.t("seria ${series.name}", "series ${series.name}"),
                ).joinToString(", "),
            ) {
                dataset.groups.filter { it.seriesId == series.id }.sortedBy { it.code }.forEach { g ->
                    option {
                        value = g.id
                        selected = g.id == current["group"]
                        +g.code
                    }
                    dataset.halfGroups.filter { it.groupId == g.id }.sortedBy { it.suffix }.forEach { h ->
                        option {
                            value = h.id
                            selected = h.id == current["group"]
                            +"${g.code}/${h.suffix}"
                        }
                    }
                }
            }
        }
    }
    picker(path, query, "room", lang.t("Sală", "Room"), current["room"], lang) {
        dataset.rooms.sortedBy { it.code }.forEach { r ->
            option {
                value = r.id
                selected = r.id == current["room"]
                +r.code
            }
        }
    }
    picker(path, query, "professor", lang.t("Profesor", "Professor"), current["professor"], lang) {
        dataset.professors.sortedBy { TimetableSheet.fold(it.name) }.forEach { p ->
            option {
                value = p.id
                selected = p.id == current["professor"]
                +p.displayName.trim()
            }
        }
    }
}

private fun FlowContent.picker(
    path: String,
    query: Parameters,
    field: String,
    text: String,
    current: String?,
    lang: AdminLang,
    options: SELECT.() -> Unit,
) {
    form(action = path, method = FormMethod.get, classes = "wg-pick") {
        hiddenInput(name = "view") { value = "week" }
        query[WeekFilter.PARAM]?.let { hiddenInput(name = WeekFilter.PARAM) { value = it } }
        label {
            htmlFor = "wg-$field"
            +text
        }
        select {
            id = "wg-$field"
            name = field
            attributes["data-autosubmit"] = ""
            option {
                value = ""
                selected = current == null
                +lang.t("Alege", "Choose")
            }
            options()
        }
        noScript { button(classes = "secondary small") { +lang.t("Arată", "Show") } }
    }
}

/**
 * A new class at the clicked hour: the activity form with the day, the two usual hours and
 * whose week it is filled in, and what is already busy then so a free room and professor
 * can be picked before saving. Saving still checks every clash.
 */
private fun FlowContent.newPanel(
    dataset: Dataset,
    calendar: TeachingCalendar,
    selection: WeekSelection,
    at: Pair<Int, LocalTime>,
    back: String,
    lang: AdminLang,
) {
    val (day, start) = at
    val end = LocalTime.fromSecondOfDay(minOf(start.toSecondOfDay() + 2 * 3600, 23 * 3600 + 59 * 60))
    val slot = WeeklySlot(day, start, end)
    val busy = dataset.activities.filter { calendar.overlaps(it.slot, slot) }
    val rooms = busy.mapNotNull { dataset.roomsById[it.roomId]?.code }.distinct().sorted()
    val professors = busy.mapNotNull { dataset.professorsById[it.professorId]?.displayName?.trim() }.distinct().sorted()
    val prefill = Parameters.build {
        append("day", day.toString())
        append("start", start.toString())
        append("end", end.toString())
        when (selection) {
            is WeekSelection.OfGroup ->
                append("group", selection.halfGroupId ?: dataset.groupsById.getValue(selection.groupId).code)
            is WeekSelection.OfRoom -> append("room", dataset.roomsById.getValue(selection.roomId).code)
            is WeekSelection.OfProfessor -> append("professor", selection.professorId)
        }
    }
    aside("wg-panel") {
        attributes["aria-label"] = lang.t("Activitate nouă", "New activity")
        div("head") {
            span("bar")
            h2 { +lang.t("Activitate nouă", "New activity") }
            a(href = back, classes = "btn secondary small") {
                attributes["aria-label"] = lang.t("Închide panoul", "Close panel")
                +lang.t("Închide", "Close")
            }
        }
        div("body") {
            p("hint tnum") { +"${dayName(day, lang)} $start - $end, ${selection.title}" }
            div(if (busy.isEmpty()) "wg-check" else "wg-check bad") {
                span("dot")
                div {
                    if (busy.isEmpty()) {
                        +lang.t(
                            "Nicio activitate în facultate la această oră.",
                            "No activity in the faculty at this hour.",
                        )
                    } else {
                        +lang.t(
                            "Ocupate la această oră, în cel puțin o săptămână:",
                            "Busy at this hour in at least one week:",
                        )
                        ul {
                            li {
                                +"${lang.t("Săli", "Rooms")}: ${rooms.joinToString().ifEmpty {
                                    lang.t("niciuna", "none")
                                }}"
                            }
                            li {
                                +"${lang.t("Profesori", "Professors")}: ${professors.joinToString().ifEmpty {
                                    lang.t("niciunul", "none")
                                }}"
                            }
                        }
                    }
                }
            }
            activityForm(dataset, null, prefill, back, cancel = back, lang = lang)
        }
    }
}

/** The selected class: what it is, what it clashes with, and the activity form. */
private fun FlowContent.panel(
    dataset: Dataset,
    calendar: TeachingCalendar,
    activity: Activity,
    back: String,
    close: String,
    lang: AdminLang,
) {
    aside("wg-panel") {
        attributes["aria-label"] = lang.t("Editează activitatea", "Edit activity")
        subjectColours(dataset)[activity.subjectId]?.let { style = "--sc: $it" }
        div("head") {
            span("bar")
            h2 { +lang.t("Editează activitatea", "Edit activity") }
            a(href = close, classes = "btn secondary small") {
                attributes["aria-label"] = lang.t("Închide panoul", "Close panel")
                +lang.t("Închide", "Close")
            }
        }
        div("body") {
            p { strong { +(dataset.subjectsById[activity.subjectId]?.name?.get(lang.code) ?: activity.subjectId) } }
            p("hint tnum") {
                +listOfNotNull(
                    typeName(activity.type, lang),
                    "${dayName(activity.slot.isoDay, lang)} ${activity.slot.start} - ${activity.slot.end}",
                    weeksLabel(activity.slot.weeks, lang),
                ).joinToString(" · ")
            }
            p("hint") {
                +listOfNotNull(
                    dataset.roomsById[activity.roomId]?.code?.let { "${lang.t("Sala", "Room")} $it" }
                        ?: lang.t("Fără sală", "No room"),
                    dataset.professorsById[activity.professorId]?.displayName?.trim()
                        ?: lang.t("Fără profesor", "No professor"),
                    audience(dataset, activity, lang).ifEmpty { null },
                ).joinToString(" · ")
            }
            val clashes = clashesOf(dataset, calendar, activity, lang)
            val missing = listOfNotNull(
                lang.t("Nu are sală.", "Missing room.").takeIf { activity.roomId == null },
                lang.t("Nu are profesor.", "Missing professor.").takeIf { activity.professorId == null },
            )
            div(if (clashes.isEmpty() && missing.isEmpty()) "wg-check" else "wg-check bad") {
                span("dot")
                div {
                    if (clashes.isEmpty()) {
                        +lang.t(
                            "Nicio suprapunere cu altă activitate a sălii, a profesorului sau a grupelor.",
                            "No overlap with another activity for this room, professor or groups.",
                        )
                    } else {
                        +lang.t("Se suprapune cu:", "Overlaps with:")
                        ul {
                            clashes.forEach { (other, shared) ->
                                li { +"${activityLabel(dataset, other, lang)} ($shared)" }
                            }
                        }
                    }
                    missing.forEach { p("hint") { +it } }
                }
            }
            activityForm(dataset, activity, Parameters.Empty, back, cancel = close, lang = lang)
        }
    }
}
