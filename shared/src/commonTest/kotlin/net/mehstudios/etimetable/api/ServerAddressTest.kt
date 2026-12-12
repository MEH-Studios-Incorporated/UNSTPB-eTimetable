// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerAddressTest {
    private val built = "https://etimetable.faima.test"
    private val moved = "https://orar.upb.test"

    /** Servers by address; a missing one does not answer. */
    private fun at(vararg servers: Pair<String, Health>) = ServerAddress(built) { address ->
        servers.toMap()[address] ?: error("no answer from $address")
    }

    private fun health(id: String?, address: String? = null, status: String = "ok") =
        Health(status = status, version = "1.0.0", address = address, serverId = id)

    @Test
    fun aFreshInstallUsesTheAddressItWasBuiltWith() {
        assertEquals(built, at().current(KnownAddress()))
    }

    @Test
    fun itFollowsTheServerToANewAddressThatIsTheSameServer() = runTest {
        val address = at(built to health("A", moved), moved to health("A", moved))
        val known = address.check(KnownAddress())
        assertEquals(KnownAddress(moved, built, "A"), known)
        assertEquals(moved, address.current(known))
    }

    @Test
    fun anotherServerAtTheNewAddressIsNotFollowed() = runTest {
        val known = at(built to health("A", moved), moved to health("B", moved)).check(KnownAddress())
        assertEquals(KnownAddress(serverId = "A"), known)
    }

    @Test
    fun aNewAddressThatDoesNotAnswerIsNotFollowed() = runTest {
        assertEquals(KnownAddress(serverId = "A"), at(built to health("A", moved)).check(KnownAddress()))
    }

    @Test
    fun neverFromHttpsToHttp() = runTest {
        val plain = "http://orar.upb.test"
        val known = at(built to health("A", plain), plain to health("A", plain)).check(KnownAddress())
        assertEquals(KnownAddress(serverId = "A"), known)
    }

    @Test
    fun aServerWithoutAnIdOrAnAddressChangesNothing() = runTest {
        assertEquals(KnownAddress(), at(built to health(null, moved)).check(KnownAddress()))
        assertEquals(KnownAddress(serverId = "A"), at(built to health("A")).check(KnownAddress()))
        // the same address written differently is not a move
        assertEquals(
            KnownAddress(serverId = "A"),
            at(built to health("A", "HTTPS://Etimetable.faima.test/")).check(KnownAddress()),
        )
    }

    @Test
    fun whenTheNewAddressDiesItGoesBackToTheBuiltOneIfThatIsStillTheSameServer() = runTest {
        val known = KnownAddress(moved, built, "A")
        assertEquals(KnownAddress(serverId = "A"), at(built to health("A")).check(known))
        // a different server at the built address is not trusted; keep waiting for the learned one
        assertEquals(known, at(built to health("B")).check(known))
        assertEquals(known, at().check(known))
    }

    @Test
    fun aNewAppBuiltWithAnotherAddressForgetsTheLearnedOne() {
        val known = KnownAddress(moved, "https://old.faima.test", "A")
        assertEquals(built, at().current(known))
    }

    @Test
    fun movingBackToTheBuiltAddressForgetsTheLearnedOne() = runTest {
        val known = KnownAddress(moved, built, "A")
        val address = at(moved to health("A", built), built to health("A", built))
        assertEquals(KnownAddress(serverId = "A"), address.check(known))
    }

    @Test
    fun addressesAreComparedWithoutCaseOrTrailingSlash() {
        assertEquals("https://orar.upb.test", ServerAddress.normalise("HTTPS://Orar.UPB.test/"))
        assertEquals("https://orar.upb.test:8443", ServerAddress.normalise("https://orar.upb.test:8443"))
        assertNull(ServerAddress.normalise("https://upb.test/etimetable"))
        assertNull(ServerAddress.normalise("ftp://upb.test"))
    }
}
