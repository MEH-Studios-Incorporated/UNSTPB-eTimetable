// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.api.TimetableReportRequest
import net.mehstudios.etimetable.server.accounts.Passwords
import net.mehstudios.etimetable.server.admin.AdminRole
import net.mehstudios.etimetable.server.admin.AuditCategory
import net.mehstudios.etimetable.server.admin.SupportAccount
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SupportRoleTest {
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

    private val supportPassword = "support-secret-passphrase"

    private fun withDashboard(block: suspend ApplicationTestBuilder.(Services) -> Unit) = testApplication {
        val services = Services(TestPostgres.freshDatabase(), setup = setup)
        services.admins.bootstrap("admin@faima.test", "parola-admin")
        services.admins.create("editor@faima.test", "parola-de-test", AdminRole.EDITOR)
        services.admins.ensureSupportAccount(SupportAccount.EMAIL, Passwords.hash(supportPassword))
        application { module(services) }
        block(services)
    }

    private fun ApplicationTestBuilder.browser(): HttpClient = createClient {
        install(HttpCookies)
        sameSite()
        followRedirects = false
    }

    private suspend fun ApplicationTestBuilder.signedIn(email: String, password: String) = browser().also {
        it.submitForm(
            "/admin/login",
            parameters {
                append("email", email)
                append("password", password)
            },
        )
    }

    @Test
    fun supportSeesEverythingButStudents() = withDashboard { services ->
        services.audit.record(null, "admin@faima.test", AuditCategory.ANNOUNCEMENTS, "a publicat anunțul Examene")
        services.audit.record(null, "admin@faima.test", AuditCategory.STUDENTS, "a șters studentul ana@stud.test")
        val support = signedIn(SupportAccount.EMAIL, supportPassword)

        listOf(
            "/admin/semesters",
            "/admin/announcements",
            "/admin/reports",
            "/admin/admins",
            "/admin/api-tokens",
            "/admin/server",
            "/admin/audit",
        ).forEach { path -> assertEquals(HttpStatusCode.OK, support.get(path).status, path) }

        // the one thing support cannot reach: the students' personal data
        assertEquals(HttpStatusCode.Forbidden, support.get("/admin/students").status)
        assertEquals(HttpStatusCode.Forbidden, support.submitForm("/admin/students/1/delete").status)

        val server = support.get("/admin/server").bodyAsText()
        assertTrue("href=\"/admin/admins\"" in server)
        assertTrue("href=\"/admin/server\"" in server)
        assertFalse("href=\"/admin/students\"" in server)

        // the log hides student entries even when the filter asks for them
        val students = support.get("/admin/audit?category=students").bodyAsText()
        assertTrue("anunțul Examene" in students)
        assertFalse("ana@stud.test" in students)
        val all = support.get("/admin/audit").bodyAsText()
        assertFalse("ana@stud.test" in all)
    }

    @Test
    fun theSupportAccountCannotBeChangedFromTheDashboard() = withDashboard { services ->
        val support = services.admins.list().single { it.isSupport }
        assertEquals(AdminRole.SUPPORT, support.role)
        val admin = signedIn("admin@faima.test", "parola-admin")

        // it shows on the Administratori page, but with no controls to change it
        assertTrue(SupportAccount.EMAIL in admin.get("/admin/admins").bodyAsText())
        listOf("/disable", "/delete", "/role", "/two-step/reset", "/sessions/end").forEach { action ->
            assertEquals(
                HttpStatusCode.Forbidden,
                admin.submitForm("/admin/admins/${support.id}$action", parameters { append("role", "admin") }).status,
                action,
            )
        }
        assertEquals(
            HttpStatusCode.Forbidden,
            admin.submitForm("/admin/admins/${support.id}/password").status,
        )
        // still support, still active, after all of that
        val after = services.admins.list().single { it.isSupport }
        assertEquals(AdminRole.SUPPORT, after.role)
        assertFalse(after.disabled)

        // and the machine reset refuses it too
        assertTrue(runCatching { services.admins.resetFromMachine(SupportAccount.EMAIL) }.isFailure)
    }

    @Test
    fun ensureSupportAccountIsIdempotentAndRewritesTheHash() = withDashboard { services ->
        val first = services.admins.list().single { it.isSupport }
        // a second call makes no new account and restores the shipped email and hash
        assertFalse(services.admins.ensureSupportAccount())
        val accounts = services.admins.list().filter { it.isSupport }
        assertEquals(1, accounts.size)
        assertEquals(first.id, accounts.single().id)
        assertEquals(SupportAccount.EMAIL, accounts.single().email)
    }

    @Test
    fun theFirstAdministratorIsMadeEvenWhenSupportCameFirst() = kotlinx.coroutines.runBlocking {
        // a first start without ETT_ADMIN_* provisions only support; the next start still makes the admin
        val services = Services(TestPostgres.freshDatabase(), setup = setup)
        services.admins.ensureSupportAccount()
        assertTrue(services.admins.bootstrap("admin@faima.test", "parola-admin"))
        assertFalse(services.admins.bootstrap("altul@faima.test", "parola-admin"))
        assertEquals(AdminRole.ADMIN, services.admins.list().single { it.email == "admin@faima.test" }.role)
    }

    @Test
    fun supportSkipsForcedTwoStep() = withDashboard { services ->
        requireTwoStepInDatabase(services.db)
        // an editor is sent to set up two-step; support is not
        val editor = signedIn("editor@faima.test", "parola-de-test")
        assertEquals("/admin/account/two-step", editor.get("/admin/semesters").headers["Location"])
        val support = signedIn(SupportAccount.EMAIL, supportPassword)
        assertEquals(HttpStatusCode.OK, support.get("/admin/server").status)
    }

    @Test
    fun theDiagnosticDownloadHasNoSecrets() = withDashboard {
        val support = signedIn(SupportAccount.EMAIL, supportPassword)
        val response = support.get("/admin/server/diagnostics")
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(
            response.headers["Content-Disposition"]?.contains("etimetable-diagnostic") == true,
        )
        val text = response.bodyAsText()
        assertTrue("eTimetable diagnostic" in text)
        assertTrue("ETT_DB_PASSWORD = (setată)" in text)
        listOf("db-secret", "first-secret", "key-secret", "in-url").forEach { assertFalse(it in text, it) }
    }

    @Test
    fun supportCannotSeeTheReporterIdentity() = withDashboard { services ->
        services.datasets.replace(sampleDataset(), makeCurrent = true)
        val signup = services.accounts.signup(
            SignupRequest("ana@stud.upb.ro", "parola-buna", "Ana", "Pop", "0712345678"),
        )
        val studentId = services.accounts.studentFor(signup.token)!!
        val activity = sampleDataset().activities.first().id
        services.reports.submit(
            studentId,
            TimetableReportRequest("2026-1", activity, "Sala este incorectă."),
            services.datasets.current(),
        )

        // an administrator sees who sent it
        val admin = signedIn("admin@faima.test", "parola-admin")
        assertTrue("ana@stud.upb.ro" in admin.get("/admin/reports").bodyAsText())

        // support sees the problem but not the student
        val support = signedIn(SupportAccount.EMAIL, supportPassword)
        val page = support.get("/admin/reports").bodyAsText()
        assertTrue("Student (ascuns pentru suport)" in page)
        assertFalse("ana@stud.upb.ro" in page)
        assertFalse("Ana Pop" in page)

        val csv = support.get("/admin/reports.csv").bodyAsText()
        assertFalse("ana@stud.upb.ro" in csv)

        // and support cannot use the search box to confirm an address
        assertFalse(
            "Student (ascuns pentru suport)" in support.get("/admin/reports?q=ana@stud.upb.ro").bodyAsText(),
        )
        assertTrue("ana@stud.upb.ro" in admin.get("/admin/reports?q=ana@stud.upb.ro").bodyAsText())
    }

    private suspend fun requireTwoStepInDatabase(db: DataSource) {
        db.connection.use { c ->
            c.prepareStatement(
                "INSERT INTO dashboard_setting (key, value, changed_by_email) VALUES ('require_two_step', 'true', 'test')",
            ).use { it.executeUpdate() }
        }
    }
}
