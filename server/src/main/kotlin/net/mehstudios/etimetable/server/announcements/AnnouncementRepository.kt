// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.announcements

import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.model.Announcement
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.server.db.query
import net.mehstudios.etimetable.server.db.transaction
import net.mehstudios.etimetable.server.db.update
import net.mehstudios.etimetable.server.events.EventRepository
import net.mehstudios.etimetable.server.interactions.claimInteractions
import java.sql.Connection
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Clock
import kotlin.time.Instant

const val ANNOUNCEMENT_PAGE_SIZE = 20

class AnnouncementRepository(private val db: DataSource, private val clock: Clock = Clock.System) {
    /** Newest first; [before] is the id of the last announcement of the previous page. */
    suspend fun page(
        before: String?,
        limit: Int = ANNOUNCEMENT_PAGE_SIZE,
        pinnedOnly: Boolean = false,
    ): List<Announcement> = db.transaction { c ->
        val columns = "id, title, body, author, pinned, published_at, attachments"
        val rows = if (before == null) {
            c.query(
                "SELECT $columns FROM announcement WHERE (NOT ? OR pinned) ORDER BY published_at DESC, id DESC LIMIT ?",
                pinnedOnly,
                limit,
                row = ::toAnnouncement,
            )
        } else {
            c.query(
                """
                SELECT $columns FROM announcement
                WHERE (NOT ? OR pinned) AND (published_at, id) < (SELECT published_at, id FROM announcement WHERE id = ?)
                ORDER BY published_at DESC, id DESC LIMIT ?
                """.trimIndent(),
                pinnedOnly,
                before,
                limit,
                row = ::toAnnouncement,
            )
        }
        rows
    }

    /** One page of the dashboard's table, newest first. */
    suspend fun list(offset: Int, limit: Int): List<Announcement> = db.transaction { c ->
        c.query(
            "SELECT id, title, body, author, pinned, published_at, attachments FROM announcement " +
                "ORDER BY published_at DESC, id DESC OFFSET ? LIMIT ?",
            offset,
            limit,
            row = ::toAnnouncement,
        )
    }

    suspend fun count(): Int = db.transaction { c ->
        c.query("SELECT count(*) FROM announcement") { it.getInt(1) }.single()
    }

    suspend fun publish(
        title: String,
        body: String,
        author: String,
        pinned: Boolean = false,
        attachments: PostAttachments = PostAttachments(),
    ): Announcement {
        val id = UUID.randomUUID().toString()
        val publishedAt = clock.now()
        val hashes = EventRepository.imageHashes(attachments.images)
        val saved = db.transaction { c ->
            val saved = claimInteractions(c, id, null, attachments)
            val json = AppJson.encodeToString(PostAttachments.serializer(), saved)
            EventRepository.dropAbandoned(c)
            c.update(
                """
                INSERT INTO announcement (id, title, body, author, pinned, published_at, attachments, image_hashes)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                """.trimIndent(),
                id,
                title,
                body,
                author,
                pinned,
                OffsetDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(publishedAt.toEpochMilliseconds()),
                    ZoneOffset.UTC,
                ),
                json,
                c.createArrayOf("text", hashes.toTypedArray()),
            )
            saved
        }
        return Announcement(
            id = id,
            title = title,
            body = body,
            publishedAt = publishedAt,
            author = author,
            pinned = pinned,
            images = saved.images,
            buttons = saved.buttons,
            poll = saved.poll,
            form = saved.form,
        )
    }

    suspend fun byId(id: String): Announcement? = db.transaction { c ->
        c.query(
            "SELECT id, title, body, author, pinned, published_at, attachments FROM announcement WHERE id = ?",
            id,
            row = ::toAnnouncement,
        ).singleOrNull()
    }

    /** Changes the text and attachments; the publication time stays, so the order in the apps does not change. */
    suspend fun update(
        id: String,
        title: String,
        body: String,
        author: String,
        pinned: Boolean,
        attachments: PostAttachments? = null,
    ) {
        db.transaction { c ->
            if (attachments == null) {
                c.update(
                    "UPDATE announcement SET title = ?, body = ?, author = ?, pinned = ? WHERE id = ?",
                    title,
                    body,
                    author,
                    pinned,
                    id,
                )
                return@transaction
            }
            val oldRow = c.query("SELECT attachments::text, image_hashes FROM announcement WHERE id = ?", id) {
                it.getString(1) to ((it.getArray(2)?.array as? Array<*>)?.filterIsInstance<String>().orEmpty())
            }.singleOrNull() ?: return@transaction
            val oldAttachments = AppJson.decodeFromString(PostAttachments.serializer(), oldRow.first)
            val saved = claimInteractions(c, id, oldAttachments, attachments)
            val newHashes = EventRepository.imageHashes(saved.images)
            val json = AppJson.encodeToString(PostAttachments.serializer(), saved)
            c.update(
                """
                UPDATE announcement SET title = ?, body = ?, author = ?, pinned = ?, attachments = ?::jsonb, image_hashes = ?
                WHERE id = ?
                """.trimIndent(),
                title,
                body,
                author,
                pinned,
                json,
                c.createArrayOf("text", newHashes.toTypedArray()),
                id,
            )
            deleteOrphanedInteractions(c, oldAttachments, saved)
            oldRow.second.filterNot { it in newHashes }.forEach { EventRepository.dropUnused(c, it) }
            EventRepository.dropAbandoned(c)
        }
    }

    suspend fun setPinned(id: String, pinned: Boolean) {
        db.transaction { c -> c.update("UPDATE announcement SET pinned = ? WHERE id = ?", pinned, id) }
    }

    suspend fun delete(id: String) {
        db.transaction { c ->
            val oldRow = c.query("SELECT attachments::text, image_hashes FROM announcement WHERE id = ?", id) {
                it.getString(1) to ((it.getArray(2)?.array as? Array<*>)?.filterIsInstance<String>().orEmpty())
            }.singleOrNull() ?: return@transaction
            val oldAttachments = AppJson.decodeFromString(PostAttachments.serializer(), oldRow.first)
            c.update("DELETE FROM announcement WHERE id = ?", id)
            deleteOrphanedInteractions(c, oldAttachments, PostAttachments())
            oldRow.second.forEach { EventRepository.dropUnused(c, it) }
        }
    }

    private fun deleteOrphanedInteractions(c: Connection, old: PostAttachments, next: PostAttachments) {
        old.poll?.id?.takeIf { it != next.poll?.id }?.let { pollId ->
            c.update("DELETE FROM poll_vote WHERE poll_id = ?", pollId)
        }
        old.form?.id?.takeIf { it != next.form?.id }?.let { formId ->
            c.update("DELETE FROM form_response WHERE form_id = ?", formId)
        }
    }

    private fun toAnnouncement(rs: java.sql.ResultSet): Announcement {
        val attachments = rs.getString("attachments")?.let {
            AppJson.decodeFromString(PostAttachments.serializer(), it)
        } ?: PostAttachments()
        return Announcement(
            id = rs.getString("id"),
            title = rs.getString("title"),
            body = rs.getString("body"),
            author = rs.getString("author"),
            pinned = rs.getBoolean("pinned"),
            publishedAt = Instant.fromEpochMilliseconds(
                rs.getObject("published_at", OffsetDateTime::class.java).toInstant().toEpochMilli(),
            ),
            images = attachments.images,
            buttons = attachments.buttons,
            poll = attachments.poll,
            form = attachments.form,
        )
    }
}
