// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.html.*
import kotlinx.serialization.Serializable
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.model.ActionButton
import net.mehstudios.etimetable.model.FormField
import net.mehstudios.etimetable.model.FormFieldKinds
import net.mehstudios.etimetable.model.PollOption
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostImage
import net.mehstudios.etimetable.model.PostPoll
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.events.EventImages
import net.mehstudios.etimetable.server.events.EventRepository
import net.mehstudios.etimetable.server.events.ImageRejected
import java.util.UUID
import kotlin.time.Instant

private const val MAX_GALLERY_IMAGES = 8
private const val MAX_BUTTONS = 5
private const val MAX_POLL_OPTIONS = 10
private const val MAX_FORM_FIELDS = 15
private val HASH_REGEX = Regex("[0-9a-f]{64}")

@Serializable
internal data class StagedGalleryItem(val hash: String, val ratio: Float, val caption: String = "")

@Serializable
internal data class ButtonInput(val label: String = "", val url: String = "", val primary: Boolean = false)

@Serializable
internal data class PollOptionInput(val id: String = "", val label: String = "")

@Serializable
internal data class PollInput(
    val enabled: Boolean = false,
    val id: String = "",
    val question: String = "",
    val options: List<PollOptionInput> = listOf(PollOptionInput(), PollOptionInput()),
    val allowMultiple: Boolean = false,
    val showResults: Boolean = false,
    val closeDate: String = "",
    val closeTime: String = "",
)

@Serializable
internal data class FormFieldInput(
    val id: String = "",
    val label: String = "",
    val kind: String = FormFieldKinds.SHORT_TEXT,
    val required: Boolean = false,
    val optionsText: String = "",
)

@Serializable
internal data class FormInput(
    val enabled: Boolean = false,
    val id: String = "",
    val title: String = "",
    val submitLabel: String = "",
    val anonymous: Boolean = false,
    val closeDate: String = "",
    val closeTime: String = "",
    val fields: List<FormFieldInput> = listOf(FormFieldInput()),
)

@Serializable
internal data class RichInput(
    val gallery: List<StagedGalleryItem> = emptyList(),
    val buttons: List<ButtonInput> = emptyList(),
    val poll: PollInput = PollInput(),
    val form: FormInput = FormInput(),
) {
    val isEmpty: Boolean
        get() = gallery.isEmpty() && buttons.isEmpty() && !poll.enabled && !form.enabled

    fun toJson(): String = AppJson.encodeToString(serializer(), this)

    fun galleryHashes(): List<String> = gallery.map { it.hash }.distinct()

    companion object {
        const val DRAFT_KEY = "rich_attachments"

        fun fromAttachments(
            attachments: PostAttachments,
            galleryImages: List<PostImage> = attachments.images,
        ): RichInput = RichInput(
            gallery = galleryImages.mapNotNull { img ->
                val hash = img.path.substringAfterLast('/').removeSuffix(".jpg")
                if (HASH_REGEX.matches(hash)) StagedGalleryItem(hash, img.ratio, img.caption.orEmpty()) else null
            },
            buttons = attachments.buttons.map { ButtonInput(it.label, it.url, it.primary) },
            poll = attachments.poll?.let { p ->
                val close = p.closesAt?.toLocalDateTime(FacultyTimeZone)
                PollInput(
                    enabled = true,
                    id = p.id,
                    question = p.question,
                    options = p.options.map { PollOptionInput(it.id, it.label) },
                    allowMultiple = p.allowMultiple,
                    showResults = p.showResults,
                    closeDate = close?.date?.toString().orEmpty(),
                    closeTime = close?.time?.toString()?.take(5).orEmpty(),
                )
            } ?: PollInput(),
            form = attachments.form?.let { f ->
                val close = f.closesAt?.toLocalDateTime(FacultyTimeZone)
                FormInput(
                    enabled = true,
                    id = f.id,
                    title = f.title,
                    submitLabel = f.submitLabel,
                    anonymous = f.anonymous,
                    closeDate = close?.date?.toString().orEmpty(),
                    closeTime = close?.time?.toString()?.take(5).orEmpty(),
                    fields = f.fields.map {
                        FormFieldInput(it.id, it.label, it.kind, it.required, it.options.joinToString("\n"))
                    },
                )
            } ?: FormInput(),
        )

        fun fromDraft(draft: ComposeDraft): RichInput {
            val raw = draft.form[DRAFT_KEY] ?: return RichInput()
            return runCatching { AppJson.decodeFromString(serializer(), raw) }.getOrElse { RichInput() }
        }
    }
}

internal class ParsedRichInput(
    val input: RichInput,
    val attachments: PostAttachments?,
    val error: String?,
    val actionHandled: Boolean,
)

