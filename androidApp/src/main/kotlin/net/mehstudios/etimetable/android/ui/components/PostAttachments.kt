// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.ktor.http.Url
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.mehstudios.etimetable.android.R
import net.mehstudios.etimetable.android.data.ActionResult
import net.mehstudios.etimetable.android.data.CachedFetch
import net.mehstudios.etimetable.android.data.imageUrl
import net.mehstudios.etimetable.android.ui.theme.ButtonShape
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.FormSubmissionState
import net.mehstudios.etimetable.api.PollState
import net.mehstudios.etimetable.model.ActionButton
import net.mehstudios.etimetable.model.FormField
import net.mehstudios.etimetable.model.FormFieldKinds
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostImage
import net.mehstudios.etimetable.model.PostPoll
import kotlin.time.Clock

/** Subtle badges shown in lists when a post includes a poll or a form. */
@Composable
fun PostMetaBadges(hasPoll: Boolean, hasForm: Boolean, modifier: Modifier = Modifier) {
    if (!hasPoll && !hasForm) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (hasPoll) MetaTag(stringResource(R.string.post_has_poll))
        if (hasForm) MetaTag(stringResource(R.string.post_has_form))
    }
}

@Composable
private fun MetaTag(label: String) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** Callbacks bridging [PostAttachmentsSection] to [net.mehstudios.etimetable.android.data.AppRepository]. */
data class PostInteractionCallbacks(
    val loadPoll: suspend (String) -> CachedFetch<PollState>,
    val votePoll: suspend (String, List<String>) -> ActionResult,
    val loadForm: suspend (String) -> CachedFetch<FormSubmissionState>,
    val submitForm: suspend (String, Map<String, List<String>>) -> ActionResult,
    val loadFormDraft: suspend (String) -> Map<String, List<String>>,
    val saveFormDraft: suspend (String, Map<String, List<String>>) -> Unit,
)

/** Gallery, action buttons, poll, and form attached to an announcement or event. */
@Composable
fun PostAttachmentsSection(
    gallery: List<PostImage>,
    buttons: List<ActionButton>,
    poll: PostPoll?,
    form: PostForm?,
    interactions: PostInteractionCallbacks,
    modifier: Modifier = Modifier,
) {
    if (gallery.isEmpty() && buttons.isEmpty() && poll == null && form == null) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (gallery.isNotEmpty()) ImageGallery(gallery)
        if (buttons.isNotEmpty()) ActionButtonsRow(buttons)
        if (poll != null) PollCard(poll, interactions.loadPoll, interactions.votePoll)
        if (form != null) {
            FormCard(
                form,
                interactions.loadForm,
                interactions.submitForm,
                interactions.loadFormDraft,
                interactions.saveFormDraft,
            )
        }
    }
}

@Composable
fun ImageGallery(images: List<PostImage>, modifier: Modifier = Modifier) {
    if (images.isEmpty()) return
    val pager = rememberPagerState(pageCount = { images.size })
    var fullscreenIndex by remember { mutableStateOf<Int?>(null) }
    val context = LocalPlatformContext.current
    val still = reducedMotion()

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(state = pager, pageSpacing = 12.dp, modifier = Modifier.fillMaxWidth()) { index ->
            val img = images[index]
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val request = remember(img.path, still) {
                    ImageRequest.Builder(context)
                        .data(imageUrl(img.path))
                        .crossfade(if (still) 0 else 150)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription =
                    img.caption ?: stringResource(R.string.gallery_photo_desc, index + 1, images.size),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(img.ratio.coerceIn(0.6f, 2.2f))
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { fullscreenIndex = index },
                )
                img.caption?.takeIf { it.isNotBlank() }?.let { caption ->
                    Text(
                        caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (images.size > 1) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(images.size) { index ->
                    val selected = pager.currentPage == index
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .size(if (selected) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            ),
                    )
                }
            }
        }
    }

    fullscreenIndex?.let { start ->
        FullscreenGalleryDialog(images, start) { fullscreenIndex = null }
    }
}

