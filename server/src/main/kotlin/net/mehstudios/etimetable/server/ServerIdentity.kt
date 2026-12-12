// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import net.mehstudios.etimetable.server.db.query
import net.mehstudios.etimetable.server.db.transaction
import javax.sql.DataSource

/** The id this installation got when its database was created (`server_identity`). */
class ServerIdentity(private val db: DataSource) {
    @Volatile private var cached: String? = null

    suspend fun id(): String = cached ?: db.transaction { c ->
        c.query("SELECT id FROM server_identity") { it.getString(1) }.single()
    }.also { cached = it }
}
