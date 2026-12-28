// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.agent

import io.ktor.http.HttpStatusCode
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.model.Activity
import net.mehstudios.etimetable.model.Announcement
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.Enrollment
import net.mehstudios.etimetable.model.Event
import net.mehstudios.etimetable.model.FormFieldKinds
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostPoll
import net.mehstudios.etimetable.model.Semester
import net.mehstudios.etimetable.model.WeeklySlot
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.schedule.baseActivities
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.server.admin.ALL_SCOPES
import net.mehstudios.etimetable.server.admin.AuditCategory
import net.mehstudios.etimetable.server.admin.ButtonInput
import net.mehstudios.etimetable.server.admin.ComposeDraft
import net.mehstudios.etimetable.server.admin.DraftKind
import net.mehstudios.etimetable.server.admin.EventDraft
import net.mehstudios.etimetable.server.admin.FormFieldInput
import net.mehstudios.etimetable.server.admin.FormInput
import net.mehstudios.etimetable.server.admin.PollInput
import net.mehstudios.etimetable.server.admin.PollOptionInput
import net.mehstudios.etimetable.server.admin.RichInput
import net.mehstudios.etimetable.server.admin.SCOPE_POSTS_DRAFT
import net.mehstudios.etimetable.server.admin.SCOPE_POSTS_PUBLISH
import net.mehstudios.etimetable.server.admin.SCOPE_REPORTS_READ
import net.mehstudios.etimetable.server.admin.SCOPE_REPORTS_WRITE
import net.mehstudios.etimetable.server.admin.SCOPE_RESULTS_READ
import net.mehstudios.etimetable.server.admin.SCOPE_TIMETABLE_READ
import net.mehstudios.etimetable.server.admin.SCOPE_TIMETABLE_WRITE
import net.mehstudios.etimetable.server.admin.TimetableImportReport
import net.mehstudios.etimetable.server.admin.draftSubject
import net.mehstudios.etimetable.server.admin.importTimetable
import net.mehstudios.etimetable.server.admin.validateRichInput
import net.mehstudios.etimetable.server.admin.whenAndWhere
import net.mehstudios.etimetable.server.events.EventImages
import net.mehstudios.etimetable.server.events.ImageRejected
import net.mehstudios.etimetable.server.reports.ReportStatus
import java.util.Base64
import java.util.UUID
import kotlin.time.Clock

// As the dashboard's compose forms.
private const val MAX_TITLE = 200
private const val MAX_BODY = 20_000
private const val MAX_AUTHOR = 100

/** Every tool, in the order agents see them. None of them returns a student's name, email or phone number. */
val AGENT_TOOLS: List<AgentTool> by lazy { agentTools() }

