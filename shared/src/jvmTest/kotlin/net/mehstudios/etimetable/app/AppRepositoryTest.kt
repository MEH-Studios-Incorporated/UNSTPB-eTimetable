// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.app

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import net.mehstudios.etimetable.SampleData
import net.mehstudios.etimetable.api.ApiClient
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.PushPlatform
import net.mehstudios.etimetable.model.Enrollment
import net.mehstudios.etimetable.model.Profile
import net.mehstudios.etimetable.store.inMemoryStore
import net.mehstudios.etimetable.sync.Sync
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppRepositoryTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = inMemoryStore()
    private val session = MemorySession()
    private var online = true
    private var refuseProfile = false
    private var serverProfile = Profile(firstName = "Ana", lastName = "Pop")
    private val loggedOut = mutableListOf<String?>()

    /** Runs once, after the server has read the profile and before its answer reaches the phone. */
    private var beforeProfileArrives: (suspend () -> Unit)? = null
    private var sessionExpired = false

    private val api = ApiClient(
        MockEngine { request ->
            if (!online) throw IOException("offline")
            when (request.url.encodedPath) {
                "/api/v1/auth/login" ->
                    if ("right" in request.body.toByteArray().decodeToString()) {
                        respond("""{"token":"t1"}""", headers = json)
                    } else {
                        respond("""{"code":"wrong_credentials"}""", HttpStatusCode.Unauthorized, json)
                    }
                "/api/v1/auth/logout" -> {
                    loggedOut += request.headers[HttpHeaders.Authorization]
                    respond("")
                }
                "/api/v1/me" -> {
                    if (request.method == HttpMethod.Put) {
                        if (refuseProfile) {
                            val body = """{"code":"clash","details":["a","b"]}"""
                            return@MockEngine respond(body, HttpStatusCode.Conflict, json)
                        }
                        serverProfile = AppJson.decodeFromString(request.body.toByteArray().decodeToString())
                    }
                    val answer = AppJson.encodeToString(serverProfile)
                    if (request.method == HttpMethod.Get) {
                        beforeProfileArrives?.let {
                            beforeProfileArrives = null
                            it()
                        }
                    }
                    if (sessionExpired) {
                        respond("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized, json)
                    } else {
                        respond(answer, headers = json)
                    }
                }
                "/api/v1/dataset" -> respond(AppJson.encodeToString(SampleData.dataset), headers = json)
                "/api/v1/announcements", "/api/v1/events" -> respond("[]", headers = json)
                else -> error("unexpected ${request.url}")
            }
        },
        "https://server.test",
    )

    /** A new one stands for the app being closed and opened again. */
    private fun repository() = AppRepository(store, api, Sync(api, store), session, pushPlatform = PushPlatform.IOS)

    @Test
    fun signingInDownloadsTheTimetable() = runTest {
        val repository = repository()
        assertEquals(ActionResult.Done, repository.signIn(" ana@test.ro ", "right", remember = true))
        val state = repository.state.value
        assertTrue(state.signedIn)
        assertEquals("ana@test.ro", state.email)
        assertEquals(SampleData.dataset, state.dataset)
        assertEquals("Ana Pop", state.profile?.fullName)
        assertFalse(state.lastSyncFailed)
    }

    @Test
    fun aWrongPasswordSignsNobodyIn() = runTest {
        val repository = repository()
        val result = repository.signIn("ana@test.ro", "wrong", remember = true)
        assertEquals(ActionResult.Refused(ErrorCodes.WRONG_CREDENTIALS), result)
        assertNull(session.token)
    }

    @Test
    fun withoutRememberMeTheSessionEndsWithTheApp() = runTest {
        repository().signIn("ana@test.ro", "right", remember = false)
        val reopened = repository()
        reopened.load()
        assertFalse(reopened.state.value.signedIn)
        reopened.refresh()
        assertEquals(listOf<String?>("Bearer t1"), loggedOut)
    }

    @Test
    fun withRememberMeItStays() = runTest {
        repository().signIn("ana@test.ro", "right", remember = true)
        val reopened = repository()
        reopened.load()
        assertTrue(reopened.state.value.signedIn)
    }

    @Test
    fun anOfflineChangeIsKeptAndSentLater() = runTest {
        val repository = repository()
        repository.signIn("ana@test.ro", "right", remember = true)
        online = false
        val changed = repository.state.value.profile!!.copy(enrollment = Enrollment.National("g1"))
        assertEquals(ActionResult.SavedOffline, repository.saveProfile(changed))
        assertTrue(repository.state.value.profileUnsent)
        assertFalse(repository.refresh())
        assertTrue(repository.state.value.lastSyncFailed)
        assertEquals(SampleData.dataset, repository.state.value.dataset)
        online = true
        assertTrue(repository.refresh())
        assertEquals(Enrollment.National("g1"), serverProfile.enrollment)
        assertFalse(repository.state.value.profileUnsent)
    }

    @Test
    fun aRefusedChangeKeepsTheOldProfile() = runTest {
        val repository = repository()
        repository.signIn("ana@test.ro", "right", remember = true)
        val before = repository.state.value.profile!!
        refuseProfile = true
        val result = repository.saveProfile(before.copy(enrollment = Enrollment.Erasmus(setOf("a", "b"))))
        assertEquals(ActionResult.Refused(ErrorCodes.CLASH, listOf("a", "b")), result)
        assertEquals(before, repository.state.value.profile)
    }

    @Test
    fun signingOutOfflineEndsTheSessionLater() = runTest {
        val repository = repository()
        repository.signIn("ana@test.ro", "right", remember = true)
        online = false
        repository.signOut()
        assertFalse(repository.state.value.signedIn)
        assertNull(repository.state.value.profile)
        assertEquals("t1", session.ended)
        online = true
        repository.refresh()
        assertEquals(listOf<String?>("Bearer t1"), loggedOut)
        assertNull(session.ended)
    }

    @Test
    fun aChangeSavedDuringASyncStays() = runTest {
        val repository = repository()
        repository.signIn("ana@test.ro", "right", remember = true)
        val changed = repository.state.value.profile!!.copy(enrollment = Enrollment.National("g1"))
        beforeProfileArrives = { assertEquals(ActionResult.Done, repository.saveProfile(changed)) }
        repository.refresh()
        assertEquals(changed, repository.state.value.profile)
    }

    @Test
    fun signingOutDuringASyncLeavesNothingOfTheStudent() = runTest {
        val repository = repository()
        repository.signIn("ana@test.ro", "right", remember = true)
        store.saveProfile(serverProfile, dirty = false)
        beforeProfileArrives = { repository.signOut() }
        repository.refresh()
        assertFalse(repository.state.value.signedIn)
        assertNull(repository.state.value.profile)
        assertNull(store.profile())
    }

    @Test
    fun signingOutDuringTheFirstSyncLeavesNothingOfTheStudent() = runTest {
        val repository = repository()
        beforeProfileArrives = { repository.signOut() }
        repository.signIn("ana@test.ro", "right", remember = true)
        assertNull(repository.state.value.profile)
        assertNull(store.profile())
    }

    @Test
    fun theOldSessionEndingDoesNotEndTheNextStudents() = runTest {
        val repository = repository()
        repository.signIn("ana@test.ro", "right", remember = true)
        beforeProfileArrives = {
            repository.signOut()
            session.save("t2", "dan@test.ro", remember = true)
            sessionExpired = true
        }
        repository.refresh()
        assertEquals("t2", session.token)
    }
}

private class MemorySession : SessionStore {
    var token: String? = null
    var ended: String? = null
    private var email: String? = null
    private var remember = false
    private var push: String? = null

    override suspend fun token() = token

    override suspend fun email() = email

    override suspend fun remember() = remember

    override suspend fun save(token: String, email: String, remember: Boolean) {
        this.token = token
        this.email = email
        this.remember = remember
    }

    override suspend fun pushToken() = push

    override suspend fun savePushToken(token: String) {
        push = token
    }

    override suspend fun endedSession() = ended

    override suspend fun forgetEndedSession() {
        ended = null
    }

    override suspend fun clear(ended: String?) {
        token = null
        email = null
        remember = false
        push = null
        this.ended = ended
    }
}
