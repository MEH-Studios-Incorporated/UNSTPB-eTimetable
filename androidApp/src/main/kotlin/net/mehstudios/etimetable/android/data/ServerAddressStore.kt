// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import net.mehstudios.etimetable.android.BuildConfig
import net.mehstudios.etimetable.api.Health
import net.mehstudios.etimetable.api.KnownAddress
import net.mehstudios.etimetable.api.ServerAddress

/**
 * The server's address: the one this build was made with, or the one the server moved to
 * (`ServerAddress`), kept in the app's private storage. Read synchronously, for every request.
 */
class ServerAddressStore(context: Context, built: String, healthAt: suspend (String) -> Health) {
    private val prefs = context.getSharedPreferences("server_address", Context.MODE_PRIVATE)
    private val address = ServerAddress(built, healthAt)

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

        /** Twice a day is enough: a move is announced weeks ahead, and the old address keeps working meanwhile. */
        const val INTERVAL_MS = 12L * 60 * 60 * 1000
    }
}
