// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.utils.io.toByteArray
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import net.mehstudios.etimetable.model.Event
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.events.EventFields
import net.mehstudios.etimetable.server.events.EventImages
import net.mehstudios.etimetable.server.events.EventRepository
import net.mehstudios.etimetable.server.events.ImageRejected

private const val LIST = "/admin/events"
private const val MAX_TITLE = 200
private const val MAX_BODY = 20_000

private val WEEKDAYS_RO = listOf("Luni", "Marți", "Miercuri", "Joi", "Vineri", "Sâmbătă", "Duminică")
private val WEEKDAYS_EN = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val MONTHS_RO = listOf(
    "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie",
    "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie",
)
private val MONTHS_EN = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

/** The app's backdrop on an event's page: square for a photo, up to 3:4 for a poster. */
private const val HERO_MIN_RATIO = 0.75f
private const val HERO_MAX_RATIO = 1f

/** "Joi, 20 noiembrie", as the app writes a day. */
internal fun dayLabel(d: LocalDate, lang: AdminLang = AdminLang.RO): String {
    val weekdays = if (lang.isEn) WEEKDAYS_EN else WEEKDAYS_RO
    val months = if (lang.isEn) MONTHS_EN else MONTHS_RO
    return "${weekdays[d.dayOfWeek.isoDayNumber - 1]}, ${d.day} ${months[d.month.ordinal]}"
}

/** "Joi, 20 noiembrie, 10:00 - 12:00 · Aula BN", as the app's card writes it. */
internal fun whenAndWhere(event: Event, withPlace: Boolean = true, lang: AdminLang = AdminLang.RO): String = timeSpan(
    event.startsAt.toLocalDateTime(FacultyTimeZone),
    event.endsAt?.toLocalDateTime(FacultyTimeZone),
    event.place?.takeIf { withPlace },
    lang,
)

private fun timeSpan(
    start: LocalDateTime,
    end: LocalDateTime?,
    place: String?,
    lang: AdminLang = AdminLang.RO,
): String {
    fun time(t: LocalTime) = t.toString().take(5)
    val span = when {
        end == null -> "${dayLabel(start.date, lang)}, ${time(start.time)}"
        end.date == start.date -> "${dayLabel(start.date, lang)}, ${time(start.time)} - ${time(end.time)}"
        else -> "${dayLabel(start.date, lang)}, ${time(start.time)} - ${dayLabel(end.date, lang)}, ${time(end.time)}"
    }
    return listOfNotNull(span, place).joinToString(" · ")
}

