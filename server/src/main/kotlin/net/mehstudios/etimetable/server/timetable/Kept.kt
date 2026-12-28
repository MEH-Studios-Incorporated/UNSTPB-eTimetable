// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.timetable

import net.mehstudios.etimetable.model.Building
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Group
import net.mehstudios.etimetable.model.HalfGroup
import net.mehstudios.etimetable.model.LocalizedText
import net.mehstudios.etimetable.model.Professor
import net.mehstudios.etimetable.model.Programme
import net.mehstudios.etimetable.model.Room
import net.mehstudios.etimetable.model.Series
import net.mehstudios.etimetable.model.StudyLevel
import net.mehstudios.etimetable.model.Subject

/**
 * What an import keeps from [now], the timetable it replaces. The sheet names things by code or
 * by name, so each function finds the one that exists and returns it with its id (students'
 * profiles hold group ids) and the details the sheet has no column for: a building's name and
 * address, a professor's office, a renamed subject's code. Something new gets an id nothing in
 * [now] uses.
 */
internal class Kept(private val now: Dataset) {
    private val withClasses = now.activities.mapNotNullTo(mutableSetOf()) { it.professorId }
    private val halvesWithClasses = now.activities.flatMapTo(mutableSetOf()) { it.audience.halfGroupIds }
    private val groupsWithClasses = now.activities.flatMapTo(mutableSetOf()) { it.audience.groupIds } +
        halvesWithClasses.mapNotNull { now.halfGroupsById[it]?.groupId }

    // built once: a sheet has thousands of rows
    private val programmes = now.programmes.firstBy { TimetableSheet.slug(it.code) }
    private val series = now.series.firstBy {
        TimetableSheet.seriesKey(programmeOf(it)?.code ?: it.programmeId, it.year, it.name)
    }
    private val groups = now.groups.firstBy { it.code }
    private val subjects = now.subjects.firstBy { it.code }
    private val professorsByTitle = now.professors.firstBy { TimetableSheet.slug(it.displayName) }
    private val professorsByName = now.professors.firstBy { TimetableSheet.slug(it.name) }
    private val buildings = now.buildings.firstBy { TimetableSheet.slug(it.code) }
    private val rooms = now.rooms.firstBy { TimetableSheet.slug(TimetableSheet.roomCode(it.code).first) }

    private fun <T> List<T>.firstBy(key: (T) -> String): Map<String, T> =
        buildMap { this@firstBy.forEach { putIfAbsent(key(it), it) } }

    private fun unused(id: String, taken: (String) -> Boolean): String =
        if (!taken(id)) id else generateSequence(2) { it + 1 }.map { "$id-$it" }.first { !taken(it) }

    fun programme(code: String): Programme {
        val key = TimetableSheet.slug(code)
        return programmes[key] ?: Programme(
            unused(key) { id -> now.programmes.any { it.id == id } },
            code,
            LocalizedText(code, code),
            StudyLevel.BACHELOR,
            "ro",
        )
    }

    fun programmeOf(series: Series): Programme? = now.programmes.firstOrNull { it.id == series.programmeId }

    /** [key] is the series as [TimetableSheet.seriesKey] writes it, "iedeee-4-e". */
    fun series(programmeId: String, year: Int, name: String, key: String): Series =
        series[key] ?: Series(unused(key) { id -> now.series.any { it.id == id } }, programmeId, year, name)

    fun seriesByKey(key: String): Series? = series[key]

    fun seriesOfGroup(code: String): Series? = groups[code]?.let { g -> now.series.firstOrNull { it.id == g.seriesId } }

    fun group(code: String, seriesId: String): Group = groups[code]?.copy(seriesId = seriesId)
        ?: Group(unused(code) { it in now.groupsById }, seriesId, code)

    /** [code] is the group's code, a slash and the suffix; [groupId] is the group it belongs to. */
    fun halfGroup(code: String, groupId: String): HalfGroup {
        val suffix = code.substringAfter('/')
        return now.halfGroups.firstOrNull { it.groupId == groupId && it.suffix == suffix }
            ?: HalfGroup(unused("$groupId/$suffix") { it in now.halfGroupsById }, groupId, suffix)
    }

    /** By id first: the export writes the subject's id, which stays when its code is changed. */
    fun subject(code: String, programmeId: String, year: Int): Subject = now.subjectsById[code] ?: subjects[code]
        ?: Subject(code, code, LocalizedText(code, code), programmeId, year)

    /** [full] is the title and the name. The office hours are the sheet's, so they start empty. */
    fun professor(full: String): Professor {
        val (title, name) = TimetableSheet.splitTitle(full)
        val same = professorsByTitle[TimetableSheet.slug(full)]
            ?: professorsByName[TimetableSheet.slug(name)]?.copy(title = title, name = name)
        return same?.copy(officeHours = emptyList())
            ?: Professor(unused(TimetableSheet.slug(name)) { it in now.professorsById }, title, name)
    }

    fun building(code: String): Building {
        val key = TimetableSheet.slug(code)
        return buildings[key] ?: Building(unused(key) { it in now.buildingsById }, code, code)
    }

    fun room(code: String, buildingId: String): Room {
        val key = TimetableSheet.slug(code)
        return rooms[key]?.copy(buildingId = buildingId)
            ?: Room(unused(key) { it in now.roomsById }, buildingId, code)
    }

    // The sheet lists classes, so it can say nothing about what has none: those stay.

    fun groupsWithoutClasses(): List<Group> = now.groups.filter { it.id !in groupsWithClasses }

    fun halvesWithoutClasses(): List<HalfGroup> = now.halfGroups.filter { it.id !in halvesWithClasses }

    fun professorsWithoutClasses(): List<Professor> =
        now.professors.filter { it.id !in withClasses && it.officeHours.isEmpty() }

    fun officeOf(professor: Professor): Pair<Room, Building?>? =
        now.roomsById[professor.officeRoomId]?.let { it to now.buildingsById[it.buildingId] }
}
