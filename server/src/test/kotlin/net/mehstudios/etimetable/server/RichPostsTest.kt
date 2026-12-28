// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.FormSubmissionState
import net.mehstudios.etimetable.api.FormSubmitRequest
import net.mehstudios.etimetable.api.PollState
import net.mehstudios.etimetable.api.PollVoteRequest
import net.mehstudios.etimetable.api.SessionResponse
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.model.Announcement
import net.mehstudios.etimetable.model.Event
import net.mehstudios.etimetable.model.FormField
import net.mehstudios.etimetable.model.FormFieldKinds
import net.mehstudios.etimetable.model.PollOption
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostPoll
import net.mehstudios.etimetable.server.admin.AdminRole
import net.mehstudios.etimetable.server.admin.DraftKind
import net.mehstudios.etimetable.server.db.transaction
import net.mehstudios.etimetable.server.db.update
import net.mehstudios.etimetable.server.events.EventFields
import net.mehstudios.etimetable.server.events.EventImages
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

class RichPostsTest {
    private fun withApp(block: suspend ApplicationTestBuilder.(Services, HttpClient) -> Unit) = testApplication {
        val services = Services(TestPostgres.freshDatabase())
        services.admins.bootstrap("admin@faima.test", "parola-admin")
        services.admins.ensureSupportAccount()
        application { module(services) }
        val browser = signedIn("admin@faima.test", "parola-admin")
        block(services, browser)
    }

    private suspend fun ApplicationTestBuilder.signedIn(email: String, password: String): HttpClient {
        val browser = createClient {
            install(HttpCookies)
            sameSite()
            install(ContentNegotiation) { json(AppJson) }
            followRedirects = false
        }
        assertEquals(
            HttpStatusCode.Found,
            browser.submitForm(
                "/admin/login",
                parameters {
                    append("email", email)
                    append("password", password)
                },
            ).status,
        )
        return browser
    }

    private suspend fun HttpClient.signupStudent(email: String, name: String): String {
        val resp = post("/api/v1/auth/signup") {
            contentType(ContentType.Application.Json)
            setBody(SignupRequest(email, "parola1234", name, "Popescu", "0712345678"))
        }
        assertEquals(HttpStatusCode.Created, resp.status)
        return resp.body<SessionResponse>().token
    }

