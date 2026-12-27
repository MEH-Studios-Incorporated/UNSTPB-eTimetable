// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.push

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import net.mehstudios.etimetable.api.PushFields
import org.slf4j.LoggerFactory
import java.io.IOException
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The iOS app's bundle id, which Apple calls the topic. */
private const val TOPIC = "net.mehstudios.etimetable"

/** Tries after the first one for a 429, a 5xx or a lost connection. */
private const val RETRIES = 2

/** Apple takes a token for an hour and refuses one renewed more often than every 20 minutes. */
private val TOKEN_LIFETIME = 40.minutes

/** What iOS hands out is hex. A token goes in the address, so nothing else may reach it. */
private val TOKEN_FORM = Regex("[0-9a-fA-F]{32,512}")

/** Apple refused the key, so no iPhone can be reached until the deployment changes it. */
class ApnsKeyRefused(status: Int, reason: String) : NoAccessToken("Apple refused the push key ($status $reason)")

/** An APNs key from the Apple developer account; [sandbox] is for apps installed from Xcode. */
class ApnsKey(val keyId: String, val teamId: String, val privateKey: PrivateKey, val sandbox: Boolean) {
    companion object {
        /**
         * The key from its settings, or null when none is set. The errors name the setting
         * and quote nothing of the key, because they end up in the startup log.
         */
        fun fromSettings(settings: Map<String, String>): ApnsKey? {
            val names = listOf("ETT_APNS_KEY", "ETT_APNS_KEY_ID", "ETT_APNS_TEAM_ID")
            val (key, keyId, teamId) = names.map { settings[it]?.trim().orEmpty() }
            if (key.isEmpty() && keyId.isEmpty() && teamId.isEmpty()) return null
            val missing = names.filter { settings[it].isNullOrBlank() }
            check(missing.isEmpty()) { "Push for iPhones also needs ${missing.joinToString(", ")}" }
            val sandbox = when (settings["ETT_APNS_SANDBOX"]?.trim()?.lowercase()) {
                null, "", "false" -> false
                "true" -> true
                else -> error("ETT_APNS_SANDBOX must be true or false")
            }
            val privateKey = try {
                // on one line in the settings, so the header is cut out and not skipped as a line
                val base64 = key.replace(Regex("-----[A-Z ]+-----"), "").replace("\\n", "")
                KeyFactory.getInstance(
                    "EC",
                ).generatePrivate(PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(base64)))
            } catch (_: Exception) {
                error("ETT_APNS_KEY is not the content of an APNs key file (AuthKey_....p8)")
            }
            return ApnsKey(keyId, teamId, privateKey, sandbox)
        }
    }
}

/** iPhones through Apple's push service, signed in with a token made from [key]. */
class ApnsSender(
    private val key: ApnsKey,
    // Apple speaks only HTTP/2, which the JDK's client picks by itself
    private val http: HttpPost = JdkHttpPost(),
    private val clock: Clock = Clock.System,
    private val wait: suspend (Duration) -> Unit = { delay(it) },
) : PushSender {
    private val log = LoggerFactory.getLogger(ApnsSender::class.java)
    private val host = if (key.sandbox) "api.sandbox.push.apple.com" else "api.push.apple.com"
    private val lock = Mutex()
    private var current: Pair<String, Instant>? = null

    val teamId: String get() = key.teamId

    override suspend fun send(token: String, data: Map<String, String>): PushResult {
        if (!TOKEN_FORM.matches(token)) return PushResult.GONE
        repeat(RETRIES + 1) { attempt ->
            if (attempt > 0) wait(1.seconds * attempt)
            val reply = try {
                post(token, data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (attempt == RETRIES) throw e
                return@repeat
            }
            when {
                reply.status == 200 -> return PushResult.SENT
                // the app was removed from the phone
                reply.status == 410 -> return PushResult.GONE
                reply.status == 403 -> throw ApnsKeyRefused(reply.status, reasonOf(reply))
                (reply.status == 429 || reply.status in 500..599) && attempt < RETRIES -> Unit
                else -> {
                    // BadDeviceToken too: it is also the answer when ETT_APNS_SANDBOX is wrong,
                    // and forgetting every phone for that could not be undone
                    log.warn("Apple answered {}: {}", reply.status, reasonOf(reply))
                    return PushResult.FAILED
                }
            }
        }
        return PushResult.FAILED
    }

    private suspend fun post(token: String, data: Map<String, String>): HttpReply {
        val id = data[PushFields.ID].orEmpty()
        val event = data[PushFields.KIND] == PushFields.KIND_EVENT
        return http.post(
            "https://$host/3/device/$token",
            mapOf(
                "authorization" to "bearer ${signIn()}",
                "apns-topic" to TOPIC,
                "apns-push-type" to "alert",
                "apns-priority" to "10",
                // the notification's name on the phone, which the app needs to take it back
                "apns-collapse-id" to if (event) "event:$id" else id,
            ),
            messageJson(data),
        )
    }

    private fun messageJson(data: Map<String, String>): String = buildJsonObject {
        putJsonObject("aps") {
            putJsonObject("alert") {
                put("title", data[PushFields.TITLE])
                put("body", data[PushFields.TEXT])
            }
            put("sound", "default")
            put("thread-id", data[PushFields.KIND])
            // wakes the app to sync, so the post is on the phone when the notification is tapped
            put("content-available", 1)
        }
        put(PushFields.KIND, data[PushFields.KIND])
        put(PushFields.ID, data[PushFields.ID])
    }.toString()

    private suspend fun signIn(): String = lock.withLock {
        val now = clock.now()
        current?.let { (token, made) -> if (now < made + TOKEN_LIFETIME) return token }
        val header = """{"alg":"ES256","kid":"${key.keyId}"}"""
        val claims = """{"iss":"${key.teamId}","iat":${now.epochSeconds}}"""
        val unsigned = "${base64Url(header.toByteArray())}.${base64Url(claims.toByteArray())}"
        // the two numbers one after the other, as JWT wants them, not in Java's usual DER
        val signature = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initSign(key.privateKey)
            update(unsigned.toByteArray())
            sign()
        }
        "$unsigned.${base64Url(signature)}".also { current = it to now }
    }

    private fun reasonOf(reply: HttpReply): String = runCatching {
        ((Json.parseToJsonElement(reply.body) as JsonObject)["reason"] as JsonPrimitive).contentOrNull
    }.getOrNull() ?: "without a reason"
}
