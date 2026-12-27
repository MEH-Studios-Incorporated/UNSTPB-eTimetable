// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.mehstudios.etimetable.api.PushFields
import net.mehstudios.etimetable.server.push.ApnsKey
import net.mehstudios.etimetable.server.push.ApnsKeyRefused
import net.mehstudios.etimetable.server.push.ApnsSender
import net.mehstudios.etimetable.server.push.HttpPost
import net.mehstudios.etimetable.server.push.HttpReply
import net.mehstudios.etimetable.server.push.PushResult
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ApnsSenderTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()
    private val base64 = Base64.getEncoder().encodeToString(keys.private.encoded)

    // as `tr -d '\n' < AuthKey_ABC.p8` leaves it
    private val settings = mapOf(
        "ETT_APNS_KEY" to "-----BEGIN PRIVATE KEY-----$base64-----END PRIVATE KEY-----",
        "ETT_APNS_KEY_ID" to "ABC1234567",
        "ETT_APNS_TEAM_ID" to "TEAM123456",
    )
    private val phone = "0a".repeat(32)
    private val message = mapOf(
        PushFields.KIND to PushFields.KIND_ANNOUNCEMENT,
        PushFields.ID to "a1",
        PushFields.TITLE to "Sesiune",
        PushFields.TEXT to "Orarul \"nou\".",
    )

    private val calls = mutableListOf<Triple<String, Map<String, String>, String>>()
    private var now = Instant.parse("2026-10-28T09:36:00Z")

    /** Plays Apple with [answers] in turn, repeating the last; null is a lost connection. */
    private fun sender(vararg answers: HttpReply?, sandbox: String = ""): ApnsSender {
        val left = ArrayDeque(answers.toList())
        val http = HttpPost { url, headers, body ->
            calls += Triple(url, headers, body)
            (if (left.size > 1) left.removeFirst() else left.first()) ?: throw IOException("GOAWAY")
        }
        val clock = object : Clock {
            override fun now() = this@ApnsSenderTest.now
        }
        val key = ApnsKey.fromSettings(settings + ("ETT_APNS_SANDBOX" to sandbox))!!
        return ApnsSender(key, http, clock, wait = {})
    }

    private fun refusal(status: Int, reason: String) = HttpReply(status, """{"reason":"$reason"}""")

    @Test
    fun signsInAndSendsAnAlertThatAlsoWakesTheApp() = runBlocking {
        val sender = sender(HttpReply(200, ""))
        assertEquals(PushResult.SENT, sender.send(phone, message))

        val (url, headers, body) = calls.single()
        assertEquals("https://api.push.apple.com/3/device/$phone", url)
        assertEquals("net.mehstudios.etimetable", headers["apns-topic"])
        assertEquals("a1", headers["apns-collapse-id"])
        val (header, claims, signature) = headers.getValue("authorization").removePrefix("bearer ").split('.')
        val verified = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initVerify(keys.public)
            update("$header.$claims".toByteArray())
            verify(Base64.getUrlDecoder().decode(signature))
        }
        assertTrue(verified, "bad signature")
        assertEquals("""{"alg":"ES256","kid":"ABC1234567"}""", String(Base64.getUrlDecoder().decode(header)))
        assertEquals(
            """{"iss":"TEAM123456","iat":${now.epochSeconds}}""",
            String(Base64.getUrlDecoder().decode(claims)),
        )

        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals("a1", json.getValue("id").jsonPrimitive.content)
        val aps = json.getValue("aps").jsonObject
        assertEquals("Orarul \"nou\".", aps.getValue("alert").jsonObject.getValue("body").jsonPrimitive.content)
        assertEquals("1", aps.getValue("content-available").jsonPrimitive.content)
    }

    @Test
    fun keepsItsSignInFor40Minutes() = runBlocking {
        val sender = sender(HttpReply(200, ""))
        sender.send(phone, message)
        now += 39.minutes
        sender.send(phone, message)
        now += 1.minutes
        sender.send(phone, message)
        val (first, second, third) = calls.map { it.second["authorization"] }
        assertEquals(first, second)
        assertNotEquals(second, third)
    }

    @Test
    fun onlyARemovedAppLosesItsToken() = runBlocking {
        assertEquals(PushResult.GONE, sender(refusal(410, "Unregistered")).send(phone, message))
        // also what a wrong ETT_APNS_SANDBOX looks like
        assertEquals(PushResult.FAILED, sender(refusal(400, "BadDeviceToken")).send(phone, message))
        assertFailsWith<ApnsKeyRefused> { sender(refusal(403, "InvalidProviderToken")).send(phone, message) }
        Unit
    }

    @Test
    fun aTokenThatIsNotHexNeverReachesTheAddress() = runBlocking {
        assertEquals(PushResult.GONE, sender(HttpReply(200, "")).send("../../3/device/x?", message))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aBusyGatewayOrALostConnectionIsTriedAgain() = runBlocking {
        assertEquals(PushResult.SENT, sender(refusal(503, "Shutdown"), null, HttpReply(200, "")).send(phone, message))
        assertEquals(3, calls.size)
        assertFailsWith<IOException> { sender(null).send(phone, message) }
        Unit
    }

    @Test
    fun theSandboxIsForAppsFromXcode() = runBlocking {
        sender(HttpReply(200, ""), sandbox = "true").send(phone, message)
        assertTrue(calls.single().first.startsWith("https://api.sandbox.push.apple.com/"))
    }

    @Test
    fun wrongSettingsAreNamedWithoutTheKey() {
        assertNull(ApnsKey.fromSettings(mapOf("ETT_APNS_KEY" to "")))
        val missing = assertFailsWith<IllegalStateException> { ApnsKey.fromSettings(settings - "ETT_APNS_TEAM_ID") }
        assertTrue("ETT_APNS_TEAM_ID" in missing.message.orEmpty(), missing.message)
        val cut = settings + ("ETT_APNS_KEY" to "-----BEGIN PRIVATE KEY-----${base64.take(40)}")
        val message = assertFailsWith<IllegalStateException> { ApnsKey.fromSettings(cut) }.message.orEmpty()
        assertTrue("ETT_APNS_KEY" in message, message)
        assertFalse(base64.take(20) in message, message)
    }
}
