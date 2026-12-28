// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.uri
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.utils.io.toByteArray
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import net.mehstudios.etimetable.model.Announcement
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.events.EventImages
import kotlin.time.Clock
import kotlin.time.Instant

private const val LIST = "/admin/announcements"
private const val MAX_TITLE = 200
private const val MAX_BODY = 20_000
private const val MAX_AUTHOR = 100

internal fun Route.announcementRoutes(services: Services) {
    page("/announcements", services) { admin ->
        val lang = admin.lang
        val showDrafts = call.parameters["view"] == "drafts"
        val publishedCount = services.announcements.count()
        val draftCount = services.composeDrafts.count(DraftKind.ANNOUNCEMENT)
        val paging = call.parameters.paging(if (showDrafts) draftCount else publishedCount)
        val announcements = if (showDrafts) emptyList() else services.announcements.list(paging.offset, paging.size)
        val pollCounts = services.interactions.pollCountsByIds(announcements.mapNotNull { it.poll?.id })
        val formCounts = services.interactions.formCountsByIds(announcements.mapNotNull { it.form?.id })
        val drafts = if (showDrafts) {
            services.composeDrafts.list(
                DraftKind.ANNOUNCEMENT,
                paging.offset,
                paging.size,
            )
        } else {
            emptyList()
        }
        val here = call.request.uri
        call.respondHtml {
            adminPage(
                lang.t("Anunțuri", "Announcements"),
                admin,
                Section.ANNOUNCEMENTS,
                context = {
                    +lang.t(
                        "Ajung la toți studenții, la următoarea sincronizare a aplicației.",
                        "Delivered to all students at the app's next sync.",
                    )
                },
                actions = { a(href = "$LIST/new", classes = "btn") { +lang.t("Anunț nou", "New announcement") } },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                tableCard(
                    filters = {
                        nav("tabs") {
                            attributes["aria-label"] = lang.t("Ce se arată", "Filter")
                            a(href = LIST, classes = if (showDrafts) null else "active") {
                                +lang.t("Publicate", "Published")
                                span("n") { +publishedCount.toString() }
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
                                    "Salvează ciorna din pagina unui anunț nou, ca să-l termini mai târziu, tu sau un coleg.",
                                    "Save a draft when composing a new announcement to finish it later.",
                                ),
                            )
                        } else {
                            draftTable(drafts, LIST, listOf(lang.t("Titlu", "Title")), lang) { d ->
                                td("excerpt") {
                                    draftTitle(LIST, d, lang)
                                    div("hint clip") { +markdownPreview(d.form["body"].orEmpty(), 160) }
                                }
                            }
                        }
                    } else if (announcements.isEmpty()) {
                        emptyState(
                            lang.t("Niciun anunț publicat", "No announcements published"),
                            lang.t(
                                "Anunțurile apar în fila Anunțuri a aplicației și ajung la toți studenții.",
                                "Announcements appear in the app's Announcements tab and reach all students.",
                            ),
                        ) {
                            a(href = "$LIST/new", classes = "btn") {
                                +lang.t("Scrie primul anunț", "Write first announcement")
                            }
                        }
                    } else {
                        announcementTable(announcements, here, pollCounts, formCounts, lang)
                    }
                }
            }
        }
    }
    page("/announcements/new", services) { admin ->
        val saved = call.parameters["draft"]?.let {
            services.draft(it, DraftKind.ANNOUNCEMENT) ?: return@page draftGone(LIST, admin.lang)
        }
        call.respondHtml {
            composeAnnouncement(
                admin,
                null,
                saved?.let { Draft.of(it, admin.lang) } ?: Draft.empty(),
                saved,
                call.parameters["msg"],
                call.parameters["err"],
            )
        }
    }
    action("/announcements", services) { admin ->
        val lang = admin.lang
        val draft = receiveAnnouncementDraft(services, lang)
        val saved = services.draft(draft.draftId, DraftKind.ANNOUNCEMENT)
        if (draft.saveDraft) {
            val problem = draftProblem(draft.fields(), lang)
                ?: return@action saveDraft(
                    services,
                    admin,
                    DraftKind.ANNOUNCEMENT,
                    LIST,
                    saved,
                    draft.draftSeen,
                    draft.fields(),
                    null,
                    draft.richError,
                    extraImageHashes = draft.rich.galleryHashes(),
                )
            return@action call.respondHtml { composeAnnouncement(admin, null, draft, saved, err = problem) }
        }
        if (draft.preview || draft.actionHandled || draft.error != null) {
            return@action call.respondHtml { composeAnnouncement(admin, null, draft, saved) }
        }
        draftConflict(draft.draftId, saved, draft.draftSeen, lang)?.let { conflict ->
            return@action call.respondHtml { composeAnnouncement(admin, null, draft, null, err = conflict) }
        }
        val announcement = with(draft) {
            services.announcements.publish(title, body, author, pinned = pinned, attachments = attachments!!)
        }
        val fromDraft = saved?.let { services.composeDrafts.delete(it.id, DraftKind.ANNOUNCEMENT) } != null
        services.audit.record(
            admin,
            AuditCategory.ANNOUNCEMENTS,
            "a publicat anunțul ${announcement.title}" + if (fromDraft) " dintr-o ciornă" else "",
        )
        // every message would fail, so the admin hears why instead of phones staying silent
        val drift = services.push.clockDrift()
        if (drift != null) {
            return@action call.respondRedirect("$LIST?err=${clockNotice(drift, lang).encodeURLParameter()}")
        }
        services.push.announce(announcement)
        call.respondRedirect(
            "$LIST?msg=${lang.t("Anunțul a fost publicat.", "Announcement published.").encodeURLParameter()}",
        )
    }
    page("/announcements/{id}", services) { admin ->
        val announcement =
            services.announcements.byId(call.parameters["id"].orEmpty())
                ?: return@page call.respond(HttpStatusCode.NotFound)
        val answers = services.answersOn(announcement.poll, announcement.form)
        call.respondHtml {
            composeAnnouncement(
                admin,
                announcement,
                Draft.of(announcement, admin.lang),
                null,
                answers = answers,
            )
        }
    }
    action("/announcements/{id}", services) { admin ->
        val lang = admin.lang
        val announcement =
            services.announcements.byId(call.parameters["id"].orEmpty())
                ?: return@action call.respond(HttpStatusCode.NotFound)
        val answers = services.answersOn(announcement.poll, announcement.form)
        val draft = receiveAnnouncementDraft(services, lang)
        if (draft.preview || draft.actionHandled || draft.error != null) {
            return@action call.respondHtml {
                composeAnnouncement(admin, announcement, draft, null, answers = answers)
            }
        }
        services.announcements.update(
            announcement.id,
            draft.title,
            draft.body,
            draft.author,
            draft.pinned,
            draft.attachments,
        )
        services.audit.record(admin, AuditCategory.ANNOUNCEMENTS, "a modificat anunțul ${draft.title}")
        call.respondRedirect(
            "$LIST?msg=${lang.t("Anunțul a fost salvat.", "Announcement saved.").encodeURLParameter()}",
        )
    }
    action("/announcements/{id}/pin", services) { admin ->
        val id = call.parameters["id"].orEmpty()
        val form = call.receiveParameters()
        val pinned = form["pinned"] == "true"
        services.announcements.setPinned(id, pinned)
        services.announcements.byId(id)?.let {
            services.audit.record(
                admin,
                AuditCategory.ANNOUNCEMENTS,
                "${if (pinned) "a fixat" else "nu mai fixează"} anunțul ${it.title}",
            )
        }
        call.respondRedirect(backTo(form))
    }
    action("/announcements/{id}/delete", services) { admin ->
        val lang = admin.lang
        val id = call.parameters["id"].orEmpty()
        services.announcements.byId(id)?.let {
            services.audit.record(admin, AuditCategory.ANNOUNCEMENTS, "a șters anunțul ${it.title}")
        }
        services.announcements.delete(id)
        call.respondRedirect(
            "$LIST?msg=${lang.t("Anunțul a fost șters.", "Announcement deleted.").encodeURLParameter()}",
        )
    }
    draftDeleteRoute(services, DraftKind.ANNOUNCEMENT, "/announcements")
}

