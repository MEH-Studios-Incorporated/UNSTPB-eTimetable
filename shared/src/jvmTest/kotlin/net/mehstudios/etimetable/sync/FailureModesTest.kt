// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.sync

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import net.mehstudios.etimetable.SampleData
import net.mehstudios.etimetable.api.ApiClient
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.model.Announcement
import net.mehstudios.etimetable.store.inMemoryStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** What a server, a proxy or a Wi-Fi login page can do wrong, and what the offline copy does then. */
class FailureModesTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = inMemoryStore()

    private fun sync(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        Sync(ApiClient(MockEngine(handler), "https://server.test"), store)

    private suspend fun withCopy() {
        sync { respond(AppJson.encodeToString(SampleData.dataset), headers = json) }.refreshDataset()
    }

    @Test
    fun aWifiLoginPageIsNotATimetable() = runTest {
        withCopy()
        val portal = sync {
            respond("<html>Conectează-te la rețea</html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
        }
        assertFailsWith<Exception> { portal.refreshDataset() }
        assertFailsWith<Exception> { portal.refreshAnnouncements() }
        assertEquals(SampleData.dataset, store.dataset()?.dataset)
    }

    @Test
    fun aCutOffDownloadKeepsTheOldCopy() = runTest {
        withCopy()
        val text = AppJson.encodeToString(SampleData.dataset)
        assertFailsWith<Exception> {
            sync { respond(text.take(text.length / 2), headers = json) }.refreshDataset()
        }
        assertEquals(SampleData.dataset, store.dataset()?.dataset)
    }

    @Test
    fun aServerThatIgnoresPagingStillEnds() = runTest {
        val page = (1..20).map { Announcement("a$it", "T$it", "B", Instant.fromEpochSeconds(it.toLong()), "S") }
        var requests = 0
        sync {
            requests++
            respond(AppJson.encodeToString(page), headers = json)
        }.refreshAnnouncements()
        assertEquals(20, store.announcements().size)
        assertEquals(10, requests)
    }

    @Test
    fun anEmptyAnswerDuringAnUpdateDoesNotWipeTheAnnouncements() = runTest {
        val one = listOf(Announcement("a1", "T", "B", Instant.fromEpochSeconds(1), "S"))
        sync { respond(AppJson.encodeToString(one), headers = json) }.refreshAnnouncements()
        assertFailsWith<Exception> { sync { respond("", HttpStatusCode.ServiceUnavailable) }.refreshAnnouncements() }
        assertEquals(1, store.announcements().size)
    }

    @Test
    fun aNewKindOfClassFromANewerServer() = runTest {
        withCopy()
        val newer = AppJson.encodeToString(SampleData.dataset).replace("\"LAB\"", "\"EXAM\"")
        // older apps cannot read it, which is why a new value raises MIN_APP_VERSION (docs/sync-failures.md)
        assertFailsWith<Exception> { sync { respond(newer, headers = json) }.refreshDataset() }
        assertEquals(SampleData.dataset, store.dataset()?.dataset)
    }

    @Test
    fun aRedirectToAnotherHostDoesNotCarryTheSession() = runTest {
        var reached = false
        var leaked: String? = null
        val api = ApiClient(
            MockEngine { request ->
                if (request.url.host == "server.test") {
                    respond(
                        "",
                        HttpStatusCode.MovedPermanently,
                        headersOf(HttpHeaders.Location, "https://other.test/api/v1/me"),
                    )
                } else {
                    reached = true
                    leaked = request.headers[HttpHeaders.Authorization]
                    respond("{}", headers = json)
                }
            },
            "https://server.test",
        )
        api.profile("secret-token")
        assertTrue(reached)
        assertNull(leaked)
    }
}
