// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.ParametersBuilder
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.LoginRequest
import net.mehstudios.etimetable.api.SessionResponse
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.WeekRule
import net.mehstudios.etimetable.server.admin.AdminRole
import net.mehstudios.etimetable.server.admin.AuditCategory
import net.mehstudios.etimetable.server.admin.AuditFilter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdminEditTest {
    private val semester = "/admin/semesters/2026-1"

    private fun withSemester(block: suspend ApplicationTestBuilder.(Services, HttpClient) -> Unit) = testApplication {
        val services = Services(TestPostgres.freshDatabase())
        services.admins.bootstrap("admin@faima.test", "parola-admin")
        services.datasets.replace(sampleDataset(), makeCurrent = true)
        application { module(services) }
        val browser = createClient {
            install(HttpCookies)
            sameSite()
            install(ContentNegotiation) { json(AppJson) }
            followRedirects = false
        }
        browser.submitForm(
            "/admin/login",
            parameters {
                append("email", "admin@faima.test")
                append("password", "parola-admin")
            },
        )
        block(services, browser)
    }

    private suspend fun HttpClient.dataset() = get("/api/v1/dataset").body<Dataset>()

    private suspend fun HttpClient.saveActivity(id: String?, change: ParametersBuilder.() -> Unit = {}) = submitForm(
        if (id == null) "$semester/activities" else "$semester/activities/${id.encodeURLParameter()}",
        parameters {
            append("subject", "calit")
            append("type", "LAB")
            append("day", "3")
            append("start", "12:00")
            append("end", "14:00")
            append("weeks", "toate")
            append("professor", "ilie")
            append("room", "BN212b")
            append("audience", "1541E/A")
            change()
        },
    )

    @Test
    fun aTeacherForAllLabsOfASubject() = withSemester { _, browser ->
        // the sample's labs all have an assistant, so "only where empty" changes nothing
        val onlyEmpty = parameters {
            append("type", "LAB")
            append("professor", "marinescu")
            append("only_empty", "on")
        }
        browser.submitForm("$semester/subjects/calit/assign", onlyEmpty)
        assertTrue(
            browser.dataset().activities.filter { it.subjectId == "calit" && it.type.name == "LAB" }.all {
                it.professorId ==
                    "ilie"
            },
        )

        browser.submitForm(
            "$semester/subjects/calit/assign",
            parameters {
                append("type", "LAB")
                append("professor", "marinescu")
            },
        )
        val labs = browser.dataset().activities.filter { it.subjectId == "calit" && it.type.name == "LAB" }
        assertEquals(4, labs.size)
        assertTrue(labs.all { it.professorId == "marinescu" })
    }

    @Test
    fun editingAnActivityReachesTheApps() = withSemester { _, browser ->
        val before = browser.get("/api/v1/dataset").headers["ETag"]
        val saved = browser.saveActivity("calit-l-1541A") {
            set("room", "ec 104")
            set("weeks", "impare")
            set("erasmus", "on")
        }
        assertEquals(HttpStatusCode.Found, saved.status)
        val dataset = browser.dataset()
        val lab = dataset.activitiesById.getValue("calit-l-1541A")
        assertEquals("EC104", dataset.roomsById[lab.roomId]?.code)
        assertEquals(WeekRule.Odd, lab.slot.weeks)
        assertTrue(lab.openToErasmus)
        assertTrue(before != browser.get("/api/v1/dataset").headers["ETag"])
    }

    @Test
    fun editsMadeAtTheSameTimeAreSavedOrRefusedNeverLost() = withSemester { _, browser ->
        val answers = coroutineScope {
            (1..12).map { n ->
                async {
                    browser.submitForm(
                        "$semester/groups",
                        parameters {
                            append("code", "9${n}X")
                            append("series", "e4")
                        },
                    ).status
                }
            }.awaitAll()
        }
        val saved = answers.count { it == HttpStatusCode.Found }
        assertEquals(12, saved + answers.count { it == HttpStatusCode.Conflict }, "$answers")
        assertEquals(saved, browser.dataset().groups.count { it.code.endsWith("X") })
    }

    @Test
    fun aFormOpenedBeforeAnotherEditDoesNotUndoIt() = withSemester { _, browser ->
        fun shown(page: String) = Regex("name=\"shown\" value=\"([^\"]*)\"").find(page)!!.groupValues[1]
        val opened = shown(browser.get("$semester/activities/calit-l-1541A").bodyAsText())
        browser.saveActivity("calit-l-1541A") {
            append("shown", opened)
            set("room", "EC210")
        }
        val stale = browser.saveActivity("calit-l-1541A") {
            append("shown", opened)
            set("weeks", "impare")
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, stale.status)
        assertEquals("ec210", browser.dataset().activitiesById.getValue("calit-l-1541A").roomId)
        // the form that came back can replace it, now that the editor was told
        val current = shown(stale.bodyAsText())
        val again = browser.saveActivity("calit-l-1541A") { append("shown", current) }
        assertEquals(HttpStatusCode.Found, again.status)
    }

    @Test
    fun aClearedErasmusBoxStaysClearedWhenTheFormComesBack() = withSemester { services, browser ->
        val open = services.datasets.current()!!.dataset.activities.first { it.openToErasmus }
        val back = browser.saveActivity(open.id) { set("weeks", "99") }
        assertEquals(HttpStatusCode.UnprocessableEntity, back.status)
        val box = Regex("<input[^>]*name=\"erasmus\"[^>]*>").find(back.bodyAsText())!!.value
        assertTrue("checked" !in box, box)
    }

    @Test
    fun officeHoursKeepTheirWeekNumbers() = withSemester { _, browser ->
        suspend fun save(hours: String) = browser.submitForm(
            "$semester/professors/marinescu",
            parameters {
                append("name", "Ioana Marinescu")
                append("office_hours", hours)
            },
        )
        val rooms = browser.dataset().rooms.size
        save("Joi 14:00-16:00 1-7, 9\nJoi 16:00-18:00 EC210 săptămânile 5\nVineri 10:00-12:00 EC210 impare")
        val saved = browser.dataset()
        val hours = saved.professorsById.getValue("marinescu").officeHours
        assertEquals(
            listOf(WeekRule.Only((1..7).toSet() + 9), WeekRule.Only(setOf(5)), WeekRule.Odd),
            hours.map { it.slot.weeks },
        )
        assertEquals(listOf(null, "EC210", "EC210"), hours.map { saved.roomsById[it.roomId]?.code })
        assertTrue(saved.rooms.size <= rooms + 1, "no room is called after the weeks")

        // saving the page as it is shown changes nothing
        val page = browser.get("$semester/professors/marinescu").bodyAsText()
        val shown = Regex("<textarea[^>]*>(.*?)</textarea>", RegexOption.DOT_MATCHES_ALL).find(page)!!.groupValues[1]
        save(shown.trim())
        assertEquals(hours, browser.dataset().professorsById.getValue("marinescu").officeHours)
    }

    @Test
    fun aWrongCalendarComesBackWithWhatWasTyped() = withSemester { services, browser ->
        val before = services.datasets.current()!!.dataset.semester
        val answer = browser.submitForm(
            "$semester/calendar",
            parameters {
                append("name_ro", "Nume nou")
                append("first_day", "2026-09-28")
                append("last_day", "2027-01-17")
                append("breaks", "2027-05-01 2027-05-32 Zile libere")
            },
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, answer.status)
        val page = answer.bodyAsText()
        assertTrue("dată de sfârșit greșită" in page, page)
        assertTrue("Nume nou" in page && "2027-05-32 Zile libere</textarea>" in page)
        assertEquals(before, services.datasets.current()!!.dataset.semester)
    }

    @Test
    fun wrongActivitiesAreRefusedAndChangeNothing() = withSemester { _, browser ->
        val before = browser.dataset()
        val backwards = browser.saveActivity("calit-l-1541A") { set("end", "11:00") }
        assertEquals(HttpStatusCode.UnprocessableEntity, backwards.status)
        assertTrue("după cea de început" in backwards.bodyAsText())
        val unknown = browser.saveActivity("calit-l-1541A") { set("audience", "9999X") }
        assertEquals(HttpStatusCode.UnprocessableEntity, unknown.status)
        assertTrue("Nu există grupa sau seria 9999X" in unknown.bodyAsText())
        assertEquals(before, browser.dataset())
    }

    @Test
    fun addingAndDeletingAnActivity() = withSemester { _, browser ->
        val count = browser.dataset().activities.size
        browser.saveActivity(null) {
            set("day", "5")
            set("audience", "1542E")
        }
        val added = browser.dataset().activities.single {
            it.slot.isoDay == 5 &&
                "1542E" in it.audience.groupIds &&
                it.subjectId == "calit"
        }
        assertEquals(count + 1, browser.dataset().activities.size)
        browser.submitForm("$semester/activities/${added.id.encodeURLParameter()}/delete", parameters { })
        assertEquals(count, browser.dataset().activities.size)
    }

    @Test
    fun officeHoursFromLines() = withSemester { _, browser ->
        val saved = browser.submitForm(
            "$semester/professors/marinescu",
            parameters {
                append("title", "Conf. dr.")
                append("name", "Ioana Marinescu")
                append("email", "ioana.marinescu@upb.ro")
                append("office", "EC 210")
                append("office_hours", "Joi 10:00 - 12:00 EC210 impare\nVineri 8-10")
            },
        )
        assertEquals(HttpStatusCode.Found, saved.status)
        val professor = browser.dataset().professorsById.getValue("marinescu")
        assertEquals("ioana.marinescu@upb.ro", professor.email)
        assertEquals(2, professor.officeHours.size)
        assertEquals(WeekRule.Odd, professor.officeHours[0].slot.weeks)
        assertEquals("ec210", professor.officeHours[0].roomId)
        assertNull(professor.officeHours[1].roomId)

        val wrong = browser.submitForm(
            "$semester/professors/marinescu",
            parameters {
                append("name", "Ioana Marinescu")
                append("office_hours", "Joi")
            },
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, wrong.status)
        assertTrue("rândul 1" in wrong.bodyAsText())
    }

    @Test
    fun aProfessorWithClassesStays() = withSemester { _, browser ->
        browser.submitForm("$semester/professors/ilie/delete", parameters { })
        assertTrue("ilie" in browser.dataset().professorsById)

        browser.submitForm(
            "$semester/professors",
            parameters {
                append("title", "As. drd.")
                append("name", "Dan Pop")
            },
        )
        assertTrue("dan-pop" in browser.dataset().professorsById)
        browser.submitForm("$semester/professors/dan-pop/delete", parameters { })
        assertTrue("dan-pop" !in browser.dataset().professorsById)
    }

    @Test
    fun groupsAndHalfGroupsAreAdded() = withSemester { _, browser ->
        val series = browser.dataset().series.first().id
        browser.submitForm(
            "$semester/groups",
            parameters {
                append("series", series)
                append("code", "1549E")
            },
        )
        assertEquals(series, browser.dataset().groupsById["1549E"]?.seriesId)
        browser.submitForm("$semester/groups/1549E/halves", parameters { append("suffix", "A") })
        assertEquals("1549E", browser.dataset().halfGroupsById["1549E/A"]?.groupId)
        assertTrue("Adaugă grupa" in browser.get(semester).bodyAsText())
        assertTrue("1549E/A" in browser.get("$semester/groups/1549E").bodyAsText())

        // duplicates, bad codes and an unknown series change nothing
        val before = browser.dataset()
        browser.submitForm(
            "$semester/groups",
            parameters {
                append("series", series)
                append("code", "1549e")
            },
        )
        browser.submitForm(
            "$semester/groups",
            parameters {
                append("series", series)
                append("code", "15 49")
            },
        )
        browser.submitForm(
            "$semester/groups",
            parameters {
                append("series", "nu-exista")
                append("code", "1550E")
            },
        )
        browser.submitForm("$semester/groups/1549E/halves", parameters { append("suffix", "a") })
        browser.submitForm("$semester/groups/1549E/halves", parameters { append("suffix", "B/C") })
        assertEquals(before.groups, browser.dataset().groups)
        assertEquals(before.halfGroups, browser.dataset().halfGroups)

        browser.submitForm("$semester/groups/1549E/rename", parameters { append("code", "1550E") })
        assertEquals("1550E", browser.dataset().groupsById["1549E"]?.code)
        val added = browser.saveActivity(null) {
            set("day", "5")
            set("start", "14:00")
            set("end", "16:00")
            set("audience", "1550E/A")
        }
        assertEquals(HttpStatusCode.Found, added.status)
        assertTrue("1550E/A" in browser.get("$semester/subjects/calit").bodyAsText())
        val addedId = browser.dataset().activities.first { "1549E/A" in it.audience.halfGroupIds }.id
        browser.submitForm("$semester/activities/${addedId.encodeURLParameter()}/delete", parameters { })
        browser.submitForm("$semester/groups/1549E/rename", parameters { append("code", "1541e") })
        assertEquals("1550E", browser.dataset().groupsById["1549E"]?.code)

        browser.submitForm("$semester/groups/1549E/halves/delete", parameters { append("half", "1549E/A") })
        assertNull(browser.dataset().halfGroupsById["1549E/A"])
        browser.submitForm("$semester/groups/1549E/delete", parameters { })
        assertNull(browser.dataset().groupsById["1549E"])
    }

    @Test
    fun aGroupInUseIsNotDeleted() = withSemester { _, browser ->
        // 1541E/A has its own lab
        browser.submitForm("$semester/groups/1541E/halves/delete", parameters { append("half", "1541E/A") })
        assertTrue("1541E/A" in browser.dataset().halfGroupsById)
        browser.submitForm("$semester/groups/1541E/delete", parameters { })
        assertTrue("1541E" in browser.dataset().groupsById)
    }

    @Test
    fun subjectsAndBuildingsAreRenamed() = withSemester { _, browser ->
        browser.submitForm(
            "$semester/subjects/calit",
            parameters {
                append("name_ro", "Managementul calității")
                append("name_en", "Quality Management")
                append("code", "MC")
            },
        )
        browser.submitForm(
            "$semester/buildings/bn",
            parameters {
                append("name", "Corpul BN, Splaiul Independenței")
                append("address", "Splaiul Independenței 313")
            },
        )
        val dataset = browser.dataset()
        assertEquals("MC", dataset.subjectsById.getValue("calit").code)
        assertEquals("Quality Management", dataset.subjectsById.getValue("calit").name.en)
        assertEquals("Splaiul Independenței 313", dataset.buildingsById.getValue("bn").address)
    }

    @Test
    fun aNewStudentPasswordEndsTheirSessions() = withSemester { services, browser ->
        val token = browser.post("/api/v1/auth/signup") {
            contentType(ContentType.Application.Json)
            setBody(SignupRequest("ana@stud.upb.ro", "parola-buna", "Ana", "Pop", "0712345678"))
        }.body<SessionResponse>().token
        val student = services.accounts.list().single()
        assertTrue("ana@stud.upb.ro" in browser.get("/admin/students").bodyAsText())

        browser.submitForm("/admin/students/${student.id}/password", parameters { append("password", "parola-noua") })
        assertEquals(HttpStatusCode.Unauthorized, browser.get("/api/v1/me") { bearerAuth(token) }.status)
        val login = browser.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("ana@stud.upb.ro", "parola-noua"))
        }
        assertEquals(HttpStatusCode.OK, login.status)
    }

    @Test
    fun aStudentsEmailIsNeverRunAsScript() = withSemester { services, browser ->
        // a valid address for the sign-up, and script inside a quoted JavaScript string
        val email = "x'+alert(1)+'@stud.upb.ro"
        services.accounts.signup(SignupRequest(email, "parola-buna", "Ana", "Pop", "0712345678"))
        val page = browser.get("/admin/students").bodyAsText()
        assertTrue("alert(1)" in page)
        Regex("onsubmit=\"([^\"]*)\"").findAll(page).forEach { assertFalse("alert(1)" in it.groupValues[1], it.value) }
        assertTrue("onsubmit=\"return confirm(this.dataset.confirm)\"" in page)
    }

    @Test
    fun changingADeletedStudentSaysSo() = withSemester { services, browser ->
        services.accounts.signup(SignupRequest("ana@stud.upb.ro", "parola-buna", "Ana", "Pop", "0712345678"))
        val student = services.accounts.list().single()
        assertEquals(HttpStatusCode.Found, browser.submitForm("/admin/students/${student.id}/delete").status)
        assertEquals(HttpStatusCode.NotFound, browser.submitForm("/admin/students/${student.id}/delete").status)
        val password = parameters { append("password", "parola-noua") }
        assertEquals(
            HttpStatusCode.NotFound,
            browser.submitForm("/admin/students/${student.id}/password", password).status,
        )
        assertEquals(1, services.audit.count(AuditFilter(category = AuditCategory.STUDENTS)))
    }

    @Test
    fun studentsAreFoundWithoutDiacriticsAndLastNameFirst() = withSemester { services, _ ->
        services.accounts.signup(
            SignupRequest("st@stud.upb.ro", "parola-buna", "Ștefan", "Țuțuianu", "0712345678"),
        )
        listOf("stefan", "ȘTEFAN", "tutuianu stefan", "Ștefan Țuțuianu", "st@stud").forEach {
            assertEquals(1, services.accounts.count(it), it)
        }
        assertEquals(0, services.accounts.count("ana"))
    }

    @Test
    fun studentsArePagedAndSearchedInTheDatabase() = withSemester { services, browser ->
        // past the API's sign-up limit, so the accounts are made directly
        repeat(12) { i ->
            services.accounts.signup(SignupRequest("s$i@stud.upb.ro", "parola-buna", "Student", "Nr$i", "0712345678"))
        }
        val first = browser.get("/admin/students").bodyAsText()
        assertTrue("1-10 din 12" in first)
        val second = browser.get("/admin/students?page=2").bodyAsText()
        assertTrue("11-12 din 12" in second)
        val found = browser.get("/admin/students?q=nr1").bodyAsText()
        // nr1, nr10, nr11
        assertTrue("1-3 din 3" in found)
        // a LIKE wildcard in the search is taken literally
        assertTrue("Niciun student găsit" in browser.get("/admin/students?q=%25").bodyAsText())
    }

    @Test
    fun sidebarShortcutsKeepTheirFilters() = withSemester { _, browser ->
        val schedule = browser.get("/admin/schedule?incomplete=on&day=2")
        assertEquals("/admin/semesters/2026-1/schedule?incomplete=on&day=2", schedule.headers[HttpHeaders.Location])
        val professors = browser.get("/admin/professors?no_email=on")
        assertEquals("/admin/semesters/2026-1/professors?no_email=on", professors.headers[HttpHeaders.Location])
    }

    @Test
    fun dashboardErrorsArePagesNotJson() = withSemester { _, browser ->
        val missing = browser.get("/admin/semesters/2026-1/subjects/nu-exista")
        assertEquals(HttpStatusCode.NotFound, missing.status)
        assertTrue("Pagina nu există" in missing.bodyAsText())
        assertTrue("text/html" in missing.headers[HttpHeaders.ContentType].orEmpty())
        // the API keeps its JSON errors
        assertTrue("text/html" !in browser.get("/api/v1/me").headers[HttpHeaders.ContentType].orEmpty())
    }

    @Test
    fun theRoomsPageHasRoomsAndBuildingsInPages() = withSemester { services, browser ->
        val dataset = services.datasets.current()!!.dataset
        val rooms = browser.get("/admin/semesters/2026-1/rooms").bodyAsText()
        assertTrue("din ${dataset.rooms.size}" in rooms || dataset.rooms.size <= 10)
        val building = dataset.buildings.first()
        val buildings = browser.get("/admin/semesters/2026-1/rooms?view=buildings").bodyAsText()
        assertTrue("/admin/semesters/2026-1/buildings/${building.id}" in buildings)
        val edit = browser.get("/admin/semesters/2026-1/buildings/${building.id}").bodyAsText()
        assertTrue("Corpul ${building.code}" in edit)
        val filtered = browser.get("/admin/semesters/2026-1/rooms?building=${building.id}").bodyAsText()
        dataset.rooms.filter { it.buildingId != building.id }.forEach { assertFalse(">${it.code}</a>" in filtered) }
    }

    @Test
    fun editorsDoNotSeeStudents() = withSemester { services, browser ->
        services.admins.create("editor@faima.test", "parola-de-test", AdminRole.EDITOR)
        browser.submitForm("/admin/logout", parameters { })
        browser.submitForm(
            "/admin/login",
            parameters {
                append("email", "editor@faima.test")
                append("password", "parola-de-test")
            },
        )
        assertEquals(HttpStatusCode.Forbidden, browser.get("/admin/students").status)
        assertEquals(HttpStatusCode.OK, browser.get("$semester/subjects").status)
        assertTrue("Studenți" !in browser.get("$semester/subjects").bodyAsText())
    }
}
