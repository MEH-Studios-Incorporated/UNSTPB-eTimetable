// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import net.mehstudios.etimetable.server.admin.AdminRole
import net.mehstudios.etimetable.server.admin.AuditCategory
import net.mehstudios.etimetable.server.admin.AuditFilter
import net.mehstudios.etimetable.server.admin.bytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ItRoleTest {
    private val setup = ServerSetup(
        config = ServerConfig(
            port = 8080,
            database = DatabaseConfig(
                "jdbc:postgresql://db.example.test/etimetable?password=in-url",
                "etimetable",
                "db-secret",
            ),
            publicUrl = "https://etimetable.example.test",
            firstAdminPassword = "first-secret",
            fcmServiceAccount = "{\"private_key\":\"key-secret\"}",
        ),
        pushProject = "faima-etimetable",
    )

    private fun withDashboard(block: suspend ApplicationTestBuilder.(Services) -> Unit) = testApplication {
        val services = Services(TestPostgres.freshDatabase(), setup = setup)
        services.admins.bootstrap("admin@faima.test", "parola-admin")
        services.admins.create("it@faima.test", "parola-de-test", AdminRole.IT)
        services.admins.create("editor@faima.test", "parola-de-test", AdminRole.EDITOR)
        application { module(services) }
        block(services)
    }

    private fun ApplicationTestBuilder.browser(): HttpClient = createClient {
        install(HttpCookies)
        sameSite()
        followRedirects = false
    }

    private suspend fun ApplicationTestBuilder.signedIn(email: String, password: String = "parola-de-test") =
        browser().also {
            it.submitForm(
                "/admin/login",
                parameters {
                    append("email", email)
                    append("password", password)
                },
            )
        }

    private fun HttpResponse.location() = headers[HttpHeaders.Location]

    @Test
    fun itSeesTheServerAndTheSystemLogAndNothingElse() = withDashboard { services ->
        recordVersion(services, "0.4.0")
        services.audit.record(null, "admin@faima.test", AuditCategory.ANNOUNCEMENTS, "a publicat anunțul Examene")
        val it = signedIn("it@faima.test")

        assertEquals("/admin/server", it.get("/admin").location())
        val page = it.get("/admin/server").bodyAsText()
        assertTrue("Serverul rulează versiunea 0.4.0" in page)
        assertTrue("https://etimetable.example.test" in page)
        assertTrue("faima-etimetable" in page)
        // the sidebar has the two pages IT may open
        assertTrue("href=\"/admin/audit\"" in page)
        assertFalse("href=\"/admin/announcements\"" in page)
        assertFalse("href=\"/admin/students\"" in page)
        // secrets are only "set"
        listOf("db-secret", "first-secret", "key-secret", "in-url").forEach { assertFalse(it in page, it) }

        listOf(
            "/admin/semesters",
            "/admin/announcements",
            "/admin/events",
            "/admin/reports",
            "/admin/students",
            "/admin/admins",
            "/admin/api-tokens",
            "/admin/semesters/2026-1/export.csv",
        ).forEach { path -> assertEquals(HttpStatusCode.Forbidden, it.get(path).status, path) }
        assertEquals(
            HttpStatusCode.Forbidden,
            it.submitForm("/admin/announcements", parameters { append("title", "x") }).status,
        )
        assertEquals(HttpStatusCode.OK, it.get("/admin/account").status)

        // the log shows only what the server wrote, whatever the filter asks for
        val log = it.get("/admin/audit?category=announcements").bodyAsText()
        assertTrue("Serverul rulează versiunea 0.4.0" in log)
        assertFalse("anunțul Examene" in log)
    }

    @Test
    fun editorsDoNotSeeTheServer() = withDashboard { _ ->
        val editor = signedIn("editor@faima.test")
        assertEquals(HttpStatusCode.Forbidden, editor.get("/admin/server").status)
        assertEquals(HttpStatusCode.Forbidden, editor.get("/admin/audit").status)
        assertFalse("href=\"/admin/server\"" in editor.get("/admin/semesters").bodyAsText())
    }

    @Test
    fun anAdministratorMakesItAccountsAndSeesTheServer() = withDashboard { services ->
        val admin = signedIn("admin@faima.test", "parola-admin")
        assertEquals(HttpStatusCode.OK, admin.get("/admin/server").status)
        admin.submitForm(
            "/admin/admins",
            parameters {
                append("email", "retea@faima.test")
                append("role", "it")
            },
        )
        assertEquals(AdminRole.IT, services.admins.list().single { it.email == "retea@faima.test" }.role)
        assertTrue("a creat contul retea@faima.test (it)" in admin.get("/admin/audit").bodyAsText())

        // the last administrator cannot become IT
        val self = services.admins.list().single { it.email == "admin@faima.test" }
        assertTrue(runCatching { services.admins.setRole(self.id, AdminRole.IT) }.isFailure)
    }

    @Test
    fun theResetOnTheMachineLetsItBackIn() = withDashboard { services ->
        val self = services.admins.list().single { it.email == "admin@faima.test" }
        services.admins.create("al-doilea@faima.test", "parola-de-test", AdminRole.ADMIN)
        services.admins.setRole(self.id, AdminRole.EDITOR)
        services.admins.setDisabled(self.id, true)

        val reset = resetAdmin(services.admins, services.audit, " Admin@faima.test ")
        val password = reset.password
        assertFalse(reset.created)
        assertEquals("admin@faima.test", reset.email)
        val account = services.admins.list().single { it.email == "admin@faima.test" }
        assertEquals(AdminRole.ADMIN, account.role)
        assertFalse(account.disabled)
        assertEquals("/admin/account", signedIn("admin@faima.test", password).get("/admin").location())

        assertTrue(resetAdmin(services.admins, services.audit, "nou@faima.test").created)
        assertEquals(AdminRole.ADMIN, services.admins.list().single { it.email == "nou@faima.test" }.role)
        val log = services.audit.page(AuditFilter(category = AuditCategory.SYSTEM), 0, 10).map { it.summary }
        assertTrue(log.any { "Contul de administrator nou@faima.test a fost creat" in it })
        assertTrue(log.any { "Contul admin@faima.test a primit din nou acces de administrator" in it })
        assertFalse(log.any { password in it })
    }

    @Test
    fun sizesReadAsRomanianWritesThem() {
        assertEquals("512 B", bytes(512))
        assertEquals("12,4 MB", bytes(13_002_342))
        assertEquals("1,0 GB", bytes(1L shl 30))
    }
}