internal fun Route.eventRoutes(services: Services) {
    page("/events", services) { admin ->
        val lang = admin.lang
        val showDrafts = call.parameters["view"] == "drafts"
        val past = !showDrafts && call.parameters["when"] == "past"
        val upcomingCount = services.events.count(past = false)
        val pastCount = services.events.count(past = true)
        val draftCount = services.composeDrafts.count(DraftKind.EVENT)
        val paging = call.parameters.paging(
            when {
                showDrafts -> draftCount
                past -> pastCount
                else -> upcomingCount
            },
        )
        val events = if (showDrafts) emptyList() else services.events.list(past, paging.offset, paging.size)
        val pollCounts = services.interactions.pollCountsByIds(events.mapNotNull { it.poll?.id })
        val formCounts = services.interactions.formCountsByIds(events.mapNotNull { it.form?.id })
        val drafts = if (showDrafts) {
            services.composeDrafts.list(
                DraftKind.EVENT,
                paging.offset,
                paging.size,
            )
        } else {
            emptyList()
        }
        call.respondHtml {
            adminPage(
                lang.t("Evenimente", "Events"),
                admin,
                Section.EVENTS,
                context = {
                    +lang.t(
                        "Cardurile cu imagine din fila Evenimente a aplicației; le văd toți studenții.",
                        "Image cards in the app's Events tab; visible to all students.",
                    )
                },
                actions = { a(href = "$LIST/new", classes = "btn") { +lang.t("Eveniment nou", "New event") } },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                tableCard(
                    filters = {
                        nav("tabs") {
                            attributes["aria-label"] = lang.t("Când", "When")
                            a(href = LIST, classes = if (past || showDrafts) null else "active") {
                                +lang.t("Următoare", "Upcoming")
                                span("n") { +upcomingCount.toString() }
                            }
                            a(href = "$LIST?when=past", classes = if (past) "active" else null) {
                                +lang.t("Trecute", "Past")
                                span("n") { +pastCount.toString() }
                            }
                            draftsTab(LIST, draftCount, showDrafts, lang)
                        }
                    },
                    footer = { pager(paging, LIST, call.request.queryParameters, lang) },
                ) {
                    if (showDrafts) {
                        if (drafts.isEmpty()) {
                            emptyState(
                                lang.t("Nicio ciornă", "No drafts"),
                                lang.t(
                                    "Salvează ciorna din pagina unui eveniment nou, ca să-l termini mai târziu, " +
                                        "tu sau un coleg.",
                                    "Save a draft when creating an event to finish it later.",
                                ),
                            )
                        } else {
                            eventDraftTable(drafts, lang)
                        }
                    } else if (events.isEmpty()) {
                        if (past) {
                            emptyState(
                                lang.t("Niciun eveniment trecut", "No past events"),
                                lang.t(
                                    "Evenimentele ajung aici după ce se termină. Aplicația le mai arată " +
                                        "${EventRepository.KEPT_DAYS} de zile, la Trecute.",
                                    "Events move here after they end. The app still displays them for " +
                                        "${EventRepository.KEPT_DAYS} days under Past.",
                                ),
                            )
                        } else {
                            emptyState(
                                lang.t("Niciun eveniment programat", "No upcoming events"),
                                lang.t(
                                    "Un eveniment are o imagine, o dată și, dacă vrei, un loc, o descriere și un link.",
                                    "An event has an image, a date, and optionally a place, description and link.",
                                ),
                            ) {
                                a(href = "$LIST/new", classes = "btn") {
                                    +lang.t("Adaugă un eveniment", "Add an event")
                                }
                            }
                        }
                    } else {
                        eventTable(events, past, pollCounts, formCounts, lang)
                    }
                }
                if (past && events.isNotEmpty()) {
                    p("hint") {
                        +lang.t(
                            "Aplicația le arată încă ${EventRepository.KEPT_DAYS} de zile după ce se termină, la Trecute.",
                            "The app keeps showing them for ${EventRepository.KEPT_DAYS} days after they end under Past.",
                        )
                    }
                }
            }
        }
    }
    page("/events/new", services) { admin ->
        val saved = call.parameters["draft"]?.let {
            services.draft(it, DraftKind.EVENT) ?: return@page draftGone(LIST, admin.lang)
        }
        val draft = saved?.let {
            val size = it.imageHash?.let { hash -> services.events.imageSize(hash) }
            EventDraft.of(it, size?.let { (w, h) -> w.toFloat() / h })
        }
        call.respondHtml {
            composeEvent(
                admin,
                null,
                draft ?: EventDraft.empty(),
                saved,
                call.parameters["msg"],
                call.parameters["err"],
            )
        }
    }
    action("/events", services) { admin ->
        val lang = admin.lang
        val draft = receiveDraft(services, existing = null, lang = lang)
        val saved = services.draft(draft.value("draft"), DraftKind.EVENT)
        if (draft.value("save") == "draft") {
            val kept = draft.kept()
            val problem = draftProblem(kept, lang) ?: return@action saveDraft(
                services,
                admin,
                DraftKind.EVENT,
                LIST,
                saved,
                draft.value("draft_seen"),
                kept,
                draft.imageHash,
                draft.imageError ?: draft.richError,
                extraImageHashes = draft.rich.galleryHashes(),
            )
            return@action call.respondHtml { composeEvent(admin, null, draft, saved, err = problem) }
        }
        if (draft.preview || draft.actionHandled || draft.error != null) {
            return@action call.respondHtml { composeEvent(admin, null, draft, saved) }
        }
        draftConflict(draft.value("draft"), saved, draft.value("draft_seen"), lang)?.let { conflict ->
            return@action call.respondHtml { composeEvent(admin, null, draft, null, err = conflict) }
        }
        val event = services.events.publish(draft.fields!!, draft.imageHash!!)
        val fromDraft = saved?.let { services.composeDrafts.delete(it.id, DraftKind.EVENT) } != null
        services.audit.record(
            admin,
            AuditCategory.EVENTS,
            "a publicat evenimentul ${event.title}" + if (fromDraft) " dintr-o ciornă" else "",
        )
        if (draft.notify) {
            // every message would fail, so the admin hears why instead of phones staying silent
            val drift = services.push.clockDrift()
            if (drift != null) {
                return@action call.respondRedirect("$LIST?err=${clockNotice(drift, lang).encodeURLParameter()}")
            }
            services.push.announce(event, whenAndWhere(event))
        }
        call.respondRedirect(
            "$LIST?msg=${lang.t("Evenimentul a fost publicat.", "Event published.").encodeURLParameter()}",
        )
    }
    page("/events/{id}", services) { admin ->
        val event = services.events.byId(call.parameters["id"].orEmpty())
            ?: return@page call.respond(HttpStatusCode.NotFound)
        val answers = services.answersOn(event.poll, event.form)
        call.respondHtml { composeEvent(admin, event, EventDraft.of(event), null, answers = answers) }
    }
    action("/events/{id}", services) { admin ->
        val lang = admin.lang
        val event = services.events.byId(call.parameters["id"].orEmpty())
            ?: return@action call.respond(HttpStatusCode.NotFound)
        val answers = services.answersOn(event.poll, event.form)
        val draft = receiveDraft(services, existing = event, lang = lang)
        if (draft.preview || draft.actionHandled || draft.error != null) {
            return@action call.respondHtml {
                composeEvent(admin, event, draft, null, answers = answers)
            }
        }
        services.events.update(event.id, draft.fields!!, draft.imageHash!!)
        services.audit.record(admin, AuditCategory.EVENTS, "a modificat evenimentul ${draft.fields!!.title}")
        call.respondRedirect("$LIST?msg=${lang.t("Evenimentul a fost salvat.", "Event saved.").encodeURLParameter()}")
    }
    action("/events/{id}/delete", services) { admin ->
        val lang = admin.lang
        val id = call.parameters["id"].orEmpty()
        services.events.byId(id)?.let {
            services.audit.record(admin, AuditCategory.EVENTS, "a șters evenimentul ${it.title}")
        }
        services.events.delete(id)
        call.respondRedirect("$LIST?msg=${lang.t("Evenimentul a fost șters.", "Event deleted.").encodeURLParameter()}")
    }
    draftDeleteRoute(services, DraftKind.EVENT, "/events")
}