/** Reads either multipart (with gallery files) or classic urlencoded announcement form posts. */
private suspend fun RoutingContext.receiveAnnouncementDraft(services: Services, lang: AdminLang): Draft {
    val items = linkedMapOf<String, MutableList<String>>()
    val uploads = mutableListOf<ByteArray>()
    var tooBig = false
    if (call.request.contentType().match(ContentType.MultiPart.FormData)) {
        call.receiveMultipart(formFieldLimit = EventImages.MAX_UPLOAD_BYTES * 8L + 1024L).forEachPart { part ->
            when (part) {
                is PartData.FormItem ->
                    items.getOrPut(part.name.orEmpty()) { mutableListOf() }.add(part.value.unixLines())
                is PartData.FileItem -> if (part.name == "gallery_upload" && !part.originalFileName.isNullOrEmpty()) {
                    val bytes = part.provider().toByteArray()
                    if (bytes.size > EventImages.MAX_UPLOAD_BYTES) tooBig = true else uploads += bytes
                }
                else -> Unit
            }
            part.dispose()
        }
    } else {
        call.receiveParameters().entries().forEach { (k, vs) ->
            items[k] = vs.map { it.unixLines() }.toMutableList()
        }
    }
    fun first(key: String) = items[key]?.firstOrNull().orEmpty().trim()
    val parsedRich = parseRichInput(services, items, uploads, tooBig, lang)
    return Draft(
        title = first("title"),
        body = first("body"),
        author = first("author"),
        pinned = first("pinned") == "on",
        preview = items.containsKey("preview"),
        sent = true,
        draftId = items["draft"]?.firstOrNull(),
        draftSeen = first("draft_seen"),
        saveDraft = first("save") == "draft",
        rich = parsedRich.input,
        attachments = parsedRich.attachments,
        richError = parsedRich.error,
        actionHandled = parsedRich.actionHandled,
        lang = lang,
    )
}

