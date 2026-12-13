// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import kotlinx.serialization.Serializable

const val API_VERSION = 1

/**
 * Answer of `GET /api/v1/health`. [address] is where the server wants the apps to reach it
 * (ETT_PUBLIC_URL), and [serverId] the installation's permanent id: the apps follow a new
 * [address] only when it answers with the same [serverId] (`ServerAddress`). [fallbackAddresses]
 * lists optional secondary addresses for the same server (tried when the active address fails
 * to answer). [passwordResetEnabled] is true when the server can send password-reset emails.
 * [minAppVersion] is the oldest app release that works with this server; an older app asks the
 * student to update (`appTooOld`).
 */
@Serializable
data class Health(
    val status: String,
    val version: String,
    val apiVersion: Int = API_VERSION,
    val address: String? = null,
    val serverId: String? = null,
    val minAppVersion: String? = null,
    val fallbackAddresses: List<String> = emptyList(),
    val passwordResetEnabled: Boolean = false,
)