private fun FlowContent.eventDraftTable(drafts: List<ComposeDraft>, lang: AdminLang) {
    draftTable(drafts, LIST, listOf(lang.t("Eveniment", "Event"), lang.t("Când", "When")), lang) { d ->
        val draft = EventDraft.of(d, null)
        td {
            div("list-thumb") {
                if (d.imageHash != null) {
                    img(src = EventRepository.imagePath(d.imageHash), alt = "") { attributes["loading"] = "lazy" }
                } else {
                    div("no-pic") { unsafe { +svgIcon(ICON_PICTURE, 20) } }
                }
                div {
                    draftTitle(LIST, d, lang)
                    draft.value("place").takeIf { it.isNotBlank() }?.let { div("hint") { +it } }
                }
            }
        }
        td("tnum") { +(draft.timeLine(withPlace = false, lang = lang) ?: "-") }
    }
}

private fun FlowContent.eventTable(
    events: List<Event>,
    past: Boolean,
    pollCounts: Map<String, Int>,
    formCounts: Map<String, Int>,
    lang: AdminLang,
) {
    table {
        thead {
            tr {
                th { +lang.t("Eveniment", "Event") }
                th { +lang.t("Când", "When") }
                th { +lang.t("Publicat", "Published") }
                th { }
            }
        }
        tbody {
            events.forEach { e ->
                val badges = listOfNotNull(
                    e.poll?.let { "${lang.t("Sondaj", "Poll")} · ${pollCounts[it.id] ?: 0}" },
                    e.form?.let { "${lang.t("Formular", "Form")} · ${formCounts[it.id] ?: 0}" },
                )
                tr {
                    td {
                        div(if (past) "list-thumb past" else "list-thumb") {
                            img(src = e.image, alt = "") { attributes["loading"] = "lazy" }
                            div {
                                a(href = "$LIST/${e.id}") { +e.title }
                                e.place?.let { div("hint") { +it } }
                                if (badges.isNotEmpty()) {
                                    div("hint") {
                                        a(href = "$LIST/${e.id}/responses") { +badges.joinToString(" · ") }
                                    }
                                }
                            }
                        }
                    }
                    td("tnum") { +whenAndWhere(e, withPlace = false, lang = lang) }
                    td("tnum") { +shortTime(e.publishedAt, lang) }
                    td("actions") {
                        if (e.poll != null || e.form != null) {
                            a(href = "$LIST/${e.id}/responses", classes = "btn secondary") {
                                +lang.t("Rezultate", "Results")
                            }
                            +" "
                        }
                        a(href = "$LIST/${e.id}", classes = "btn secondary") { +lang.t("Editează", "Edit") }
                        +" "
                        form(action = "$LIST/${e.id}/delete", method = FormMethod.post) {
                            val confirmText = lang.t(
                                "Ștergi evenimentul? Dispare și din aplicații.",
                                "Delete event? It will also disappear from apps.",
                            )
                            onSubmit = "return confirm('$confirmText')"
                            button(classes = "danger") { +lang.t("Șterge", "Delete") }
                        }
                    }
                }
            }
        }
    }
}

