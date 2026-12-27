// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.data

import android.content.Context
import androidx.core.content.edit
import net.mehstudios.etimetable.app.AddressPrefs

/** The server's address, in shared preferences because every request reads it synchronously. */
class SharedAddressPrefs(context: Context) : AddressPrefs {
    private val prefs = context.getSharedPreferences("server_address", Context.MODE_PRIVATE)

    override fun string(key: String): String? = prefs.getString(key, null)

    override fun long(key: String): Long? = if (prefs.contains(key)) prefs.getLong(key, 0L) else null

    override fun boolean(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, false) else null

    override fun put(key: String, value: String?) = prefs.edit { putString(key, value) }

    override fun put(key: String, value: Long) = prefs.edit { putLong(key, value) }

    override fun put(key: String, value: Boolean) = prefs.edit { putBoolean(key, value) }
}
