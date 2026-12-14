// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import net.mehstudios.etimetable.server.admin.csvCell
import net.mehstudios.etimetable.server.admin.csvTime
import kotlin.test.Test
import kotlin.test.assertEquals

class CsvCellTest {
    @Test
    fun formulasAreShownAsText() {
        assertEquals("\"'=HYPERLINK(\"\"https://x\"\")\"", csvCell("=HYPERLINK(\"https://x\")"))
        assertEquals("\"'+1\"", csvCell("+1"))
        assertEquals("\"'@SUM(A1)\"", csvCell("@SUM(A1)"))
        assertEquals("\"Bine, mersi\"", csvCell("Bine, mersi"))
        assertEquals("\"\"", csvCell(""))
    }

    @Test
    fun timesAreInFacultyTime() {
        assertEquals("2026-12-14 20:37:54", csvTime(kotlin.time.Instant.parse("2026-12-14T18:37:54.787Z")))
        assertEquals("2026-07-01 03:00:00", csvTime(kotlin.time.Instant.parse("2026-07-01T00:00:00Z")))
    }
}
