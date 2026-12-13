// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.interactions

import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.server.db.query
import java.sql.Connection
import java.util.UUID

/**
 * Makes [next]'s poll and form safe to save on post [postId], inside the saving transaction.
 *
 * The dashboard sends poll and form ids back in hidden fields, so an id another post already
 * uses is replaced; otherwise one post could read or wipe another's votes and answers. A form
 * that was anonymous and already has answers stays anonymous: those students answered on that
 * promise, and unticking the box would show their names.
 */
internal fun claimInteractions(
    c: Connection,
    postId: String,
    old: PostAttachments?,
    next: PostAttachments,
): PostAttachments {
    val poll = next.poll?.let {
        if (usedByAnotherPost(c, "poll", it.id, postId)) it.copy(id = "p-" + freshId()) else it
    }
    var form = next.form?.let {
        if (usedByAnotherPost(c, "form", it.id, postId)) it.copy(id = "fm-" + freshId()) else it
    }
    val oldForm = old?.form
    if (form != null &&
        oldForm != null &&
        oldForm.id == form.id &&
        oldForm.anonymous &&
        !form.anonymous &&
        c.query("SELECT 1 FROM form_response WHERE form_id = ? LIMIT 1", form.id) { 1 }.isNotEmpty()
    ) {
        form = form.copy(anonymous = true)
    }
    return next.copy(poll = poll, form = form)
}

private fun usedByAnotherPost(c: Connection, key: String, id: String, postId: String): Boolean = c.query(
    """
    SELECT 1 FROM announcement WHERE attachments ?? '$key' AND attachments -> '$key' ->> 'id' = ? AND id <> ?
    UNION ALL
    SELECT 1 FROM event WHERE attachments ?? '$key' AND attachments -> '$key' ->> 'id' = ? AND id <> ?
    LIMIT 1
    """.trimIndent(),
    id,
    postId,
    id,
    postId,
) { 1 }.isNotEmpty()

private fun freshId(): String = UUID.randomUUID().toString().take(12)
