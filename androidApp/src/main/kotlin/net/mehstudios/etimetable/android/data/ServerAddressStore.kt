// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.mehstudios.etimetable.android.BuildConfig
import net.mehstudios.etimetable.api.Health
import net.mehstudios.etimetable.api.KnownAddress
import net.mehstudios.etimetable.api.ServerAddress
import net.mehstudios.etimetable.api.appTooOld

/**
 * The server's address: the one this build was made with, or the one the server moved to
 * (`ServerAddress`), kept in the app's private storage. Read synchronously, for every request.
 * Also keeps the oldest app version the server still works with, from the same answers.
 */
class ServerAddressStore(
    context: Context,
    built: String,
    private val appVersion: String = BuildConfig.VERSION_NAME,
    healthAt: suspend (String) -> Health,
) {
    private val prefs = context.getSharedPreferences("server_address", Context.MODE_PRIVATE)
    private val address = ServerAddress(built) { at ->
        healthAt(at).also { if (at == current) minimum(it.minAppVersion) }
    }
    private val tooOldNow = MutableStateFlow(appTooOld(appVersion, prefs.getString(MIN_APP_VERSION, null)))

    /** The server needs a newer app: the student is asked to update. */
    val tooOld: StateFlow<Boolean> = tooOldNow.asStateFlow()

    @Volatile private var known = KnownAddress(
        learned = prefs.getString(LEARNED, null),
        builtWith = prefs.getString(BUILT_WITH, null),
        serverId = prefs.getString(SERVER_ID, null),
    )

    val current: String get() = address.current(known)

    init {
        Current.address = current
    }

    /** At most every [INTERVAL_MS]: asks the server where it is and follows it if it moved. */
    suspend fun checkIfDue(now: Long = System.currentTimeMillis()) {
        if (now - prefs.getLong(CHECKED_AT, 0L) in 0 until INTERVAL_MS) return
        val next = address.check(known)
        if (address.current(next) != current) Log.i(TAG, "The server moved to ${address.current(next)}")
        known = next
        Current.address = current
        prefs.edit {
            putString(LEARNED, next.learned)
            putString(BUILT_WITH, next.builtWith)
            putString(SERVER_ID, next.serverId)
            putLong(CHECKED_AT, now)
        }
    }

    private fun minimum(version: String?) {
        prefs.edit { putString(MIN_APP_VERSION, version) }
        tooOldNow.value = appTooOld(appVersion, version)
    }

    /** For code that has no store at hand, such as the full address of a picture. */
    object Current {
        @Volatile var address: String = BuildConfig.API_BASE_URL
    }

    private companion object {
        const val TAG = "ServerAddress"
        const val LEARNED = "learned"
        const val BUILT_WITH = "built_with"
        const val SERVER_ID = "server_id"
        const val CHECKED_AT = "checked_at"
        const val MIN_APP_VERSION = "min_app_version"

        /** Twice a day is enough: a move is announced weeks ahead, and the old address keeps working meanwhile. */
        const val INTERVAL_MS = 12L * 60 * 60 * 1000
    }
}
