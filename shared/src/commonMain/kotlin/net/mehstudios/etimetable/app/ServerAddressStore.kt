// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.mehstudios.etimetable.api.Health
import net.mehstudios.etimetable.api.KnownAddress
import net.mehstudios.etimetable.api.ServerAddress
import net.mehstudios.etimetable.api.appTooOld
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/**
 * The server's address: the one this build was made with, or the one the server moved to
 * (`ServerAddress`), kept in the app's private storage. Read synchronously, for every request.
 * Also keeps the oldest app version the server still works with, from the same answers.
 */
class ServerAddressStore(
    private val prefs: AddressPrefs,
    built: String,
    private val appVersion: String,
    private val isOnline: () -> Boolean = { true },
    private val log: (message: String, cause: Throwable?) -> Unit = { _, _ -> },
    healthAt: suspend (String) -> Health,
) {
    private val healthByAddress = MutableStateFlow(emptyMap<String, Health>())
    private val address = ServerAddress(built) { at ->
        healthAt(at).also {
            val key = ServerAddress.normalise(at) ?: at
            healthByAddress.update { seen -> seen + (key to it) }
            if (at == current) applyCapabilities(it)
        }
    }
    private val tooOldNow = MutableStateFlow(appTooOld(appVersion, prefs.string(MIN_APP_VERSION)))
    private val passwordReset = MutableStateFlow(prefs.boolean(PASSWORD_RESET_ENABLED))

    /** The server needs a newer app: the student is asked to update. */
    val tooOld: StateFlow<Boolean> = tooOldNow.asStateFlow()

    /** Whether the server has email configured for self-service password resets, or null if not yet checked. */
    val passwordResetEnabled: StateFlow<Boolean?> = passwordReset.asStateFlow()

    @Volatile private var known = KnownAddress(
        learned = prefs.string(LEARNED),
        builtWith = prefs.string(BUILT_WITH),
        serverId = prefs.string(SERVER_ID),
        fallbacks = prefs.string(FALLBACKS).orEmpty().lines().filter { it.isNotBlank() },
    )

    val current: String get() = address.current(known)

    init {
        Current.address = current
    }

    /**
     * At most every [INTERVAL_MS]: asks the server where it is and follows it if it moved. A check
     * that does not end on the address the server names as its own (it is down, or the app is on
     * a fallback) is repeated at most every [FAILOVER_COOLDOWN_MS], so an outage does not cost
     * every sync a round of probes and the app goes back to the main address soon after it returns.
     */
    suspend fun checkIfDue(now: Long = Clock.System.now().toEpochMilliseconds()) {
        if (!isOnline()) return
        if (now - (prefs.long(CHECKED_AT) ?: 0L) in 0 until INTERVAL_MS) return
        if (now - (prefs.long(FAILOVER_AT) ?: 0L) in 0 until FAILOVER_COOLDOWN_MS) return
        val before = current
        healthByAddress.value = emptyMap()
        val next = address.check(known)
        val active = address.current(next)
        val normActive = ServerAddress.normalise(active) ?: active
        val health = healthByAddress.value[normActive]
        val home = health?.address?.let(ServerAddress::normalise)
        val settled = health != null && (home == null || home == normActive)
        if (next != known || active != before || health != null) saveNext(next, now, updateCheckedAt = settled)
        if (!settled) prefs.put(FAILOVER_AT, now)
    }

    /** Tries known fallback addresses immediately after a sync failure; true when switched. */
    suspend fun tryFailover(now: Long = Clock.System.now().toEpochMilliseconds()): Boolean {
        if (!isOnline()) return false
        if (now - (prefs.long(FAILOVER_AT) ?: 0L) in 0 until FAILOVER_COOLDOWN_MS) return false
        prefs.put(FAILOVER_AT, now)
        val before = current
        healthByAddress.value = emptyMap()
        val next = address.failover(known)
        if (address.current(next) == before) return false
        saveNext(next, now, updateCheckedAt = false)
        return true
    }

    /** Queries `/api/v1/health` right away so sign-in knows whether password reset is enabled. */
    suspend fun refreshCapabilities(now: Long = Clock.System.now().toEpochMilliseconds()): Boolean? {
        if (!isOnline()) return passwordReset.value
        healthByAddress.value = emptyMap()
        val next = address.check(known)
        val active = address.current(next)
        val normActive = ServerAddress.normalise(active) ?: active
        if (normActive in healthByAddress.value || next != known) {
            saveNext(next, now, updateCheckedAt = false)
        }
        return passwordReset.value
    }

    private fun saveNext(next: KnownAddress, now: Long, updateCheckedAt: Boolean) {
        if (address.current(next) != current) log("The server moved to ${address.current(next)}", null)
        known = next
        Current.address = current
        val normActive = ServerAddress.normalise(current) ?: current
        healthByAddress.value[normActive]?.let(::applyCapabilities)
        prefs.put(LEARNED, next.learned)
        prefs.put(BUILT_WITH, next.builtWith)
        prefs.put(SERVER_ID, next.serverId)
        prefs.put(FALLBACKS, next.fallbacks.joinToString("\n"))
        if (updateCheckedAt) prefs.put(CHECKED_AT, now)
    }

    private fun applyCapabilities(health: Health) {
        minimum(health.minAppVersion)
        passwordReset.value = health.passwordResetEnabled
        prefs.put(PASSWORD_RESET_ENABLED, health.passwordResetEnabled)
    }

    private fun minimum(version: String?) {
        prefs.put(MIN_APP_VERSION, version)
        tooOldNow.value = appTooOld(appVersion, version)
    }

    /** For code that has no store at hand, such as the full address of a picture. */
    object Current {
        @Volatile var address: String = ""
            internal set
    }

    private companion object {
        const val LEARNED = "learned"
        const val BUILT_WITH = "built_with"
        const val SERVER_ID = "server_id"
        const val FALLBACKS = "fallbacks"
        const val PASSWORD_RESET_ENABLED = "password_reset_enabled"
        const val CHECKED_AT = "checked_at"
        const val FAILOVER_AT = "failover_at"
        const val MIN_APP_VERSION = "min_app_version"

        /** Twice a day is enough: a move is announced weeks ahead, and the old address keeps working meanwhile. */
        const val INTERVAL_MS = 12L * 60 * 60 * 1000

        /** Wait before repeating fallback health probes after an outage. */
        const val FAILOVER_COOLDOWN_MS = 5L * 60 * 1000
    }
}

/** The full address of a picture the server gives as a path (`/api/v1/images/...`). */
fun imageUrl(path: String): String = ServerAddressStore.Current.address.trimEnd('/') + path
