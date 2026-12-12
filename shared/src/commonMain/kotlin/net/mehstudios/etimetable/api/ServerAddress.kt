// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import io.ktor.http.Url

/**
 * What the app keeps about its server's address between runs: the [learned] address it followed
 * the server to, the address the app was [builtWith] when it learned it, and the [serverId] it
 * last saw. All null on a fresh install.
 */
data class KnownAddress(val learned: String? = null, val builtWith: String? = null, val serverId: String? = null)

/**
 * Where the app finds its server. It starts at the address it was [built] with and follows the
 * server when the health answer names another address, but only to one that answers with the
 * same server id, and never from https to http, so a move can only lead to the same database
 * over the same kind of connection. Nothing but the server itself can change the address: there
 * is no link or setting for it, which would let anyone send students to a server of their own.
 */
class ServerAddress(private val built: String, private val healthAt: suspend (String) -> Health) {
    /** The address to use: the learned one, unless a newer app was built with another address. */
    fun current(known: KnownAddress): String = known.learned?.takeIf { known.builtWith == built } ?: built

    /** Asks the server where it is, and returns what the app should keep from now on. */
    suspend fun check(known: KnownAddress): KnownAddress {
        val here = current(known)
        val health = runCatching { healthAt(here) }.getOrNull()
            ?: return if (here != built &&
                answersAs(built, known.serverId)
            ) {
                KnownAddress(serverId = known.serverId)
            } else {
                known
            }
        val id = health.serverId ?: return known
        val staying = if (here == built) KnownAddress(serverId = id) else KnownAddress(here, built, id)
        val target = health.address?.let(::normalise) ?: return staying
        if (target == normalise(here)) return staying
        if (here.startsWith("https://") && !target.startsWith("https://")) return staying
        if (!answersAs(target, id)) return staying
        return if (target == normalise(built)) KnownAddress(serverId = id) else KnownAddress(target, built, id)
    }

    private suspend fun answersAs(address: String, serverId: String?): Boolean {
        if (serverId == null) return false
        val there = runCatching { healthAt(address) }.getOrNull() ?: return false
        return there.status == "ok" && there.serverId == serverId
    }

    companion object {
        /** `https://Name.example.ro/` as `https://name.example.ro`; null for anything with a path or not http(s). */
        fun normalise(address: String): String? {
            val url = runCatching { Url(address.trim()) }.getOrNull() ?: return null
            if (url.protocol.name !in setOf("http", "https") || url.host.isBlank()) return null
            if (url.encodedPath.trimEnd('/').isNotEmpty() || url.encodedQuery.isNotEmpty()) return null
            val port = if (url.port == url.protocol.defaultPort) "" else ":${url.port}"
            return "${url.protocol.name}://${url.host}$port".lowercase()
        }
    }
}