/** Reads gallery uploads, buttons, poll, and form fields from [items] (`key -> list of values`). */
internal suspend fun parseRichInput(
    services: Services,
    items: Map<String, List<String>>,
    uploadedGallery: List<ByteArray>,
    galleryTooBig: Boolean,
    lang: AdminLang = AdminLang.RO,
): ParsedRichInput {
    fun values(key: String) = items[key].orEmpty()
    fun first(key: String) = values(key).firstOrNull().orEmpty().trim()

    val existingHashes = values("gallery_hash")
    val existingCaptions = values("gallery_caption")
    val gallery = mutableListOf<StagedGalleryItem>()
    var galleryError: String? = if (galleryTooBig) {
        lang.t("Una dintre imaginile din galerie depășește 8 MB.", "One of the gallery images exceeds 8 MB.")
    } else {
        null
    }

    existingHashes.forEachIndexed { idx, rawHash ->
        val hash = rawHash.trim()
        if (!HASH_REGEX.matches(hash)) return@forEachIndexed
        val size = services.events.imageSize(hash) ?: return@forEachIndexed
        if (gallery.size < MAX_GALLERY_IMAGES) {
            gallery += StagedGalleryItem(
                hash = hash,
                ratio = size.first.toFloat() / size.second,
                caption = existingCaptions.getOrElse(idx) { "" }.trim().take(200),
            )
        }
    }
    for (bytes in uploadedGallery) {
        if (gallery.size >= MAX_GALLERY_IMAGES) {
            galleryError = lang.t(
                "Poți adăuga cel mult $MAX_GALLERY_IMAGES imagini în galerie.",
                "You can add at most $MAX_GALLERY_IMAGES images to the gallery.",
            )
            break
        }
        try {
            val stored = EventImages.process(bytes)
            val hash = services.events.stage(stored)
            gallery += StagedGalleryItem(hash, stored.width.toFloat() / stored.height, "")
        } catch (e: ImageRejected) {
            galleryError = lang.t(e.message.orEmpty(), e.english)
        }
    }

    val buttonLabels = values("button_label")
    val buttonUrls = values("button_url")
    val primaryIndexes = values("button_primary").toSet()
    val buttonRows = maxOf(buttonLabels.size, buttonUrls.size)
    val buttons = (0 until buttonRows).mapNotNull { idx ->
        val label = buttonLabels.getOrElse(idx) { "" }.trim()
        val url = buttonUrls.getOrElse(idx) { "" }.trim()
        if (label.isEmpty() && url.isEmpty()) {
            null
        } else {
            ButtonInput(label, url, primary = idx.toString() in primaryIndexes)
        }
    }.take(MAX_BUTTONS).toMutableList()

    val pollOptIds = values("poll_option_id")
    val pollOptLabels = values("poll_option_label")
    val pollOptCount = maxOf(pollOptIds.size, pollOptLabels.size)
    val pollOptions = (0 until pollOptCount).map { idx ->
        PollOptionInput(
            id = pollOptIds.getOrElse(idx) { "" }.trim(),
            label = pollOptLabels.getOrElse(idx) { "" }.trim(),
        )
    }.toMutableList()
    while (pollOptions.size < 2) pollOptions += PollOptionInput()

    val poll = PollInput(
        enabled = first("poll_enabled") == "on",
        id = first("poll_id"),
        question = first("poll_question"),
        options = pollOptions.take(MAX_POLL_OPTIONS),
        allowMultiple = first("poll_multi") == "on",
        showResults = first("poll_show_results") == "on",
        closeDate = first("poll_close_date"),
        closeTime = first("poll_close_time"),
    )

    val fIds = values("form_field_id")
    val fLabels = values("form_field_label")
    val fKinds = values("form_field_kind")
    val fReqs = values("form_field_required").toSet()
    val fOpts = values("form_field_options")
    val fieldCount = maxOf(fLabels.size, fKinds.size, fIds.size, fOpts.size)
    val formFields = (0 until fieldCount).map { idx ->
        FormFieldInput(
            id = fIds.getOrElse(idx) { "" }.trim(),
            label = fLabels.getOrElse(idx) { "" }.trim(),
            kind = fKinds.getOrElse(idx) { FormFieldKinds.SHORT_TEXT }.trim(),
            required = idx.toString() in fReqs,
            optionsText = fOpts.getOrElse(idx) { "" },
        )
    }.toMutableList()
    if (formFields.isEmpty()) formFields += FormFieldInput()

    var formInput = FormInput(
        enabled = first("form_enabled") == "on",
        id = first("form_id"),
        title = first("form_title"),
        submitLabel = first("form_submit_label"),
        anonymous = first("form_anonymous") == "on",
        closeDate = first("form_close_date"),
        closeTime = first("form_close_time"),
        fields = formFields.take(MAX_FORM_FIELDS),
    )

    // Progressive-enhancement server actions when JS is unavailable
    val richAction = first("rich_action")
    var actionHandled = false
    var updatedPoll = poll
    if (richAction.isNotEmpty()) {
        actionHandled = true
        when {
            richAction.startsWith("remove_gallery:") -> {
                val idx = richAction.substringAfter(':').toIntOrNull()
                if (idx != null && idx in gallery.indices) gallery.removeAt(idx)
            }
            richAction.startsWith("move_gallery_up:") -> {
                val idx = richAction.substringAfter(':').toIntOrNull()
                if (idx != null && idx in 1 until gallery.size) {
                    val item = gallery.removeAt(idx)
                    gallery.add(idx - 1, item)
                }
            }
            richAction == "add_button" -> if (buttons.size < MAX_BUTTONS) buttons += ButtonInput()
            richAction.startsWith("remove_button:") -> {
                val idx = richAction.substringAfter(':').toIntOrNull()
                if (idx != null && idx in buttons.indices) buttons.removeAt(idx)
            }
            richAction == "add_poll_option" -> if (updatedPoll.options.size < MAX_POLL_OPTIONS) {
                updatedPoll = updatedPoll.copy(options = updatedPoll.options + PollOptionInput())
            }
            richAction.startsWith("remove_poll_option:") -> {
                val idx = richAction.substringAfter(':').toIntOrNull()
                if (idx != null && updatedPoll.options.size > 2 && idx in updatedPoll.options.indices) {
                    updatedPoll = updatedPoll.copy(
                        options = updatedPoll.options.filterIndexed { i, _ -> i != idx },
                    )
                }
            }
            richAction == "add_form_field" -> if (formInput.fields.size < MAX_FORM_FIELDS) {
                formInput = formInput.copy(fields = formInput.fields + FormFieldInput())
            }
            richAction.startsWith("remove_form_field:") -> {
                val idx = richAction.substringAfter(':').toIntOrNull()
                if (idx != null && formInput.fields.size > 1 && idx in formInput.fields.indices) {
                    formInput = formInput.copy(
                        fields = formInput.fields.filterIndexed { i, _ -> i != idx },
                    )
                }
            }
        }
    }

    val input = RichInput(gallery, buttons, updatedPoll, formInput)
    val validated = validateRichInput(input, lang)
    val error = galleryError ?: validated.exceptionOrNull()?.message
    return ParsedRichInput(input, validated.getOrNull(), error, actionHandled)
}

