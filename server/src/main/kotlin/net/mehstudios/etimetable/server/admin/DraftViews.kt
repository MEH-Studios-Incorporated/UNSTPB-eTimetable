// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.encodeURLParameter
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import kotlinx.html.*
import net.mehstudios.etimetable.server.Services

/** The query that opens the Ciorne tab of a list. */
internal const val DRAFTS_VIEW = "view=drafts"

private const val UNTITLED = "(fără titlu)"

/** Longer than any field the compose forms accept, so a draft never holds more than a post could. */
private const val MAX_DRAFT_FIELD = 100_000

internal val DraftKind.category: AuditCategory
    get() = if (this == DraftKind.ANNOUNCEMENT) AuditCategory.ANNOUNCEMENTS else AuditCategory.EVENTS

/** "anunțului Program", or "unui anunț fără titlu", for the log. */
internal fun draftSubject(kind: DraftKind, title: String): String {
    val announcement = kind == DraftKind.ANNOUNCEMENT
    return when {
        title.isBlank() -> if (announcement) "unui anunț fără titlu" else "unui eveniment fără titlu"
        announcement -> "anunțului $title"
        else -> "evenimentului $title"
    }
}

/** Why [form] cannot be kept as a draft, or null. A draft needs only a title or a text. */
internal fun draftProblem(form: Map<String, String>, lang: AdminLang = AdminLang.RO): String? = when {
    form["title"].isNullOrBlank() && form["body"].isNullOrBlank() ->
        lang.t(
            "Scrie cel puțin un titlu sau un text înainte să salvezi ciorna.",
            "Enter at least a title or body text before saving the draft.",
        )
    form.values.any { it.length > MAX_DRAFT_FIELD } ->
        lang.t("Un câmp are peste 20.000 de caractere.", "A field exceeds 20,000 characters.")
    else -> null
}

/**
 * Saves the compose form as a draft (over [old] when it still exists) and returns to its page.
 * When [old] was saved again since the form was opened, the form becomes a draft of its own.
 * [warning] is shown there too, for a new picture that could not be kept.
 */
internal suspend fun RoutingContext.saveDraft(
    services: Services,
    admin: Admin,
    kind: DraftKind,
    list: String,
    old: ComposeDraft?,
    seen: String?,
    form: Map<String, String>,
    imageHash: String?,
    warning: String?,
    extraImageHashes: List<String> = emptyList(),
) {
    val changed = old != null && old.changedSince(seen)
    val id = old?.id?.takeUnless { changed }
    val (saved, isNew) = services.composeDrafts.save(id, kind, form, imageHash, admin.email, extraImageHashes)
    if (isNew) {
        services.audit.record(admin, kind.category, "a salvat ciorna ${draftSubject(kind, form["title"].orEmpty())}")
    }
    var to = "$list/new?draft=$saved&msg=${admin.lang.t("Ciorna a fost salvată.", "Draft saved.").encodeURLParameter()}"
    val apart = if (changed) {
        admin.lang.t(
            "Ciorna a fost schimbată între timp de ${old.updatedBy}, așa că textul tău e acum o ciornă separată.",
            "The draft was changed meanwhile by ${old.updatedBy}, so your text is now a separate draft.",
        )
    } else {
        null
    }
    val warnings = listOfNotNull(apart, warning).joinToString(" ")
    if (warnings.isNotEmpty()) to += "&err=${warnings.encodeURLParameter()}"
    call.respondRedirect(to)
}

/** Where `?draft=` leads once that draft is gone: the Ciorne tab, saying why. */
internal suspend fun RoutingContext.draftGone(list: String, lang: AdminLang = AdminLang.RO) {
    val text = lang.t(
        "Ciorna nu mai există: cineva a publicat-o sau a șters-o.",
        "The draft no longer exists: someone published or deleted it.",
    )
    call.respondRedirect("$list?$DRAFTS_VIEW&err=${text.encodeURLParameter()}")
}

/** The draft of [kind] that [text] names, if it still exists. */
internal suspend fun Services.draft(text: String?, kind: DraftKind): ComposeDraft? =
    uuid(text)?.let { composeDrafts.get(it, kind) }

/** `POST <list>/drafts/{id}/delete`; [path] is the list's path under /admin. */
internal fun Route.draftDeleteRoute(services: Services, kind: DraftKind, path: String) {
    action("$path/drafts/{id}/delete", services) { admin ->
        val deleted = uuid(call.parameters["id"])?.let { services.composeDrafts.delete(it, kind) }
        if (deleted != null) {
            services.audit.record(admin, kind.category, "a șters ciorna ${draftSubject(kind, deleted.title)}")
        }
        val msg = admin.lang.t("Ciorna a fost ștearsă.", "Draft deleted.").encodeURLParameter()
        call.respondRedirect("/admin$path?$DRAFTS_VIEW&msg=$msg")
    }
}

/** The Ciorne tab beside a list's other tabs. */
internal fun NAV.draftsTab(list: String, count: Int, active: Boolean, lang: AdminLang = AdminLang.RO) {
    a(href = "$list?$DRAFTS_VIEW", classes = if (active) "active" else null) {
        +lang.t("Ciorne", "Drafts")
        span("n") { +count.toString() }
    }
}

