// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import net.mehstudios.etimetable.server.accounts.SignInLimits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SignInLimitsTest {
    private val time = TestTimeSource()
    private val limits = SignInLimits(time)

    @Test
    fun anAddressHasALimitOverAllAccountsAndGetsANewMinute() {
        assertTrue((1..SignInLimits.PER_ADDRESS).all { limits.allow("10.0.0.1", "s$it@faima.test") })
        assertFalse(limits.allow("10.0.0.1", "last@faima.test"))
        assertTrue(limits.allow("10.0.0.2", "last@faima.test"))
        time += 60.seconds
        assertTrue(limits.allow("10.0.0.1", "last@faima.test"))
    }

    @Test
    fun oneAccountHasALowerLimitPerAddress() {
        assertEquals(SignInLimits.PER_ACCOUNT, (1..20).count { limits.allow("10.0.0.1", "ana@faima.test") })
        assertTrue(limits.allow("10.0.0.2", "ana@faima.test"), "someone else's guesses do not lock Ana out")
    }
}