internal fun validateRichInput(input: RichInput, lang: AdminLang = AdminLang.RO): Result<PostAttachments> =
    runCatching {
        val images = input.gallery.map {
            PostImage(
                path = EventRepository.imagePath(it.hash),
                ratio = it.ratio,
                caption = it.caption.trim().ifEmpty { null },
            )
        }
        val urlPattern = Regex("^https?://\\S+$")
        val buttons = input.buttons.filter { it.label.isNotBlank() || it.url.isNotBlank() }.map { b ->
            val label = b.label.trim()
            val url = b.url.trim()
            require(label.isNotEmpty()) {
                lang.t("Fiecare buton are nevoie de un text.", "Every button needs a label.")
            }
            require(label.length <= 60) {
                lang.t(
                    "Textul unui buton poate avea cel mult 60 de caractere.",
                    "A button label can be at most 60 characters.",
                )
            }
            require(url.length <= 500 && urlPattern.matches(url)) {
                lang.t(
                    "Linkul butonului \"$label\" trebuie să înceapă cu https:// și să nu aibă spații.",
                    "The link for button \"$label\" must start with https:// and contain no spaces.",
                )
            }
            ActionButton(label, url, b.primary)
        }

        val poll = if (!input.poll.enabled) {
            null
        } else {
            val q = input.poll.question.trim()
            require(q.isNotEmpty()) { lang.t("Scrie întrebarea sondajului.", "Enter the poll question.") }
            require(q.length <= 300) {
                lang.t("Întrebarea sondajului are peste 300 de caractere.", "Poll question exceeds 300 characters.")
            }
            val nonBlank = input.poll.options.filter { it.label.isNotBlank() }
            require(nonBlank.size >= 2) {
                lang.t(
                    "Sondajul are nevoie de cel puțin două variante de răspuns.",
                    "A poll needs at least two answer options.",
                )
            }
            val options = nonBlank.map { opt ->
                val label = opt.label.trim()
                require(label.length <= 120) {
                    lang.t(
                        "O variantă de sondaj poate avea cel mult 120 de caractere.",
                        "A poll option can be at most 120 characters.",
                    )
                }
                PollOption(opt.id.ifBlank { "o-" + UUID.randomUUID().toString().take(8) }, label)
            }
            val closesAt =
                parseOptionalDeadline(input.poll.closeDate, input.poll.closeTime, lang.t("sondaj", "poll"), lang)
            PostPoll(
                id = input.poll.id.ifBlank { "p-" + UUID.randomUUID().toString().take(12) },
                question = q,
                options = options,
                allowMultiple = input.poll.allowMultiple,
                closesAt = closesAt,
                showResults = input.poll.showResults,
            )
        }

        val form = if (!input.form.enabled) {
            null
        } else {
            val title = input.form.title.trim()
            val submitLabel = input.form.submitLabel.trim()
            require(title.length <= 200) {
                lang.t("Titlul formularului are peste 200 de caractere.", "Form title exceeds 200 characters.")
            }
            require(submitLabel.length <= 40) {
                lang.t(
                    "Textul butonului de trimitere are peste 40 de caractere.",
                    "Submit button text exceeds 40 characters.",
                )
            }
            val validKinds = setOf(
                FormFieldKinds.SHORT_TEXT,
                FormFieldKinds.LONG_TEXT,
                FormFieldKinds.SINGLE_CHOICE,
                FormFieldKinds.MULTI_CHOICE,
            )
            val nonBlankFields = input.form.fields.filter {
                it.label.isNotBlank() || it.optionsText.isNotBlank()
            }
            require(nonBlankFields.isNotEmpty()) {
                lang.t("Adaugă cel puțin o întrebare în formular.", "Add at least one question to the form.")
            }
            val fields = nonBlankFields.map { f ->
                val label = f.label.trim()
                require(label.isNotEmpty()) {
                    lang.t(
                        "Fiecare câmp al formularului are nevoie de o întrebare.",
                        "Every form field needs a question label.",
                    )
                }
                require(label.length <= 200) {
                    lang.t(
                        "Întrebarea \"$label\" are peste 200 de caractere.",
                        "Question \"$label\" exceeds 200 characters.",
                    )
                }
                val kind = f.kind.takeIf { it in validKinds } ?: FormFieldKinds.SHORT_TEXT
                val options = if (kind == FormFieldKinds.SINGLE_CHOICE || kind == FormFieldKinds.MULTI_CHOICE) {
                    val list = f.optionsText.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    require(list.size >= 2) {
                        lang.t(
                            "Întrebarea \"$label\" are nevoie de cel puțin două opțiuni (câte una pe rând).",
                            "Question \"$label\" needs at least two options (one per line).",
                        )
                    }
                    require(list.size <= 20 && list.all { it.length <= 120 }) {
                        lang.t(
                            "Opțiunile de la \"$label\" sunt prea multe sau prea lungi.",
                            "Options for \"$label\" are too many or too long.",
                        )
                    }
                    list
                } else {
                    emptyList()
                }
                FormField(
                    id = f.id.ifBlank { "f-" + UUID.randomUUID().toString().take(8) },
                    label = label,
                    kind = kind,
                    required = f.required,
                    options = options,
                )
            }
            val closesAt =
                parseOptionalDeadline(input.form.closeDate, input.form.closeTime, lang.t("formular", "form"), lang)
            PostForm(
                id = input.form.id.ifBlank { "fm-" + UUID.randomUUID().toString().take(12) },
                title = title,
                submitLabel = submitLabel,
                fields = fields,
                closesAt = closesAt,
                anonymous = input.form.anonymous,
            )
        }

        PostAttachments(images = images, buttons = buttons, poll = poll, form = form)
    }

