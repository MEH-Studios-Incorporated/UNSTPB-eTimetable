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
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.FormSubmitRequest
import net.mehstudios.etimetable.api.SessionResponse
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.api.TimetableReportRequest
import net.mehstudios.etimetable.model.FormField
import net.mehstudios.etimetable.model.FormFieldKinds
import net.mehstudios.etimetable.model.PollOption
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostPoll
import net.mehstudios.etimetable.server.admin.AuditFilter
import net.mehstudios.etimetable.server.admin.DraftKind
import net.mehstudios.etimetable.server.admin.SCOPE_POSTS_DRAFT
import net.mehstudios.etimetable.server.admin.SCOPE_POSTS_PUBLISH
import net.mehstudios.etimetable.server.admin.SCOPE_REPORTS_READ
import net.mehstudios.etimetable.server.admin.SCOPE_REPORTS_WRITE
import net.mehstudios.etimetable.server.admin.SCOPE_RESULTS_READ
import net.mehstudios.etimetable.server.admin.SCOPE_TIMETABLE_READ
import net.mehstudios.etimetable.server.admin.SCOPE_TIMETABLE_WRITE
import net.mehstudios.etimetable.server.agent.AGENT_TOOLS
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class AgentApiTest {
    private fun withAgent(block: suspend ApplicationTestBuilder.(Services, HttpClient, HttpClient) -> Unit) =
        testApplication {
            val services = Services(TestPostgres.freshDatabase())
            services.datasets.replace(sampleDataset(), makeCurrent = true)
            services.admins.bootstrap("admin@faima.test", "parola-admin")
            application { module(services) }
            val browser = createClient {
                install(HttpCookies)
                install(ContentNegotiation) { json(AppJson) }
                sameSite()
                followRedirects = false
            }
            browser.submitForm(
                "/admin/login",
                parameters {
                    append("email", "admin@faima.test")
                    append("password", "parola-admin")
                },
            )
            val agent = createClient { install(ContentNegotiation) { json(AppJson) } }
            block(services, browser, agent)
        }

    private suspend fun HttpClient.makeToken(vararg scopes: String, name: String = "Asistent"): String {
        val page = submitForm(
            "/admin/api-tokens",
            parameters {
                append("name", name)
                scopes.forEach { append("scope", it) }
                append("expires", "")
            },
        ).bodyAsText()
        return assertNotNull(Regex("ett_[A-Za-z0-9_-]{43}").find(page), page).value
    }

    private suspend fun HttpClient.rawRpc(token: String?, body: String): HttpResponse = post("/mcp") {
        token?.let { bearerAuth(it) }
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun HttpClient.rpc(token: String?, method: String, params: JsonObject? = null): JsonObject {
        val body = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 7)
            put("method", method)
            params?.let { put("params", it) }
        }
        val response = rawRpc(token, body.toString())
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        val reply = AppJson.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals(7, reply["id"]!!.jsonPrimitive.int)
        return reply
    }

    /** A tool's answer over MCP: the structured result, or the error text when [expectError]. */
    private suspend fun HttpClient.call(
        token: String,
        tool: String,
        args: JsonObject = JsonObject(emptyMap()),
        expectError: Boolean = false,
    ): JsonObject {
        val result = rpc(
            token,
            "tools/call",
            buildJsonObject {
                put("name", tool)
                put("arguments", args)
            },
        )["result"]!!.jsonObject
        val text = result["content"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content
        assertEquals(expectError, result["isError"]!!.jsonPrimitive.boolean, text)
        return if (expectError) buildJsonObject { put("error", text) } else result["structuredContent"]!!.jsonObject
    }

    private suspend fun HttpClient.http(token: String, tool: String, args: JsonObject = JsonObject(emptyMap())) =
        post("/api/admin/v1/tools/$tool") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(args.toString())
        }

    private fun JsonObject.error() = this["error"]!!.jsonPrimitive.content

    private fun png(): String {
        val image = BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB)
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "png", out)
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    @Test
    fun aTokenCarriesThePermissionsTickedForIt() = withAgent { services, browser, _ ->
        val form = browser.get("/admin/api-tokens").bodyAsText()
        assertTrue("value=\"$SCOPE_POSTS_PUBLISH\"" in form)
        assertTrue("/mcp" in form)

        browser.makeToken(SCOPE_TIMETABLE_READ, SCOPE_POSTS_DRAFT)
        assertEquals(setOf(SCOPE_TIMETABLE_READ, SCOPE_POSTS_DRAFT), services.apiTokens.list().single().scopes)
        assertTrue(
            "$SCOPE_TIMETABLE_READ, $SCOPE_POSTS_DRAFT" in services.audit.page(AuditFilter(), 0, 1).single().summary,
        )

        val none = browser.submitForm("/admin/api-tokens", parameters { append("name", "Gol") })
        assertTrue("err=" in none.headers[HttpHeaders.Location].orEmpty())
        val unknown = browser.submitForm(
            "/admin/api-tokens",
            parameters {
                append("name", "Altceva")
                append("scope", "students:read")
            },
        )
        assertTrue("err=" in unknown.headers[HttpHeaders.Location].orEmpty())
        assertEquals(1, services.apiTokens.list().size)
    }

    @Test
    fun mcpSpeaksJsonRpcAndListsOnlyWhatTheTokenMayCall() = withAgent { _, browser, agent ->
        val token = browser.makeToken(SCOPE_TIMETABLE_READ)

        val anonymous = agent.rawRpc(null, """{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")
        assertEquals(HttpStatusCode.Unauthorized, anonymous.status)
        assertTrue(anonymous.headers[HttpHeaders.WWWAuthenticate].orEmpty().startsWith("Bearer"))
        assertTrue("/llms.txt" in anonymous.bodyAsText())

        val init = agent.rpc(token, "initialize", buildJsonObject { put("protocolVersion", "2025-06-18") })
        val result = init["result"]!!.jsonObject
        assertEquals("2025-06-18", result["protocolVersion"]!!.jsonPrimitive.content)
        assertEquals("unstpb-etimetable", result["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertNotNull(result["capabilities"]!!.jsonObject["tools"])
        val future = agent.rpc(token, "initialize", buildJsonObject { put("protocolVersion", "2099-01-01") })
        assertEquals("2025-11-25", future["result"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content)

        val note = agent.rawRpc(token, """{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(HttpStatusCode.Accepted, note.status)
        assertEquals(
            HttpStatusCode.BadRequest,
            agent.rawRpc(token, """[{"jsonrpc":"2.0","id":1,"method":"ping"}]""").status,
        )
        assertEquals(-32601, agent.rpc(token, "resources/list")["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)

        val names = agent.rpc(token, "tools/list")["result"]!!.jsonObject["tools"]!!.jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("get_overview", "list_semesters", "get_timetable"), names)

        val refused = agent.call(token, "publish_draft", buildJsonObject { put("draft_id", "x") }, expectError = true)
        assertTrue(SCOPE_POSTS_PUBLISH in refused.error())
        val unknownTool = agent.rpc(token, "tools/call", buildJsonObject { put("name", "drop_database") })
        assertEquals(-32602, unknownTool["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)

        val overview = agent.call(token, "get_overview")
        assertEquals("2026-1", overview["current_semester"]!!.jsonPrimitive.content)
        assertEquals("Europe/Bucharest", overview["time_zone"]!!.jsonPrimitive.content)

        assertEquals(HttpStatusCode.MethodNotAllowed, agent.get("/mcp") { bearerAuth(token) }.status)
        val rebinding = agent.post("/mcp") {
            bearerAuth(token)
            header(HttpHeaders.Origin, "https://evil.example")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":1,"method":"ping"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, rebinding.status)
    }

    @Test
    fun theHttpToolsAnswerAsMcpDoes() = withAgent { _, browser, agent ->
        val token = browser.makeToken(SCOPE_TIMETABLE_READ)
        val list = agent.get("/api/admin/v1/tools") { bearerAuth(token) }.body<JsonObject>()
        assertEquals(3, list["tools"]!!.jsonArray.size)

        val timetable = agent.http(token, "get_timetable", buildJsonObject { put("group", "1541E") })
        assertEquals(HttpStatusCode.OK, timetable.status, timetable.bodyAsText())
        val classes = timetable.body<JsonObject>()["classes"]!!.jsonArray
        assertTrue(classes.isNotEmpty())
        assertTrue(
            classes.all {
                "1541E" in it.jsonObject["audience"].toString() ||
                    "seria" in it.jsonObject["audience"].toString()
            },
        )

        val misspelt = agent.http(token, "get_timetable", buildJsonObject { put("grup", "1541E") })
        assertEquals(HttpStatusCode.BadRequest, misspelt.status)
        assertTrue("Unknown argument grup" in misspelt.body<ApiError>().message)
        val noGroup = agent.http(token, "get_timetable", buildJsonObject { put("group", "9999Z") })
        assertTrue("1541E" in noGroup.body<ApiError>().message)
        assertEquals(HttpStatusCode.Forbidden, agent.http(token, "list_reports").status)
        assertEquals(HttpStatusCode.NotFound, agent.http(token, "nothing").status)
        assertEquals(HttpStatusCode.Unauthorized, agent.post("/api/admin/v1/tools/get_overview").status)
    }

    @Test
    fun aTimetableIsPreviewedBeforeItIsSaved() = withAgent { services, browser, agent ->
        val token = browser.makeToken(SCOPE_TIMETABLE_WRITE)
        val before = services.datasets.version("2026-1")
        val preview = agent.call(
            token,
            "preview_timetable",
            buildJsonObject {
                put("semester", "2026-1")
                put("csv", "Disciplina,Zi\nCalitate,Luni\n")
            },
        )
        assertTrue(preview["dryRun"]!!.jsonPrimitive.boolean)
        assertTrue(preview["errors"]!!.jsonArray.isNotEmpty())
        val refused = agent.call(
            token,
            "upload_timetable",
            buildJsonObject {
                put("semester", "2026-1")
                put("csv", "Disciplina,Zi\nCalitate,Luni\n")
            },
            expectError = true,
        )
        assertTrue(refused.error().isNotEmpty())
        assertEquals(before, services.datasets.version("2026-1"))
        val missing = agent.call(
            token,
            "preview_timetable",
            buildJsonObject {
                put("semester", "2026-1")
            },
            expectError = true,
        )
        assertTrue("csv or file_base64" in missing.error())
    }

    @Test
    fun aDayOutsideTheWeekIsRefused() = withAgent { _, browser, agent ->
        val token = browser.makeToken(SCOPE_TIMETABLE_READ)
        for (day in listOf(0, 9)) {
            val refused = agent.call(token, "get_timetable", buildJsonObject { put("day", day) }, expectError = true)
            assertTrue("day must be" in refused.error())
        }
    }

    @Test
    fun anAnnouncementWaitsAsADraftUntilATokenMayPublish() = withAgent { services, browser, agent ->
        val writer = browser.makeToken(SCOPE_POSTS_DRAFT, name = "Redactor")
        val publisher = browser.makeToken(SCOPE_POSTS_DRAFT, SCOPE_POSTS_PUBLISH, name = "Publicator")

        val bad = agent.call(
            writer,
            "draft_announcement",
            buildJsonObject {
                put("title", "Sesiune")
                put("body", "Text")
                put("author", "Secretariat")
                putJsonObject("poll") {
                    put("question", "Ce zi?")
                    putJsonArray("options") { add(JsonPrimitive("Luni")) }
                }
            },
            expectError = true,
        )
        assertTrue("două variante" in bad.error())

        val draft = agent.call(
            writer,
            "draft_announcement",
            buildJsonObject {
                put("title", "Sesiunea de restanțe")
                put("body", "Programarea este **gata**.")
                put("author", "Secretariat FAIMA")
                putJsonArray("buttons") {
                    add(
                        buildJsonObject {
                            put("label", "Programare")
                            put("url", "https://faima.upb.ro/restante")
                        },
                    )
                }
                putJsonObject("poll") {
                    put("question", "Ce zi preferați?")
                    putJsonArray("options") {
                        add(JsonPrimitive("Luni"))
                        add(JsonPrimitive("Marți"))
                    }
                    put("closes_at", "2027-01-20 18:00")
                }
                putJsonObject("form") {
                    putJsonArray("fields") {
                        add(
                            buildJsonObject {
                                put("label", "Disciplina")
                                put("kind", FormFieldKinds.SHORT_TEXT)
                                put("required", true)
                            },
                        )
                    }
                }
            },
        )
        val draftId = draft["draft_id"]!!.jsonPrimitive.content
        assertTrue(services.announcements.list(0, 10).isEmpty())
        assertEquals(
            "token API Redactor",
            services.composeDrafts.get(UUID.fromString(draftId), DraftKind.ANNOUNCEMENT)!!.createdBy,
        )
        val drafts = agent.call(writer, "list_drafts", buildJsonObject { put("kind", "announcement") })
        assertEquals(1, drafts["total"]!!.jsonPrimitive.int)

        val forbidden = agent.http(writer, "publish_draft", buildJsonObject { put("draft_id", draftId) })
        assertEquals(HttpStatusCode.Forbidden, forbidden.status)
        assertTrue(services.announcements.list(0, 10).isEmpty())

        val published = agent.call(publisher, "publish_draft", buildJsonObject { put("draft_id", draftId) })
        val post = published["published"]!!.jsonObject
        val id = post["id"]!!.jsonPrimitive.content
        assertEquals("Ce zi preferați?", post["poll"]!!.jsonObject["question"]!!.jsonPrimitive.content)
        assertEquals(1, post["form"]!!.jsonObject["fields"]!!.jsonArray.size)
        assertNull(services.composeDrafts.get(UUID.fromString(draftId), DraftKind.ANNOUNCEMENT))
        val entry = services.audit.page(AuditFilter(), 0, 1).single()
        assertEquals("token API Publicator", entry.adminEmail)
        assertTrue("a publicat anunțul Sesiunea de restanțe" in entry.summary)
        val again = agent.call(
            publisher,
            "publish_draft",
            buildJsonObject {
                put("draft_id", draftId)
            },
            expectError = true,
        )
        assertTrue("no draft" in again.error())

        agent.call(
            publisher,
            "update_post",
            buildJsonObject {
                put("id", id)
                put("title", "Restanțe: programarea")
            },
        )
        val edited = services.announcements.byId(id)!!
        assertEquals("Restanțe: programarea", edited.title)
        assertEquals("Secretariat FAIMA", edited.author)
        assertNotNull(edited.poll)
        val wrongField = agent.call(
            publisher,
            "update_post",
            buildJsonObject {
                put("id", id)
                put("place", "Aula")
            },
            expectError = true,
        )
        assertTrue("place is for events" in wrongField.error())

        agent.call(publisher, "delete_post", buildJsonObject { put("id", id) })
        assertNull(services.announcements.byId(id))
    }

    @Test
    fun anEventNeedsACoverBeforeItIsPublished() = withAgent { services, browser, agent ->
        val token = browser.makeToken(SCOPE_POSTS_DRAFT, SCOPE_POSTS_PUBLISH)
        val wrongDate = agent.call(
            token,
            "draft_event",
            buildJsonObject {
                put("title", "Târg de cariere")
                put("start_date", "mâine")
                put("start_time", "10:00")
            },
            expectError = true,
        )
        assertTrue("data" in wrongDate.error())

        val draft = agent.call(
            token,
            "draft_event",
            buildJsonObject {
                put("title", "Târg de cariere")
                put("place", "Aula BN")
                put("start_date", "2027-03-10")
                put("start_time", "10:00")
                put("notify", false)
            },
        )
        val draftId = draft["draft_id"]!!.jsonPrimitive.content
        assertTrue("cover" in draft["note"]!!.jsonPrimitive.content)
        val noCover = agent.call(
            token,
            "publish_draft",
            buildJsonObject {
                put("draft_id", draftId)
            },
            expectError = true,
        )
        assertTrue("cover" in noCover.error())

        val withCover = agent.call(
            token,
            "draft_event",
            buildJsonObject {
                put("draft_id", draftId)
                put("title", "Târg de cariere")
                put("place", "Aula BN")
                put("start_date", "2027-03-10")
                put("start_time", "10:00")
                put("notify", false)
                put("cover_image_base64", png())
            },
        )
        assertEquals(draftId, withCover["draft_id"]!!.jsonPrimitive.content)
        val published = agent.call(token, "publish_draft", buildJsonObject { put("draft_id", draftId) })
        assertFalse(published["notified"]!!.jsonPrimitive.boolean)
        val id = published["published"]!!.jsonObject["id"]!!.jsonPrimitive.content
        val event = services.events.byId(id)!!
        assertEquals("Aula BN", event.place)

        agent.call(
            token,
            "update_post",
            buildJsonObject {
                put("id", id)
                put("start_time", "11:30")
            },
        )
        val moved = services.events.byId(id)!!
        assertEquals(event.image, moved.image)
        assertEquals(event.startsAt + 90.minutes, moved.startsAt)
    }

    @Test
    fun reportsAndResultsNeverNameTheStudent() = withAgent { services, browser, agent ->
        val session = agent.post("/api/v1/auth/signup") {
            contentType(ContentType.Application.Json)
            setBody(SignupRequest("ana@stud.upb.ro", "parola-buna", "Anastasia", "Popescu", "0712345678"))
        }.body<SessionResponse>().token
        val report = agent.post("/api/v1/timetable-reports") {
            bearerAuth(session)
            contentType(ContentType.Application.Json)
            setBody(TimetableReportRequest("2026-1", "calit-l-1541A", "Sala laboratorului este greșită."))
        }
        assertEquals(HttpStatusCode.Created, report.status, report.bodyAsText())
        val post = services.announcements.publish(
            "Părerea voastră",
            "Spuneți-ne.",
            "Decanat",
            attachments = PostAttachments(
                poll = PostPoll("p-1", "Vă place?", listOf(PollOption("o-1", "Da"), PollOption("o-2", "Nu"))),
                form = PostForm(
                    "fm-1",
                    // two questions may carry the same text
                    fields = listOf("f-1", "f-2").map { FormField(it, "Ce ați schimba?", FormFieldKinds.LONG_TEXT) },
                ),
            ),
        )
        val answer = agent.post("/api/v1/forms/fm-1/responses") {
            bearerAuth(session)
            contentType(ContentType.Application.Json)
            setBody(FormSubmitRequest(mapOf("f-1" to listOf("Orele de vineri"), "f-2" to listOf("Sălile"))))
        }
        assertTrue(answer.status.isSuccess(), answer.bodyAsText())

        val token = browser.makeToken(SCOPE_REPORTS_READ, SCOPE_REPORTS_WRITE, SCOPE_RESULTS_READ)
        val reports = agent.call(token, "list_reports")
        val results = agent.call(token, "get_results", buildJsonObject { put("id", post.id) })
        for (text in listOf(reports.toString(), results.toString())) {
            for (personal in listOf("ana@stud.upb.ro", "Anastasia", "Popescu", "0712345678")) {
                assertFalse(personal in text, "$personal in $text")
            }
        }
        assertTrue("Sala laboratorului este greșită." in reports.toString())
        assertTrue("Orele de vineri" in results.toString())
        assertTrue("Sălile" in results.toString())
        assertEquals(1, results["form"]!!.jsonObject["answers_total"]!!.jsonPrimitive.int)

        val id = reports["reports"]!!.jsonArray.single().jsonObject["id"]!!.jsonPrimitive.content
        agent.call(
            token,
            "resolve_report",
            buildJsonObject {
                put("id", id)
                put("status", "fixed")
            },
        )
        assertEquals("fixed", services.reports.find(UUID.fromString(id))!!.status.value)
        assertEquals("token API Asistent", services.audit.page(AuditFilter(), 0, 1).single().adminEmail)
        val twice = agent.call(
            token,
            "resolve_report",
            buildJsonObject {
                put("id", id)
                put("status", "dismissed")
            },
            expectError = true,
        )
        assertTrue("already closed" in twice.error())
        assertEquals(0, agent.call(token, "list_reports")["total"]!!.jsonPrimitive.int)
    }

    @Test
    fun visitingAgentsAreToldWhereToGo() = withAgent { _, _, agent ->
        val llms = agent.get("/llms.txt")
        assertEquals(HttpStatusCode.OK, llms.status)
        val text = llms.bodyAsText()
        assertTrue("/mcp" in text && "/admin/api-tokens" in text)
        AGENT_TOOLS.forEach { assertTrue(it.name in text, it.name) }
        assertTrue("llms.txt" in agent.get("/robots.txt").bodyAsText())
        val paths = agent.get("/api/admin/v1/openapi.json").body<JsonObject>()["paths"]!!.jsonObject
        assertEquals(AGENT_TOOLS.map { "/tools/${it.name}" }.toSet(), paths.keys)
        assertTrue("/llms.txt" in agent.get("/admin/login").bodyAsText())
        assertTrue("rel=\"help\"" in agent.get("/").bodyAsText())
    }

    @Test
    fun aTokenMakesAtMostSixtyCallsAMinute() = withAgent { _, browser, agent ->
        val token = browser.makeToken(SCOPE_TIMETABLE_READ)
        repeat(60) { assertEquals(HttpStatusCode.OK, agent.get("/api/admin/v1/tools") { bearerAuth(token) }.status) }
        assertEquals(HttpStatusCode.TooManyRequests, agent.get("/api/admin/v1/tools") { bearerAuth(token) }.status)
        // another token has its own allowance
        val other = browser.makeToken(SCOPE_TIMETABLE_READ, name = "Altul")
        assertEquals(HttpStatusCode.OK, agent.get("/api/admin/v1/tools") { bearerAuth(other) }.status)
    }
}
