// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.accounts

import io.ktor.http.HttpStatusCode
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.server.ApiProblem
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * How often students may sign up, sign in or reset a password. Everyone on the campus Wi-Fi can
 * have the same address, so an address gets room for a full lecture hall; guessing one account's
 * password from an address stays limited to [PER_ACCOUNT] tries a minute.
 */
class SignInLimits(private val time: TimeSource.WithComparableMarks = TimeSource.Monotonic) {
    private class Window(val start: kotlin.time.ComparableTimeMark, val count: Int)

    private val windows = ConcurrentHashMap<String, Window>()

    /** Counts a try from [address] for the account [email]; false when there were too many. */
    fun allow(address: String, email: String): Boolean =
        count(address) <= PER_ADDRESS && count("$address ${email.trim().lowercase().take(254)}") <= PER_ACCOUNT

    fun check(address: String, email: String) {
        if (!allow(address, email)) throw ApiProblem(HttpStatusCode.TooManyRequests, ErrorCodes.TOO_MANY_REQUESTS)
    }

    private fun count(key: String): Int {
        if (windows.size > MAX_WINDOWS) windows.values.removeIf { it.start.elapsedNow() >= WINDOW }
        return windows.compute(key) { _, old ->
            if (old == null ||
                old.start.elapsedNow() >= WINDOW
            ) {
                Window(time.markNow(), 1)
            } else {
                Window(old.start, old.count + 1)
            }
        }!!.count
    }

    companion object {
        const val PER_ADDRESS = 300
        const val PER_ACCOUNT = 10
        private const val MAX_WINDOWS = 10_000
        private val WINDOW = 1.minutes
    }
}