private fun parseOptionalDeadline(dateText: String, timeText: String, what: String, lang: AdminLang): Instant? {
    val d = dateText.trim()
    val t = timeText.trim()
    if (d.isEmpty() && t.isEmpty()) return null
    require(d.isNotEmpty()) {
        lang.t("Alege și data de închidere pentru $what.", "Pick a closing date for the $what.")
    }
    val date = runCatching { LocalDate.parse(d) }.getOrNull()
        ?: throw IllegalArgumentException(
            lang.t("Data de închidere pentru $what nu este validă.", "The closing date for the $what is not valid."),
        )
    val time = if (t.isEmpty()) {
        LocalTime(23, 59)
    } else {
        runCatching { LocalTime.parse(t) }.getOrNull()
            ?: throw IllegalArgumentException(
                lang.t("Ora de închidere pentru $what nu este validă.", "The closing time for the $what is not valid."),
            )
    }
    return LocalDateTime(date, time).toInstant(FacultyTimeZone)
}

/** What students already sent on a published post, so its form can warn before losing it. */
internal class PostAnswers(val votes: Int = 0, val responses: Int = 0, val anonymousLocked: Boolean = false)

internal suspend fun Services.answersOn(poll: PostPoll?, form: PostForm?): PostAnswers {
    val votes = poll?.let { interactions.pollCountsByIds(listOf(it.id))[it.id] } ?: 0
    val responses = form?.let { interactions.formResponseCount(it.id) } ?: 0
    return PostAnswers(votes, responses, anonymousLocked = form?.anonymous == true && responses > 0)
}

private fun pollLoss(votes: Int, lang: AdminLang) = lang.t(
    "Sondajul are deja voturi ($votes). Dacă îl scoți și salvezi, se șterg definitiv; " +
        "dacă scoți o variantă, voturile ei nu se mai văd.",
    "The poll already has votes ($votes). Removing it and saving deletes them for good; " +
        "removing an option hides its votes.",
)

private fun formLoss(responses: Int, lang: AdminLang) = lang.t(
    "Formularul are deja răspunsuri ($responses). Dacă îl scoți și salvezi, se șterg definitiv; " +
        "dacă scoți o întrebare, răspunsurile la ea nu se mai văd.",
    "The form already has responses ($responses). Removing it and saving deletes them for good; " +
        "removing a question hides its answers.",
)

