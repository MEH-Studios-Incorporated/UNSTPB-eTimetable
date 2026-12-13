// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.Health
import net.mehstudios.etimetable.api.LoginRequest
import net.mehstudios.etimetable.api.PasswordResetConfirm
import net.mehstudios.etimetable.api.PasswordResetRequest
import net.mehstudios.etimetable.api.SessionResponse
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.server.accounts.Accounts
import net.mehstudios.etimetable.server.mail.MailSender
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class PasswordResetRoutesTest {
    private data class SentMail(val to: String, val subject: String, val body: String)

    private class RecordingMailer : MailSender {
        val sent: MutableList<SentMail> = Collections.synchronizedList(mutableListOf())
        override suspend fun send(to: String, subject: String, body: String) {
            sent += SentMail(to, subject, body)
        }
    }

    private fun ApplicationTestBuilder.jsonClient(): HttpClient = createClient {
        install(ContentNegotiation) { json(AppJson) }
    }

    @Test
    fun disabledWithoutSmtpConfig() = testApplication {
        val services = Services(TestPostgres.freshDatabase())
        application { module(services) }
        val client = jsonClient()

        val health = client.get("/api/v1/health").body<Health>()
        assertFalse(health.passwordResetEnabled)

        val resp = client.post("/api/v1/auth/password-reset/request") {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetRequest("student@faima.test"))
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, resp.status)
        assertEquals(ErrorCodes.PASSWORD_RESET_UNAVAILABLE, resp.body<ApiError>().code)
    }

    @Test
    fun resetFlowWorksAndRevokesSessionsWithoutLeakingEmails() = testApplication {
        val mailer = RecordingMailer()
        val services = Services(TestPostgres.freshDatabase(), mail = mailer)
        application { module(services) }
        val client = jsonClient()

        assertTrue(client.get("/api/v1/health").body<Health>().passwordResetEnabled)

        val signup = client.post("/api/v1/auth/signup") {
            contentType(ContentType.Application.Json)
            setBody(SignupRequest("ana@faima.test", "parola-veche", "Ana", "Popescu", "0712345678"))
        }
        assertEquals(HttpStatusCode.Created, signup.status)
        val oldToken = signup.body<SessionResponse>().token

        // Unknown email -> 204 without sending email
        val unknown = client.post("/api/v1/auth/password-reset/request") {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetRequest("necunoscut@faima.test"))
        }
        assertEquals(HttpStatusCode.NoContent, unknown.status)
        assertTrue(mailer.sent.isEmpty())

        // Known email -> sends 6-digit code
        val req1 = client.post("/api/v1/auth/password-reset/request") {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetRequest("ANA@faima.test"))
        }
        assertEquals(HttpStatusCode.NoContent, req1.status)
        assertEquals(1, mailer.sent.size)
        val code = Regex("\\b(\\d{6})\\b").find(mailer.sent.single().body)!!.groupValues[1]

        // Weak password is refused -> 422 WEAK_PASSWORD
        val weak = client.post("/api/v1/auth/password-reset/confirm") {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetConfirm("ana@faima.test", code, "short"))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, weak.status)
        assertEquals(ErrorCodes.WEAK_PASSWORD, weak.body<ApiError>().code)

        // Valid confirm -> 204, revokes old sessions, updates password
        val confirm = client.post("/api/v1/auth/password-reset/confirm") {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetConfirm("ana@faima.test", code, "parola-noua-123"))
        }
        assertEquals(HttpStatusCode.NoContent, confirm.status)

        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/me") { bearerAuth(oldToken) }.status)
        val oldLogin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("ana@faima.test", "parola-veche"))
        }
        assertEquals(HttpStatusCode.Unauthorized, oldLogin.status)
        val newLogin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("ana@faima.test", "parola-noua-123"))
        }
        assertEquals(HttpStatusCode.OK, newLogin.status)
    }

    @Test
    fun fiveWrongResetCodesLockOutTheCode() = kotlinx.coroutines.test.runTest {
        val db = TestPostgres.freshDatabase()
        val accounts = Accounts(db)
        accounts.signup(SignupRequest("mihai@faima.test", "parola1234", "Mihai", "Georgescu", "0712345678"))
        val issued = accounts.createPasswordReset("mihai@faima.test")!!
        val wrongCode = if (issued.code == "000000") "111111" else "000000"
        repeat(5) {
            val problem = kotlin.test.assertFailsWith<ApiProblem> {
                accounts.confirmPasswordReset("mihai@faima.test", wrongCode, "parola-noua-99")
            }
            assertEquals(ErrorCodes.INVALID_RESET_CODE, problem.error.code)
        }
        val lockedOut = kotlin.test.assertFailsWith<ApiProblem> {
            accounts.confirmPasswordReset("mihai@faima.test", issued.code, "parola-noua-99")
        }
        assertEquals(ErrorCodes.INVALID_RESET_CODE, lockedOut.error.code)
    }

    @Test
    fun aNewCodeDoesNotBuyMoreGuesses() = kotlinx.coroutines.test.runTest {
        val db = TestPostgres.freshDatabase()
        val accounts = Accounts(db)
        accounts.signup(SignupRequest("ioana@faima.test", "parola1234", "Ioana", "Pop", "0712345678"))
        val first = accounts.createPasswordReset("ioana@faima.test")!!
        val wrong = if (first.code == "000000") "111111" else "000000"
        repeat(4) {
            kotlin.test.assertFailsWith<ApiProblem> {
                accounts.confirmPasswordReset("ioana@faima.test", wrong, "parola-noua-1")
            }
        }
        // the old flow reset the count here; now the hour's fifth wrong guess still ends it
        val second = accounts.createPasswordReset("ioana@faima.test")!!
        val wrongAgain = if (second.code == "000000") "111111" else "000000"
        kotlin.test.assertFailsWith<ApiProblem> {
            accounts.confirmPasswordReset("ioana@faima.test", wrongAgain, "parola-noua-1")
        }
        kotlin.test.assertFailsWith<ApiProblem> {
            accounts.confirmPasswordReset("ioana@faima.test", second.code, "parola-noua-1")
        }
        // three codes an hour, then nothing is sent
        kotlin.test.assertNotNull(accounts.createPasswordReset("ioana@faima.test"))
        kotlin.test.assertNull(accounts.createPasswordReset("ioana@faima.test"))
    }

    @Test
    fun expiredResetCodeIsRefused() = kotlinx.coroutines.test.runTest {
        val db = TestPostgres.freshDatabase()
        var now = Instant.parse("2026-10-01T10:00:00Z")
        val clock = object : Clock {
            override fun now(): Instant = now
        }
        val accounts = Accounts(db, clock)
        accounts.signup(SignupRequest("radu@faima.test", "parola1234", "Radu", "Ionescu", "0712345678"))
        val issued = accounts.createPasswordReset("radu@faima.test")!!
        now += 16.minutes
        val problem = kotlin.test.assertFailsWith<ApiProblem> {
            accounts.confirmPasswordReset("radu@faima.test", issued.code, "parola-noua-56")
        }
        assertEquals(ErrorCodes.INVALID_RESET_CODE, problem.error.code)
    }
}
