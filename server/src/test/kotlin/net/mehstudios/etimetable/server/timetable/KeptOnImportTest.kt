// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.timetable

import net.mehstudios.etimetable.model.Audience
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Group
import net.mehstudios.etimetable.model.HalfGroup
import net.mehstudios.etimetable.model.Professor
import net.mehstudios.etimetable.model.Series
import net.mehstudios.etimetable.server.sampleDataset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Importing over a semester keeps what the sheet has no column for. */
class KeptOnImportTest {
    private val sample = sampleDataset()

    /** The sample after a few weeks of edits in the dashboard. */
    private val edited: Dataset = sample.copy(
        groups = sample.groups.map { if (it.id == "1541E") it.copy(code = "1549E") else it } +
            Group("1543E", "e4", "1543E"),
        halfGroups = sample.halfGroups + HalfGroup("1543E/A", "1543E", "A"),
        subjects = sample.subjects.map { if (it.id == "calit") it.copy(code = "CALIT-2") else it },
        professors = sample.professors.map { if (it.id == "ilie") it.copy(officeRoomId = "ec004") else it } +
            Professor("nou", "Decan", "Ana Nou", "ana@example.test"),
        buildings = sample.buildings.map { it.copy(address = "Splaiul Independenței 313", latitude = 44.4) },
        rooms = sample.rooms.map { it.copy(capacity = 30) },
    )

    private fun reimport(now: Dataset, csv: String = TimetableSheet.export(now)): Dataset {
        val result = TimetableSheet.import(Csv.parse(csv), now.semester, now)
        assertEquals(emptyList(), result.errors)
        return assertNotNull(result.dataset)
    }

    private fun assertSame(expected: Dataset, actual: Dataset) {
        assertEquals(expected.programmes.toSet(), actual.programmes.toSet())
        assertEquals(expected.series.toSet(), actual.series.toSet())
        assertEquals(expected.groups.toSet(), actual.groups.toSet())
        assertEquals(expected.halfGroups.toSet(), actual.halfGroups.toSet())
        assertEquals(expected.subjects.toSet(), actual.subjects.toSet())
        assertEquals(expected.professors.toSet(), actual.professors.toSet())
        assertEquals(expected.buildings.toSet(), actual.buildings.toSet())
        assertEquals(expected.rooms.toSet(), actual.rooms.toSet())
        assertEquals(expected.activities, actual.activities)
    }

    @Test
    fun theExportImportedBackChangesNothing() {
        assertSame(sample, reimport(sample))
        assertSame(edited, reimport(edited))
    }

    @Test
    fun aGroupTheFileDropsGoes() {
        val csv = TimetableSheet.export(edited).lines().filter { "1542E" !in it }.joinToString("\r\n")
        val groups = reimport(edited, csv).groups.map { it.code }
        assertTrue("1542E" !in groups, "its classes left the file: $groups")
        assertTrue("1543E" in groups, "it had no classes to list: $groups")
    }

    @Test
    fun aNewGroupWithAnOldGroupsIdGetsItsOwn() {
        val row = "x;IEDEEE;;4;E;1541E;mkt;;;seminar;luni;08:00;10:00;toate;;;;nu"
        val after = reimport(edited, TimetableSheet.export(edited) + row)
        assertEquals("1541E", after.groups.single { it.code == "1549E" }.id)
        assertEquals("1541E-2", after.groups.single { it.code == "1541E" }.id)
    }

    @Test
    fun classesForSeveralSeriesKeepThemAndTheirGroups() {
        val first = sample.activities.first()
        val twoSeries = sample.copy(
            series = sample.series + Series("f4", "iedeee", 4, "F"),
            groups = sample.groups + Group("1541F", "f4", "1541F"),
            activities = sample.activities +
                first.copy(id = "both", audience = Audience(seriesIds = setOf("e4", "f4"))) +
                first.copy(id = "groups", audience = Audience(groupIds = setOf("1541E", "1541F"))) +
                first.copy(id = "mix", audience = Audience(seriesIds = setOf("f4"), groupIds = setOf("1542E"))),
        )
        assertSame(twoSeries, reimport(twoSeries))
        // into an empty semester the ids are new, the classes and their audiences are not
        val fresh = assertNotNull(TimetableSheet.import(TimetableSheet.export(twoSeries), sample.semester).dataset)
        assertEquals(setOf("iedeee-4-e", "iedeee-4-f"), fresh.activitiesById.getValue("both").audience.seriesIds)
    }

    @Test
    fun groupsMoveWhenTheFileMovesThem() {
        val csv = TimetableSheet.export(sample).lines().joinToString("\r\n") {
            if ("1542E" in it) it.replace(";4;E;", ";4;X;") else it
        }
        val after = reimport(sample, csv)
        val x = after.series.single { it.name == "X" }
        assertEquals(x.id, after.groups.single { it.code == "1542E" }.seriesId)
    }

    @Test
    fun formulasAreExportedAsTextAndComeBack() {
        val risky = sample.copy(
            subjects = sample.subjects.map { it.copy(name = it.name.copy(ro = "=HYPERLINK(\"x\")", en = "-1+1")) },
        )
        val csv = TimetableSheet.export(risky)
        assertTrue("'=HYPERLINK" in csv && "'-1+1" in csv, csv)
        assertSame(risky, reimport(risky, csv))
    }
}