/** Small Markdown formatting bar placed above the compose textarea; activated by admin.js. */
internal fun FlowContent.markdownToolbar(lang: AdminLang = AdminLang.RO) {
    div("md-toolbar") {
        attributes["data-md-toolbar"] = ""
        attributes["hidden"] = "hidden"
        button(type = ButtonType.button, classes = "secondary small") {
            attributes["data-md"] = "bold"
            +lang.t("Îngroșat", "Bold")
        }
        button(type = ButtonType.button, classes = "secondary small") {
            attributes["data-md"] = "italic"
            +lang.t("Cursiv", "Italic")
        }
        button(type = ButtonType.button, classes = "secondary small") {
            attributes["data-md"] = "list"
            +lang.t("Listă", "List")
        }
        button(type = ButtonType.button, classes = "secondary small") {
            attributes["data-md"] = "link"
            +"Link"
        }
    }
}

/** Progressive sections for gallery images, custom action buttons, poll, and form. */
internal fun FlowContent.richComposeSections(
    rich: RichInput,
    isEvent: Boolean,
    lang: AdminLang = AdminLang.RO,
    answers: PostAnswers = PostAnswers(),
) {
    val anonymousLocked = answers.anonymousLocked
    div("rich-sections") {
        // 1. Gallery / extra images
        details("rich-box") {
            if (rich.gallery.isNotEmpty()) attributes["open"] = "open"
            summary {
                strong {
                    +if (isEvent) {
                        lang.t("Galerie de imagini (opțional)", "Image gallery (optional)")
                    } else {
                        lang.t("Imagini (opțional)", "Images (optional)")
                    }
                }
                span("tag") {
                    attributes["data-gallery-count"] = ""
                    if (rich.gallery.isEmpty()) attributes["hidden"] = "hidden"
                    +"${rich.gallery.size}"
                }
            }
            div("rich-body") {
                p("hint") {
                    +if (isEvent) {
                        lang.t(
                            "Fotografii suplimentare pe lângă imaginea principală (până la $MAX_GALLERY_IMAGES). " +
                                "Poți alege mai multe deodată sau din selectări succesive.",
                            "Additional photos alongside the cover image (up to $MAX_GALLERY_IMAGES). " +
                                "You can pick multiple at once or across separate selections.",
                        )
                    } else {
                        lang.t(
                            "Fotografii afișate în anunț, cu glisare (până la $MAX_GALLERY_IMAGES, JPEG sau PNG, " +
                                "cel mult 8 MB fiecare). Poți adăuga din mai multe selectări.",
                            "Swipeable photos inside the announcement (up to $MAX_GALLERY_IMAGES, JPEG or PNG, " +
                                "up to 8 MB each). You can add across multiple selections.",
                        )
                    }
                }
                div("gallery-items") {
                    attributes["data-gallery-list"] = ""
                    rich.gallery.forEachIndexed { idx, item ->
                        div("gallery-item") {
                            hiddenInput(name = "gallery_hash") { value = item.hash }
                            img(src = EventRepository.imagePath(item.hash), alt = "")
                            div("gallery-meta") {
                                textInput(name = "gallery_caption") {
                                    placeholder = lang.t("Descriere scurtă (opțional)", "Short caption (optional)")
                                    maxLength = "200"
                                    value = item.caption
                                    attributes["aria-label"] =
                                        lang.t("Descrierea imaginii ${idx + 1}", "Image ${idx + 1} caption")
                                }
                                div("gallery-btns") {
                                    button(classes = "secondary small") {
                                        name = "rich_action"
                                        value = "move_gallery_up:$idx"
                                        attributes["formnovalidate"] = "formnovalidate"
                                        attributes["data-gallery-up"] = ""
                                        if (idx == 0) attributes["hidden"] = "hidden"
                                        +lang.t("Mută sus", "Move up")
                                    }
                                    button(classes = "danger small") {
                                        name = "rich_action"
                                        value = "remove_gallery:$idx"
                                        attributes["formnovalidate"] = "formnovalidate"
                                        attributes["data-gallery-remove"] = ""
                                        +lang.t("Elimină", "Remove")
                                    }
                                }
                            }
                        }
                    }
                }
                div("gallery-items gallery-pending") {
                    attributes["data-gallery-pending"] = ""
                    attributes["hidden"] = "hidden"
                }
                p("hint") {
                    attributes["data-gallery-limit"] = ""
                    attributes["hidden"] = "hidden"
                }
                field("gallery_upload", lang.t("Adaugă imagini", "Add images")) {
                    fileInput(name = "gallery_upload") {
                        id = "gallery_upload"
                        accept = "image/jpeg,image/png"
                        multiple = true
                    }
                }
            }
        }

        // 2. Action buttons
        details("rich-box") {
            if (rich.buttons.isNotEmpty()) attributes["open"] = "open"
            summary {
                strong {
                    +if (isEvent) {
                        lang.t("Butoane suplimentare cu link (opțional)", "Extra link buttons (optional)")
                    } else {
                        lang.t("Butoane cu link (opțional)", "Link buttons (optional)")
                    }
                }
                if (rich.buttons.isNotEmpty()) span("tag") { +"${rich.buttons.size}" }
            }
            div("rich-body") {
                p("hint") {
                    +lang.t(
                        "Butoane evidențiate sub text (de exemplu: Înscriere, Formular extern, Program). " +
                            "Cel mult $MAX_BUTTONS.",
                        "Action buttons shown below the text (for example: Register, External form, Schedule). " +
                            "Up to $MAX_BUTTONS.",
                    )
                }
                div("repeat-list") {
                    attributes["data-buttons-list"] = ""
                    val shownButtons = rich.buttons.ifEmpty { listOf(ButtonInput()) }
                    shownButtons.forEachIndexed { idx, btn ->
                        buttonEditorRow(idx, btn, lang)
                    }
                }
                div("rich-add") {
                    button(classes = "secondary small") {
                        name = "rich_action"
                        value = "add_button"
                        attributes["formnovalidate"] = "formnovalidate"
                        attributes["data-add-button"] = ""
                        +lang.t("+ Adaugă buton", "+ Add button")
                    }
                }
            }
        }

        // 3. Poll
        details("rich-box") {
            if (rich.poll.enabled) attributes["open"] = "open"
            summary {
                strong { +lang.t("Sondaj (opțional)", "Poll (optional)") }
                if (rich.poll.enabled) span("tag current") { +lang.t("Activ", "Active") }
            }
            div("rich-body") {
                if (rich.poll.id.isNotBlank()) hiddenInput(name = "poll_id") { value = rich.poll.id }
                label("check") {
                    checkBoxInput(name = "poll_enabled") {
                        checked = rich.poll.enabled
                        if (answers.votes > 0) attributes["data-answered"] = pollLoss(answers.votes, lang)
                    }
                    +lang.t("Include un sondaj în această postare", "Include a poll in this post")
                }
                if (answers.votes > 0) p("hint") { +pollLoss(answers.votes, lang) }
                div("rich-sub") {
                    attributes["data-toggle-group"] = "poll_enabled"
                    field("poll_question", lang.t("Întrebare", "Question")) {
                        textInput(name = "poll_question") {
                            id = "poll_question"
                            maxLength = "300"
                            placeholder = lang.t(
                                "Ce zi preferați pentru sesiunea de întrebări?",
                                "Which day do you prefer for the Q&A session?",
                            )
                            value = rich.poll.question
                        }
                    }
                    label {
                        +lang.t("Variante de răspuns (2 - $MAX_POLL_OPTIONS)", "Answer options (2 - $MAX_POLL_OPTIONS)")
                    }
                    div("repeat-list") {
                        attributes["data-poll-options"] = ""
                        rich.poll.options.forEachIndexed { idx, opt ->
                            pollOptionRow(idx, opt, lang)
                        }
                    }
                    div("rich-add") {
                        button(classes = "secondary small") {
                            name = "rich_action"
                            value = "add_poll_option"
                            attributes["formnovalidate"] = "formnovalidate"
                            attributes["data-add-poll-option"] = ""
                            +lang.t("+ Adaugă variantă", "+ Add option")
                        }
                    }
                    label("check") {
                        checkBoxInput(name = "poll_multi") { checked = rich.poll.allowMultiple }
                        +lang.t("Studenții pot alege mai multe variante", "Students can select multiple options")
                    }
                    label("check") {
                        checkBoxInput(name = "poll_show_results") { checked = rich.poll.showResults }
                        +lang.t("Arată studenților rezultatele parțiale", "Show partial results to students")
                    }
                    p("hint") {
                        +lang.t(
                            "Studenții își pot schimba votul cât timp sondajul este deschis; voturile sunt anonime.",
                            "Students can change their vote while the poll is open; votes are anonymous.",
                        )
                    }
                    div("pair") {
                        field("poll_close_date", lang.t("Se închide la data (opțional)", "Closes on date (optional)")) {
                            dateInput(name = "poll_close_date") {
                                id = "poll_close_date"
                                value = rich.poll.closeDate
                            }
                        }
                        field("poll_close_time", lang.t("La ora (opțional)", "At time (optional)")) {
                            timeInput(name = "poll_close_time") {
                                id = "poll_close_time"
                                value = rich.poll.closeTime
                            }
                        }
                    }
                }
            }
        }

        // 4. Form
        details("rich-box") {
            if (rich.form.enabled) attributes["open"] = "open"
            summary {
                strong { +lang.t("Formular (opțional)", "Form (optional)") }
                if (rich.form.enabled) span("tag current") { +lang.t("Activ", "Active") }
            }
            div("rich-body") {
                if (rich.form.id.isNotBlank()) hiddenInput(name = "form_id") { value = rich.form.id }
                label("check") {
                    checkBoxInput(name = "form_enabled") {
                        checked = rich.form.enabled
                        if (answers.responses > 0) attributes["data-answered"] = formLoss(answers.responses, lang)
                    }
                    +lang.t("Include un formular în această postare", "Include a form in this post")
                }
                if (answers.responses > 0) p("hint") { +formLoss(answers.responses, lang) }
                div("rich-sub") {
                    attributes["data-toggle-group"] = "form_enabled"
                    div("pair") {
                        field("form_title", lang.t("Titlul formularului (opțional)", "Form title (optional)")) {
                            textInput(name = "form_title") {
                                id = "form_title"
                                maxLength = "200"
                                placeholder = lang.t("Formular de înscriere", "Registration form")
                                value = rich.form.title
                            }
                        }
                        field(
                            "form_submit_label",
                            lang.t("Text buton trimitere (opțional)", "Submit button text (optional)"),
                        ) {
                            textInput(name = "form_submit_label") {
                                id = "form_submit_label"
                                maxLength = "40"
                                placeholder = lang.t("Trimite răspunsul", "Submit response")
                                value = rich.form.submitLabel
                            }
                        }
                    }
                    label("check") {
                        if (anonymousLocked) {
                            hiddenInput(name = "form_anonymous") { value = "on" }
                        }
                        checkBoxInput(name = "form_anonymous") {
                            checked = rich.form.anonymous || anonymousLocked
                            disabled = anonymousLocked
                        }
                        +lang.t(
                            "Răspunsuri anonime (numele și emailul studentului sunt ascunse pentru personal)",
                            "Anonymous responses (student name and email are hidden from staff)",
                        )
                    }
                    if (anonymousLocked) {
                        p("hint") {
                            +lang.t(
                                "Anonimitatea nu poate fi dezactivată deoarece formularul are deja răspunsuri înregistrate.",
                                "Anonymity cannot be turned off because this form already has submitted responses.",
                            )
                        }
                    }
                    div("pair") {
                        field("form_close_date", lang.t("Se închide la data (opțional)", "Closes on date (optional)")) {
                            dateInput(name = "form_close_date") {
                                id = "form_close_date"
                                value = rich.form.closeDate
                            }
                        }
                        field("form_close_time", lang.t("La ora (opțional)", "At time (optional)")) {
                            timeInput(name = "form_close_time") {
                                id = "form_close_time"
                                value = rich.form.closeTime
                            }
                        }
                    }
                    label { +lang.t("Întrebări (1 - $MAX_FORM_FIELDS)", "Questions (1 - $MAX_FORM_FIELDS)") }
                    div("repeat-list") {
                        attributes["data-form-fields"] = ""
                        rich.form.fields.forEachIndexed { idx, f ->
                            formFieldEditorRow(idx, f, lang)
                        }
                    }
                    div("rich-add") {
                        button(classes = "secondary small") {
                            name = "rich_action"
                            value = "add_form_field"
                            attributes["formnovalidate"] = "formnovalidate"
                            attributes["data-add-form-field"] = ""
                            +lang.t("+ Adaugă întrebare", "+ Add question")
                        }
                    }
                }
            }
        }
    }
}

