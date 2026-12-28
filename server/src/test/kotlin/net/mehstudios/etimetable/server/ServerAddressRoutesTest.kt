// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.Health
import net.mehstudios.etimetable.api.LoginRequest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerAddressRoutesTest {
    private fun withModule(
        publicUrl: String? = null,
        behindProxy: Boolean = false,
        fallbackUrls: List<String> = emptyList(),
        block: suspend (Services, HttpClient) -> Unit,
    ) = testApplication {
        val services = Services(TestPostgres.freshDatabase())
        application { module(services, publicUrl = publicUrl, behindProxy = behindProxy, fallbackUrls = fallbackUrls) }
        block(services, createClient { install(ContentNegotiation) { json(AppJson) } })
    }

    @Test
    fun healthGivesTheAddressAndThePermanentServerId() = withModule(publicUrl = "https://orar.faima.test") {
            _,
            client,
        ->
        val first = client.get("/api/v1/health").body<Health>()
        val second = client.get("/api/v1/health").body<Health>()
        assertEquals("https://orar.faima.test", first.address)
        UUID.fromString(first.serverId)
        assertEquals(first.serverId, second.serverId)
    }

    @Test
    fun healthListsConfiguredFallbackAddresses() = withModule(
        publicUrl = "https://orar.faima.test",
        fallbackUrls = listOf("https://backup.faima.test"),
    ) { _, client ->
        val health = client.get("/api/v1/health").body<Health>()
        assertEquals(listOf("https://backup.faima.test"), health.fallbackAddresses)
    }

    @Test
    fun withoutAPublicAddressHealthNamesNone() = withModule { _, client ->
        val health = client.get("/api/v1/health").body<Health>()
        assertNull(health.address)
        UUID.fromString(health.serverId)
    }

    @Test
    fun thePublicAddressHasNoPathAndNoTrailingSlash() {
        assertEquals("https://orar.faima.test", publicAddress("https://orar.faima.test/"))
        assertEquals("http://10.2.3.4:8080", publicAddress(" http://10.2.3.4:8080 "))
        assertTrue(
            "path" in
                assertFailsWith<IllegalArgumentException> { publicAddress("https://upb.test/etimetable") }.message!!,
        )
        assertFailsWith<IllegalArgumentException> { publicAddress("orar.faima.test") }
        assertFailsWith<IllegalArgumentException> { publicAddress("ftp://orar.faima.test") }
    }

    @Test
    fun theProxySettingMustBeAYesOrANo() {
        val db = mapOf("ETT_DB_URL" to "jdbc:postgresql://db/x", "ETT_DB_USER" to "u", "ETT_DB_PASSWORD" to "p")
        assertTrue(ServerConfig.fromEnvironment(db + ("ETT_BEHIND_PROXY" to "true")).behindProxy)
        assertEquals(false, ServerConfig.fromEnvironment(db).behindProxy)
        assertEquals("127.0.0.1", ServerConfig.fromEnvironment(db + ("ETT_HOST" to "127.0.0.1")).host)
        assertFailsWith<IllegalStateException> { ServerConfig.fromEnvironment(db + ("ETT_BEHIND_PROXY" to "maybe")) }
        assertEquals(
            listOf("https://a.faima.test", "https://b.faima.test"),
            ServerConfig.fromEnvironment(
                db + ("ETT_FALLBACK_URLS" to "https://a.faima.test/, https://b.faima.test"),
            ).fallbackUrls,
        )
    }

    private suspend fun HttpClient.wrongLogin(forwardedFor: String) = post("/api/v1/auth/login") {
        contentType(ContentType.Application.Json)
        header("X-Forwarded-For", forwardedFor)
        setBody(LoginRequest("nimeni@stud.faima.test", "parola gresita"))
    }.status

    @Test
    fun behindAProxyEveryStudentHasTheirOwnSignInLimit() = withModule(behindProxy = true) { _, client ->
        val statuses = (1..12).map { client.wrongLogin("10.0.0.$it") }
        assertTrue(HttpStatusCode.TooManyRequests !in statuses, statuses.toString())
    }

    @Test
    fun behindAProxyOnlyTheAddressTheProxyAddedCounts() = withModule(behindProxy = true) { _, client ->
        // a client that writes its own X-Forwarded-For only adds entries before the proxy's
        val statuses = (1..11).map { client.wrongLogin("6.6.6.$it, 10.0.0.1") }
        assertEquals(HttpStatusCode.TooManyRequests, statuses.last())
    }

    @Test
    fun aLectureHallBehindOneAddressCanSignIn() = withModule { _, client ->
        suspend fun signIn(email: String) = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(email, "parola gresita"))
        }
        val students = (1..40).map { signIn("s$it@stud.faima.test").status }
        assertEquals(setOf(HttpStatusCode.Unauthorized), students.toSet())
        repeat(10) { signIn("ana@stud.faima.test") }
        val refused = signIn(" ANA@stud.faima.test")
        assertEquals(HttpStatusCode.TooManyRequests, refused.status)
        assertTrue(ErrorCodes.TOO_MANY_REQUESTS in refused.bodyAsText())
    }

    @Test
    fun withoutAProxyTheForwardedHeaderIsIgnored() = withModule { _, client ->
        val statuses = (1..11).map { client.wrongLogin("10.0.0.$it") }
        assertEquals(HttpStatusCode.TooManyRequests, statuses.last())
    }
}
