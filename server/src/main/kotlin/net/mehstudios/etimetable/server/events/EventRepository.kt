// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.events

import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.model.Event
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.model.PostImage
import net.mehstudios.etimetable.server.db.query
import net.mehstudios.etimetable.server.db.transaction
import net.mehstudios.etimetable.server.db.update
import net.mehstudios.etimetable.server.interactions.claimInteractions
import java.sql.Connection
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** How long after it ends an event stays in the apps, under "Trecute". */
val EVENT_KEPT_AFTER = EventRepository.KEPT_DAYS.days

/** What an admin writes about an event; the picture comes separately. */
data class EventFields(
    val title: String,
    val body: String,
    val place: String?,
    val link: String?,
    val startsAt: Instant,
    val endsAt: Instant?,
    val attachments: PostAttachments = PostAttachments(),
)

class EventRepository(private val db: DataSource, private val clock: Clock = Clock.System) {
    /** What the apps get: upcoming and recent events, earliest first. */
    suspend fun forApps(): List<Event> = db.transaction { c ->
        c.query(
            "$SELECT WHERE coalesce(e.ends_at, e.starts_at) > ? ORDER BY e.starts_at, e.id",
            timestamp(clock.now() - EVENT_KEPT_AFTER),
            row = ::toEvent,
        )
    }

    /** Every event, newest start first, for the dashboard. */
    suspend fun all(): List<Event> = db.transaction { c ->
        c.query("$SELECT ORDER BY e.starts_at DESC, e.id", row = ::toEvent)
    }

    /**
     * One page of the dashboard's table: the coming events soonest first, or the past ones
     * latest first. An event is past once it is over, as the apps count it.
     */
    suspend fun list(past: Boolean, offset: Int, limit: Int): List<Event> = db.transaction { c ->
        val order = if (past) "e.starts_at DESC, e.id" else "e.starts_at, e.id"
        c.query(
            "$SELECT WHERE (coalesce(e.ends_at, e.starts_at) < ?) = ? ORDER BY $order OFFSET ? LIMIT ?",
            timestamp(clock.now()),
            past,
            offset,
            limit,
            row = ::toEvent,
        )
    }

    suspend fun count(past: Boolean): Int = db.transaction { c ->
        c.query(
            "SELECT count(*) FROM event e WHERE (coalesce(e.ends_at, e.starts_at) < ?) = ?",
            timestamp(clock.now()),
            past,
        ) { it.getInt(1) }.single()
    }

    suspend fun byId(id: String): Event? = db.transaction { c ->
        c.query("$SELECT WHERE e.id = ?", id, row = ::toEvent).singleOrNull()
    }

    /** The picture's bytes for `GET /api/v1/images/<hash>.jpg`. */
    suspend fun image(hash: String): ByteArray? = db.transaction { c ->
        c.query("SELECT data FROM event_image WHERE hash = ?", hash) { it.getBytes(1) }.singleOrNull()
    }

    /**
     * Keeps an uploaded picture before its event is saved, so the dashboard's preview can show
     * it and the form can send it back by [StoredImage.hash]. One no event, announcement, or
     * draft uses goes after a day.
     */
    suspend fun stage(image: StoredImage): String {
        db.transaction { c ->
            c.update(
                "INSERT INTO event_image (hash, data, width, height) VALUES (?, ?, ?, ?) ON CONFLICT (hash) DO NOTHING",
                image.hash,
                image.data,
                image.width,
                image.height,
            )
        }
        return image.hash
    }

    /** Width and height of a kept picture, or null when there is none with that hash. */
    suspend fun imageSize(hash: String): Pair<Int, Int>? = db.transaction { c ->
        c.query("SELECT width, height FROM event_image WHERE hash = ?", hash) { it.getInt(1) to it.getInt(2) }
            .singleOrNull()
    }

    /** [imageHash] is a picture kept with [stage]. */
    suspend fun publish(fields: EventFields, imageHash: String): Event {
        val id = UUID.randomUUID().toString()
        val hashes = imageHashes(fields.attachments.images)
        val effectiveLink = fields.link ?: fields.attachments.buttons.firstOrNull()?.url
        db.transaction { c ->
            val saved = claimInteractions(c, id, null, fields.attachments)
            val json = AppJson.encodeToString(PostAttachments.serializer(), saved)
            dropAbandoned(c)
            c.update(
                """
                INSERT INTO event (id, title, body, place, link, starts_at, ends_at, image_hash, published_at, attachments, image_hashes)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                """.trimIndent(),
                id,
                fields.title,
                fields.body,
                fields.place,
                effectiveLink,
                timestamp(fields.startsAt),
                fields.endsAt?.let(::timestamp),
                imageHash,
                timestamp(clock.now()),
                json,
                c.createArrayOf("text", hashes.toTypedArray()),
            )
        }
        return byId(id)!!
    }

