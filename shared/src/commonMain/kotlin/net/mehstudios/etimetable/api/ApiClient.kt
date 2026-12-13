// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ServerResponseException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.serialization.kotlinx.json.json
import net.mehstudios.etimetable.model.Announcement
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Event
import net.mehstudios.etimetable.model.Profile

sealed interface DatasetFetch {
    /** The copy with the ETag the app sent is still current. */
    data object NotModified : DatasetFetch

    data class Fresh(val dataset: Dataset, val etag: String?) : DatasetFetch
}

sealed interface EventsFetch {
    data object NotModified : EventsFetch

    data class Fresh(val events: List<Event>, val etag: String?) : EventsFetch
}

/**
 * Talks to the eTimetable server at the address [baseUrl] gives, for example
 * `http://127.0.0.1:8080`. It is read for every request, so the app can follow the server to a
 * new address (`ServerAddress`) without making a new client.
 */
class ApiClient(engine: HttpClientEngine, private val baseUrl: () -> String) {
    constructor(engine: HttpClientEngine, baseUrl: String) : this(engine, { baseUrl })

    private val http = HttpClient(engine) {
        install(ContentNegotiation) { json(AppJson) }
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 30_000
        }
        expectSuccess = true
    }

    private fun url(path: String) = "${baseUrl().trimEnd('/')}$path"

    suspend fun health(): Health = http.get(url("/api/v1/health")).body()

    /** The health answer of a server at another [address], to check it before moving there. */
    suspend fun healthAt(address: String): Health = http.get("${address.trimEnd('/')}/api/v1/health") {
        timeout {
            requestTimeoutMillis = 5_000
            connectTimeoutMillis = 3_000
            socketTimeoutMillis = 5_000
        }
    }.body()

    /** The current semester's dataset, or [DatasetFetch.NotModified] when [etag] still matches. */
    suspend fun dataset(etag: String?): DatasetFetch {
        val response = http.get(url("/api/v1/dataset")) {
            // 304 is an answer here, not an error
            expectSuccess = false
            etag?.let { header(HttpHeaders.IfNoneMatch, it) }
        }
        return when {
            response.status == HttpStatusCode.NotModified -> DatasetFetch.NotModified
            response.status.value in 200..299 -> DatasetFetch.Fresh(response.body(), response.headers[HttpHeaders.ETag])
            else -> throw response.toException()
        }
    }

    /** Upcoming and recent events, earliest first; [etag] from the last copy makes an unchanged list a 304. */
    suspend fun events(etag: String?): EventsFetch {
        val response = http.get(url("/api/v1/events")) {
            expectSuccess = false
            etag?.let { header(HttpHeaders.IfNoneMatch, it) }
        }
        return when {
            response.status == HttpStatusCode.NotModified -> EventsFetch.NotModified
            response.status.value in 200..299 -> EventsFetch.Fresh(response.body(), response.headers[HttpHeaders.ETag])
            else -> throw response.toException()
        }
    }

    /** Newest first, one page; pass the last id of a page as [before] for the next one. */
    suspend fun announcements(before: String? = null, pinnedOnly: Boolean = false): List<Announcement> =
        http.get(url("/api/v1/announcements")) {
            before?.let { parameter("before", it) }
            if (pinnedOnly) parameter("pinned", true)
        }.body()

    suspend fun signup(request: SignupRequest): SessionResponse = http.post(url("/api/v1/auth/signup")) {
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    suspend fun login(request: LoginRequest): SessionResponse = http.post(url("/api/v1/auth/login")) {
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    suspend fun logout(token: String) {
        http.post(url("/api/v1/auth/logout")) { bearerAuth(token) }
    }

    suspend fun profile(token: String): Profile = http.get(url("/api/v1/me")) { bearerAuth(token) }.body()

    /** Saves [profile]; a clash or an unknown id comes back as a 409 or 422 with an [ApiError]. */
    suspend fun saveProfile(token: String, profile: Profile): Profile = http.put(url("/api/v1/me")) {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(profile)
    }.body()

    /** Registers this phone for announcements; [pushToken] comes from Firebase or Apple. */
    suspend fun registerPushToken(token: String, pushToken: String, platform: PushPlatform) {
        http.put(url("/api/v1/me/push-tokens/${pushToken.encodeURLPathPart()}")) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PushTokenRequest(platform))
        }
    }

    suspend fun removePushToken(token: String, pushToken: String) {
        http.delete(url("/api/v1/me/push-tokens/${pushToken.encodeURLPathPart()}")) {
            bearerAuth(token)
        }
    }

    suspend fun deleteAccount(token: String) {
        http.delete(url("/api/v1/me")) { bearerAuth(token) }
    }

    suspend fun reportTimetableProblem(token: String, request: TimetableReportRequest): TimetableReportReceipt =
        http.post(url("/api/v1/timetable-reports")) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()

    suspend fun pollState(token: String, pollId: String): PollState =
        http.get(url("/api/v1/polls/${pollId.encodeURLPathPart()}")) { bearerAuth(token) }.body()

    suspend fun votePoll(token: String, pollId: String, optionIds: List<String>): PollState =
        http.put(url("/api/v1/polls/${pollId.encodeURLPathPart()}/vote")) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PollVoteRequest(optionIds))
        }.body()

    suspend fun formSubmission(token: String, formId: String): FormSubmissionState =
        http.get(url("/api/v1/forms/${formId.encodeURLPathPart()}/me")) { bearerAuth(token) }.body()

    suspend fun submitForm(token: String, formId: String, answers: Map<String, List<String>>): FormSubmissionState =
        http.post(url("/api/v1/forms/${formId.encodeURLPathPart()}/responses")) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(FormSubmitRequest(answers))
        }.body()

    suspend fun requestPasswordReset(email: String) {
        http.post(url("/api/v1/auth/password-reset/request")) {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetRequest(email))
        }
    }

    suspend fun confirmPasswordReset(email: String, code: String, newPassword: String) {
        http.post(url("/api/v1/auth/password-reset/confirm")) {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetConfirm(email, code, newPassword))
        }
    }

    fun close() = http.close()
}

private suspend fun HttpResponse.toException(): Exception {
    val text = bodyAsText()
    return if (status.value in 400..499) ClientRequestException(this, text) else ServerResponseException(this, text)
}
