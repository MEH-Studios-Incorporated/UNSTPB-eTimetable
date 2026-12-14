// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import io.ktor.http.Url

/**
 * What the app keeps about its server's address between runs: the [learned] address it followed
 * the server to, the address the app was [builtWith] when it learned it, the [serverId] it
 * last saw, and any secondary [fallbacks] the server listed in `/api/v1/health`.
 */
data class KnownAddress(
    val learned: String? = null,
    val builtWith: String? = null,
    val serverId: String? = null,
    val fallbacks: List<String> = emptyList(),
)

/**
 * Where the app finds its server. It starts at the address it was [built] with and follows the
 * server when the health answer names another address, or fails over to a secondary address
 * when the active one stops answering, but only to one that answers with the same server id, and
 * never from https to http, so a move or failover can only lead to the same database over the
 * same kind of connection.
 */
class ServerAddress(private val built: String, private val healthAt: suspend (String) -> Health) {
    /** The address to use: the learned one, unless a newer app was built with another address. */
    fun current(known: KnownAddress): String = known.learned?.takeIf { known.builtWith == built } ?: built

    /** Asks the server where it is, and returns what the app should keep from now on. */
    suspend fun check(known: KnownAddress): KnownAddress {
        val here = current(known)
        val health = runCatching { healthAt(here) }.getOrNull() ?: return failover(known)
        val id = health.serverId ?: return known
        val normHere = normalise(here) ?: here
        val fallbacks = fallbacksFrom(health, normHere, known)
        val staying = if (here == built) {
            KnownAddress(serverId = id, fallbacks = fallbacks)
        } else {
            KnownAddress(here, built, id, fallbacks)
        }
        val target = health.address?.let(::normalise) ?: return staying
        if (target == normHere) return staying
        if (here.startsWith("https://") && !target.startsWith("https://")) return staying
        val targetHealth = runCatching { healthAt(target) }.getOrNull() ?: return staying
        if (targetHealth.status != "ok" || targetHealth.serverId != id) return staying
        val targetFallbacks = fallbacksFrom(targetHealth, target, known)
        return if (target == normalise(built)) {
            KnownAddress(serverId = id, fallbacks = targetFallbacks)
        } else {
            KnownAddress(target, built, id, targetFallbacks)
        }
    }

    /**
     * Tries the known secondary addresses (and [built] when currently on a learned address) when
     * the active address cannot be reached. Returns the updated [KnownAddress] on success, or
     * [known] unchanged if no verified candidate answers.
     */
    suspend fun failover(known: KnownAddress): KnownAddress {
        val id = known.serverId ?: return known
        val here = current(known)
        val normHere = normalise(here) ?: here
        val normBuilt = normalise(built)
        val candidates = buildList {
            if (known.builtWith == built || known.learned == null) addAll(known.fallbacks)
            if (here != built) add(built)
        }.mapNotNull(::normalise).distinct().filter { candidate ->
            candidate != normHere && (!here.startsWith("https://") || candidate.startsWith("https://"))
        }
        for (candidate in candidates) {
            val there = runCatching { healthAt(candidate) }.getOrNull() ?: continue
            if (there.status == "ok" && there.serverId == id) {
                val nextFallbacks = fallbacksFrom(there, candidate, known)
                return if (candidate == normBuilt) {
                    KnownAddress(serverId = id, fallbacks = nextFallbacks)
                } else {
                    KnownAddress(candidate, built, id, nextFallbacks)
                }
            }
        }
        return known
    }

    /**
     * The fallbacks to keep after [health] answered at [from]. Each address of a server reads
     * `ETT_FALLBACK_URLS` from its own settings, so an empty list counts only when it comes from
     * the address the server names as its own; from any other address it keeps the known list.
     */
    private fun fallbacksFrom(health: Health, from: String, known: KnownAddress): List<String> {
        val listed = validFallbacks(health.fallbackAddresses, from, exclude = from)
        val home = health.address?.let(::normalise)
        if (listed.isNotEmpty() || home == null || home == from) return listed
        return validFallbacks(known.fallbacks, from, exclude = from)
    }

    private fun validFallbacks(raw: List<String>, from: String, exclude: String): List<String> =
        raw.mapNotNull(::normalise)
            .distinct()
            .filter { it != exclude && (!from.startsWith("https://") || it.startsWith("https://")) }
            .take(MAX_FALLBACKS)

    companion object {
        private const val MAX_FALLBACKS = 5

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
