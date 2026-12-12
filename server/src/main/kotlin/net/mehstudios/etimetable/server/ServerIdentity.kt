// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import net.mehstudios.etimetable.api.compareVersions
import net.mehstudios.etimetable.server.db.query
import net.mehstudios.etimetable.server.db.transaction
import net.mehstudios.etimetable.server.db.update
import javax.sql.DataSource

/**
 * The oldest app release that works with this server, sent in the health answer. Raise it in
 * the release whose API change breaks older apps: they then ask the student to update.
 */
const val MIN_APP_VERSION = "0.0.0"

/** The id this installation got when its database was created (`server_identity`). */
class ServerIdentity(private val db: DataSource) {
    @Volatile private var cached: String? = null

    suspend fun id(): String = cached ?: db.transaction { c ->
        c.query("SELECT id FROM server_identity") { it.getString(1) }.single()
    }.also { cached = it }

    /**
     * Stores [version] as the one running, and says how it differs from the one that ran
     * before: null for a restart of the same version.
     */
    suspend fun started(version: String): VersionChange? = db.transaction { c ->
        val before = c.query("SELECT version FROM server_identity FOR UPDATE") { it.getString(1) }.single()
        if (before == version) return@transaction null
        c.update("UPDATE server_identity SET version = ?", version)
        when {
            before == null -> VersionChange.FirstRecorded(version)
            compareVersions(version, before) > 0 -> VersionChange.Updated(before, version)
            else -> VersionChange.WentBack(before, version)
        }
    }
}

sealed interface VersionChange {
    val summary: String

    data class FirstRecorded(val version: String) : VersionChange {
        override val summary get() = "rulează versiunea $version"
    }

    data class Updated(val from: String, val to: String) : VersionChange {
        override val summary get() = "a fost actualizat de la versiunea $from la $to"
    }

    data class WentBack(val from: String, val to: String) : VersionChange {
        override val summary get() = "a revenit de la versiunea $from la $to"
    }
}
