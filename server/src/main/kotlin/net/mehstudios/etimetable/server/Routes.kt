// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.server.application.log
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.acceptEncodingItems
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.FormSubmitRequest
import net.mehstudios.etimetable.api.Health
import net.mehstudios.etimetable.api.LoginRequest
import net.mehstudios.etimetable.api.MAX_PUSH_TOKEN
import net.mehstudios.etimetable.api.PasswordResetConfirm
import net.mehstudios.etimetable.api.PasswordResetRequest
import net.mehstudios.etimetable.api.PollVoteRequest
import net.mehstudios.etimetable.api.PushTokenRequest
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.api.TimetableReportRequest
import net.mehstudios.etimetable.model.Profile
import net.mehstudios.etimetable.server.accounts.checkProfile
import net.mehstudios.etimetable.server.accounts.withoutRemovedClasses
import net.mehstudios.etimetable.server.db.query
import net.mehstudios.etimetable.server.db.transaction
import net.mehstudios.etimetable.server.reports.ReportLimitExceeded
import java.util.UUID

const val STUDENT_AUTH = "student"
private val IMAGE_HASH = Regex("[0-9a-f]{64}")
val PUSH_TOKEN_RATE_LIMIT = RateLimitName("push-token")
val INTERACTION_RATE_LIMIT = RateLimitName("interaction")

data class StudentPrincipal(val studentId: UUID)