private fun agentTools(): List<AgentTool> = listOf(
    AgentTool(
        name = "get_overview",
        title = "Overview",
        description = "Start here. Today's date in the faculty's time zone, the current semester, " +
            "what this token may do and the tools it can call.",
        scope = null,
        input = objectSchema(),
    ) {
        val current = services.datasets.current()?.dataset?.semester
        buildJsonObject {
            put("service", "UNSTPB eTimetable, the FAIMA timetable app")
            put("today", Clock.System.facultyNow().date.toString())
            put("time_zone", FacultyTimeZone.id)
            put("current_semester", current?.id)
            putJsonObject("token") {
                put("name", token.name)
                putJsonArray("permissions") {
                    ALL_SCOPES.filter { it in token.scopes }.forEach { add(JsonPrimitive(it)) }
                }
                put("expires_at", token.expiresAt?.toString())
            }
            putJsonArray("tools") {
                AGENT_TOOLS.filter { it.allowedFor(token) }.forEach { add(JsonPrimitive(it.name)) }
            }
            put(
                "rules",
                "Announcements go to every student; there is no targeting by group. " +
                    "Drafts reach nobody until they are published. Times are in the faculty's time zone.",
            )
        }
    },
    AgentTool(
        name = "list_semesters",
        title = "List semesters",
        description = "Every semester with its dates, breaks and number of classes, and which one is current.",
        scope = SCOPE_TIMETABLE_READ,
        input = objectSchema(),
    ) {
        val list = services.datasets.semesters()
        buildJsonObject {
            putJsonArray("semesters") {
                list.forEach { s ->
                    add(
                        buildJsonObject {
                            put("semester", AppJson.encodeToJsonElement(Semester.serializer(), s.semester))
                            put("current", s.isCurrent)
                            put("classes", s.activityCount)
                        },
                    )
                }
            }
        }
    },
    AgentTool(
        name = "get_timetable",
        title = "Get the timetable",
        description = "The classes of a semester, filtered by group, professor, room, subject or day. " +
            "Days are ISO numbers (1 is Monday). weeks is all, odd, even or a list of teaching week numbers.",
        scope = SCOPE_TIMETABLE_READ,
        input = objectSchema(
            "semester" to stringProp("Semester id, from list_semesters. Default: the current semester."),
            "group" to stringProp("A group code such as 1511B: only the classes that group attends."),
            "professor" to stringProp("Part of a professor's name."),
            "room" to stringProp("Part of a room code, such as BN 212."),
            "subject" to stringProp("Part of a subject's name or code, in Romanian or English."),
            "day" to intProp("1 (Monday) to 7 (Sunday).", 1, 7),
            "offset" to offsetProp,
            "limit" to limitProp(200, 500),
        ),
    ) { args ->
        val dataset = semesterDataset(args.text("semester"))
        var classes = dataset.activities
        args.text("group")?.trim()?.let { code ->
            val group = dataset.groups.firstOrNull { it.code.equals(code, ignoreCase = true) }
                ?: fail(
                    "There is no group $code in ${dataset.semester.id}. Groups: ${dataset.groups.joinToString {
                        it.code
                    }}.",
                )
            val attended = baseActivities(dataset, Enrollment.National(group.id)).mapTo(HashSet()) { it.id }
            classes = classes.filter { it.id in attended }
        }
        args.text("professor")?.trim()?.let { q ->
            classes =
                classes.filter { dataset.professorsById[it.professorId]?.name?.contains(q, ignoreCase = true) == true }
        }
        args.text("room")?.trim()?.let { q ->
            classes = classes.filter { dataset.roomsById[it.roomId]?.code?.contains(q, ignoreCase = true) == true }
        }
        args.text("subject")?.trim()?.let { q ->
            classes = classes.filter { a ->
                val s = dataset.subjectsById[a.subjectId]
                s != null && listOf(s.code, s.name.ro, s.name.en).any { it.contains(q, ignoreCase = true) }
            }
        }
        args.int("day")?.let { day ->
            if (day !in 1..7) fail("day must be 1 (Monday) to 7 (Sunday).")
            classes = classes.filter { it.slot.isoDay == day }
        }
        val (offset, limit) = args.page(200, 500)
        val sorted = classes.sortedWith(compareBy({ it.slot.isoDay }, { it.slot.start }, { it.id }))
        buildJsonObject {
            put("semester", dataset.semester.id)
            put("total", sorted.size)
            putJsonArray("classes") { sorted.drop(offset).take(limit).forEach { add(describe(dataset, it)) } }
        }
    },
    AgentTool(
        name = "preview_timetable",
        title = "Preview a timetable upload",
        description = "Checks a timetable file against a semester and lists what would change and every error, " +
            "without saving anything. The file uses the columns of the dashboard's import " +
            "(docs/guides/administrare.md). Always preview before upload_timetable.",
        scope = SCOPE_TIMETABLE_WRITE,
        input = timetableInput,
    ) { args -> importFrom(args, dryRun = true) },
    AgentTool(
        name = "upload_timetable",
        title = "Upload a timetable",
        description = "Replaces a semester's timetable with the file, if it has no errors. Students get it " +
            "at their next sync when the semester is current. Run preview_timetable first and show " +
            "the person what changes.",
        scope = SCOPE_TIMETABLE_WRITE,
        input = timetableInput,
        readOnly = false,
        destructive = true,
    ) { args -> importFrom(args, dryRun = false) },
    AgentTool(
        name = "list_announcements",
        title = "List announcements",
        description = "Published announcements, newest first, with their Markdown text, buttons, poll and form.",
        scope = SCOPE_POSTS_DRAFT,
        input = objectSchema("offset" to offsetProp, "limit" to limitProp(20, 50)),
    ) { args ->
        val (offset, limit) = args.page(20, 50)
        val list = services.announcements.list(offset, limit)
        buildJsonObject {
            put("announcements", AppJson.encodeToJsonElement(ListSerializer(Announcement.serializer()), list))
        }
    },
    AgentTool(
        name = "list_events",
        title = "List events",
        description = "Published events: upcoming ones by default, soonest first, or past ones.",
        scope = SCOPE_POSTS_DRAFT,
        input = objectSchema(
            "past" to boolProp("Past events instead of upcoming ones."),
            "offset" to offsetProp,
            "limit" to limitProp(20, 50),
        ),
    ) { args ->
        val (offset, limit) = args.page(20, 50)
        val list = services.events.list(args.bool("past") ?: false, offset, limit)
        buildJsonObject { put("events", AppJson.encodeToJsonElement(ListSerializer(Event.serializer()), list)) }
    },
    AgentTool(
        name = "list_drafts",
        title = "List drafts",
        description = "Unpublished drafts of announcements or events, written in the dashboard or by an agent.",
        scope = SCOPE_POSTS_DRAFT,
        input = objectSchema(
            "kind" to stringProp("Which drafts.", listOf("announcement", "event")),
            "offset" to offsetProp,
            "limit" to limitProp(20, 50),
            required = listOf("kind"),
        ),
    ) { args ->
        val kind = draftKind(args.text("kind")!!)
        val (offset, limit) = args.page(20, 50)
        val drafts = services.composeDrafts.list(kind, offset, limit)
        buildJsonObject {
            put("total", services.composeDrafts.count(kind))
            putJsonArray("drafts") { drafts.forEach { add(describe(it)) } }
        }
    },
    AgentTool(
        name = "draft_announcement",
        title = "Write an announcement draft",
        description = "Saves an announcement as a draft. Nobody sees it until a person publishes it from the " +
            "dashboard's Drafts tab, or publish_draft is called. Every student gets every announcement; " +
            "write for all of them. Give draft_id to replace a draft instead of making a new one.",
        scope = SCOPE_POSTS_DRAFT,
        input = objectSchema(
            "draft_id" to stringProp("Replace this draft instead of making a new one."),
            "title" to stringProp("At most $MAX_TITLE characters."),
            "body" to stringProp("Markdown, at most $MAX_BODY characters."),
            "author" to
                stringProp("Signature under the post, for example Secretariat FAIMA. At most $MAX_AUTHOR characters."),
            "pinned" to boolProp("Keep it at the top of the list."),
            "buttons" to buttonsSchema,
            "poll" to pollSchema,
            "form" to formSchema,
            required = listOf("title", "body", "author"),
        ),
        readOnly = false,
    ) { args ->
        val title = args.text("title")!!.trim()
        val body = args.text("body")!!.trim()
        val author = args.text("author")!!.trim()
        checkAnnouncement(title, body, author)
        val rich = richInput(args)
        validateRichInput(rich).getOrElse { fail(it.message.orEmpty()) }
        val form = buildMap {
            put("title", title)
            put("body", body)
            put("author", author)
            if (args.bool("pinned") == true) put("pinned", "on")
            if (!rich.isEmpty) put(RichInput.DRAFT_KEY, rich.toJson())
        }
        saveDraft(args, DraftKind.ANNOUNCEMENT, form, imageHash = null)
    },
    AgentTool(
        name = "draft_event",
        title = "Write an event draft",
        description = "Saves an event as a draft. An event needs a cover picture before it can be published: " +
            "send it as cover_image_base64 (JPEG or PNG, at most 8 MB), or a person adds one in the dashboard. " +
            "Dates are YYYY-MM-DD and times HH:MM, in the faculty's time zone. Give draft_id to replace a draft.",
        scope = SCOPE_POSTS_DRAFT,
        input = objectSchema(
            "draft_id" to
                stringProp("Replace this draft instead of making a new one. Its cover stays unless a new one is sent."),
            "title" to stringProp("At most $MAX_TITLE characters."),
            "body" to stringProp("Markdown, at most $MAX_BODY characters. May be empty."),
            "place" to stringProp("Where, at most 200 characters."),
            "link" to stringProp("An https:// link for the event."),
            "start_date" to stringProp("YYYY-MM-DD."),
            "start_time" to stringProp("HH:MM."),
            "end_date" to stringProp("YYYY-MM-DD, for an event over several days."),
            "end_time" to stringProp("HH:MM."),
            "notify" to boolProp("Send a notification to every phone when it is published. Default true."),
            "cover_image_base64" to stringProp("The cover picture, JPEG or PNG, base64."),
            "buttons" to buttonsSchema,
            "poll" to pollSchema,
            "form" to formSchema,
            required = listOf("title", "start_date", "start_time"),
        ),
        readOnly = false,
    ) { args ->
        val form = buildMap {
            listOf(
                "title",
                "body",
                "place",
                "link",
                "start_date",
                "start_time",
                "end_date",
                "end_time",
            ).forEach { name ->
                args.text(name)?.trim()?.takeIf { it.isNotEmpty() }?.let { put(name, it) }
            }
            if (args.bool("notify") != false) put("notify", "on")
        }.toMutableMap()
        val rich = richInput(args)
        val attachments = validateRichInput(rich).getOrElse { fail(it.message.orEmpty()) }
        EventDraft.parse(form, attachments).getOrElse { fail(it.message.orEmpty()) }
        if (!rich.isEmpty) form[RichInput.DRAFT_KEY] = rich.toJson()
        val cover = args.text("cover_image_base64")?.let { encoded ->
            val bytes = runCatching { Base64.getMimeDecoder().decode(encoded) }.getOrNull()
                ?: fail("cover_image_base64 is not valid base64.")
            if (bytes.size > EventImages.MAX_UPLOAD_BYTES) fail("The cover picture is over 8 MB.")
            try {
                services.events.stage(EventImages.process(bytes))
            } catch (e: ImageRejected) {
                fail(e.message.orEmpty())
            }
        }
        saveDraft(args, DraftKind.EVENT, form, imageHash = cover)
    },
    AgentTool(
        name = "publish_draft",
        title = "Publish a draft",
        description = "Publishes a draft to every student. An announcement, and an event saved with notify, " +
            "sends a notification to every phone. This cannot be called back: confirm with the person first.",
        scope = SCOPE_POSTS_PUBLISH,
        input = objectSchema(
            "draft_id" to stringProp("From list_drafts or a draft_ tool."),
            required = listOf("draft_id"),
        ),
        readOnly = false,
    ) { args ->
        val id = uuidArg(args.text("draft_id")!!, "draft_id")
        val draft = services.composeDrafts.get(id, DraftKind.ANNOUNCEMENT)
            ?: services.composeDrafts.get(id, DraftKind.EVENT)
            ?: notFound("There is no draft $id. It may have been published or deleted already; see list_drafts.")
        if (draft.kind == DraftKind.ANNOUNCEMENT) publishAnnouncement(draft) else publishEvent(draft)
    },
    AgentTool(
        name = "update_post",
        title = "Edit a published post",
        description = "Changes the text fields of a published announcement or event; what is not given stays. " +
            "Buttons, poll, form and pictures stay as they are; change those in the dashboard. " +
            "Editing sends no notification.",
        scope = SCOPE_POSTS_PUBLISH,
        input = objectSchema(
            "id" to stringProp("The announcement's or event's id."),
            "title" to stringProp("At most $MAX_TITLE characters."),
            "body" to stringProp("Markdown."),
            "author" to stringProp("Announcements only: the signature."),
            "pinned" to boolProp("Announcements only."),
            "place" to stringProp("Events only."),
            "link" to stringProp("Events only: an https:// link, or an empty string to remove it."),
            "start_date" to stringProp("Events only: YYYY-MM-DD."),
            "start_time" to stringProp("Events only: HH:MM."),
            "end_date" to stringProp("Events only: YYYY-MM-DD, or empty to remove."),
            "end_time" to stringProp("Events only: HH:MM, or empty to remove."),
            required = listOf("id"),
        ),
        readOnly = false,
    ) { args ->
        val id = args.text("id")!!
        services.announcements.byId(id)?.let { return@AgentTool updateAnnouncement(it, args) }
        services.events.byId(id)?.let { return@AgentTool updateEvent(it, args) }
        notFound("There is no announcement or event $id.")
    },
    AgentTool(
        name = "delete_post",
        title = "Delete a published post",
        description = "Deletes an announcement or event for every student, with its poll votes and form answers. " +
            "This cannot be undone: confirm with the person first.",
        scope = SCOPE_POSTS_PUBLISH,
        input = objectSchema("id" to stringProp("The announcement's or event's id."), required = listOf("id")),
        readOnly = false,
        destructive = true,
    ) { args ->
        val id = args.text("id")!!
        val announcement = services.announcements.byId(id)
        val event = if (announcement == null) services.events.byId(id) else null
        when {
            announcement != null -> {
                services.announcements.delete(id)
                audit(AuditCategory.ANNOUNCEMENTS, "a șters anunțul ${announcement.title}")
            }
            event != null -> {
                services.events.delete(id)
                audit(AuditCategory.EVENTS, "a șters evenimentul ${event.title}")
            }
            else -> notFound("There is no announcement or event $id.")
        }
        buildJsonObject { put("deleted", id) }
    },
    AgentTool(
        name = "list_reports",
        title = "List timetable problem reports",
        description = "Problems students reported about a class: which class, what they wrote and the status. " +
            "Who sent a report is never shown.",
        scope = SCOPE_REPORTS_READ,
        input = objectSchema(
            "status" to stringProp("Open reports (default) or closed ones.", listOf("open", "closed")),
            "semester" to stringProp("Only this semester's reports."),
            "offset" to offsetProp,
            "limit" to limitProp(50, 100),
        ),
    ) { args ->
        val closed = when (args.text("status") ?: "open") {
            "open" -> false
            "closed" -> true
            else -> fail("status is open or closed.")
        }
        val semester = args.text("semester")
        val (offset, limit) = args.page(50, 100)
        val total = services.reports.count(closed, semester, searchStudent = false)
        val page = services.reports.page(closed, offset, limit, semester, searchStudent = false)
        buildJsonObject {
            put("total", total)
            putJsonArray("reports") {
                page.forEach { r ->
                    add(
                        buildJsonObject {
                            put("id", r.id.toString())
                            put("semester", r.semesterId)
                            put("subject", r.snapshot.subjectName)
                            put("professor", r.snapshot.professorName)
                            put("room", r.snapshot.room)
                            put("audience", r.snapshot.audience)
                            put("class", classJson(r.snapshot.activity))
                            put("description", r.description)
                            put("status", r.status.value)
                            put("created_at", r.createdAt.toString())
                            put("reviewed_at", r.reviewedAt?.toString())
                        },
                    )
                }
            }
        }
    },
    AgentTool(
        name = "resolve_report",
        title = "Close a timetable problem report",
        description = "Marks a report fixed (the timetable was corrected) or dismissed (nothing was wrong).",
        scope = SCOPE_REPORTS_WRITE,
        input = objectSchema(
            "id" to stringProp("The report's id, from list_reports."),
            "status" to stringProp("fixed or dismissed.", listOf("fixed", "dismissed")),
            required = listOf("id", "status"),
        ),
        readOnly = false,
    ) { args ->
        val id = uuidArg(args.text("id")!!, "id")
        val status = when (args.text("status")) {
            "fixed" -> ReportStatus.FIXED
            "dismissed" -> ReportStatus.DISMISSED
            else -> fail("status is fixed or dismissed.")
        }
        services.reports.find(id) ?: notFound("There is no report $id.")
        if (!services.reports.review(id, status, null)) {
            fail("The report $id is already closed.", HttpStatusCode.Conflict, ErrorCodes.BAD_REQUEST)
        }
        val word = if (status == ReportStatus.FIXED) "rezolvată" else "respinsă"
        audit(AuditCategory.REPORTS, "a marcat o problemă de orar ca $word")
        buildJsonObject {
            put("id", id.toString())
            put("status", status.value)
        }
    },
    AgentTool(
        name = "get_results",
        title = "Poll and form results",
        description = "The poll totals and the form answers of an announcement or event. " +
            "Form answers come without names, also for forms that are not anonymous.",
        scope = SCOPE_RESULTS_READ,
        input = objectSchema(
            "id" to stringProp("The announcement's or event's id."),
            "offset" to offsetProp,
            "limit" to limitProp(100, 500),
            required = listOf("id"),
        ),
    ) { args ->
        val id = args.text("id")!!
        val (offset, limit) = args.page(100, 500)
        val post: Pair<PostPoll?, PostForm?> = services.announcements.byId(id)?.let { it.poll to it.form }
            ?: services.events.byId(id)?.let { it.poll to it.form }
            ?: notFound("There is no announcement or event $id.")
        val (poll, form) = post
        if (poll == null && form == null) fail("The post $id has neither a poll nor a form.")
        val pollResults = poll?.let { services.interactions.pollResultsForAdmin(it.id) }
        val formPage = form?.let { f ->
            services.interactions.formResponsesPage(f.id, anonymous = true, offset, limit) to
                services.interactions.formResponseCount(f.id)
        }
        buildJsonObject {
            poll?.let { p ->
                val results = pollResults!!
                putJsonObject("poll") {
                    put("question", p.question)
                    put("voters", results.totalVoters)
                    put("allow_multiple", p.allowMultiple)
                    put("closes_at", p.closesAt?.toString())
                    putJsonArray("options") {
                        p.options.forEach { o ->
                            add(
                                buildJsonObject {
                                    put("label", o.label)
                                    put("votes", results.counts[o.id] ?: 0)
                                },
                            )
                        }
                    }
                }
            }
            form?.let { f ->
                // questions may share a label; numbered, so one answer does not replace the other
                val seen = mutableMapOf<String, Int>()
                val labels = f.fields.associate { field ->
                    val nth = seen.merge(field.label, 1, Int::plus)!!
                    field.id to if (nth == 1) field.label else "${field.label} ($nth)"
                }
                val (rows, total) = formPage!!
                putJsonObject("form") {
                    put("title", f.title)
                    put("answers_total", total)
                    putJsonArray("answers") {
                        rows.forEach { row ->
                            add(
                                buildJsonObject {
                                    put("submitted_at", row.submittedAt.toString())
                                    putJsonObject("answers") {
                                        row.answers.forEach { (fieldId, values) ->
                                            putJsonArray(labels[fieldId] ?: fieldId) {
                                                values.forEach { add(JsonPrimitive(it)) }
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    },
)

private val timetableInput = objectSchema(
    "semester" to stringProp("Semester id, from list_semesters."),
    "csv" to stringProp("The timetable as CSV text."),
    "file_base64" to stringProp("Or the file itself, CSV or Excel (.xlsx), base64. At most 5 MB."),
    required = listOf("semester"),
)

private val buttonsSchema = arrayProp(
    "Buttons under the text, each opening a link.",
    objectSchema(
        "label" to stringProp("At most 60 characters."),
        "url" to stringProp("An https:// address."),
        "primary" to boolProp("A filled button; the others are outlined."),
        required = listOf("label", "url"),
    ),
)

private val deadlineProp =
    stringProp("YYYY-MM-DD or YYYY-MM-DD HH:MM in the faculty's time zone; a date alone means 23:59.")

private val pollSchema = objectSchema(
    "question" to stringProp("At most 300 characters."),
    "options" to arrayProp("At least two answers, each at most 120 characters.", stringProp("An answer.")),
    "allow_multiple" to boolProp("Students may pick several answers."),
    "show_results" to boolProp("Students see the totals after voting."),
    "closes_at" to deadlineProp,
    required = listOf("question", "options"),
    description = "A poll under the post. Staff see only the totals, never who voted.",
)

private val formSchema = objectSchema(
    "title" to stringProp("At most 200 characters."),
    "submit_label" to stringProp("The submit button's text, at most 40 characters."),
    "anonymous" to boolProp(
        "Staff see the answers without names. Students are told before they answer whether staff see their name.",
    ),
    "closes_at" to deadlineProp,
    "fields" to arrayProp(
        "The questions.",
        objectSchema(
            "label" to stringProp("The question, at most 200 characters."),
            "kind" to stringProp(
                "The kind of answer.",
                listOf(
                    FormFieldKinds.SHORT_TEXT,
                    FormFieldKinds.LONG_TEXT,
                    FormFieldKinds.SINGLE_CHOICE,
                    FormFieldKinds.MULTI_CHOICE,
                ),
            ),
            "required" to boolProp("The student must answer it."),
            "options" to arrayProp("For the choice kinds: 2 to 20 options.", stringProp("An option.")),
            required = listOf("label", "kind"),
        ),
    ),
    required = listOf("fields"),
    description = "A form under the post.",
)

private suspend fun ToolCall.semesterDataset(id: String?): Dataset {
    val semesterId = id ?: services.datasets.current()?.dataset?.semester?.id
        ?: fail("No semester is current yet; pass semester. See list_semesters.")
    return services.datasets.dataset(semesterId) ?: notFound(
        "There is no semester $semesterId. The semesters are " +
            services.datasets.semesters().joinToString { it.semester.id } + ".",
    )
}

private fun classJson(a: Activity): JsonElement = buildJsonObject {
    put("type", a.type.name.lowercase())
    put("slot", AppJson.encodeToJsonElement(WeeklySlot.serializer(), a.slot))
}

private fun describe(dataset: Dataset, a: Activity): JsonObject = buildJsonObject {
    val subject = dataset.subjectsById[a.subjectId]
    val professor = dataset.professorsById[a.professorId]
    put("id", a.id)
    put("subject", subject?.name?.ro)
    put("subject_en", subject?.name?.en)
    put("subject_code", subject?.code)
    put("type", a.type.name.lowercase())
    put("day", a.slot.isoDay)
    put("start", a.slot.start.toString())
    put("end", a.slot.end.toString())
    put(
        "weeks",
        AppJson.encodeToJsonElement(WeeklySlot.serializer(), a.slot).let {
            (it as JsonObject)["weeks"]
                ?: JsonNull
        },
    )
    put("professor", professor?.let { "${it.title} ${it.name}".trim() })
    put("room", dataset.roomsById[a.roomId]?.code)
    putJsonArray("audience") {
        a.audience.seriesIds.forEach { id ->
            dataset.series.firstOrNull { it.id == id }?.let { add(JsonPrimitive("seria ${it.name}, anul ${it.year}")) }
        }
        a.audience.groupIds.forEach { id -> dataset.groupsById[id]?.let { add(JsonPrimitive(it.code)) } }
        a.audience.halfGroupIds.forEach { id ->
            dataset.halfGroupsById[id]?.let { h ->
                add(JsonPrimitive("${dataset.groupsById[h.groupId]?.code.orEmpty()}/${h.suffix}"))
            }
        }
    }
    put("open_to_erasmus", a.openToErasmus)
}

private suspend fun ToolCall.importFrom(args: JsonObject, dryRun: Boolean): JsonElement {
    val csv = args.text("csv")
    val file = args.text("file_base64")
    val bytes = when {
        csv != null && file != null -> fail("Send csv or file_base64, not both.")
        csv != null -> csv.toByteArray()
        file != null -> runCatching { Base64.getMimeDecoder().decode(file) }.getOrNull()
            ?: fail("file_base64 is not valid base64.")
        else -> fail("Send the timetable as csv or file_base64.")
    }
    val report = importTimetable(services, token, args.text("semester")!!, bytes, dryRun)
    return AppJson.encodeToJsonElement(TimetableImportReport.serializer(), report)
}

private fun draftKind(text: String) = when (text) {
    "announcement" -> DraftKind.ANNOUNCEMENT
    "event" -> DraftKind.EVENT
    else -> fail("kind is announcement or event.")
}

private fun uuidArg(text: String, name: String): UUID =
    runCatching { UUID.fromString(text.trim()) }.getOrNull() ?: fail("$name is not a valid id.")

private fun describe(d: ComposeDraft): JsonObject = buildJsonObject {
    put("id", d.id.toString())
    put("kind", d.kind.name.lowercase())
    put("title", d.title)
    putJsonObject("fields") { d.form.filterKeys { it != RichInput.DRAFT_KEY }.forEach { (k, v) -> put(k, v) } }
    d.form[RichInput.DRAFT_KEY]?.let { put("attachments", AppJson.parseToJsonElement(it)) }
    if (d.kind == DraftKind.EVENT) put("has_cover_image", d.imageHash != null)
    put("created_by", d.createdBy)
    put("updated_by", d.updatedBy)
    put("updated_at", d.updatedAt.toString())
}

private fun checkAnnouncement(title: String, body: String, author: String) {
    if (title.isEmpty() || body.isEmpty() || author.isEmpty()) fail("title, body and author cannot be empty.")
    if (title.length > MAX_TITLE) fail("title is over $MAX_TITLE characters.")
    if (body.length > MAX_BODY) fail("body is over $MAX_BODY characters.")
    if (author.length > MAX_AUTHOR) fail("author is over $MAX_AUTHOR characters.")
}

/** "2026-12-20 18:00" as the date and time fields the dashboard's form has. */
private fun deadline(text: String?): Pair<String, String> {
    val parts = text?.trim().orEmpty().split(' ', 'T').filter { it.isNotEmpty() }
    return parts.getOrElse(0) { "" } to parts.getOrElse(1) { "" }
}

private fun richInput(args: JsonObject): RichInput {
    val buttons = args.list("buttons").orEmpty().map { el ->
        val b = el.asObject("buttons[]")
        ButtonInput(b.text("label").orEmpty(), b.text("url").orEmpty(), b.bool("primary") ?: false)
    }
    val poll = args.obj("poll")?.let { p ->
        val (date, time) = deadline(p.text("closes_at"))
        PollInput(
            enabled = true,
            question = p.text("question").orEmpty(),
            options = p.list("options").orEmpty().map { PollOptionInput(label = it.asText("poll.options[]")) },
            allowMultiple = p.bool("allow_multiple") ?: false,
            showResults = p.bool("show_results") ?: false,
            closeDate = date,
            closeTime = time,
        )
    } ?: PollInput()
    val form = args.obj("form")?.let { f ->
        val (date, time) = deadline(f.text("closes_at"))
        FormInput(
            enabled = true,
            title = f.text("title").orEmpty(),
            submitLabel = f.text("submit_label").orEmpty(),
            anonymous = f.bool("anonymous") ?: false,
            closeDate = date,
            closeTime = time,
            fields = f.list("fields").orEmpty().map { el ->
                val q = el.asObject("form.fields[]")
                FormFieldInput(
                    label = q.text("label").orEmpty(),
                    kind = q.text("kind") ?: FormFieldKinds.SHORT_TEXT,
                    required = q.bool("required") ?: false,
                    optionsText = q.list("options").orEmpty().joinToString("\n") { it.asText("options[]") },
                )
            },
        )
    } ?: FormInput()
    return RichInput(buttons = buttons, poll = poll, form = form)
}

private suspend fun ToolCall.saveDraft(
    args: JsonObject,
    kind: DraftKind,
    form: Map<String, String>,
    imageHash: String?,
): JsonElement {
    val replacing = args.text("draft_id")?.let { text ->
        services.composeDrafts.get(uuidArg(text, "draft_id"), kind)
            ?: notFound("There is no ${kind.name.lowercase()} draft $text; leave draft_id out to make a new one.")
    }
    val (id, _) = services.composeDrafts.save(
        replacing?.id,
        kind,
        form,
        imageHash ?: replacing?.imageHash,
        token.actor,
        replacing?.extraImageHashes.orEmpty(),
    )
    val category = if (kind == DraftKind.ANNOUNCEMENT) AuditCategory.ANNOUNCEMENTS else AuditCategory.EVENTS
    audit(category, "a salvat ciorna ${draftSubject(kind, form["title"].orEmpty())}")
    val list = if (kind == DraftKind.ANNOUNCEMENT) "announcements" else "events"
    return buildJsonObject {
        put("draft_id", id.toString())
        put("dashboard_path", "/admin/$list/new?draft=$id")
        if (kind == DraftKind.EVENT && (imageHash ?: replacing?.imageHash) == null) {
            put("note", "This event has no cover picture yet; it cannot be published until it has one.")
        }
    }
}

private suspend fun ToolCall.publishAnnouncement(draft: ComposeDraft): JsonElement {
    val f = draft.form
    val title = f["title"].orEmpty().trim()
    val body = f["body"].orEmpty().trim()
    val author = f["author"].orEmpty().trim()
    checkAnnouncement(title, body, author)
    val attachments = validateRichInput(RichInput.fromDraft(draft)).getOrElse { fail(it.message.orEmpty()) }
    val announcement = services.announcements.publish(title, body, author, f["pinned"] == "on", attachments)
    services.composeDrafts.delete(draft.id, DraftKind.ANNOUNCEMENT)
    audit(AuditCategory.ANNOUNCEMENTS, "a publicat anunțul ${announcement.title} dintr-o ciornă")
    val drift = services.push.clockDrift()
    if (drift == null) services.push.announce(announcement)
    return buildJsonObject {
        put("published", AppJson.encodeToJsonElement(Announcement.serializer(), announcement))
        put("notified", drift == null)
        if (drift != null) put("note", "The server's clock is off, so no notification was sent. Tell the faculty's IT.")
    }
}

private suspend fun ToolCall.publishEvent(draft: ComposeDraft): JsonElement {
    val attachments = validateRichInput(RichInput.fromDraft(draft)).getOrElse { fail(it.message.orEmpty()) }
    val fields = EventDraft.parse(draft.form, attachments).getOrElse { fail(it.message.orEmpty()) }
    val hash = draft.imageHash?.takeIf { services.events.imageSize(it) != null }
        ?: fail("The event has no cover picture. Send one with draft_event (draft_id and cover_image_base64).")
    val event = services.events.publish(fields, hash)
    services.composeDrafts.delete(draft.id, DraftKind.EVENT)
    audit(AuditCategory.EVENTS, "a publicat evenimentul ${event.title} dintr-o ciornă")
    val notify = draft.form["notify"] == "on"
    val drift = if (notify) services.push.clockDrift() else null
    if (notify && drift == null) services.push.announce(event, whenAndWhere(event))
    return buildJsonObject {
        put("published", AppJson.encodeToJsonElement(Event.serializer(), event))
        put("notified", notify && drift == null)
        if (drift != null) put("note", "The server's clock is off, so no notification was sent. Tell the faculty's IT.")
    }
}

private val eventOnly = listOf("place", "link", "start_date", "start_time", "end_date", "end_time")

private suspend fun ToolCall.updateAnnouncement(a: Announcement, args: JsonObject): JsonElement {
    eventOnly.firstOrNull { args[it] != null }?.let { fail("$it is for events; ${a.id} is an announcement.") }
    val title = args.text("title")?.trim() ?: a.title
    val body = args.text("body")?.trim() ?: a.body
    val author = args.text("author")?.trim() ?: a.author
    checkAnnouncement(title, body, author)
    services.announcements.update(a.id, title, body, author, args.bool("pinned") ?: a.pinned)
    audit(AuditCategory.ANNOUNCEMENTS, "a modificat anunțul $title")
    val saved = services.announcements.byId(a.id) ?: notFound("The announcement ${a.id} was deleted meanwhile.")
    return buildJsonObject { put("updated", AppJson.encodeToJsonElement(Announcement.serializer(), saved)) }
}

private suspend fun ToolCall.updateEvent(e: Event, args: JsonObject): JsonElement {
    listOf("author", "pinned").firstOrNull {
        args[it] != null
    }?.let { fail("$it is for announcements; ${e.id} is an event.") }
    val start = e.startsAt.toLocalDateTime(FacultyTimeZone)
    val end = e.endsAt?.toLocalDateTime(FacultyTimeZone)
    val form = mutableMapOf(
        "title" to e.title,
        "body" to e.body,
        "place" to e.place.orEmpty(),
        "link" to e.link.orEmpty(),
        "start_date" to start.date.toString(),
        "start_time" to hhmm(start.hour, start.minute),
        "end_date" to end?.date?.toString().orEmpty(),
        "end_time" to end?.let { hhmm(it.hour, it.minute) }.orEmpty(),
    )
    (listOf("title", "body") + eventOnly).forEach { name -> args.text(name)?.let { form[name] = it.trim() } }
    val attachments = PostAttachments(e.gallery, e.buttons, e.poll, e.form)
    val fields = EventDraft.parse(form, attachments).getOrElse { fail(it.message.orEmpty()) }
    services.events.update(e.id, fields, e.image.substringAfterLast('/').removeSuffix(".jpg"))
    audit(AuditCategory.EVENTS, "a modificat evenimentul ${fields.title}")
    val saved = services.events.byId(e.id) ?: notFound("The event ${e.id} was deleted meanwhile.")
    return buildJsonObject { put("updated", AppJson.encodeToJsonElement(Event.serializer(), saved)) }
}

private fun hhmm(hour: Int, minute: Int) = "%02d:%02d".format(hour, minute)