/**
 * The drafts of a list: the columns in [heads] and [cells] first, then who wrote it, the last
 * change, Continuă and Șterge.
 */
internal fun FlowContent.draftTable(
    drafts: List<ComposeDraft>,
    list: String,
    heads: List<String>,
    lang: AdminLang = AdminLang.RO,
    cells: TR.(ComposeDraft) -> Unit,
) {
    table {
        thead {
            tr {
                heads.forEach { th { +it } }
                th { +lang.t("Scrisă de", "Author") }
                th { +lang.t("Ultima modificare", "Last updated") }
                th { }
            }
        }
        tbody {
            drafts.forEach { d ->
                tr {
                    cells(d)
                    td { +d.createdBy }
                    td("tnum") {
                        +shortTime(d.updatedAt, lang)
                        if (d.updatedBy != d.createdBy) div("hint") { +"${lang.t("de", "by")} ${d.updatedBy}" }
                    }
                    td("actions") {
                        a(href = "$list/new?draft=${d.id}", classes = "btn secondary") {
                            +lang.t("Continuă", "Continue")
                        }
                        +" "
                        deleteDraftForm(list, d, lang = lang)
                    }
                }
            }
        }
    }
}

/** A draft's title as a link back to its compose page; "(fără titlu)" in grey when it has none. */
internal fun FlowContent.draftTitle(list: String, draft: ComposeDraft, lang: AdminLang = AdminLang.RO) {
    a(href = "$list/new?draft=${draft.id}", classes = if (draft.title.isEmpty()) "untitled" else null) {
        +draft.title.ifEmpty { lang.t(UNTITLED, "(untitled)") }
    }
}

internal fun FlowContent.deleteDraftForm(
    list: String,
    draft: ComposeDraft,
    label: String? = null,
    lang: AdminLang = AdminLang.RO,
) {
    val btnLabel = label ?: lang.t("Șterge", "Delete")
    form(action = "$list/drafts/${draft.id}/delete", method = FormMethod.post, classes = "inline") {
        val confirmText = lang.t("Ștergi ciorna? Nu se poate anula.", "Delete this draft? This cannot be undone.")
        onSubmit = "return confirm('$confirmText')"
        button(classes = "danger") { +btnLabel }
    }
}

/** " · Ciornă, salvată azi 10:21 de ana@...", after the list's name above a compose page. */
internal fun FlowContent.draftContext(draft: ComposeDraft, lang: AdminLang = AdminLang.RO) {
    +lang.t(
        " · Ciornă, salvată ${shortTime(draft.updatedAt, lang)} de ${draft.updatedBy}",
        " · Draft, saved ${shortTime(draft.updatedAt, lang)} by ${draft.updatedBy}",
    )
}

/**
 * Keeps the draft's id in the compose form, so saving again changes the same draft, and which
 * save the form started from ([seen] when the form was sent before), so another tab's is noticed.
 */
internal fun FlowContent.draftIdField(draft: ComposeDraft?, seen: String?) {
    if (draft == null) return
    hiddenInput(name = "draft") { value = draft.id.toString() }
    hiddenInput(name = "draft_seen") { value = seen?.ifEmpty { null } ?: draft.updatedAt.toString() }
}

/** Whether someone saved the draft again after the form that sends [seen] was opened. */
internal fun ComposeDraft.changedSince(seen: String?) = !seen.isNullOrEmpty() && seen != updatedAt.toString()

/**
 * Why the form that continues draft [sent] cannot publish it: it is gone ([saved] is null) or
 * changed. The page then drops the draft's id, so a second press publishes a separate post.
 */
internal fun draftConflict(sent: String?, saved: ComposeDraft?, seen: String?, lang: AdminLang): String? = when {
    sent.isNullOrEmpty() -> null
    saved == null -> lang.t(
        "Ciorna nu mai există: cineva a publicat-o sau a șters-o. Nu s-a publicat nimic; textul tău e mai jos. " +
            "Apasă din nou Publică doar dacă vrei să apară separat.",
        "The draft no longer exists: someone published or deleted it. Nothing was published; your text is below. " +
            "Press Publish again only if you want it as a separate post.",
    )
    saved.changedSince(seen) -> lang.t(
        "Ciorna a fost schimbată între timp de ${saved.updatedBy}. Nu s-a publicat nimic; textul tău e mai jos. " +
            "Apasă din nou Publică pentru textul tău; ciorna rămâne la Ciorne.",
        "The draft was changed meanwhile by ${saved.updatedBy}. Nothing was published; your text is below. " +
            "Press Publish again to use your text; the draft stays under Drafts.",
    )
    else -> null
}

internal val DRAFT_STYLES = """
a.untitled { color: var(--muted); font-style: italic; }
.list-thumb .no-pic { flex: none; width: 96px; aspect-ratio: 16 / 9; border-radius: 4px; background: var(--alt); color: var(--muted);
  display: flex; align-items: center; justify-content: center; }
"""