/**
 * An event being written. The picture is kept on the server as soon as it is uploaded and
 * travels in the form as [imageHash], since a browser empties a file field on every new page.
 */
internal class EventDraft(
    val form: Map<String, String>,
    val imageHash: String?,
    val imageRatio: Float?,
    val notify: Boolean,
    val preview: Boolean,
    val error: String?,
    /** A new picture that could not be kept; a draft is saved without it. */
    val imageError: String? = null,
    val rich: RichInput = RichInput(),
    val attachments: PostAttachments? = PostAttachments(),
    val richError: String? = null,
    val actionHandled: Boolean = false,
    /** True when the form was sent, so what it holds is not saved yet. */
    val sent: Boolean = false,
) {
    val fields: EventFields?
        get() = if (error == null) parse(form, attachments ?: PostAttachments()).getOrNull() else null

    fun value(name: String) = form[name].orEmpty()

    /** What a saved draft keeps: the fields that are filled in, the picture apart. */
    fun kept(): Map<String, String> = form.filterKeys { it in DRAFT_FIELDS }.filterValues { it.isNotEmpty() } +
        (if (!rich.isEmpty) mapOf(RichInput.DRAFT_KEY to rich.toJson()) else emptyMap())

    /** The date line from whatever the form holds so far, or null until it has a day and a start. */
    fun timeLine(withPlace: Boolean, lang: AdminLang = AdminLang.RO): String? {
        val date = runCatching { LocalDate.parse(value("start_date").trim()) }.getOrNull() ?: return null
        val time = runCatching { LocalTime.parse(value("start_time").trim()) }.getOrNull() ?: return null
        val endDate = runCatching { LocalDate.parse(value("end_date").trim()) }.getOrNull() ?: date
        val end = runCatching {
            LocalTime.parse(value("end_time").trim())
        }.getOrNull()?.let { LocalDateTime(endDate, it) }
        return timeSpan(
            LocalDateTime(date, time),
            end,
            value("place").trim().ifEmpty {
                null
            }?.takeIf { withPlace },
            lang,
        )
    }

    companion object {
        private val DRAFT_FIELDS =
            setOf("title", "body", "place", "link", "start_date", "start_time", "end_date", "end_time", "notify")

        fun empty() = EventDraft(emptyMap(), null, null, notify = true, preview = false, error = null)

        fun of(d: ComposeDraft, imageRatio: Float?) = EventDraft(
            d.form,
            d.imageHash,
            imageRatio,
            notify = d.form["notify"] == "on",
            preview = false,
            error = null,
            rich = RichInput.fromDraft(d),
        )

        fun of(e: Event): EventDraft {
            val start = e.startsAt.toLocalDateTime(FacultyTimeZone)
            val end = e.endsAt?.toLocalDateTime(FacultyTimeZone)
            val form = mapOf(
                "title" to e.title,
                "body" to e.body,
                "place" to e.place.orEmpty(),
                // without a link of its own the event carries its first button's, for older apps
                "link" to e.link?.takeUnless { it == e.buttons.firstOrNull()?.url }.orEmpty(),
                "start_date" to start.date.toString(),
                "start_time" to start.time.toString().take(5),
                "end_date" to (end?.date?.takeIf { it != start.date }?.toString() ?: ""),
                "end_time" to (end?.time?.toString()?.take(5) ?: ""),
            )
            val att = PostAttachments(e.gallery, e.buttons, e.poll, e.form)
            return EventDraft(
                form,
                e.image.substringAfterLast('/').removeSuffix(".jpg"),
                e.imageRatio,
                false,
                false,
                null,
                rich = RichInput.fromAttachments(att, e.gallery),
                attachments = att,
            )
        }

        /** The text fields as an event, or the first thing wrong with them. */
        fun parse(
            form: Map<String, String>,
            attachments: PostAttachments = PostAttachments(),
            lang: AdminLang = AdminLang.RO,
        ): Result<EventFields> = runCatching {
            fun text(name: String) = form[name].orEmpty().trim()
            val title = text("title")
            val link = text("link").ifEmpty { null }
            when {
                title.isEmpty() -> fail(lang.t("Titlul este obligatoriu.", "Title is required."))
                title.length > MAX_TITLE -> fail(
                    lang.t("Titlul are peste 200 de caractere.", "Title exceeds 200 characters."),
                )
                text(
                    "place",
                ).length > 200 -> fail(
                    lang.t("Locul are peste 200 de caractere.", "Location exceeds 200 characters."),
                )
                text("body").length > MAX_BODY -> fail(
                    lang.t("Descrierea are peste 20000 de caractere.", "Description exceeds 20,000 characters."),
                )
                link != null && (link.length > 500 || !Regex("^https?://\\S+$").matches(link)) ->
                    fail(
                        lang.t(
                            "Linkul trebuie să înceapă cu https:// și să nu aibă spații.",
                            "The link must start with https:// and contain no spaces.",
                        ),
                    )
            }
            val startDate = runCatching { LocalDate.parse(text("start_date")) }.getOrNull()
                ?: fail(lang.t("Alege data evenimentului.", "Choose the event date."))
            val startTime = runCatching { LocalTime.parse(text("start_time")) }.getOrNull()
                ?: fail(lang.t("Alege ora de început.", "Choose the start time."))
            val endDate = text("end_date").ifEmpty { null }?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
                    ?: fail(lang.t("Data de sfârșit nu este validă.", "End date is not valid."))
            }
            val endTime = text("end_time").ifEmpty { null }?.let {
                runCatching { LocalTime.parse(it) }.getOrNull()
                    ?: fail(lang.t("Ora de sfârșit nu este validă.", "End time is not valid."))
            }
            val startsAt = LocalDateTime(startDate, startTime).toInstant(FacultyTimeZone)
            val endsAt = when {
                endTime != null -> LocalDateTime(endDate ?: startDate, endTime).toInstant(FacultyTimeZone)
                endDate != null -> fail(lang.t("Alege și ora de sfârșit.", "Choose an end time as well."))
                else -> null
            }
            if (endsAt != null && endsAt <= startsAt) {
                fail(lang.t("Sfârșitul trebuie să fie după început.", "End must be after start."))
            }
            EventFields(title, text("body"), text("place").ifEmpty { null }, link, startsAt, endsAt, attachments)
        }

        private fun fail(message: String): Nothing = throw IllegalArgumentException(message)
    }
}

