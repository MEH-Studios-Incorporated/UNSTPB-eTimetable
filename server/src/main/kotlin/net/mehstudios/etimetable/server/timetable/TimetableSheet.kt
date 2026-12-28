// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.timetable

import kotlinx.datetime.LocalTime
import net.mehstudios.etimetable.model.Activity
import net.mehstudios.etimetable.model.ActivityType
import net.mehstudios.etimetable.model.Audience
import net.mehstudios.etimetable.model.Building
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Group
import net.mehstudios.etimetable.model.HalfGroup
import net.mehstudios.etimetable.model.LocalizedText
import net.mehstudios.etimetable.model.OfficeHour
import net.mehstudios.etimetable.model.Professor
import net.mehstudios.etimetable.model.Programme
import net.mehstudios.etimetable.model.Room
import net.mehstudios.etimetable.model.Semester
import net.mehstudios.etimetable.model.Series
import net.mehstudios.etimetable.model.Subject
import net.mehstudios.etimetable.model.WeekRule
import net.mehstudios.etimetable.model.WeeklySlot
import net.mehstudios.etimetable.schedule.TeachingCalendar
import net.mehstudios.etimetable.schedule.overlaps
import net.mehstudios.etimetable.server.timetable.Csv.isBlankRow
import java.text.Normalizer

/**
 * The timetable as one spreadsheet, one row per activity or office hour.
 * The format is described for admins in docs/guides/administrare.md.
 */
object TimetableSheet {
    val COLUMNS = listOf(
        "id", "programme", "programme_name", "year", "series", "audience", "subject_code", "subject_ro", "subject_en",
        "type", "day", "start", "end", "weeks", "professor", "professor_email", "room", "erasmus",
    )

    /** A problem in the file; [line] is null for the file as a whole, [activityId] is the row's id cell. */
    class RowError(val line: Int?, val message: String, val activityId: String? = null) {
        override fun toString() = if (line == null) message else "Rândul $line: $message"
    }

    /**
     * [dataset] is set only when the file has no errors. [partial] holds the rows that could
     * be read even when others could not, and [lines] the file line of each activity.
     */
    class ImportResult(
        val dataset: Dataset?,
        val rowErrors: List<RowError>,
        val warnings: List<String>,
        val partial: Dataset? = dataset,
        val lines: Map<String, Int> = emptyMap(),
    ) {
        val errors: List<String> get() = rowErrors.map { it.toString() }
    }

    /** Columns a file may leave out. */
    val OPTIONAL = setOf("id", "programme_name", "professor_email")

    private const val OFFICE_HOURS = "consultatii"

    private val TYPES = mapOf(
        "curs" to ActivityType.COURSE,
        "course" to ActivityType.COURSE,
        "seminar" to ActivityType.SEMINAR,
        "laborator" to ActivityType.LAB,
        "lab" to ActivityType.LAB,
        "proiect" to ActivityType.PROJECT,
        "project" to ActivityType.PROJECT,
    )
    private val TYPE_NAMES = mapOf(
        ActivityType.COURSE to "curs",
        ActivityType.SEMINAR to "seminar",
        ActivityType.LAB to "laborator",
        ActivityType.PROJECT to "proiect",
    )
    private val DAYS = listOf("luni", "marti", "miercuri", "joi", "vineri", "sambata", "duminica")
    private val DAYS_EN = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    private val TITLE_WORDS =
        setOf(
            "prof", "conf", "lect", "lector", "as", "asist", "sl", "s.l", "dr", "ing", "ec", "univ", "habil", "drd",
            "mat", "fiz", "jr",
        )
    private val ROOM =
        Regex("""^(?!sala\b)([A-Za-z]{1,4})\s*(\d{1,4})\s*([A-Za-z]{1,2})?(?=\s|$)\s*(.*)$""", RegexOption.IGNORE_CASE)

    fun import(text: String, semester: Semester): ImportResult = import(Csv.parse(text), semester)

