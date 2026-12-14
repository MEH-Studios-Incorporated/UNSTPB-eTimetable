// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import net.mehstudios.etimetable.server.timetable.TimetableSheet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdminLanguageTest {
    private fun withApp(
        password: String = "parola-admin-12",
        block: suspend ApplicationTestBuilder.(Services, HttpClient) -> Unit,
    ) = testApplication {
        val services = Services(TestPostgres.freshDatabase())
        services.admins.bootstrap("admin@faima.test", password)
        application { module(services) }
        val browser = createClient {
            install(HttpCookies)
            sameSite()
            followRedirects = false
        }
        block(services, browser)
    }

    private suspend fun HttpClient.login(password: String = "parola-admin-12") = submitForm(
        "/admin/login",
        parameters {
            append("email", "admin@faima.test")
            append("password", password)
        },
    )

    @Test
    fun adminDefaultsToRomanian() = withApp { _, browser ->
        val loginPage = browser.get("/admin/login")
        assertEquals(HttpStatusCode.OK, loginPage.status)
        val loginHtml = loginPage.bodyAsText()
        assertTrue("""<html lang="ro">""" in loginHtml)
        assertTrue("Conectează-te" in loginHtml)

        assertEquals(HttpStatusCode.Found, browser.login().status)
        val overview = browser.get("/admin")
        assertEquals(HttpStatusCode.OK, overview.status)
        val overviewHtml = overview.bodyAsText()
        assertTrue("""<html lang="ro">""" in overviewHtml)
        assertTrue("Prezentare" in overviewHtml)
    }

    @Test
    fun postAdminLangSetsCookieAndGuardsRedirects() = withApp { _, browser ->
        val safe = browser.submitForm(
            "/admin/lang",
            parameters {
                append("lang", "en")
                append("next", "/admin/semesters?tab=1")
            },
        )
        assertEquals(HttpStatusCode.Found, safe.status)
        assertEquals("/admin/semesters?tab=1", safe.headers[HttpHeaders.Location])
        val cookieHeader = safe.headers.getAll(HttpHeaders.SetCookie).orEmpty().joinToString(";")
        assertTrue("ett_lang=en" in cookieHeader, cookieHeader)
        assertTrue("Path=/" in cookieHeader, cookieHeader)

        val protoRelative = browser.submitForm(
            "/admin/lang",
            parameters {
                append("lang", "en")
                append("next", "//evil.com/phish")
            },
        )
        assertEquals(HttpStatusCode.Found, protoRelative.status)
        assertEquals("/admin", protoRelative.headers[HttpHeaders.Location])

        val absoluteUrl = browser.submitForm(
            "/admin/lang",
            parameters {
                append("lang", "ro")
                append("next", "https://evil.com/phish")
            },
        )
        assertEquals(HttpStatusCode.Found, absoluteUrl.status)
        assertEquals("/admin", absoluteUrl.headers[HttpHeaders.Location])
    }

    @Test
    fun englishCookieTranslatesAdminSections() = withApp { _, browser ->
        assertEquals(HttpStatusCode.Found, browser.login().status)
        browser.submitForm(
            "/admin/semesters",
            parameters {
                append("id", "2026-1")
                append("name_ro", "Semestrul 1, 2026-2027")
                append("name_en", "Semester 1, 2026-2027")
                append("first_day", "2026-09-28")
                append("last_day", "2027-01-15")
            },
        )
        browser.importThroughWizard("2026-1", TimetableSheet.export(sampleDataset()))
        browser.submitForm("/admin/semesters/2026-1/current", parameters { })

        browser.submitForm(
            "/admin/lang",
            parameters {
                append("lang", "en")
                append("next", "/admin")
            },
        )

        val checks = listOf(
            "/admin" to "Overview",
            "/admin/semesters" to "Semesters",
            "/admin/semesters/2026-1/schedule" to "Timetable",
            "/admin/announcements" to "Announcements",
            "/admin/events" to "Events",
            "/admin/reports" to "Timetable reports",
            "/admin/students" to "Students",
            "/admin/admins" to "Admins",
            "/admin/api-tokens" to "API tokens",
            "/admin/server" to "Server",
            "/admin/audit" to "Audit log",
        )
        checks.forEach { (path, expectedTitle) ->
            val res = browser.get(path)
            assertEquals(HttpStatusCode.OK, res.status, "Expected 200 for $path")
            val body = res.bodyAsText()
            assertTrue("""<html lang="en">""" in body, "Expected lang=\"en\" on $path")
            assertTrue(expectedTitle in body, "Expected \"$expectedTitle\" on $path")
        }

        // Signed-out login screen also respects ett_lang=en
        val anon = createClient {
            install(HttpCookies)
            sameSite()
            followRedirects = false
        }
        val loginEn = anon.get("/admin/login") { header(HttpHeaders.Cookie, "ett_lang=en") }
        assertEquals(HttpStatusCode.OK, loginEn.status)
        val loginBody = loginEn.bodyAsText()
        assertTrue("""<html lang="en">""" in loginBody)
        assertTrue("Sign in" in loginBody)
    }

    @Test
    fun temporaryPasswordAccountPageRespectsEnglishCookie() = withApp(password = "parola-dev") { _, browser ->
        assertEquals(HttpStatusCode.Found, browser.login("parola-dev").status)
        val switched = browser.submitForm(
            "/admin/lang",
            parameters {
                append("lang", "en")
                append("next", "/admin/account")
            },
        )
        assertEquals(HttpStatusCode.Found, switched.status)
        val account = browser.get("/admin/account")
        assertEquals(HttpStatusCode.OK, account.status)
        val body = account.bodyAsText()
        assertTrue("""<html lang="en">""" in body)
        assertTrue("My account" in body)
        assertTrue("Choose a new password before continuing." in body)
    }

    @Test
    fun publicPagesSyncLanguageCookie() = withApp { _, browser ->
        val landingEn = browser.get("/?lang=en")
        assertEquals(HttpStatusCode.OK, landingEn.status)
        assertTrue("""<html lang="en">""" in landingEn.bodyAsText())
        val setCookieEn = landingEn.headers.getAll(HttpHeaders.SetCookie).orEmpty().joinToString(";")
        assertTrue("ett_lang=en" in setCookieEn, setCookieEn)

        val deleteEn = browser.get("/sterge-contul")
        assertEquals(HttpStatusCode.OK, deleteEn.status)
        assertTrue("""<html lang="en">""" in deleteEn.bodyAsText())

        val landingRo = browser.get("/?lang=ro")
        assertEquals(HttpStatusCode.OK, landingRo.status)
        assertTrue("""<html lang="ro">""" in landingRo.bodyAsText())
        val setCookieRo = landingRo.headers.getAll(HttpHeaders.SetCookie).orEmpty().joinToString(";")
        assertTrue("ett_lang=ro" in setCookieRo, setCookieRo)
    }

    @Test
    fun passwordVisibilityTogglesAcrossWeb() = withApp { _, browser ->
        val login = browser.get("/admin/login")
        assertEquals(HttpStatusCode.OK, login.status)
        val loginHtml = login.bodyAsText()
        assertTrue(".pw-wrap" in loginHtml)
        assertTrue("file-selector-button" in loginHtml)

        val adminJs = browser.get("/admin/static/admin.js")
        assertEquals(HttpStatusCode.OK, adminJs.status)
        val js = adminJs.bodyAsText()
        assertTrue("pw-toggle" in js)
        assertTrue("Arată parola" in js && "Show password" in js)
        assertTrue("DataTransfer" in js)
        assertTrue("data-gallery-remove" in js)
        assertTrue("data-gallery-up" in js)
        assertTrue("data-pending-remove" in js)

        val fontRes = browser.get("/admin/static/libre-franklin.ttf")
        assertEquals(HttpStatusCode.OK, fontRes.status)
        val cacheHeader = fontRes.headers[HttpHeaders.CacheControl].orEmpty()
        assertTrue("86400" in cacheHeader, cacheHeader)

        val deleteRo = browser.get("/sterge-contul?lang=ro").bodyAsText()
        assertTrue("data-pw-toggle" in deleteRo)
        assertTrue("Arată parola" in deleteRo)

        val deleteEn = browser.get("/sterge-contul?lang=en").bodyAsText()
        assertTrue("data-pw-toggle" in deleteEn)
        assertTrue("Show password" in deleteEn)

        assertEquals(HttpStatusCode.Found, browser.login().status)
        val composeHtml = browser.get("/admin/announcements/new").bodyAsText()
        assertTrue("data-gallery-pending" in composeHtml)
        assertTrue("data-gallery-count" in composeHtml)
        assertTrue("data-gallery-limit" in composeHtml)
    }

    @Test
    fun rejectsControlCharsInRedirectTargetAndDisablesSwitchOnPostPages() = withApp { _, browser ->
        val failedLogin = browser.submitForm(
            "/admin/login",
            parameters {
                append("email", "admin@faima.test")
                append("password", "wrong-password")
            },
        )
        assertEquals(HttpStatusCode.Unauthorized, failedLogin.status)
        val loginPostHtml = failedLogin.bodyAsText()
        assertTrue(
            """<button type="submit" class="secondary small" disabled="disabled"""" in loginPostHtml,
            loginPostHtml,
        )

        assertEquals(HttpStatusCode.Found, browser.login().status)

        listOf("/\t/evil.com", "/admin\r\nfoo", "//evil.com").forEach { badNext ->
            val res = browser.submitForm(
                "/admin/lang",
                parameters {
                    append("lang", "en")
                    append("next", badNext)
                },
            )
            assertEquals(HttpStatusCode.Found, res.status)
            assertEquals("/admin", res.headers[HttpHeaders.Location])
        }

        // POST-rendered validation error disables the language switch button so GET will not discard input
        val failedCreate = browser.submitFormWithBinaryData(
            "/admin/announcements",
            formData {
                append("title", "")
                append("body", "Corp")
                append("author", "Secretariat")
            },
        )
        assertEquals(HttpStatusCode.OK, failedCreate.status)
        val postHtml = failedCreate.bodyAsText()
        assertTrue("""<button type="submit" class="secondary small" disabled="disabled"""" in postHtml, postHtml)
    }
}