private fun FlowContent.buttonEditorRow(idx: Int, btn: ButtonInput, lang: AdminLang) {
    div("repeat-row") {
        attributes["data-button-row"] = ""
        div("pair") {
            field("btn-label-$idx", lang.t("Text buton", "Button label")) {
                textInput(name = "button_label") {
                    id = "btn-label-$idx"
                    maxLength = "60"
                    placeholder = lang.t("Înscrie-te aici", "Sign up here")
                    value = btn.label
                }
            }
            field("btn-url-$idx", "Link") {
                urlInput(name = "button_url") {
                    id = "btn-url-$idx"
                    placeholder = "https://faima.upb.ro/..."
                    value = btn.url
                }
            }
        }
        div("row-foot") {
            label("check") {
                checkBoxInput(name = "button_primary") {
                    value = idx.toString()
                    checked = btn.primary
                }
                +lang.t("Buton principal (evidențiat)", "Primary button (highlighted)")
            }
            button(classes = "danger small") {
                name = "rich_action"
                value = "remove_button:$idx"
                attributes["formnovalidate"] = "formnovalidate"
                attributes["data-remove-row"] = "button"
                +lang.t("Șterge", "Remove")
            }
        }
    }
}

private fun FlowContent.pollOptionRow(idx: Int, opt: PollOptionInput, lang: AdminLang) {
    div("poll-opt-row") {
        attributes["data-poll-opt-row"] = ""
        hiddenInput(name = "poll_option_id") { value = opt.id }
        textInput(name = "poll_option_label") {
            maxLength = "120"
            val label = lang.t("Varianta ${idx + 1}", "Option ${idx + 1}")
            placeholder = label
            value = opt.label
            attributes["aria-label"] = label
        }
        button(classes = "danger small") {
            name = "rich_action"
            value = "remove_poll_option:$idx"
            attributes["formnovalidate"] = "formnovalidate"
            attributes["data-remove-row"] = "poll-opt"
            +lang.t("Șterge", "Remove")
        }
    }
}

