// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionsTest {
    @Test
    fun partsCompareAsNumbers() {
        assertTrue(compareVersions("1.10.0", "1.9.3") > 0)
        assertTrue(compareVersions("0.0.2", "0.0.10") < 0)
        assertEquals(0, compareVersions("1.2", "1.2.0"))
        assertTrue(compareVersions("dev", "0.0.1") < 0)
    }

    @Test
    fun anAppIsTooOldOnlyBelowTheMinimum() {
        assertTrue(appTooOld("1.0.9", "1.1.0"))
        assertFalse(appTooOld("1.1.0", "1.1.0"))
        assertFalse(appTooOld("1.2.0", "1.1.0"))
        assertFalse(appTooOld("0.0.1", null))
    }
}