/** Reads the multipart form; a new picture is checked, re-encoded and kept right away. */
private suspend fun RoutingContext.receiveDraft(services: Services, existing: Event?, lang: AdminLang): EventDraft {
    val form = mutableMapOf<String, String>()
    val items = linkedMapOf<String, MutableList<String>>()
    var upload: ByteArray? = null
    var tooBig = false
    val galleryUploads = mutableListOf<ByteArray>()
    var galleryTooBig = false
    call.receiveMultipart(formFieldLimit = EventImages.MAX_UPLOAD_BYTES * 8L + 1024L).forEachPart { part ->
        when (part) {
            is PartData.FormItem -> {
                val key = part.name.orEmpty()
                val text = part.value.unixLines()
                form[key] = text
                items.getOrPut(key) { mutableListOf() }.add(text)
            }
            is PartData.FileItem -> if (!part.originalFileName.isNullOrEmpty()) {
                val bytes = part.provider().toByteArray()
                when (part.name) {
                    "image" -> if (bytes.size > EventImages.MAX_UPLOAD_BYTES) tooBig = true else upload = bytes
                    "gallery_upload" -> if (bytes.size >
                        EventImages.MAX_UPLOAD_BYTES
                    ) {
                        galleryTooBig = true
                    } else {
                        galleryUploads += bytes
                    }
                }
            }
            else -> Unit
        }
        part.dispose()
    }
    var imageError: String? = if (tooBig) lang.t("Imaginea are peste 8 MB.", "Image exceeds 8 MB.") else null
    // an edit without a new picture keeps the event's own
    var hash = form["image_hash"]?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
        ?: existing?.image?.substringAfterLast('/')?.removeSuffix(".jpg")
    upload?.let { bytes ->
        try {
            hash = services.events.stage(EventImages.process(bytes))
        } catch (e: ImageRejected) {
            imageError = lang.t(e.message.orEmpty(), e.english)
        }
    }
    val size = hash?.let { services.events.imageSize(it) }
    if (size == null) hash = null
    val parsedRich = parseRichInput(services, items, galleryUploads, galleryTooBig, lang)
    val preview = form["preview"] != null
    val error = imageError
        ?: EventDraft.parse(form, parsedRich.attachments ?: PostAttachments(), lang).exceptionOrNull()?.message
        ?: (lang.t("Alege o imagine pentru eveniment.", "Choose an image for the event.").takeIf { hash == null })
        ?: parsedRich.error
    return EventDraft(
        form,
        hash,
        size?.let { it.first.toFloat() / it.second },
        notify = existing == null && form["notify"] == "on",
        preview = preview,
        error = error,
        imageError = imageError,
        rich = parsedRich.input,
        attachments = parsedRich.attachments,
        richError = parsedRich.error,
        actionHandled = parsedRich.actionHandled,
        sent = true,
    )
}