private fun FlowContent.formFieldEditorRow(idx: Int, f: FormFieldInput, lang: AdminLang) {
    div("repeat-row") {
        attributes["data-form-field-row"] = ""
        hiddenInput(name = "form_field_id") { value = f.id }
        div("pair") {
            field("ff-label-$idx", lang.t("Întrebare", "Question")) {
                textInput(name = "form_field_label") {
                    id = "ff-label-$idx"
                    maxLength = "200"
                    placeholder = lang.t("Numele echipei / Observații", "Team name / Notes")
                    value = f.label
                }
            }
            field("ff-kind-$idx", lang.t("Tip răspuns", "Answer type")) {
                select {
                    id = "ff-kind-$idx"
                    name = "form_field_kind"
                    listOf(
                        FormFieldKinds.SHORT_TEXT to lang.t("Text scurt", "Short text"),
                        FormFieldKinds.LONG_TEXT to lang.t("Text lung", "Long text"),
                        FormFieldKinds.SINGLE_CHOICE to lang.t("O singură opțiune", "Single choice"),
                        FormFieldKinds.MULTI_CHOICE to lang.t("Mai multe opțiuni", "Multiple choice"),
                    ).forEach { (kind, label) ->
                        option {
                            value = kind
                            selected = f.kind == kind
                            +label
                        }
                    }
                }
            }
        }
        field(
            "ff-opts-$idx",
            lang.t(
                "Opțiuni (pentru întrebări cu variante, câte una pe rând)",
                "Options (for choice questions, one per line)",
            ),
        ) {
            textArea {
                id = "ff-opts-$idx"
                name = "form_field_options"
                rows = "3"
                style = "min-height: 70px"
                +f.optionsText
            }
        }
        div("row-foot") {
            label("check") {
                checkBoxInput(name = "form_field_required") {
                    value = idx.toString()
                    checked = f.required
                }
                +lang.t("Răspuns obligatoriu", "Required answer")
            }
            button(classes = "danger small") {
                name = "rich_action"
                value = "remove_form_field:$idx"
                attributes["formnovalidate"] = "formnovalidate"
                attributes["data-remove-row"] = "form-field"
                +lang.t("Șterge", "Remove")
            }
        }
    }
}