    /**
     * [rows] as [Csv.parse] gives them, the header first. What [existing] (the semester's timetable
     * now) knows and the sheet has no column for is kept, see [Kept].
     */
    fun import(rows: List<List<String>>, semester: Semester, existing: Dataset? = null): ImportResult {
        if (rows.isEmpty()) return ImportResult(null, listOf(RowError(null, "Fișierul este gol.")), emptyList())
        val header = rows.first().map { fold(it) }
        val missing = COLUMNS.filter { it !in OPTIONAL && it !in header }
        if (missing.isNotEmpty()) {
            val message = "Lipsesc coloanele: ${missing.joinToString(", ")}."
            return ImportResult(null, listOf(RowError(null, message)), emptyList())
        }

        val seriesInFile = seriesInFile(header, rows.drop(1))
        val errors = mutableListOf<RowError>()
        val lines = mutableMapOf<String, Int>()
        val programmes = linkedMapOf<String, Programme>()
        val series = linkedMapOf<String, Series>()
        val groups = linkedMapOf<String, Group>()
        val halfGroups = linkedMapOf<String, HalfGroup>()
        val subjects = linkedMapOf<String, Subject>()
        val professors = linkedMapOf<String, Professor>()
        val buildings = linkedMapOf<String, Building>()
        val rooms = linkedMapOf<String, Room>()
        val activities = linkedMapOf<String, Activity>()
        val kept = Kept(existing ?: Dataset(semester))
        // groups whose series a row of their own settled; see seriesOfGroup below
        val settled = mutableSetOf<String>()

        for ((index, cells) in rows.drop(1).withIndex()) {
            if (cells.isBlankRow()) continue
            val line = index + 2
            fun cell(name: String) =
                header.indexOf(name).let { if (it < 0) "" else unguarded(cells.getOrElse(it) { "" }.trim()) }
            fun fail(message: String) {
                errors += RowError(line, message, cell("id").ifEmpty { null })
            }

            val type = fold(cell("type"))
            val slot = try {
                val day = parseDay(cell("day"))
                val start = parseTime(cell("start"))
                val end = parseTime(cell("end"))
                require(start < end) { "ora de sfârșit ($end) nu este după cea de început ($start)" }
                WeeklySlot(day, start, end, parseWeeks(cell("weeks")))
            } catch (e: IllegalArgumentException) {
                fail(e.message ?: "zi, oră sau săptămâni greșite")
                continue
            }

            val professorId = cell("professor").takeIf { it.isNotEmpty() }?.let { full ->
                val now = kept.professor(full)
                val seen = professors[now.id] ?: now
                professors[now.id] = seen.copy(email = cell("professor_email").ifEmpty { seen.email })
                now.id
            }
            val roomId = cell("room").takeIf { it.isNotEmpty() }?.let { text ->
                val (code, buildingCode) = roomCode(text)
                val building = kept.building(buildingCode)
                buildings.getOrPut(building.id) { building }
                val room = kept.room(code, building.id)
                rooms.getOrPut(room.id) { room }.id
            }

            if (type == OFFICE_HOURS) {
                if (professorId == null) {
                    fail("consultațiile au nevoie de profesor")
                    continue
                }
                val professor = professors.getValue(professorId)
                professors[professorId] = professor.copy(officeHours = professor.officeHours + OfficeHour(slot, roomId))
                continue
            }

            val activityType = TYPES[type]
            if (activityType == null) {
                fail("tip necunoscut \"${cell("type")}\" (curs, seminar, laborator, proiect, consultații)")
                continue
            }
            val programmeCode = cell("programme").uppercase()
            val year = cell("year").toIntOrNull()
            val seriesName = cell("series")
            val subjectCode = cell("subject_code")
            if (programmeCode.isEmpty() || year == null || seriesName.isEmpty() || subjectCode.isEmpty()) {
                fail("programme, year, series și subject_code sunt obligatorii")
                continue
            }

            val oldProgramme = kept.programme(programmeCode)
            val programmeId = oldProgramme.id
            val programmeName =
                cell("programme_name").ifEmpty { (programmes[programmeId] ?: oldProgramme).name.ro }
            programmes[programmeId] = if (programmeName == oldProgramme.name.ro) {
                oldProgramme
            } else {
                oldProgramme.copy(name = LocalizedText(programmeName, programmeName))
            }
            val rowSeries = kept.series(programmeId, year, seriesName, seriesKey(programmeCode, year, seriesName))
            val seriesId = rowSeries.id
            series.getOrPut(seriesId) { rowSeries }

            val oldSubject = kept.subject(subjectCode, programmeId, year)
            val subjectId = oldSubject.id
            val seenSubject = subjects[subjectId] ?: oldSubject
            val subjectRo = cell("subject_ro").ifEmpty { seenSubject.name.ro }
            val subjectEn = cell("subject_en").ifEmpty {
                if (subjectRo == seenSubject.name.ro) seenSubject.name.en else subjectRo
            }
            subjects[subjectId] = oldSubject.copy(
                name = LocalizedText(subjectRo, subjectEn),
                programmeId = programmeId,
                year = year,
            )

            fun keepSeries(old: Series) {
                kept.programmeOf(old)?.let { programmes.getOrPut(it.id) { it } }
                series.getOrPut(old.id) { old }
            }
            val codes = cell("audience").split(' ', '+').map { it.trim() }.filter { it.isNotEmpty() && it != "*" }
            val (seriesCodes, groupCodes) = codes.partition { it in seriesInFile || kept.seriesByKey(it) != null }
            // A row for groups of several series names only one of them, so there a group stays in
            // the series it has; any other row says which series its groups are in.
            val rowGroups = groupCodes.map { it.substringBefore('/') }.distinct()
            val oldSeries = rowGroups.mapNotNull { kept.seriesOfGroup(it) }.distinct()
            val mixed = oldSeries.size > 1 || (seriesCodes.isNotEmpty() && oldSeries.isNotEmpty())
            val audience = if (codes.isEmpty()) {
                Audience(seriesIds = setOf(seriesId))
            } else {
                val wholeSeries = seriesCodes.mapTo(mutableSetOf()) { code ->
                    val found = kept.seriesByKey(code)?.also(::keepSeries) ?: seriesInFile.getValue(code).let {
                        val programme = kept.programme(it.programmeCode)
                        programmes.getOrPut(programme.id) { programme }
                        kept.series(programme.id, it.year, it.name, code).also { s -> series.getOrPut(s.id) { s } }
                    }
                    found.id
                }
                val whole = mutableSetOf<String>()
                val halves = mutableSetOf<String>()
                for (code in groupCodes) {
                    val groupCode = code.substringBefore('/')
                    val old = kept.seriesOfGroup(groupCode)
                    val group = kept.group(groupCode, if (mixed && old != null) old.id else seriesId)
                    if (mixed) {
                        old?.let(::keepSeries)
                        groups.getOrPut(group.id) { group }
                    } else if (settled.add(group.id)) {
                        groups[group.id] = group
                    }
                    if ('/' in code) {
                        val half = kept.halfGroup(code, group.id)
                        halfGroups.getOrPut(half.id) { half }
                        halves += half.id
                    } else {
                        whole += group.id
                    }
                }
                Audience(wholeSeries, whole, halves)
            }

            val audienceKey = if (codes.isEmpty()) {
                seriesKey(
                    programmeCode,
                    year,
                    seriesName,
                )
            } else {
                codes.sorted().joinToString("+")
            }
            val id = cell("id").ifEmpty {
                slug(
                    "$subjectCode-${TYPE_NAMES.getValue(
                        activityType,
                    )}-${DAYS[slot.isoDay - 1]}-${slot.start}-$audienceKey",
                )
            }
            if (id in activities) {
                fail("activitatea $id apare de două ori")
                continue
            }
            lines[id] = line
            activities[id] =
                Activity(
                    id,
                    subjectId,
                    activityType,
                    slot,
                    professorId,
                    roomId,
                    audience,
                    openToErasmus = isYes(cell("erasmus")),
                )
        }

        kept.groupsWithoutClasses().filter { it.seriesId in series }.forEach { groups.getOrPut(it.id) { it } }
        kept.halvesWithoutClasses().filter { it.groupId in groups }.forEach { halfGroups.getOrPut(it.id) { it } }
        kept.professorsWithoutClasses().forEach { professors.getOrPut(it.id) { it } }
        professors.values.mapNotNull { kept.officeOf(it) }.forEach { (room, building) ->
            rooms.getOrPut(room.id) { room }
            if (building != null) buildings.getOrPut(building.id) { building }
        }

        val dataset = Dataset(
            semester = semester,
            programmes = programmes.values.toList(),
            series = series.values.toList(),
            groups = groups.values.toList(),
            halfGroups = halfGroups.values.toList(),
            subjects = subjects.values.toList(),
            professors = professors.values.toList(),
            buildings = buildings.values.toList(),
            rooms = rooms.values.toList(),
            activities = activities.values.toList(),
        )
        if (errors.isNotEmpty()) return ImportResult(null, errors, emptyList(), partial = dataset, lines = lines)
        return ImportResult(dataset, emptyList(), doubleBookings(dataset), lines = lines)
    }

    fun export(dataset: Dataset): String {
        val rows = mutableListOf(COLUMNS)
        val seriesById = dataset.series.associateBy { it.id }
        val programmesById = dataset.programmes.associateBy { it.id }
        val groupCodes = dataset.groups.associate { it.id to it.code }
        val halfCodes = dataset.halfGroups.associate { it.id to "${groupCodes[it.groupId] ?: it.groupId}/${it.suffix}" }
        for (a in dataset.activities) {
            val subject = dataset.subjectsById[a.subjectId]
            val seriesId = a.audience.seriesIds.minOrNull()
                ?: (a.audience.groupIds + a.audience.halfGroupIds.mapNotNull { dataset.halfGroupsById[it]?.groupId })
                    .firstNotNullOfOrNull { dataset.groupsById[it]?.seriesId }
            val series = seriesById[seriesId]
            val programme = programmesById[series?.programmeId ?: subject?.programmeId]
            val groups = a.audience.groupIds.map { groupCodes[it] ?: it } +
                a.audience.halfGroupIds.map { halfCodes[it] ?: it }
            val audience = if (a.audience.seriesIds.size == 1 && groups.isEmpty()) {
                ""
            } else {
                val whole = a.audience.seriesIds.mapNotNull { seriesById[it] }
                    .map { seriesKey(programmesById[it.programmeId]?.code ?: it.programmeId, it.year, it.name) }
                (whole.sorted() + groups.sorted()).joinToString(" ")
            }
            rows += listOf(
                a.id,
                programme?.code.orEmpty(),
                programme?.name?.ro.orEmpty(),
                (series?.year ?: subject?.year)?.toString().orEmpty(),
                series?.name.orEmpty(), audience, a.subjectId, subject?.name?.ro.orEmpty(), subject?.name?.en.orEmpty(),
                TYPE_NAMES.getValue(a.type), DAYS[a.slot.isoDay - 1], a.slot.start.toString(), a.slot.end.toString(),
                weeksText(
                    a.slot.weeks,
                ),
                professorText(dataset, a.professorId), dataset.professorsById[a.professorId]?.email.orEmpty(),
                dataset.roomsById[a.roomId]?.code.orEmpty(), if (a.openToErasmus) "da" else "nu",
            )
        }
        for (p in dataset.professors) {
            for (o in p.officeHours) {
                rows += listOf(
                    "", "", "", "", "", "", "", "", "",
                    "consultații", DAYS[o.slot.isoDay - 1], o.slot.start.toString(), o.slot.end.toString(),
                    weeksText(
                        o.slot.weeks,
                    ),
                    p.displayName.trim(), p.email.orEmpty(), dataset.roomsById[o.roomId]?.code.orEmpty(), "",
                )
            }
        }
        return Csv.write(rows.map { row -> row.map(::guarded) })
    }

    /** A cell that starts like a formula gets an apostrophe, so Excel shows it; [unguarded] takes it off again. */
    private fun guarded(cell: String) = if (cell.isNotEmpty() && cell[0] in FORMULA_STARTS) "'$cell" else cell

    private fun unguarded(cell: String) =
        if (cell.length > 1 && cell[0] == '\'' && cell[1] in FORMULA_STARTS) cell.drop(1) else cell

    private const val FORMULA_STARTS = "=+-@"

    private class SeriesInFile(val programmeCode: String, val year: Int, val name: String)

    /** How a series is written among an activity's groups: "iedeee-4-e". */
    internal fun seriesKey(programmeCode: String, year: Int, name: String) =
        "${slug(programmeCode)}-$year-${slug(name)}"

    private fun seriesInFile(header: List<String>, rows: List<List<String>>): Map<String, SeriesInFile> {
        val (programme, year, name) = listOf("programme", "year", "series").map(header::indexOf)
        return rows.mapNotNull { cells ->
            fun cell(i: Int) = cells.getOrElse(i) { "" }.trim()
            val number = cell(year).toIntOrNull() ?: return@mapNotNull null
            if (cell(programme).isEmpty() || cell(name).isEmpty()) return@mapNotNull null
            seriesKey(cell(programme), number, cell(name)) to
                SeriesInFile(cell(programme).uppercase(), number, cell(name))
        }.toMap()
    }

    /** A room or a professor in two places at once. Imported anyway; admins decide. */
    fun doubleBookings(dataset: Dataset, english: Boolean = false): List<String> {
        val calendar = TeachingCalendar(dataset.semester)
        val warnings = mutableListOf<String>()
        val list = dataset.activities
        for (i in list.indices) {
            for (j in i + 1 until list.size) {
                val a = list[i]
                val b = list[j]
                val sameRoom = a.roomId != null && a.roomId == b.roomId
                val sameProfessor = a.professorId != null && a.professorId == b.professorId
                if ((sameRoom || sameProfessor) && calendar.overlaps(a.slot, b.slot)) {
                    val what = if (sameRoom) {
                        "${if (english) "room" else "sala"} ${dataset.roomsById[a.roomId]?.code}"
                    } else {
                        "${if (english) "professor" else "profesorul"} ${professorText(
                            dataset,
                            a.professorId,
                        )}"
                    }
                    warnings += if (english) {
                        "$what has two activities at the same time: ${a.id} and ${b.id}"
                    } else {
                        "$what are două activități în același timp: ${a.id} și ${b.id}"
                    }
                }
            }
        }
        return warnings
    }

    private fun professorText(dataset: Dataset, id: String?) = dataset.professorsById[id]?.displayName.orEmpty().trim()

    internal fun weeksText(rule: WeekRule) = when (rule) {
        WeekRule.All -> "toate"
        WeekRule.Odd -> "impare"
        WeekRule.Even -> "pare"
        is WeekRule.Only -> rule.weeks.sorted().joinToString(",")
    }

    internal fun parseDay(text: String): Int {
        val value = fold(text)
        value.toIntOrNull()?.let { if (it in 1..7) return it }
        val index = DAYS.indexOf(value).takeIf { it >= 0 } ?: DAYS_EN.indexOf(value)
        require(index >= 0) { "zi necunoscută \"$text\"" }
        return index + 1
    }

    internal fun parseTime(text: String): LocalTime {
        val match = Regex("""^(\d{1,2})[:.](\d{2})$""").matchEntire(text.trim())
            ?: Regex("""^(\d{1,2})$""").matchEntire(text.trim())
        requireNotNull(match) { "oră greșită \"$text\" (de exemplu 08:00)" }
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        require(hour in 0..23 && minute in 0..59) { "oră greșită \"$text\"" }
        return LocalTime(hour, minute)
    }

    internal fun parseWeeks(text: String): WeekRule {
        val value = fold(text)
        return when (value) {
            "", "toate", "all" -> WeekRule.All
            "impare", "impar", "odd" -> WeekRule.Odd
            "pare", "par", "even" -> WeekRule.Even
            else -> {
                val weeks = value.split(',', ' ').filter { it.isNotEmpty() }.flatMap { part ->
                    val range = part.split('-').map {
                        it.toIntOrNull()
                            ?: throw IllegalArgumentException("săptămâni greșite \"$text\"")
                    }
                    // checked before the range is listed: "1-70000000" would fill the memory
                    require(range.size <= 2 && range.all { it in 1..20 }) { "săptămâni greșite \"$text\"" }
                    if (range.size == 2) (range[0]..range[1]).toList() else range
                }
                require(weeks.isNotEmpty()) { "săptămâni greșite \"$text\"" }
                WeekRule.Only(weeks.toSet())
            }
        }
    }

    /**
     * "BN 212 b" -> ("BN212b", "BN"), "A 139 Polizu" -> ("A139 Polizu", "A Polizu"). Names such as
     * "Sala Sport" stay as written and are their own building.
     */
    fun roomCode(text: String): Pair<String, String> {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        val match = ROOM.matchEntire(clean) ?: return clean to clean
        val (letters, number, suffix, rest) = match.destructured
        val place = if (rest.isEmpty()) "" else " $rest"
        return "${letters.uppercase()}$number${suffix.lowercase()}$place" to "${letters.uppercase()}$place"
    }

    /** "Conf. dr. ing. Ioana Marinescu" -> ("Conf. dr. ing.", "Ioana Marinescu") */
    fun splitTitle(full: String): Pair<String, String> {
        val words = full.trim().split(Regex("\\s+"))
        val titleWords = words.takeWhile { fold(it).trimEnd('.') in TITLE_WORDS }
        return titleWords.joinToString(" ") to words.drop(titleWords.size).joinToString(" ")
    }

    private fun isYes(text: String) = fold(text) in setOf("da", "yes", "1", "x", "true")

    /** Lower case without diacritics, so "Marți" and "marti" match. */
    internal fun fold(text: String): String =
        Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    internal fun slug(text: String): String = fold(text).replace(Regex("[^a-z0-9/]+"), "-").trim('-')
}