/** The compose page for a new event, or for [existing] when editing one. */
private fun HTML.composeEvent(
    admin: Admin,
    existing: Event?,
    draft: EventDraft,
    saved: ComposeDraft?,
    msg: String? = null,
    err: String? = null,
    answers: PostAnswers = PostAnswers(),
) {
    val lang = admin.lang
    val isNew = existing == null
    adminPage(
        if (isNew) lang.t("Eveniment nou", "New event") else lang.t("Editează evenimentul", "Edit event"),
        admin,
        Section.EVENTS,
        context = {
            a(href = LIST) { +lang.t("Evenimente", "Events") }
            if (existing != null) +" · ${whenAndWhere(existing, lang = lang)}"
            if (saved != null) draftContext(saved, lang)
        },
        actions = when {
            existing != null -> {
                {
                    if (existing.poll != null || existing.form != null) {
                        a(href = "$LIST/${existing.id}/responses", classes = "btn secondary") {
                            +lang.t("Rezultate", "Results")
                        }
                        +" "
                    }
                    form(action = "$LIST/${existing.id}/delete", method = FormMethod.post, classes = "inline") {
                        val confirmText = lang.t(
                            "Ștergi evenimentul? Dispare și din aplicații.",
                            "Delete event? It will also disappear from apps.",
                        )
                        onSubmit = "return confirm('$confirmText')"
                        button(classes = "danger") { +lang.t("Șterge", "Delete") }
                    }
                }
            }
            saved != null -> {
                { deleteDraftForm(LIST, saved, lang.t("Șterge ciorna", "Delete draft"), lang) }
            }
            else -> null
        },
    ) {
        notice(msg)
        notice(err ?: draft.error?.takeUnless { draft.preview || draft.actionHandled }, error = true)
        composeLayout(
            form = {
                form(
                    action = existing?.let { "$LIST/${it.id}" } ?: LIST,
                    method = FormMethod.post,
                    encType = FormEncType.multipartFormData,
                    classes = "card",
                ) {
                    attributes["data-compose"] = if (draft.sent) "unsaved" else ""
                    enterPreviews()
                    draftIdField(saved, draft.value("draft_seen"))
                    div("fields") { eventFields(draft, isNew, lang, answers) }
                    composeActions(
                        if (isNew) lang.t("Publică", "Publish") else lang.t("Salvează", "Save"),
                        LIST,
                        saveDraft = isNew,
                        lang = lang,
                    )
                }
            },
            phone = {
                phonePreview(
                    dark = admin.shell?.theme == "dark",
                    card = { eventCard(draft, lang) },
                    page = { eventOpened(draft, lang) },
                    below = {
                        if (draft.preview && draft.error != null) {
                            p { +"${lang.t("Înainte de publicare", "Before publishing")}: ${draft.error}" }
                        }
                        if (isNew) {
                            p {
                                attributes["data-preview-show"] = "notify"
                                if (!draft.notify) attributes["hidden"] = "hidden"
                                +lang.t(
                                    "La publicare, studenții primesc o notificare cu titlul și data evenimentului.",
                                    "When published, students receive a push notification with the title and date.",
                                )
                            }
                            p {
                                attributes["data-preview-hide"] = "notify"
                                if (draft.notify) attributes["hidden"] = "hidden"
                                +lang.t(
                                    "Fără notificare. Evenimentul apare în aplicație la următoarea sincronizare.",
                                    "No notification. The event appears in the app on the next sync.",
                                )
                            }
                        } else {
                            p {
                                +lang.t(
                                    "Aplicațiile primesc schimbările la următoarea sincronizare, fără notificare.",
                                    "Apps receive changes on the next sync without a notification.",
                                )
                            }
                        }
                    },
                    lang = lang,
                )
            },
        )
    }
}

