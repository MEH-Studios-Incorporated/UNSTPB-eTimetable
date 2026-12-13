// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.store

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import net.mehstudios.etimetable.SampleData
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class MigrationTest {
    /** A phone with the first release installed: its database is version 1, with a timetable in it. */
    @Test
    fun anOldDatabaseKeepsItsTimetableAndGetsEventsAndChangeNotes() {
        val copy = File.createTempFile("etimetable-v1", ".db").apply { deleteOnExit() }
        File("src/commonMain/sqldelight/databases/1.db").copyTo(copy, overwrite = true)
        val driver = JdbcSqliteDriver("jdbc:sqlite:${copy.path}")
        val old = LocalStore(driver)
        old.saveDataset(SampleData.dataset, "\"v1\"", Instant.fromEpochSeconds(1_000))

        EtimetableDatabase.Schema.migrate(driver, 1, EtimetableDatabase.Schema.version)
        val store = LocalStore(driver)

        assertEquals(SampleData.dataset, store.dataset()?.dataset)
        assertEquals(null, store.events())
        store.saveEvents(emptyList(), "\"events\"")
        assertEquals("\"events\"", store.events()?.etag)
        assertEquals(emptyList(), store.changeNotes())
        assertEquals(4L, EtimetableDatabase.Schema.version)
        val answers = mapOf("f1" to listOf("Salut"))
        store.saveFormDraft("form-1", answers, Instant.fromEpochSeconds(2_000))
        assertEquals(answers, store.formDraft("form-1"))
        store.deleteFormDraft("form-1")
        assertEquals(null, store.formDraft("form-1"))
    }

    /** Events cached before version 4 lack galleries, polls and forms, so their ETag must not be sent again. */
    @Test
    fun eventsCachedBeforeVersionFourAreFetchedWhole() {
        val copy = File.createTempFile("etimetable-v3", ".db").apply { deleteOnExit() }
        File("src/commonMain/sqldelight/databases/1.db").copyTo(copy, overwrite = true)
        val driver = JdbcSqliteDriver("jdbc:sqlite:${copy.path}")
        EtimetableDatabase.Schema.migrate(driver, 1, 3)
        driver.execute(null, "INSERT INTO events_cache (id, etag, json) VALUES (1, '\"old\"', '[]')", 0)

        EtimetableDatabase.Schema.migrate(driver, 3, EtimetableDatabase.Schema.version)

        val events = LocalStore(driver).events()
        assertEquals(null, events?.etag)
        assertEquals(emptyList(), events?.events)
    }
}
