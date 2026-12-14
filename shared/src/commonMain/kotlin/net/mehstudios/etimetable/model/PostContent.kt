// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.model

import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** A picture attached to an announcement or an event's gallery. */
@Serializable
data class PostImage(
    /** Path on the server, `/api/v1/images/<sha-256>.jpg`. */
    val path: String,
    /** Width divided by height, so the pager keeps its aspect ratio before the image loads. */
    val ratio: Float,
    val caption: String? = null,
)

/** A custom link button shown on an announcement or event page. */
@Serializable
data class ActionButton(val label: String, val url: String, val primary: Boolean = false)

@Serializable
data class PollOption(val id: String, val label: String)

/** A poll attached to an announcement or event; votes are stored per student on the server. */
@Serializable
data class PostPoll(
    val id: String,
    val question: String,
    val options: List<PollOption>,
    val allowMultiple: Boolean = false,
    val closesAt: Instant? = null,
    val showResults: Boolean = false,
)

/** Kinds of fields supported in [PostForm]; kept as strings so older apps degrade cleanly. */
object FormFieldKinds {
    const val SHORT_TEXT = "short_text"
    const val LONG_TEXT = "long_text"
    const val SINGLE_CHOICE = "single_choice"
    const val MULTI_CHOICE = "multi_choice"
}

@Serializable
data class FormField(
    val id: String,
    val label: String,
    val kind: String,
    val required: Boolean = false,
    val options: List<String> = emptyList(),
)

/** A form attached to an announcement or event; each student submits at most once. */
@Serializable
data class PostForm(
    val id: String,
    val title: String = "",
    val submitLabel: String = "",
    val fields: List<FormField>,
    val closesAt: Instant? = null,
    val anonymous: Boolean = false,
)

/** Optional rich blocks stored in PostgreSQL `attachments` JSONB for announcements and events. */
@Serializable
data class PostAttachments(
    val images: List<PostImage> = emptyList(),
    val buttons: List<ActionButton> = emptyList(),
    val poll: PostPoll? = null,
    val form: PostForm? = null,
)