/** [publicUrl] is ETT_PUBLIC_URL; the health answer gives it to the apps with the server's id. */
fun Route.apiRoutes(services: Services, publicUrl: String? = null, fallbackUrls: List<String> = emptyList()) {
    route("/api/v1") {
        get("/health") {
            val databaseUp = runCatching {
                services.db.transaction { c -> c.query("SELECT 1") { it.getInt(1) } }
            }.isSuccess
            val status = if (databaseUp) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
            val serverId = if (databaseUp) runCatching { services.identity.id() }.getOrNull() else null
            call.respond(
                status,
                Health(
                    status = if (databaseUp) "ok" else "database_unavailable",
                    version = ServerConfig.version,
                    address = publicUrl,
                    serverId = serverId,
                    minAppVersion = MIN_APP_VERSION,
                    fallbackAddresses = fallbackUrls,
                    passwordResetEnabled = services.mail != null,
                ),
            )
        }

        get("/dataset") {
            val snapshot = services.datasets.current()
                ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NO_SEMESTER)
            call.response.header(HttpHeaders.ETag, snapshot.etag)
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            if (call.request.header(HttpHeaders.IfNoneMatch) == snapshot.etag) {
                call.respond(HttpStatusCode.NotModified)
            } else {
                call.response.header(HttpHeaders.Vary, HttpHeaders.AcceptEncoding)
                val gzip = call.request.acceptEncodingItems().any { it.value == "gzip" && it.quality > 0 }
                call.respond(EncodedJson(if (gzip) snapshot.gzip else snapshot.json, gzip))
            }
        }

        get("/events") {
            val json = AppJson.encodeToString(services.events.forApps())
            val etag = "\"events-${sha256Hex(json).take(16)}\""
            call.response.header(HttpHeaders.ETag, etag)
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            if (call.request.header(HttpHeaders.IfNoneMatch) == etag) {
                call.respond(HttpStatusCode.NotModified)
            } else {
                call.respondText(json, ContentType.Application.Json)
            }
        }

        // a picture's address is its hash, so it can be cached for good
        get("/images/{file}") {
            val hash = call.parameters["file"].orEmpty().removeSuffix(".jpg")
            if (!IMAGE_HASH.matches(hash)) return@get call.respond(HttpStatusCode.NotFound)
            val data = services.events.image(hash) ?: return@get call.respond(HttpStatusCode.NotFound)
            call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
            call.respondBytes(data, ContentType.Image.JPEG)
        }

        get("/announcements") {
            call.respond(
                services.announcements.page(
                    call.request.queryParameters["before"],
                    pinnedOnly =
                    call.request.queryParameters["pinned"] == "true",
                ),
            )
        }
        post("/auth/signup") {
            val request = call.receive<SignupRequest>()
            services.signInLimits.check(call.request.origin.remoteAddress, request.email)
            call.respond(HttpStatusCode.Created, services.accounts.signup(request))
        }
        post("/auth/login") {
            val request = call.receive<LoginRequest>()
            services.signInLimits.check(call.request.origin.remoteAddress, request.email)
            call.respond(services.accounts.login(request))
        }
        post("/auth/password-reset/request") {
            val mailer = services.mail
                ?: throw ApiProblem(HttpStatusCode.ServiceUnavailable, ErrorCodes.PASSWORD_RESET_UNAVAILABLE)
            val req = call.receive<PasswordResetRequest>()
            services.signInLimits.check(call.request.origin.remoteAddress, req.email)
            val issue = services.accounts.createPasswordReset(req.email)
            if (issue != null) {
                try {
                    mailer.send(
                        to = issue.email,
                        subject = "UNSTPB eTimetable - Cod resetare parolă",
                        body = """
                            Codul tău de resetare a parolei pentru UNSTPB eTimetable este: ${issue.code}

                            Codul este valabil 15 minute. Dacă nu ai cerut resetarea parolei, poți ignora acest mesaj.
                        """.trimIndent(),
                    )
                } catch (e: Exception) {
                    call.application.log.warn("Failed to send password reset email", e)
                }
            }
            call.respond(HttpStatusCode.NoContent)
        }
        post("/auth/password-reset/confirm") {
            val req = call.receive<PasswordResetConfirm>()
            services.signInLimits.check(call.request.origin.remoteAddress, req.email)
            services.accounts.confirmPasswordReset(req.email, req.code, req.newPassword)
            call.respond(HttpStatusCode.NoContent)
        }

        authenticate(STUDENT_AUTH) {
            post("/timetable-reports") {
                val request = call.receive<TimetableReportRequest>()
                try {
                    val receipt = services.reports.submit(call.studentId(), request, services.datasets.current())
                    call.respond(HttpStatusCode.Created, receipt)
                } catch (e: ReportLimitExceeded) {
                    call.response.header(HttpHeaders.RetryAfter, e.retryAfterSeconds)
                    call.respond(HttpStatusCode.TooManyRequests, ApiError(ErrorCodes.TOO_MANY_REQUESTS))
                }
            }
            post("/auth/logout") {
                call.bearerToken()?.let { services.accounts.logout(it) }
                call.respond(HttpStatusCode.NoContent)
            }
            get("/me") { call.respond(services.accounts.profile(call.studentId())) }
            put("/me") {
                val dataset = services.datasets.current()?.dataset
                val saved = services.accounts.profile(call.studentId())
                val profile = withoutRemovedClasses(call.receive<Profile>(), saved, dataset)
                checkProfile(profile, dataset, saved)
                services.accounts.saveProfile(call.studentId(), profile)
                // the answer is what was stored, so the app forgets the removed classes too
                call.respond(profile)
            }
            rateLimit(PUSH_TOKEN_RATE_LIMIT) {
                put("/me/push-tokens/{token}") {
                    val token = call.pushToken()
                    val request = call.receive<PushTokenRequest>()
                    val session = call.bearerToken()
                        ?: throw ApiProblem(HttpStatusCode.Unauthorized, ApiError(ErrorCodes.UNAUTHORIZED))
                    services.pushTokens.register(call.studentId(), session, token, request.platform)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
            delete("/me/push-tokens/{token}") {
                services.pushTokens.remove(call.studentId(), call.pushToken())
                call.respond(HttpStatusCode.NoContent)
            }
            delete("/me") {
                services.accounts.delete(call.studentId())
                call.respond(HttpStatusCode.NoContent)
            }
            rateLimit(INTERACTION_RATE_LIMIT) {
                get("/polls/{pollId}") {
                    val pollId = call.parameters["pollId"].orEmpty()
                    call.respond(services.interactions.pollState(pollId, call.studentId()))
                }
                put("/polls/{pollId}/vote") {
                    val pollId = call.parameters["pollId"].orEmpty()
                    val body = call.receive<PollVoteRequest>()
                    call.respond(services.interactions.vote(pollId, call.studentId(), body.optionIds))
                }
                get("/forms/{formId}/me") {
                    val formId = call.parameters["formId"].orEmpty()
                    call.respond(services.interactions.formSubmission(formId, call.studentId()))
                }
                post("/forms/{formId}/responses") {
                    val formId = call.parameters["formId"].orEmpty()
                    val body = call.receive<FormSubmitRequest>()
                    call.respond(
                        HttpStatusCode.Created,
                        services.interactions.submitForm(formId, call.studentId(), body.answers),
                    )
                }
            }
        }
    }
}

private fun RoutingCall.studentId(): UUID = principal<StudentPrincipal>()?.studentId
    ?: throw ApiProblem(HttpStatusCode.Unauthorized, ApiError(ErrorCodes.UNAUTHORIZED))

private fun RoutingCall.pushToken(): String {
    val token = parameters["token"].orEmpty()
    if (token.isBlank() || token.length > MAX_PUSH_TOKEN) {
        throw ApiProblem(HttpStatusCode.BadRequest, ErrorCodes.BAD_REQUEST)
    }
    return token
}

private fun RoutingCall.bearerToken(): String? =
    request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")?.trim()

private fun sha256Hex(text: String) =
    java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** JSON whose bytes are ready to send; naming the encoding here keeps Compression from doing it again. */
private class EncodedJson(private val bytes: ByteArray, gzip: Boolean) : OutgoingContent.ByteArrayContent() {
    override val contentType = ContentType.Application.Json
    override val contentLength = bytes.size.toLong()
    override val headers = if (gzip) headersOf(HttpHeaders.ContentEncoding, "gzip") else Headers.Empty
    override fun bytes() = bytes
}