internal val RICH_COMPOSE_STYLES = """
.md-toolbar { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 6px; }
.rich-sections { display: flex; flex-direction: column; gap: 10px; margin: 16px 0; }
.rich-box { border: 1px solid var(--border); border-radius: 8px; background: var(--bg); }
.rich-box summary { cursor: pointer; display: flex; align-items: center; gap: 8px; padding: 11px 14px; font-size: 14px; list-style: none; }
.rich-box summary::-webkit-details-marker { display: none; }
.rich-box summary::before { content: "+"; font-weight: 700; color: var(--muted); width: 14px; }
.rich-box[open] summary::before { content: "-"; }
.rich-box .rich-body { padding: 4px 14px 14px; border-top: 1px solid var(--border); }
.rich-sub { margin-top: 12px; padding-top: 12px; border-top: 1px solid var(--border); }
.gallery-items { display: flex; flex-direction: column; gap: 8px; margin: 10px 0; }
.gallery-item { display: flex; gap: 12px; align-items: center; padding: 8px; border: 1px solid var(--border); border-radius: 6px; background: var(--surface); }
.gallery-item img { flex: none; width: 96px; aspect-ratio: 16 / 9; object-fit: contain; border-radius: 4px; background: var(--alt); }
.gallery-item .gallery-btns [hidden] { display: none !important; }
.gallery-item.is-pending { border-style: dashed; }
.gallery-item .gallery-file-name { font-size: 13px; font-weight: 500; color: var(--text); overflow-wrap: anywhere; }
.gallery-meta { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 6px; }
.gallery-btns { display: flex; gap: 6px; flex-wrap: wrap; }
.repeat-list { display: flex; flex-direction: column; gap: 10px; margin: 8px 0; }
.repeat-row { padding: 10px 12px; border: 1px solid var(--border); border-radius: 6px; background: var(--surface); }
.repeat-row .field { margin-bottom: 8px; }
.row-foot { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.poll-opt-row { display: flex; gap: 8px; align-items: center; }
.poll-opt-row input { flex: 1; }
.rich-add { margin: 6px 0 12px; }
.p-gallery { display: flex; gap: 8px; overflow-x: auto; padding-bottom: 4px; margin: 8px 0; }
.p-gallery img { width: 180px; aspect-ratio: 16 / 9; object-fit: contain; border-radius: 6px; background: var(--p-alt); flex: none; }
.p-buttons { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 8px; }
.p-btn { display: inline-block; padding: 8px 14px; border-radius: 6px; font-size: 13px; font-weight: 600; border: 1px solid var(--p-border); color: var(--p-primary); }
.p-btn.primary { background: var(--p-primary); border-color: var(--p-primary); color: #FFFFFF; }
.p-card { margin-top: 10px; padding: 12px; border: 1px solid var(--p-border); border-radius: 8px; background: var(--p-surface); }
.p-card strong { display: block; font-size: 14px; margin-bottom: 6px; }
.p-opt { display: flex; align-items: center; gap: 6px; padding: 5px 8px; border: 1px solid var(--p-border); border-radius: 6px; font-size: 13px; margin-top: 5px; }
.p-field { margin-top: 8px; font-size: 12px; color: var(--p-muted); }
.p-input { margin-top: 3px; height: 28px; border: 1px solid var(--p-border); border-radius: 5px; background: var(--p-bg); }
.poll-bar-row { margin-bottom: 12px; }
.poll-bar-head { display: flex; justify-content: space-between; font-size: 14px; margin-bottom: 4px; }
.poll-bar-track { height: 10px; background: var(--alt); border-radius: 5px; overflow: hidden; }
.poll-bar-fill { height: 100%; background: var(--primary); border-radius: 5px; }
"""