private fun FlowContent.eventFields(
    draft: EventDraft,
    isNew: Boolean,
    lang: AdminLang,
    answers: PostAnswers = PostAnswers(),
) {
    countedField("title", lang.t("Titlu", "Title"), draft.value("title").length, MAX_TITLE) {
        textInput(name = "title") {
            id = "title"
            required = true
            maxLength = MAX_TITLE.toString()
            placeholder = lang.t("Ziua Carierei FAIMA", "FAIMA Career Day")
            value = draft.value("title")
        }
        p("hint") {
            +lang.t("Apare sub imagine, pe card, pe un singur rând.", "Shown under the cover image on a single line.")
        }
    }
    div("row3") {
        field("start_date", lang.t("Data", "Date")) {
            dateInput(name = "start_date") {
                id = "start_date"
                required = true
                value = draft.value("start_date")
            }
        }
        field("start_time", lang.t("Începe la", "Starts at")) {
            timeInput(name = "start_time") {
                id = "start_time"
                required = true
                value = draft.value("start_time")
            }
        }
        field("end_time", lang.t("Se termină la (opțional)", "Ends at (optional)")) {
            timeInput(name = "end_time") {
                id = "end_time"
                value = draft.value("end_time")
            }
        }
    }
    field("end_date", lang.t("Se termină în altă zi (opțional)", "Ends on another day (optional)")) {
        dateInput(name = "end_date") {
            id = "end_date"
            style = "max-width: 220px"
            value = draft.value("end_date")
        }
        p("hint") {
            +lang.t(
                "Completează doar pentru evenimente pe mai multe zile; necesită și ora de sfârșit.",
                "Fill only for multi-day events; also requires an end time.",
            )
        }
    }
    field("place", lang.t("Locul (opțional)", "Location (optional)")) {
        textInput(name = "place") {
            id = "place"
            maxLength = "200"
            placeholder = "Aula BN"
            value = draft.value("place")
        }
    }
    div("field") {
        label {
            htmlFor = "image"
            +if (draft.imageHash ==
                null
            ) {
                lang.t("Imagine", "Cover image")
            } else {
                lang.t("Imagine nouă (opțional)", "New cover image (optional)")
            }
        }
        div("image-pick") {
            div("thumb") {
                eventPicture(draft, empty = { unsafe { +svgIcon(ICON_PICTURE, 22) } })
            }
            div("pick") {
                if (draft.imageHash != null) hiddenInput(name = "image_hash") { value = draft.imageHash }
                fileInput(name = "image") {
                    id = "image"
                    accept = "image/jpeg,image/png"
                    if (draft.imageHash == null) required = true
                }
                p("hint") {
                    +lang.t(
                        "JPEG sau PNG, cel mult 8 MB. Se micșorează la 1600 px. Cardul o taie la 16:9, " +
                            "pagina evenimentului o arată mai mare; ține textul unui afiș spre mijloc.",
                        "JPEG or PNG, max 8 MB. Resized to 1600 px. The card crops to 16:9 while the " +
                            "event page shows more height; keep poster text near the center.",
                    )
                }
            }
        }
    }
    countedField(
        "body",
        lang.t("Descriere (opțional)", "Description (optional)"),
        draft.value("body").length,
        MAX_BODY,
    ) {
        markdownToolbar(lang)
        textArea {
            id = "body"
            name = "body"
            rows = "8"
            +draft.value("body")
        }
        p("hint") {
            +lang.t(
                "Un rând liber începe un paragraf nou. **îngroșat**, *cursiv*, [link](https://faima.upb.ro), " +
                    "liste cu - la început de rând.",
                "A blank line starts a new paragraph. **bold**, *italic*, [link](https://faima.upb.ro), " +
                    "lists with - at line start.",
            )
        }
    }
    field("link", lang.t("Link (opțional)", "Link (optional)")) {
        urlInput(name = "link") {
            id = "link"
            placeholder = "https://faima.upb.ro/..."
            value = draft.value("link")
        }
        p("hint") {
            +lang.t(
                "Înscriere, program sau pagina evenimentului; aplicația îl arată ca buton.",
                "Registration, schedule or event page; the app shows it as a button.",
            )
        }
    }
    richComposeSections(draft.rich, isEvent = true, lang = lang, answers = answers)
    if (isNew) {
        label("check notify") {
            checkBoxInput(name = "notify") { checked = draft.notify }
            span {
                +lang.t("Trimite notificare pe telefoane", "Send push notification")
                span("hint") {
                    +lang.t(
                        "Ajunge la toți studenții care au notificările pornite. Evenimentele nu se filtrează pe grupe.",
                        "Reaches all students with notifications enabled. Events are not filtered by group.",
                    )
                }
            }
        }
    }
}