    private fun picture(w: Int = 640, h: Int = 480): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color(29, 111, 165)
        g.fillRect(0, 0, w, h)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "jpg", out)
        return out.toByteArray()
    }

    @Test
    fun galleryImagesSurviveCleanupAndDeleteWhenPostIsRemoved() = withApp { services, browser ->
        val imgBytes = picture(800, 600)
        val postResp = browser.submitFormWithBinaryData(
            "/admin/announcements",
            formData {
                append("title", "Galerie FAIMA")
                append("body", "Fotografii de la deschidere.")
                append("author", "Decanat")
                append(
                    "gallery_upload",
                    imgBytes,
                    Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"galerie.jpg\"")
                        append(HttpHeaders.ContentType, "image/jpeg")
                    },
                )
            },
        )
        assertEquals(HttpStatusCode.Found, postResp.status)
        val published = browser.get("/api/v1/announcements").body<List<Announcement>>().single()
        assertEquals(1, published.images.size)
        val hash = published.images.single().path.substringAfterLast('/').removeSuffix(".jpg")

        // Mark all existing images old and stage an unused one; publishing/cleanup keeps gallery image but drops unused
        val orphan = services.events.stage(EventImages.process(picture(320, 240)))
        services.db.transaction { c -> c.update("UPDATE event_image SET created_at = now() - interval '2 days'") }
        val fresh = services.events.stage(EventImages.process(picture(400, 300)))
        val event = services.events.publish(
            EventFields("Alt eveniment", "", null, null, Clock.System.now() + 2.days, null),
            fresh,
        )
        assertNull(services.events.imageSize(orphan))
        assertNotNull(services.events.imageSize(hash))

        // Deleting announcement + running event cleanup drops gallery image too
        services.announcements.delete(published.id)
        services.events.delete(event.id)
        val another = services.events.stage(EventImages.process(picture(420, 300)))
        services.events.publish(EventFields("Ultim", "", null, null, Clock.System.now() + 3.days, null), another)
        assertNull(services.events.imageSize(hash))
    }

    @Test
    fun announcementAndEventDraftsPreserveRichAttachments() = withApp { services, browser ->
        val galleryImg = picture(640, 360)
        val draftResp = browser.submitFormWithBinaryData(
            "/admin/announcements",
            formData {
                append("title", "Anunț cu sondaj")
                append("body", "Detalii.")
                append("author", "Secretariat")
                append("save", "draft")
                append("button_label", "Regulament")
                append("button_url", "https://faima.upb.ro/reg")
                append("button_primary", "0")
                append("poll_enabled", "on")
                append("poll_question", "Ziua preferată?")
                append("poll_option_id", "")
                append("poll_option_label", "Marți")
                append("poll_option_id", "")
                append("poll_option_label", "Joi")
                append(
                    "gallery_upload",
                    galleryImg,
                    Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"poza.jpg\"")
                        append(HttpHeaders.ContentType, "image/jpeg")
                    },
                )
            },
        )
        assertEquals(HttpStatusCode.Found, draftResp.status)
        val aDraftId = draftResp.headers[HttpHeaders.Location]!!.substringAfter("draft=").substringBefore("&")
        val aDraft = services.composeDrafts.get(UUID.fromString(aDraftId), DraftKind.ANNOUNCEMENT)!!
        assertEquals(1, aDraft.extraImageHashes.size)
        val aPage = browser.get("/admin/announcements/new?draft=$aDraftId").bodyAsText()
        assertTrue("Ziua preferată?" in aPage)
        assertTrue("Regulament" in aPage)

        val evResp = browser.submitFormWithBinaryData(
            "/admin/events",
            formData {
                append("title", "Conferință")
                append("start_date", "2031-05-10")
                append("start_time", "10:00")
                append("body", "Vă așteptăm.")
                append("save", "draft")
                append("form_enabled", "on")
                append("form_title", "Înscriere")
                append("form_anonymous", "on")
                append("form_field_id", "")
                append("form_field_label", "Tema propusă")
                append("form_field_kind", FormFieldKinds.SHORT_TEXT)
                append("form_field_required", "0")
                append("form_field_options", "")
                append(
                    "image",
                    picture(800, 450),
                    Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"cover.jpg\"")
                        append(HttpHeaders.ContentType, "image/jpeg")
                    },
                )
            },
        )
        assertEquals(HttpStatusCode.Found, evResp.status)
        val eDraftId = evResp.headers[HttpHeaders.Location]!!.substringAfter("draft=").substringBefore("&")
        val ePage = browser.get("/admin/events/new?draft=$eDraftId").bodyAsText()
        assertTrue("Tema propusă" in ePage)
        assertTrue("Înscriere" in ePage)

        // Publishing event with buttons and gallery serves them cleanly from /api/v1/events
        val pubEv = browser.submitFormWithBinaryData(
            "/admin/events",
            formData {
                append("title", "Conferință publicată")
                append("start_date", "2031-05-10")
                append("start_time", "10:00")
                append("body", "Vă așteptăm.")
                append("button_label", "Înscriere rapidă")
                append("button_url", "https://faima.upb.ro/inscriere")
                append("button_primary", "0")
                append(
                    "image",
                    picture(800, 450),
                    Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"cover.jpg\"")
                        append(HttpHeaders.ContentType, "image/jpeg")
                    },
                )
                append(
                    "gallery_upload",
                    galleryImg,
                    Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"sala.jpg\"")
                        append(HttpHeaders.ContentType, "image/jpeg")
                    },
                )
            },
        )
        assertEquals(HttpStatusCode.Found, pubEv.status)
        val servedEvent = browser.get("/api/v1/events").body<List<Event>>().single()
        assertEquals(1, servedEvent.gallery.size)
        assertEquals("Înscriere rapidă", servedEvent.effectiveButtons.single().label)
        assertTrue(servedEvent.effectiveButtons.single().primary)
    }

    @Test
    fun pollAllowsVoteChangesAndRespectsShowResultsAndClosedState() = withApp { services, browser ->
        val openPoll = PostPoll(
            id = "poll-open",
            question = "Ora seminarului?",
            options = listOf(PollOption("o1", "10:00"), PollOption("o2", "12:00")),
            allowMultiple = false,
            closesAt = Clock.System.now() + 4.hours,
            showResults = false,
        )
        val closedPoll = PostPoll(
            id = "poll-closed",
            question = "Sondaj închis",
            options = listOf(PollOption("c1", "Da"), PollOption("c2", "Nu")),
            allowMultiple = false,
            closesAt = Clock.System.now() - 1.hours,
            showResults = true,
        )
        val aOpen = services.announcements.publish(
            "Vot",
            "Alegeți ora.",
            "Secretariat",
            attachments = PostAttachments(poll = openPoll),
        )
        services.announcements.publish(
            "Vechi",
            "Închis.",
            "Secretariat",
            attachments = PostAttachments(poll = closedPoll),
        )

        val token = browser.signupStudent("ana@faima.test", "Ana")
        // Initial vote on open poll
        val vote1 = browser.put("/api/v1/polls/poll-open/vote") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PollVoteRequest(listOf("o1")))
        }
        assertEquals(HttpStatusCode.OK, vote1.status)
        val s1 = vote1.body<PollState>()
        assertEquals(listOf("o1"), s1.myOptionIds)
        assertTrue(s1.counts.isEmpty(), "showResults=false hides option counts from students")
        assertEquals(0, s1.totalVotes, "showResults=false hides vote total from students")

        // Student changes mind while poll is open
        val vote2 = browser.put("/api/v1/polls/poll-open/vote") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PollVoteRequest(listOf("o2")))
        }
        assertEquals(HttpStatusCode.OK, vote2.status)
        assertEquals(listOf("o2"), vote2.body<PollState>().myOptionIds)

        // Admin sees anonymous totals matching changed vote
        val adminHtml = browser.get("/admin/announcements/${aOpen.id}/responses").bodyAsText()
        assertTrue("1 vot înregistrat" in adminHtml)
        assertTrue("12:00" in adminHtml)
        assertFalse("ana@faima.test" in adminHtml)

        // Closed poll rejects voting with 410 POLL_CLOSED
        val closedResp = browser.put("/api/v1/polls/poll-closed/vote") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PollVoteRequest(listOf("c1")))
        }
        assertEquals(HttpStatusCode.Gone, closedResp.status)
        assertEquals(ErrorCodes.POLL_CLOSED, closedResp.body<ApiError>().code)
    }

    @Test
    fun postsCannotTakeAnotherPostsFormAndAnsweredFormsStayAnonymous() = withApp { services, browser ->
        val form = PostForm(
            id = "form-a",
            fields = listOf(FormField("f1", "Părerea ta", FormFieldKinds.SHORT_TEXT, required = true)),
            anonymous = true,
        )
        val first = services.announcements.publish(
            "A",
            "Corp",
            "Secretariat",
            attachments = PostAttachments(form = form),
        )
        val token = browser.signupStudent("ana@faima.test", "Ana")
        val answered = browser.post("/api/v1/forms/form-a/responses") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(FormSubmitRequest(mapOf("f1" to listOf("Bine"))))
        }
        assertEquals(HttpStatusCode.Created, answered.status)

        // a second post sent with the first post's form id gets its own id
        val copy = form.copy(anonymous = false)
        val second = services.announcements.publish(
            "B",
            "Corp",
            "Secretariat",
            attachments = PostAttachments(form = copy),
        )
        assertTrue(second.form!!.id != "form-a")
        services.announcements.delete(second.id)
        assertEquals(1, services.interactions.formResponseCount("form-a"))

        // unticking anonymous after answers came in does not reveal who answered
        services.announcements.update(first.id, "A", "Corp", "Secretariat", false, PostAttachments(form = copy))
        assertTrue(services.announcements.byId(first.id)!!.form!!.anonymous)
    }

    @Test
    fun formIsOneTimeValidatedAnonymousAndHiddenFromSupport() = withApp { services, browser ->
        val form = PostForm(
            id = "form-anon",
            title = "Feedback seminar",
            submitLabel = "Trimite",
            fields = listOf(
                FormField("f1", "Părerea ta", FormFieldKinds.LONG_TEXT, required = true),
                FormField("f2", "Nota", FormFieldKinds.SINGLE_CHOICE, required = true, options = listOf("9", "10")),
            ),
            anonymous = true,
        )
        val announcement = services.announcements.publish(
            "Feedback",
            "Spune-ne cum ți s-a părut.",
            "Secretariat",
            attachments = PostAttachments(form = form),
        )
        val token = browser.signupStudent("ion@faima.test", "Ion")

        // Missing required / invalid option -> 422
        val invalid = browser.post("/api/v1/forms/form-anon/responses") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(FormSubmitRequest(mapOf("f1" to listOf("Foarte util"), "f2" to listOf("5"))))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, invalid.status)
        assertEquals(ErrorCodes.INVALID_FORM, invalid.body<ApiError>().code)

        // Valid one-time submission -> 201
        val ok = browser.post("/api/v1/forms/form-anon/responses") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(FormSubmitRequest(mapOf("f1" to listOf("Clar și bine structurat"), "f2" to listOf("10"))))
        }
        assertEquals(HttpStatusCode.Created, ok.status)
        val sub = ok.body<FormSubmissionState>()
        assertTrue(sub.submitted)

        // Duplicate submit -> 409 FORM_ALREADY_SUBMITTED
        val dup = browser.post("/api/v1/forms/form-anon/responses") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(FormSubmitRequest(mapOf("f1" to listOf("Altceva"), "f2" to listOf("9"))))
        }
        assertEquals(HttpStatusCode.Conflict, dup.status)
        assertEquals(ErrorCodes.FORM_ALREADY_SUBMITTED, dup.body<ApiError>().code)

        // Admin views responses page & CSV: answers appear, student identity is hidden because anonymous=true
        val page = browser.get("/admin/announcements/${announcement.id}/responses").bodyAsText()
        assertTrue("Clar și bine structurat" in page)
        assertTrue("Anonim" in page)
        assertFalse("ion@faima.test" in page)
        val csv = browser.get("/admin/announcements/${announcement.id}/responses.csv").bodyAsText()
        assertTrue("Clar și bine structurat" in csv)
        assertFalse("ion@faima.test" in csv)

        // SUPPORT role sees count only and gets 403 on CSV (and cannot read non-anonymous responses either)
        services.admins.create("support-check@faima.test", "parola-admin-2", AdminRole.ADMIN)
        services.db.transaction { c ->
            c.update("UPDATE admin SET role = 'support' WHERE email = 'support-check@faima.test'")
        }
        val support = signedIn("support-check@faima.test", "parola-admin-2")
        val supportPage = support.get("/admin/announcements/${announcement.id}/responses").bodyAsText()
        assertTrue("Total răspunsuri trimise: 1." in supportPage)
        assertTrue("ascunse pentru contul de suport" in supportPage)
        assertFalse("Clar și bine structurat" in supportPage)
        assertEquals(
            HttpStatusCode.Forbidden,
            support.get("/admin/announcements/${announcement.id}/responses.csv").status,
        )
    }

    @Test
    fun anonymousCheckboxIsDisabledInComposeOnceFormHasResponses() = withApp { services, browser ->
        val form = PostForm(
            id = "form-lock-ui",
            title = "Feedback",
            submitLabel = "Trimite",
            fields = listOf(FormField("f1", "Comentariu", FormFieldKinds.SHORT_TEXT, required = true)),
            anonymous = true,
        )
        val announcement = services.announcements.publish(
            "Anunt",
            "Corp",
            "Secretariat",
            attachments = PostAttachments(form = form),
        )

        val beforeHtml = browser.get("/admin/announcements/${announcement.id}").bodyAsText()
        assertFalse("Anonimitatea nu poate fi dezactivată" in beforeHtml)

        val student = browser.signupStudent("student-lock@faima.test", "Ana")
        val submitted = browser.post("/api/v1/forms/form-lock-ui/responses") {
            bearerAuth(student)
            contentType(ContentType.Application.Json)
            setBody(FormSubmitRequest(mapOf("f1" to listOf("Bine"))))
        }
        assertEquals(HttpStatusCode.Created, submitted.status)

        val afterHtml = browser.get("/admin/announcements/${announcement.id}").bodyAsText()
        assertTrue("""name="form_anonymous" checked="checked" disabled="disabled"""" in afterHtml, afterHtml)
        assertTrue("Anonimitatea nu poate fi dezactivată" in afterHtml)
    }

    @Test
    fun theFormWarnsBeforeStudentsAnswersAreLost() = withApp { services, browser ->
        val post = services.announcements.publish(
            "Anunt",
            "Corp",
            "Secretariat",
            attachments = PostAttachments(
                poll = PostPoll("poll-warn", "Zi?", listOf(PollOption("a", "Luni"), PollOption("b", "Joi"))),
                form = PostForm("form-warn", fields = listOf(FormField("f1", "Nume", FormFieldKinds.SHORT_TEXT))),
            ),
        )
        assertFalse("data-answered" in browser.get("/admin/announcements/${post.id}").bodyAsText())
        val student = browser.signupStudent("student-warn@faima.test", "Ana")
        browser.put("/api/v1/polls/poll-warn/vote") {
            bearerAuth(student)
            contentType(ContentType.Application.Json)
            setBody(PollVoteRequest(listOf("a")))
        }
        val answer = suspend { text: String ->
            browser.post("/api/v1/forms/form-warn/responses") {
                bearerAuth(student)
                contentType(ContentType.Application.Json)
                setBody(FormSubmitRequest(mapOf("f1" to listOf(text))))
            }.status
        }
        assertEquals(HttpStatusCode.BadRequest, answer("nul\u0000"), "PostgreSQL cannot hold a NUL")
        assertEquals(HttpStatusCode.Created, answer("Ana"))
        val page = browser.get("/admin/announcements/${post.id}").bodyAsText()
        assertTrue("Sondajul are deja voturi (1)." in page && "Formularul are deja răspunsuri (1)." in page, page)
    }
}