/** The list page the person came from, so pinning keeps their page; never another site. */
private fun backTo(form: Parameters): String {
    val back = form["back"].orEmpty()
    return if (back == LIST || back.startsWith("$LIST?")) back else LIST
}

private fun FlowContent.announcementTable(
    announcements: List<Announcement>,
    here: String,
    pollCounts: Map<String, Int>,
    formCounts: Map<String, Int>,
    lang: AdminLang,
) {
    table {
        thead {
            tr {
                th { +lang.t("Titlu", "Title") }
                th { +lang.t("Semnat de", "Signed by") }
                th { +lang.t("Publicat", "Published") }
                th { +lang.t("Fixat", "Pinned") }
                th { }
            }
        }
        tbody {
            announcements.forEach { a ->
                val badges = listOfNotNull(
                    a.poll?.let { "${lang.t("Sondaj", "Poll")} · ${pollCounts[it.id] ?: 0}" },
                    a.form?.let { "${lang.t("Formular", "Form")} · ${formCounts[it.id] ?: 0}" },
                )
                tr {
                    td("excerpt") {
                        a(href = "$LIST/${a.id}") { +a.title }
                        div("hint clip") { +markdownPreview(a.body, 160) }
                        if (badges.isNotEmpty()) {
                            div("hint") {
                                a(href = "$LIST/${a.id}/responses") { +badges.joinToString(" · ") }
                            }
                        }
                    }
                    td { +a.author }
                    td("tnum") { +shortTime(a.publishedAt, lang) }
                    td { if (a.pinned) span("tag pinned") { +lang.t("Fixat", "Pinned") } }
                    td("actions") {
                        if (a.poll != null || a.form != null) {
                            a(href = "$LIST/${a.id}/responses", classes = "btn secondary") {
                                +lang.t("Rezultate", "Results")
                            }
                            +" "
                        }
                        a(href = "$LIST/${a.id}", classes = "btn secondary") { +lang.t("Editează", "Edit") }
                        +" "
                        form(action = "$LIST/${a.id}/pin", method = FormMethod.post) {
                            hiddenInput(name = "pinned") { value = (!a.pinned).toString() }
                            hiddenInput(name = "back") { value = here }
                            button(classes = "secondary") {
                                +(if (a.pinned) lang.t("Nu mai fixa", "Unpin") else lang.t("Fixează", "Pin"))
                            }
                        }
                        +" "
                        form(action = "$LIST/${a.id}/delete", method = FormMethod.post) {
                            val confirmText = lang.t(
                                "Ștergi anunțul? Dispare și din aplicații.",
                                "Delete announcement? It will also disappear from apps.",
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

/** An announcement being written: what the form sent, and whether to only show the preview. */
private class Draft(
    val title: String,
    val body: String,
    val author: String,
    val pinned: Boolean,
    val preview: Boolean,
    /** False for a page opened fresh, where nothing was sent yet and nothing is wrong. */
    val sent: Boolean = true,
    /** The saved draft this form continues, as the form sent it back. */
    val draftId: String? = null,
    /** Which save of that draft the form was opened from. */
    val draftSeen: String? = null,
    /** "Salvează ciorna" was pressed. */
    val saveDraft: Boolean = false,
    val rich: RichInput = RichInput(),
    val attachments: PostAttachments? = PostAttachments(),
    val richError: String? = null,
    val actionHandled: Boolean = false,
    val lang: AdminLang = AdminLang.RO,
) {
    /** What a saved draft keeps. */
    fun fields(): Map<String, String> = mapOf("title" to title, "body" to body, "author" to author) +
        (if (pinned) mapOf("pinned" to "on") else emptyMap()) +
        (if (!rich.isEmpty) mapOf(RichInput.DRAFT_KEY to rich.toJson()) else emptyMap())

    val error: String? get() = when {
        !sent -> null
        title.length > MAX_TITLE || body.length > MAX_BODY || author.length > MAX_AUTHOR ->
            lang.t(
                "Titlul poate avea 200 de caractere, textul 20.000 și semnătura 100.",
                "Title can be 200 chars, text 20,000 chars and signature 100 chars.",
            )
        title.isBlank() || body.isBlank() || author.isBlank() ->
            lang.t("Titlul, textul și semnătura sunt obligatorii.", "Title, text and signature are required.")
        richError != null -> richError
        else -> null
    }

    companion object {
        fun of(d: ComposeDraft, lang: AdminLang = AdminLang.RO) = Draft(
            d.form["title"].orEmpty(),
            d.form["body"].orEmpty(),
            d.form["author"].orEmpty(),
            d.form["pinned"] == "on",
            preview = false,
            sent = false,
            rich = RichInput.fromDraft(d),
            lang = lang,
        )

        fun of(a: Announcement, lang: AdminLang = AdminLang.RO): Draft {
            val att = PostAttachments(a.images, a.buttons, a.poll, a.form)
            return Draft(
                a.title,
                a.body,
                a.author,
                a.pinned,
                preview = false,
                sent = false,
                rich = RichInput.fromAttachments(att),
                attachments = att,
                lang = lang,
            )
        }

        fun empty() = Draft("", "", "", pinned = false, preview = false, sent = false)
    }
}

/** The compose page for a new announcement, or for [existing] when editing one. */
private fun HTML.composeAnnouncement(
    admin: Admin,
    existing: Announcement?,
    draft: Draft,
    saved: ComposeDraft?,
    msg: String? = null,
    err: String? = null,
    answers: PostAnswers = PostAnswers(),
) {
    val lang = admin.lang
    val action = if (existing == null) LIST else "$LIST/${existing.id}"
    adminPage(
        if (existing ==
            null
        ) {
            lang.t("Anunț nou", "New announcement")
        } else {
            lang.t("Editează anunțul", "Edit announcement")
        },
        admin,
        Section.ANNOUNCEMENTS,
        context = {
            a(href = LIST) { +lang.t("Anunțuri", "Announcements") }
            if (existing != null) +" · ${lang.t("publicat", "published")} ${shortTime(existing.publishedAt, lang)}"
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
                            "Ștergi anunțul? Dispare și din aplicații.",
                            "Delete announcement? It will also disappear from apps.",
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
                    action = action,
                    method = FormMethod.post,
                    encType = FormEncType.multipartFormData,
                    classes = "card",
                ) {
                    attributes["data-compose"] = if (draft.sent) "unsaved" else ""
                    enterPreviews()
                    draftIdField(saved, draft.draftSeen)
                    div("fields") { announcementFields(draft, lang, answers) }
                    composeActions(
                        if (existing == null) lang.t("Publică", "Publish") else lang.t("Salvează", "Save"),
                        LIST,
                        saveDraft = existing == null,
                        lang = lang,
                    )
                }
            },
            phone = {
                phonePreview(
                    dark = admin.shell?.theme == "dark",
                    card = { announcementCard(draft, existing?.publishedAt, lang) },
                    page = { announcementOpened(draft, existing?.publishedAt, lang) },
                    below = {
                        p {
                            +if (existing == null) {
                                lang.t(
                                    "La publicare, toți studenții primesc o notificare cu titlul anunțului.",
                                    "When published, all students receive a push notification with the title.",
                                )
                            } else {
                                lang.t(
                                    "Data publicării rămâne aceeași; aplicațiile primesc textul nou la următoarea " +
                                        "sincronizare, fără notificare.",
                                    "The publish date stays the same; apps receive the updated text on the next " +
                                        "sync, without a notification.",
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

private fun FlowContent.announcementFields(draft: Draft, lang: AdminLang, answers: PostAnswers = PostAnswers()) {
    countedField("title", lang.t("Titlu", "Title"), draft.title.length, MAX_TITLE) {
        textInput(name = "title") {
            id = "title"
            required = true
            maxLength = MAX_TITLE.toString()
            value = draft.title
        }
    }
    countedField("body", lang.t("Text", "Body"), draft.body.length, MAX_BODY) {
        markdownToolbar(lang)
        textArea {
            id = "body"
            name = "body"
            required = true
            rows = "10"
            +draft.body
        }
        p("hint") {
            +lang.t(
                "Un rând liber începe un paragraf nou. **îngroșat**, *cursiv*, [link](https://faima.upb.ro). " +
                    "Pentru liste, scrie fiecare element pe un rând nou, cu spațiu după cratimă: - primul element.",
                "A blank line starts a new paragraph. **bold**, *italic*, [link](https://faima.upb.ro). " +
                    "For lists, put each item on a new line with a space after hyphen: - first item.",
            )
        }
    }
    field("author", lang.t("Semnat de", "Signed by")) {
        textInput(name = "author") {
            id = "author"
            required = true
            maxLength = MAX_AUTHOR.toString()
            placeholder = lang.t("de exemplu: Secretariat FAIMA", "for example: FAIMA Secretariat")
            value = draft.author
        }
    }
    label("check") {
        checkBoxInput(name = "pinned") { checked = draft.pinned }
        +lang.t("Fixat sus în listă", "Pin to top of list")
    }
    richComposeSections(draft.rich, isEvent = false, lang = lang, answers = answers)
}

/** "Marți, 10 noiembrie, 14:30 · Secretariat", as the app writes it under a post. */
private fun FlowContent.announcementMeta(draft: Draft, publishedAt: Instant?, lang: AdminLang) {
    div("a-meta") {
        val at = (publishedAt ?: Clock.System.now()).toLocalDateTime(FacultyTimeZone)
        +"${dayLabel(at.date, lang)}, ${at.time.toString().take(5)} · "
        span { previewText("author", draft.author, lang.t("Semnătura", "Signature")) }
    }
}

private fun FlowContent.pinnedLabel(draft: Draft, lang: AdminLang) {
    div("app-pinned") {
        attributes["data-preview-show"] = "pinned"
        if (!draft.pinned) attributes["hidden"] = "hidden"
        unsafe { +svgIcon(ICON_PIN, 14) }
        +lang.t("Fixat", "Pinned")
    }
}

/** The post in the Anunțuri tab, unread, as a student sees it first. */
private fun FlowContent.announcementCard(draft: Draft, publishedAt: Instant?, lang: AdminLang) {
    appBrandBar()
    div("app-heading") { +lang.t("Anunțuri", "Announcements") }
    div("scroller") {
        div("a-item") {
            span("unread")
            div("text") {
                pinnedLabel(draft, lang)
                div("title") { previewText("title", draft.title, lang.t("Titlul anunțului", "Announcement title")) }
                div("excerpt") {
                    attributes["data-preview-plain"] = "body"
                    val emptyText = lang.t("Primele rânduri ale textului", "First lines of text")
                    attributes["data-empty"] = emptyText
                    val excerpt = markdownPreview(draft.body, 240)
                    if (excerpt.isBlank()) {
                        classes = classes + "is-empty"
                        +emptyText
                    } else {
                        +excerpt
                    }
                }
                announcementMeta(draft, publishedAt, lang)
            }
        }
    }
    appTabBar(Section.ANNOUNCEMENTS, lang)
}

/** The announcement opened in full. */
private fun FlowContent.announcementOpened(draft: Draft, publishedAt: Instant?, lang: AdminLang) {
    appPageBar(lang.t("Anunț", "Announcement"))
    div("scroller") {
        div("a-page") {
            pinnedLabel(draft, lang)
            div("title") { previewText("title", draft.title, lang.t("Titlul anunțului", "Announcement title")) }
            announcementMeta(draft, publishedAt, lang)
            hr()
            div("app-md") {
                attributes["data-preview-markdown"] = "body"
                markdown(draft.body)
            }
            richPreviewBlocks(draft.rich, lang)
        }
    }
}
