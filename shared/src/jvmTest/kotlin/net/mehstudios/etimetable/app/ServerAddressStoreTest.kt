// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.app

import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import net.mehstudios.etimetable.api.Health
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerAddressStoreTest {
    private val prefs = MemoryPrefs()
    private val servers = mutableMapOf<String, Health>()
    private var probes = 0
    private val hour = 60L * 60 * 1000

    private fun health(address: String? = OLD, min: String? = null, fallbacks: List<String> = emptyList()) =
        Health("ok", "1.0.0", address = address, serverId = "id", minAppVersion = min, fallbackAddresses = fallbacks)

    private fun store(online: Boolean = true) = ServerAddressStore(prefs, OLD, "1.2.0", { online }) {
        probes++
        servers[it] ?: throw IOException("no answer")
    }

    @Test
    fun aMoveIsFollowedAndRemembered() = runTest {
        servers[OLD] = health(NEW)
        servers[NEW] = health(NEW)
        val store = store()
        store.checkIfDue(now = 100 * hour)
        assertEquals(NEW, store.current)
        assertEquals("$NEW/api/v1/images/1", imageUrl("/api/v1/images/1"))
        assertEquals(NEW, store().current)
    }

    @Test
    fun aSettledAddressIsCheckedTwiceADay() = runTest {
        servers[OLD] = health()
        val store = store()
        store.checkIfDue(now = 100 * hour)
        store.checkIfDue(now = 111 * hour)
        assertEquals(1, probes)
        store.checkIfDue(now = 113 * hour)
        assertEquals(2, probes)
    }

    @Test
    fun failoverSwitchesOnceThenWaits() = runTest {
        servers[OLD] = health(fallbacks = listOf(NEW))
        val store = store()
        store.checkIfDue(now = 100 * hour)
        servers.clear()
        assertFalse(store.tryFailover(now = 101 * hour))
        servers[NEW] = health()
        assertFalse(store.tryFailover(now = 101 * hour + 1000))
        assertTrue(store.tryFailover(now = 102 * hour))
        assertEquals(NEW, store.current)
    }

    @Test
    fun offlineNothingIsAsked() = runTest {
        val store = store(online = false)
        store.checkIfDue(now = 100 * hour)
        assertFalse(store.tryFailover(now = 100 * hour))
        assertNull(store.refreshCapabilities())
        assertEquals(0, probes)
    }

    @Test
    fun anOldAppIsToldAndStaysTold() = runTest {
        servers[OLD] = health(min = "1.3.0")
        val store = store()
        assertFalse(store.tooOld.value)
        assertEquals(false, store.refreshCapabilities())
        assertTrue(store.tooOld.value)
        assertTrue(store().tooOld.value)
    }

    private companion object {
        const val OLD = "https://old.test"
        const val NEW = "https://new.test"
    }
}

private class MemoryPrefs : AddressPrefs {
    private val values = mutableMapOf<String, Any>()

    override fun string(key: String) = values[key] as String?

    override fun long(key: String) = values[key] as Long?

    override fun boolean(key: String) = values[key] as Boolean?

    override fun put(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun put(key: String, value: Long) {
        values[key] = value
    }

    override fun put(key: String, value: Boolean) {
        values[key] = value
    }
}