/** The kept picture, or [empty] until there is one; admin.js swaps in a newly chosen file. */
private fun FlowContent.eventPicture(draft: EventDraft, empty: DIV.() -> Unit) {
    img(src = draft.imageHash?.let(EventRepository::imagePath), alt = "") {
        attributes["data-preview-image"] = ""
        if (draft.imageHash == null) attributes["hidden"] = "hidden"
    }
    div("e-none") {
        attributes["data-preview-image-empty"] = ""
        if (draft.imageHash != null) attributes["hidden"] = "hidden"
        empty()
    }
}

private fun DIV.pictureHint(lang: AdminLang) {
    unsafe { +svgIcon(ICON_PICTURE, 24) }
    span { +lang.t("Imaginea evenimentului", "Event image") }
}

/** The card in the Evenimente tab: the picture cut to 16:9, the title, the day and place. */
private fun FlowContent.eventCard(draft: EventDraft, lang: AdminLang) {
    appBrandBar()
    div("app-heading") { +lang.t("Evenimente", "Events") }
    div("scroller") {
        div("e-list") {
            div("e-card") {
                div("e-pic") { eventPicture(draft) { pictureHint(lang) } }
                div("text") {
                    div("title") {
                        previewText("title", draft.value("title"), lang.t("Titlul evenimentului", "Event title"))
                    }
                    div("when") { previewWhen(draft, withPlace = true, lang = lang) }
                }
            }
        }
    }
    appTabBar(Section.EVENTS, lang)
}

/** The event's page: the picture fading into the page, then the title rising into it. */
private fun FlowContent.eventOpened(draft: EventDraft, lang: AdminLang) {
    div("scroller") {
        val ratio = (draft.imageRatio ?: 1f).coerceIn(HERO_MIN_RATIO, HERO_MAX_RATIO)
        div("e-hero") {
            style = "aspect-ratio: $ratio"
            attributes["data-preview-hero"] = ""
            eventPicture(draft) { pictureHint(lang) }
            div("fade")
            span("app-back") { unsafe { +svgIcon(ICON_PREV, 18) } }
        }
        div("e-page") {
            div("title") { previewText("title", draft.value("title"), lang.t("Titlul evenimentului", "Event title")) }
            div("when") { previewWhen(draft, withPlace = false, lang = lang) }
            div("place") {
                attributes["data-preview-show"] = "place"
                if (draft.value("place").isBlank()) attributes["hidden"] = "hidden"
                previewText("place", draft.value("place").trim(), null)
            }
            div("app-md") {
                attributes["data-preview-markdown"] = "body"
                if (draft.value("body").isBlank()) attributes["hidden"] = "hidden"
                markdown(draft.value("body"))
            }
            span("e-link") {
                attributes["data-preview-show"] = "link"
                if (draft.value("link").isBlank()) attributes["hidden"] = "hidden"
                +lang.t("Deschide linkul", "Open link")
            }
            richPreviewBlocks(draft.rich, lang)
        }
    }
}

private fun HtmlBlockTag.previewWhen(draft: EventDraft, withPlace: Boolean, lang: AdminLang) {
    attributes["data-preview-when"] = if (withPlace) "full" else "time"
    val emptyText = lang.t("Alege data și ora", "Choose date and time")
    attributes["data-empty"] = emptyText
    val line = draft.timeLine(withPlace, lang)
    if (line == null) {
        classes = classes + "is-empty"
        +emptyText
    } else {
        +line
    }
}