@Composable
internal fun FullscreenGalleryDialog(images: List<PostImage>, initialIndex: Int, onDismiss: () -> Unit) {
    val pager = rememberPagerState(initialPage = initialIndex, pageCount = { images.size })
    val context = LocalPlatformContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { index ->
                val img = images[index]
                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(imageUrl(img.path)).build(),
                        contentDescription = img.caption
                            ?: stringResource(R.string.gallery_photo_desc, index + 1, images.size),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    img.caption?.takeIf { it.isNotBlank() }?.let { caption ->
                        Spacer(Modifier.height(12.dp))
                        Text(caption, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Box(Modifier.padding(12.dp)) {
                BackButton(onDismiss)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionButtonsRow(buttons: List<ActionButton>, modifier: Modifier = Modifier) {
    val safeButtons = buttons.filter { isSafeExternalUrl(it.url) }
    if (safeButtons.isEmpty()) return
    val uri = LocalUriHandler.current
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        safeButtons.forEach { btn ->
            val label = btn.label.ifBlank { stringResource(R.string.event_open_link) }
            val target = btn.url.trim()
            val open = { if (isSafeExternalUrl(target)) uri.tryOpen(target) }
            if (btn.primary) {
                Button(onClick = open, shape = ButtonShape) { Text(label) }
            } else {
                OutlinedButton(onClick = open, shape = ButtonShape) { Text(label) }
            }
        }
    }
}

internal fun isSafeExternalUrl(raw: String): Boolean {
    val url = runCatching { Url(raw.trim()) }.getOrNull() ?: return false
    return url.protocol.name.lowercase() in setOf("http", "https") && url.host.isNotBlank()
}

@Composable
private fun PollCard(
    poll: PostPoll,
    loadPoll: suspend (String) -> CachedFetch<PollState>,
    votePoll: suspend (String, List<String>) -> ActionResult,
) {
    val scope = rememberCoroutineScope()
    var state by remember(poll.id) { mutableStateOf<PollState?>(null) }
    var online by remember(poll.id) { mutableStateOf(true) }
    var closedByServer by remember(poll.id) { mutableStateOf(false) }
    var selected by remember(poll.id) { mutableStateOf<Set<String>>(emptySet()) }
    var submitting by remember(poll.id) { mutableStateOf(false) }
    var savedNote by remember(poll.id) { mutableStateOf(false) }
    var errorText by remember(poll.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(poll.id) {
        val loaded = loadPoll(poll.id)
        state = loaded.value
        online = loaded.online
        loaded.value?.myOptionIds?.let { mine ->
            // an answer picked while the poll was loading stays
            if (mine.isNotEmpty() && selected.isEmpty()) selected = mine.toSet()
        }
    }

    val isClosed = closedByServer ||
        state?.closed == true ||
        (poll.closesAt != null && Clock.System.now() >= poll.closesAt!!)
    val existingVote = state?.myOptionIds?.toSet().orEmpty()
    val hasVoted = existingVote.isNotEmpty()
    val canSubmit = selected.isNotEmpty() && !submitting && !isClosed && selected != existingVote

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(poll.question, style = MaterialTheme.typography.titleMedium)
            Column(
                modifier = if (poll.allowMultiple) Modifier else Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                poll.options.forEach { opt ->
                    val checked = opt.id in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .then(
                                if (poll.allowMultiple) {
                                    Modifier.toggleable(
                                        checked,
                                        enabled = !isClosed && !submitting,
                                        role = Role.Checkbox,
                                    ) {
                                        selected = if (checked) selected - opt.id else selected + opt.id
                                        savedNote = false
                                    }
                                } else {
                                    Modifier.selectable(
                                        selected = checked,
                                        enabled = !isClosed && !submitting,
                                        role = Role.RadioButton,
                                        onClick = {
                                            selected = setOf(opt.id)
                                            savedNote = false
                                        },
                                    )
                                },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (poll.allowMultiple) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = !isClosed && !submitting)
                        } else {
                            RadioButton(selected = checked, onClick = null, enabled = !isClosed && !submitting)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(opt.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                    if (poll.showResults && state != null && state!!.counts.isNotEmpty()) {
                        val total = state!!.totalVotes
                        val count = state!!.counts[opt.id] ?: 0
                        val fraction = if (total == 0) 0f else (count.toFloat() / total).coerceIn(0f, 1f)
                        val pct = if (total == 0) 0 else (count * 100) / total
                        Row(
                            Modifier.fillMaxWidth().padding(start = 32.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                if (fraction > 0f) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(fraction)
                                            .height(6.dp)
                                            .background(MaterialTheme.colorScheme.primary),
                                    )
                                }
                            }
                            Text(
                                "$count ($pct%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (poll.showResults && state != null && state!!.counts.isNotEmpty()) {
                val total = state!!.totalVotes
                Text(
                    pluralStringResource(R.plurals.poll_votes_count, total, total),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (!poll.showResults) {
                Text(
                    stringResource(R.string.poll_results_hidden),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                stringResource(R.string.poll_anonymous_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (isClosed) {
                Text(
                    stringResource(R.string.poll_closed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Button(
                    onClick = {
                        submitting = true
                        errorText = null
                        savedNote = false
                        val picked = poll.options.map { it.id }.filter { it in selected }
                        scope.launch {
                            when (val res = votePoll(poll.id, picked)) {
                                ActionResult.Done -> {
                                    val refreshed = loadPoll(poll.id)
                                    state = refreshed.value
                                    online = refreshed.online
                                    savedNote = true
                                }
                                ActionResult.NoConnection -> errorText = "offline"
                                is ActionResult.Refused -> {
                                    if (res.code == ErrorCodes.POLL_CLOSED) {
                                        closedByServer = true
                                    } else {
                                        errorText = res.code
                                    }
                                }
                                ActionResult.SavedOffline -> Unit
                            }
                            submitting = false
                        }
                    },
                    enabled = canSubmit,
                    shape = ButtonShape,
                ) {
                    Text(stringResource(if (hasVoted) R.string.poll_change_vote else R.string.poll_vote))
                }
            }

            if (savedNote && !isClosed) {
                Text(
                    stringResource(R.string.poll_vote_saved),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (!online || errorText == "offline") {
                Text(
                    stringResource(R.string.poll_offline_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (errorText != null) {
                Text(
                    stringResource(R.string.error_generic),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun FormCard(
    form: PostForm,
    loadForm: suspend (String) -> CachedFetch<FormSubmissionState>,
    submitForm: suspend (String, Map<String, List<String>>) -> ActionResult,
    loadFormDraft: suspend (String) -> Map<String, List<String>>,
    saveFormDraft: suspend (String, Map<String, List<String>>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var submission by remember(form.id) { mutableStateOf<FormSubmissionState?>(null) }
    var online by remember(form.id) { mutableStateOf(true) }
    var answers by remember(form.id) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var draftDirty by remember(form.id) { mutableStateOf(false) }
    var closedByServer by remember(form.id) { mutableStateOf(false) }
    var submitting by remember(form.id) { mutableStateOf(false) }
    var validationError by remember(form.id) { mutableStateOf(false) }
    var submitError by remember(form.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(form.id) {
        // the draft shows at once, and what is typed while the server answers stays
        answers = loadFormDraft(form.id)
        val loaded = loadForm(form.id)
        submission = loaded.value
        online = loaded.online
    }

    val submitted = submission?.submitted == true
    val isClosed = closedByServer || (!submitted && form.closesAt != null && Clock.System.now() >= form.closesAt!!)

    LaunchedEffect(answers, draftDirty, submitted, isClosed) {
        if (!draftDirty || submitted || isClosed) return@LaunchedEffect
        delay(350)
        saveFormDraft(form.id, answers)
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                form.title.ifBlank { stringResource(R.string.form_title_default) },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(if (form.anonymous) R.string.form_anonymous_hint else R.string.form_named_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (submitted) {
                Text(
                    stringResource(R.string.form_submitted_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(R.string.form_submitted_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                form.fields.forEach { field ->
                    val ans = submission?.answers?.get(field.id).orEmpty().joinToString(", ")
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            field.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            ans.ifEmpty { "-" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                form.fields.forEach { field ->
                    FormQuestion(
                        field = field,
                        value = answers[field.id].orEmpty(),
                        enabled = !isClosed && !submitting,
                        onChange = { next ->
                            validationError = false
                            submitError = null
                            draftDirty = true
                            answers = if (next.isEmpty()) answers - field.id else answers + (field.id to next)
                        },
                    )
                }

                if (!isClosed && answers.isNotEmpty()) {
                    Text(
                        stringResource(R.string.form_draft_saved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (validationError) {
                    Text(
                        stringResource(R.string.form_required_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (isClosed) {
                    Text(
                        stringResource(R.string.form_closed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Button(
                        onClick = {
                            val missingRequired = form.fields.any { field ->
                                field.required && answers[field.id].orEmpty().none { it.isNotBlank() }
                            }
                            if (missingRequired) {
                                validationError = true
                                return@Button
                            }
                            submitting = true
                            submitError = null
                            val payload = answers.mapValues { (_, list) ->
                                list.map { it.trim() }.filter { it.isNotEmpty() }
                            }
                                .filterValues { it.isNotEmpty() }
                            scope.launch {
                                if (draftDirty && !isClosed) saveFormDraft(form.id, answers)
                                when (val res = submitForm(form.id, payload)) {
                                    ActionResult.Done -> {
                                        val refreshed = loadForm(form.id)
                                        submission = refreshed.value
                                        online = refreshed.online
                                    }
                                    ActionResult.NoConnection -> submitError = "offline"
                                    is ActionResult.Refused -> when (res.code) {
                                        ErrorCodes.FORM_ALREADY_SUBMITTED -> {
                                            val refreshed = loadForm(form.id)
                                            submission = refreshed.value
                                            online = refreshed.online
                                        }
                                        ErrorCodes.FORM_CLOSED -> closedByServer = true
                                        else -> submitError = res.code
                                    }
                                    ActionResult.SavedOffline -> Unit
                                }
                                submitting = false
                            }
                        },
                        enabled = !submitting,
                        shape = ButtonShape,
                    ) {
                        Text(form.submitLabel.ifBlank { stringResource(R.string.form_submit_default) })
                    }
                }

                if (!online || submitError == "offline") {
                    Text(
                        stringResource(R.string.form_offline_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (submitError != null) {
                    Text(
                        stringResource(R.string.error_generic),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun FormQuestion(field: FormField, value: List<String>, enabled: Boolean, onChange: (List<String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (field.required) "${field.label} *" else field.label,
            style = MaterialTheme.typography.labelLarge,
        )
        when (field.kind) {
            FormFieldKinds.SHORT_TEXT -> {
                OutlinedTextField(
                    value = value.firstOrNull().orEmpty(),
                    onValueChange = { next -> onChange(if (next.isEmpty()) emptyList() else listOf(next)) },
                    singleLine = true,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = field.label },
                )
            }
            FormFieldKinds.LONG_TEXT -> {
                OutlinedTextField(
                    value = value.firstOrNull().orEmpty(),
                    onValueChange = { next -> onChange(if (next.isEmpty()) emptyList() else listOf(next)) },
                    minLines = 3,
                    maxLines = 6,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = field.label },
                )
            }
            FormFieldKinds.SINGLE_CHOICE -> {
                val chosen = value.firstOrNull()
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    field.options.forEach { option ->
                        val selected = chosen == option
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .selectable(
                                    selected = selected,
                                    enabled = enabled,
                                    role = Role.RadioButton,
                                    onClick = { onChange(listOf(option)) },
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null, enabled = enabled)
                            Spacer(Modifier.width(8.dp))
                            Text(option, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            FormFieldKinds.MULTI_CHOICE -> {
                val chosen = value.toSet()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    field.options.forEach { option ->
                        val checked = option in chosen
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                                    val next = if (checked) chosen - option else chosen + option
                                    onChange(field.options.filter { it in next })
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                            Spacer(Modifier.width(8.dp))
                            Text(option, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
