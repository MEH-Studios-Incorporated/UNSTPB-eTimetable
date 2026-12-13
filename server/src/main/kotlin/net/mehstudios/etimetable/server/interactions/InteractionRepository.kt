// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.interactions

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.FormSubmissionState
import net.mehstudios.etimetable.api.PollState
import net.mehstudios.etimetable.model.FormFieldKinds
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostPoll
import net.mehstudios.etimetable.server.ApiProblem
import net.mehstudios.etimetable.server.db.query
import net.mehstudios.etimetable.server.db.transaction
import net.mehstudios.etimetable.server.db.update
import java.sql.Connection
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

data class AdminPollResults(val totalVoters: Int, val counts: Map<String, Int>)

data class AdminFormResponseRow(
    val id: UUID,
    val studentName: String,
    val studentEmail: String,
    val answers: Map<String, List<String>>,
    val submittedAt: Instant,
)

/**
 * Poll votes and form responses for announcements and events.
 * Votes are always anonymous in the dashboard; form responses can be marked anonymous on the form
 * and are always hidden individually from the support role.
 */
class InteractionRepository(private val db: DataSource, private val clock: Clock = Clock.System) {
    suspend fun pollState(pollId: String, studentId: UUID): PollState = db.transaction { c ->
        val poll = findPoll(c, pollId) ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NOT_FOUND)
        buildPollState(c, poll, studentId)
    }

    suspend fun vote(pollId: String, studentId: UUID, optionIds: List<String>): PollState = db.transaction { c ->
        val poll = findPoll(c, pollId) ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NOT_FOUND)
        val closesAt = poll.closesAt
        if (closesAt != null && clock.now() >= closesAt) {
            throw ApiProblem(HttpStatusCode.Gone, ErrorCodes.POLL_CLOSED)
        }
        val clean = optionIds.distinct()
        val valid = poll.options.map { it.id }.toSet()
        if (clean.isEmpty() || !clean.all { it in valid } || (!poll.allowMultiple && clean.size != 1)) {
            throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.INVALID_VOTE)
        }
        val array = c.createArrayOf("text", clean.toTypedArray())
        c.update(
            """
            INSERT INTO poll_vote (poll_id, student_id, option_ids, voted_at)
            VALUES (?, ?, ?, now())
            ON CONFLICT (poll_id, student_id)
            DO UPDATE SET option_ids = excluded.option_ids, voted_at = now()
            """.trimIndent(),
            pollId,
            studentId,
            array,
        )
        buildPollState(c, poll, studentId)
    }

    suspend fun pollResultsForAdmin(pollId: String): AdminPollResults = db.transaction { c ->
        readPollResults(c, pollId)
    }

    suspend fun pollCountsByIds(pollIds: List<String>): Map<String, Int> = db.transaction { c ->
        if (pollIds.isEmpty()) return@transaction emptyMap()
        c.query(
            "SELECT poll_id, count(*) FROM poll_vote WHERE poll_id = ANY(?) GROUP BY poll_id",
            c.createArrayOf("text", pollIds.distinct().toTypedArray()),
        ) { it.getString(1) to it.getInt(2) }.toMap()
    }

    suspend fun formSubmission(formId: String, studentId: UUID): FormSubmissionState = db.transaction { c ->
        findForm(c, formId) ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NOT_FOUND)
        c.query(
            "SELECT answers::text, submitted_at FROM form_response WHERE form_id = ? AND student_id = ?",
            formId,
            studentId,
        ) { rs ->
            FormSubmissionState(
                formId = formId,
                submitted = true,
                submittedAt = rs.getObject("submitted_at", OffsetDateTime::class.java).toInstant().toKotlinInstant(),
                answers = AppJson.decodeFromString(ANSWERS_SERIALIZER, rs.getString("answers")),
            )
        }.singleOrNull() ?: FormSubmissionState(formId = formId, submitted = false)
    }

    suspend fun submitForm(
        formId: String,
        studentId: UUID,
        rawAnswers: Map<String, List<String>>,
    ): FormSubmissionState = db.transaction { c ->
        val form = findForm(c, formId) ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NOT_FOUND)
        val closesAt = form.closesAt
        if (closesAt != null && clock.now() >= closesAt) {
            throw ApiProblem(HttpStatusCode.Gone, ErrorCodes.FORM_CLOSED)
        }
        val clean = validateFormAnswers(form, rawAnswers)
        val json = AppJson.encodeToString(ANSWERS_SERIALIZER, clean)
        val submittedAt = try {
            c.query(
                """
                INSERT INTO form_response (form_id, student_id, answers)
                VALUES (?, ?, ?::jsonb)
                RETURNING submitted_at
                """.trimIndent(),
                formId,
                studentId,
                json,
            ) { it.getObject(1, OffsetDateTime::class.java).toInstant().toKotlinInstant() }.single()
        } catch (e: SQLException) {
            if (e.sqlState == "23505") {
                throw ApiProblem(HttpStatusCode.Conflict, ErrorCodes.FORM_ALREADY_SUBMITTED)
            }
            throw e
        }
        FormSubmissionState(formId = formId, submitted = true, submittedAt = submittedAt, answers = clean)
    }

    suspend fun formResponseCount(formId: String): Int = db.transaction { c ->
        c.query("SELECT count(*) FROM form_response WHERE form_id = ?", formId) { it.getInt(1) }.single()
    }

    suspend fun formCountsByIds(formIds: List<String>): Map<String, Int> = db.transaction { c ->
        if (formIds.isEmpty()) return@transaction emptyMap()
        c.query(
            "SELECT form_id, count(*) FROM form_response WHERE form_id = ANY(?) GROUP BY form_id",
            c.createArrayOf("text", formIds.distinct().toTypedArray()),
        ) { it.getString(1) to it.getInt(2) }.toMap()
    }

    suspend fun formResponsesPage(
        formId: String,
        anonymous: Boolean,
        offset: Int,
        limit: Int,
    ): List<AdminFormResponseRow> = db.transaction { c ->
        c.query(
            """
            SELECT r.id, r.answers::text, r.submitted_at, s.email,
                trim(concat_ws(' ', s.profile ->> 'firstName', s.profile ->> 'lastName')) AS student_name
            FROM form_response r JOIN student s ON s.id = r.student_id
            WHERE r.form_id = ?
            ORDER BY r.submitted_at DESC, r.id DESC
            OFFSET ? LIMIT ?
            """.trimIndent(),
            formId,
            offset,
            limit,
        ) { rs ->
            AdminFormResponseRow(
                id = rs.getObject("id", UUID::class.java),
                studentName = if (anonymous) "Anonim" else rs.getString("student_name").ifBlank { "Student" },
                studentEmail = if (anonymous) "" else rs.getString("email"),
                answers = AppJson.decodeFromString(ANSWERS_SERIALIZER, rs.getString("answers")),
                submittedAt = rs.getObject("submitted_at", OffsetDateTime::class.java).toInstant().toKotlinInstant(),
            )
        }
    }

    private fun validateFormAnswers(form: PostForm, raw: Map<String, List<String>>): Map<String, List<String>> {
        val out = linkedMapOf<String, List<String>>()
        for (field in form.fields) {
            val values = raw[field.id].orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
            val clean = when (field.kind) {
                FormFieldKinds.SHORT_TEXT, FormFieldKinds.LONG_TEXT -> {
                    val text = values.firstOrNull().orEmpty()
                    if (text.length > MAX_FIELD_TEXT) {
                        throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.INVALID_FORM)
                    }
                    if (text.isEmpty()) emptyList() else listOf(text)
                }
                FormFieldKinds.SINGLE_CHOICE -> {
                    if (values.size > 1 || (values.isNotEmpty() && values.first() !in field.options)) {
                        throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.INVALID_FORM)
                    }
                    values
                }
                FormFieldKinds.MULTI_CHOICE -> {
                    val distinct = values.distinct()
                    if (!distinct.all { it in field.options }) {
                        throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.INVALID_FORM)
                    }
                    distinct
                }
                else -> emptyList()
            }
            if (field.required && clean.isEmpty()) {
                throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.INVALID_FORM)
            }
            if (clean.isNotEmpty()) out[field.id] = clean
        }
        return out
    }

    // "??" is the jsonb "?" operator escaped for JDBC; it lets PostgreSQL use the V16 partial indexes
    private fun findPoll(c: Connection, pollId: String): PostPoll? {
        val raw = c.query(
            """
            SELECT attachments::text FROM announcement WHERE attachments ?? 'poll' AND attachments -> 'poll' ->> 'id' = ?
            UNION ALL
            SELECT attachments::text FROM event WHERE attachments ?? 'poll' AND attachments -> 'poll' ->> 'id' = ?
            LIMIT 1
            """.trimIndent(),
            pollId,
            pollId,
        ) { it.getString(1) }.singleOrNull() ?: return null
        return AppJson.decodeFromString(PostAttachments.serializer(), raw).poll
    }

    private fun findForm(c: Connection, formId: String): PostForm? {
        val raw = c.query(
            """
            SELECT attachments::text FROM announcement WHERE attachments ?? 'form' AND attachments -> 'form' ->> 'id' = ?
            UNION ALL
            SELECT attachments::text FROM event WHERE attachments ?? 'form' AND attachments -> 'form' ->> 'id' = ?
            LIMIT 1
            """.trimIndent(),
            formId,
            formId,
        ) { it.getString(1) }.singleOrNull() ?: return null
        return AppJson.decodeFromString(PostAttachments.serializer(), raw).form
    }

    private fun buildPollState(c: Connection, poll: PostPoll, studentId: UUID): PollState {
        val mine = c.query(
            "SELECT option_ids FROM poll_vote WHERE poll_id = ? AND student_id = ?",
            poll.id,
            studentId,
        ) { rs ->
            (rs.getArray(1)?.array as? Array<*>)?.filterIsInstance<String>().orEmpty()
        }.singleOrNull().orEmpty()
        val closesAt = poll.closesAt
        val closed = closesAt != null && clock.now() >= closesAt
        val results = if (poll.showResults) readPollResults(c, poll.id) else null
        return PollState(
            pollId = poll.id,
            totalVotes = results?.totalVoters ?: 0,
            counts = results?.counts ?: emptyMap(),
            myOptionIds = mine,
            closed = closed,
        )
    }

    private fun readPollResults(c: Connection, pollId: String): AdminPollResults {
        val total = c.query("SELECT count(*) FROM poll_vote WHERE poll_id = ?", pollId) {
            it.getInt(1)
        }.singleOrNull() ?: 0
        val counts = c.query(
            "SELECT opt, count(*) FROM poll_vote, unnest(option_ids) AS opt WHERE poll_id = ? GROUP BY opt",
            pollId,
        ) { it.getString(1) to it.getInt(2) }.toMap()
        return AdminPollResults(totalVoters = total, counts = counts)
    }

    private companion object {
        const val MAX_FIELD_TEXT = 2000
        val ANSWERS_SERIALIZER = MapSerializer(String.serializer(), ListSerializer(String.serializer()))
    }
}