    /** Changes the text and, when [imageHash] differs, the picture (kept with [stage]). */
    suspend fun update(id: String, fields: EventFields, imageHash: String) {
        val newHashes = imageHashes(fields.attachments.images)
        val effectiveLink = fields.link ?: fields.attachments.buttons.firstOrNull()?.url
        db.transaction { c ->
            val oldRow = c.query("SELECT image_hash, attachments::text, image_hashes FROM event WHERE id = ?", id) {
                Triple(
                    it.getString(1),
                    it.getString(2),
                    (it.getArray(3)?.array as? Array<*>)?.filterIsInstance<String>().orEmpty(),
                )
            }.singleOrNull() ?: return@transaction
            val oldAttachments = AppJson.decodeFromString(PostAttachments.serializer(), oldRow.second)
            val saved = claimInteractions(c, id, oldAttachments, fields.attachments)
            val json = AppJson.encodeToString(PostAttachments.serializer(), saved)
            c.update(
                """
                UPDATE event
                SET title = ?, body = ?, place = ?, link = ?, starts_at = ?, ends_at = ?, image_hash = ?,
                    attachments = ?::jsonb, image_hashes = ?
                WHERE id = ?
                """.trimIndent(),
                fields.title,
                fields.body,
                fields.place,
                effectiveLink,
                timestamp(fields.startsAt),
                fields.endsAt?.let(::timestamp),
                imageHash,
                json,
                c.createArrayOf("text", newHashes.toTypedArray()),
                id,
            )
            deleteOrphanedInteractions(c, oldAttachments, saved)
            val dropped = (listOf(oldRow.first) + oldRow.third).distinct().filter {
                it != imageHash && it !in newHashes
            }
            dropped.forEach { dropUnused(c, it) }
            dropAbandoned(c)
        }
    }

    suspend fun delete(id: String) {
        db.transaction { c ->
            val oldRow = c.query("SELECT image_hash, attachments::text, image_hashes FROM event WHERE id = ?", id) {
                Triple(
                    it.getString(1),
                    it.getString(2),
                    (it.getArray(3)?.array as? Array<*>)?.filterIsInstance<String>().orEmpty(),
                )
            }.singleOrNull() ?: return@transaction
            val oldAttachments = AppJson.decodeFromString(PostAttachments.serializer(), oldRow.second)
            c.update("DELETE FROM event WHERE id = ?", id)
            deleteOrphanedInteractions(c, oldAttachments, PostAttachments())
            (listOf(oldRow.first) + oldRow.third).distinct().forEach { dropUnused(c, it) }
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

    private fun toEvent(rs: ResultSet): Event {
        val attachments = rs.getString("attachments")?.let {
            AppJson.decodeFromString(PostAttachments.serializer(), it)
        } ?: PostAttachments()
        return Event(
            id = rs.getString("id"),
            title = rs.getString("title"),
            startsAt = instant(rs.getObject("starts_at", OffsetDateTime::class.java))!!,
            endsAt = instant(rs.getObject("ends_at", OffsetDateTime::class.java)),
            place = rs.getString("place"),
            body = rs.getString("body"),
            link = rs.getString("link"),
            image = imagePath(rs.getString("image_hash")),
            imageRatio = rs.getInt("width").toFloat() / rs.getInt("height"),
            publishedAt = instant(rs.getObject("published_at", OffsetDateTime::class.java))!!,
            gallery = attachments.images,
            buttons = attachments.buttons,
            poll = attachments.poll,
            form = attachments.form,
        )
    }

    companion object {
        const val KEPT_DAYS = 60
        private val HASH_IN_PATH = Regex("/api/v1/images/([0-9a-f]{64})\\.jpg")

        private const val SELECT = """
            SELECT e.id, e.title, e.body, e.place, e.link, e.starts_at, e.ends_at, e.image_hash, e.published_at,
                   e.attachments::text AS attachments, i.width, i.height
            FROM event e JOIN event_image i ON i.hash = e.image_hash
        """

        fun imagePath(hash: String) = "/api/v1/images/$hash.jpg"

        fun imageHashes(images: List<PostImage>): List<String> =
            images.mapNotNull { HASH_IN_PATH.matchEntire(it.path)?.groupValues?.get(1) }.distinct()

        /** Pictures uploaded for a preview that was never published nor saved in a draft. */
        internal fun dropAbandoned(c: Connection) {
            c.update(
                """
                DELETE FROM event_image i WHERE i.created_at < now() - interval '1 day'
                AND NOT EXISTS (SELECT 1 FROM event e WHERE e.image_hash = i.hash OR i.hash = ANY(e.image_hashes))
                AND NOT EXISTS (SELECT 1 FROM announcement a WHERE i.hash = ANY(a.image_hashes))
                AND NOT EXISTS (SELECT 1 FROM compose_draft d WHERE d.image_hash = i.hash OR i.hash = ANY(d.extra_image_hashes))
                """.trimIndent(),
            )
        }

        /** A picture no event, announcement, or draft uses any more goes. */
        internal fun dropUnused(c: Connection, hash: String) {
            c.update(
                """
                DELETE FROM event_image WHERE hash = ?
                AND NOT EXISTS (SELECT 1 FROM event WHERE image_hash = ? OR ? = ANY(image_hashes))
                AND NOT EXISTS (SELECT 1 FROM announcement WHERE ? = ANY(image_hashes))
                AND NOT EXISTS (SELECT 1 FROM compose_draft WHERE image_hash = ? OR ? = ANY(extra_image_hashes))
                """.trimIndent(),
                hash,
                hash,
                hash,
                hash,
                hash,
                hash,
            )
        }

        private fun timestamp(instant: Instant): OffsetDateTime =
            OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(instant.toEpochMilliseconds()), ZoneOffset.UTC)

        private fun instant(value: OffsetDateTime?): Instant? =
            value?.let { Instant.fromEpochMilliseconds(it.toInstant().toEpochMilli()) }
    }
}
