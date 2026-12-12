// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import kotlinx.serialization.Serializable

const val API_VERSION = 1

/**
 * Answer of `GET /api/v1/health`. [address] is where the server wants the apps to reach it
 * (ETT_PUBLIC_URL), and [serverId] the installation's permanent id: the apps follow a new
 * [address] only when it answers with the same [serverId] (`ServerAddress`). [minAppVersion]
 * is the oldest app release that works with this server; an older app asks the student to
 * update (`appTooOld`). All three are missing on servers older than the first release that has
 * them, and [address] when it is not set.
 */
@Serializable
data class Health(
    val status: String,
    val version: String,
    val apiVersion: Int = API_VERSION,
    val address: String? = null,
    val serverId: String? = null,
    val minAppVersion: String? = null,
)
