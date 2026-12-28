// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.accounts

import io.ktor.http.HttpStatusCode
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.LoginRequest
import net.mehstudios.etimetable.api.MIN_PASSWORD_LENGTH
import net.mehstudios.etimetable.api.SessionResponse
import net.mehstudios.etimetable.api.SignupRequest
import net.mehstudios.etimetable.model.Profile
import net.mehstudios.etimetable.server.ApiProblem
import net.mehstudios.etimetable.server.db.query
import net.mehstudios.etimetable.server.db.transaction
import net.mehstudios.etimetable.server.db.update
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.SQLException
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toKotlinInstant

private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

// Verified against when the email is unknown, so both cases take the same time.
private val DUMMY_HASH = Passwords.hash("not a real password")

/** What the database keeps of a session token: its SHA-256, never the token itself. */
fun sessionHash(token: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())

class Accounts(private val db: DataSource, private val clock: Clock = Clock.System) {
    private val random = SecureRandom()

    suspend fun signup(request: SignupRequest): SessionResponse {
        val email = request.email.trim()
        val emailValid = EMAIL.matches(email) && email.length <= 254
        if (!emailValid) throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.INVALID_EMAIL)
        val passwordValid = request.password.length >= MIN_PASSWORD_LENGTH
        if (!passwordValid) throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.WEAK_PASSWORD)
        val newProfile =
            Profile(
                firstName = request.firstName.trim(),
                lastName = request.lastName.trim(),
                phone = request.phone.trim(),
            )
        checkContact(newProfile)
        val id = UUID.randomUUID()
        val hash = Passwords.queued { hash(request.password) }
        val profile = AppJson.encodeToString(Profile.serializer(), newProfile)
        return db.transaction { c ->
            try {
                c.update(
                    "INSERT INTO student (id, email, password_hash, profile) VALUES (?, ?, ?, ?::jsonb)",
                    id,
                    email,
                    hash,
                    profile,
                )
            } catch (e: SQLException) {
                if (e.sqlState == UNIQUE_VIOLATION) throw ApiProblem(HttpStatusCode.Conflict, ErrorCodes.EMAIL_TAKEN)
                throw e
            }
            SessionResponse(newSession(c, id))
        }
    }

    suspend fun login(request: LoginRequest): SessionResponse {
        val student = check(request.email, request.password)
        val token = student?.let { (id, hash) ->
            db.transaction { c ->
                // the password may have changed, or the account gone, while it was checked
                c.query("SELECT 1 FROM student WHERE id = ? AND password_hash = ? FOR SHARE", id, hash) { 1 }
                    .singleOrNull()?.let { newSession(c, id) }
            }
        }
        return SessionResponse(
            token ?: throw ApiProblem(HttpStatusCode.Unauthorized, ErrorCodes.WRONG_CREDENTIALS),
        )
    }

    /** The student with this email and password, or null; as slow for an unknown email as for a known one. */
    suspend fun verify(email: String, password: String): UUID? = check(email, password)?.first

    /** The student's id and password hash. The slow check runs outside a transaction, which would hold a connection. */
    private suspend fun check(email: String, password: String): Pair<UUID, String>? {
        val row = db.transaction { c ->
            c.query("SELECT id, password_hash FROM student WHERE lower(email) = lower(?)", email.trim()) {
                it.getObject(1, UUID::class.java) to it.getString(2)
            }.singleOrNull()
        }
        // an unknown email still checks a hash, so the answer takes as long
        val ok = Passwords.queued { verify(password, row?.second ?: DUMMY_HASH) }
        return row?.takeIf { ok }
    }

    /** The student a bearer token belongs to, or null. */
    suspend fun studentFor(token: String): UUID? = db.transaction { c ->
        c.query(
            "UPDATE student_session SET last_used_at = now() WHERE token_hash = ? RETURNING student_id",
            sessionHash(token),
        ) { it.getObject(1, UUID::class.java) }.singleOrNull()
    }

    suspend fun logout(token: String) {
        db.transaction { c -> c.update("DELETE FROM student_session WHERE token_hash = ?", sessionHash(token)) }
    }

    suspend fun profile(studentId: UUID): Profile = db.transaction { c ->
        c.query("SELECT profile FROM student WHERE id = ?", studentId) {
            AppJson.decodeFromString(Profile.serializer(), it.getString(1))
        }.single()
    }

    suspend fun saveProfile(studentId: UUID, profile: Profile) {
        db.transaction { c ->
            c.update(
                "UPDATE student SET profile = ?::jsonb WHERE id = ?",
                AppJson.encodeToString(Profile.serializer(), profile),
                studentId,
            )
        }
    }

    /**
     * Students for the dashboard, newest first; [query] matches the email or the name, in either
     * order and with or without diacritics.
     */
    suspend fun list(query: String = "", offset: Int = 0, limit: Int = 200): List<StudentAccount> =
        db.transaction { c ->
            val like = likePattern(query)
            c.query(
                """
            SELECT id, email, profile, created_at FROM student
            WHERE $STUDENT_MATCH
            ORDER BY created_at DESC, id LIMIT ? OFFSET ?
                """.trimIndent(),
                like,
                limit,
                offset,
            ) {
                StudentAccount(
                    UUID.fromString(it.getString(1)),
                    it.getString(2),
                    AppJson.decodeFromString(Profile.serializer(), it.getString(3)),
                    it.getObject(4, java.time.OffsetDateTime::class.java).toInstant().toKotlinInstant(),
                )
            }
        }

    /** How many students [list] finds for [query], for the dashboard's pages. */
    suspend fun count(query: String = ""): Int = db.transaction { c ->
        val like = likePattern(query)
        c.query("SELECT count(*) FROM student WHERE $STUDENT_MATCH", like) { it.getInt(1) }.single()
    }

    private fun likePattern(query: String) =
        "%" + query.trim().lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    /**
     * An admin sets a new password when a student has lost theirs; every session ends, so
     * phones signed in with the old one have to sign in again.
     */
    suspend fun setPassword(studentId: UUID, password: String) {
        if (password.length < MIN_PASSWORD_LENGTH) {
            throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.WEAK_PASSWORD)
        }
        val hash = Passwords.queued { hash(password) }
        db.transaction { c ->
            c.update("UPDATE student SET password_hash = ? WHERE id = ?", hash, studentId)
            c.update("DELETE FROM student_session WHERE student_id = ?", studentId)
        }
    }

    /** How many students have an account and how they study, for the dashboard. */
    suspend fun counts(): StudentCounts = db.transaction { c ->
        c.query(
            """
            SELECT count(*),
                   count(*) FILTER (WHERE profile -> 'enrollment' ->> 'type' = 'national'),
                   count(*) FILTER (WHERE profile -> 'enrollment' ->> 'type' = 'erasmus')
            FROM student
            """.trimIndent(),
        ) { StudentCounts(it.getInt(1), it.getInt(2), it.getInt(3)) }.single()
    }

    /**
     * What each student chose that a timetable change can touch: enrollment, extra and
     * dropped slots, without names or contact details. Students who chose nothing are left out.
     */
    suspend fun timetableChoices(): List<Profile> = db.transaction { c ->
        c.query(
            """
            SELECT jsonb_build_object(
                'enrollment', profile -> 'enrollment',
                'extraSlots', coalesce(profile -> 'extraSlots', '[]'::jsonb),
                'droppedSlots', coalesce(profile -> 'droppedSlots', '[]'::jsonb))
            FROM student
            WHERE jsonb_typeof(profile -> 'enrollment') = 'object'
               OR jsonb_array_length(coalesce(profile -> 'extraSlots', '[]'::jsonb)) > 0
               OR jsonb_array_length(coalesce(profile -> 'droppedSlots', '[]'::jsonb)) > 0
            """.trimIndent(),
        ) { AppJson.decodeFromString(Profile.serializer(), it.getString(1)) }
    }

    suspend fun email(studentId: UUID): String? = db.transaction { c ->
        c.query("SELECT email FROM student WHERE id = ?", studentId) { it.getString(1) }.singleOrNull()
    }

    /**
     * Issues a 6-digit password reset code valid for 15 minutes, or null when no account matches
     * [email] or the account already had [MAX_RESET_CODES] codes this hour. A new code replaces the
     * old one but keeps the hour's count of codes and wrong guesses.
     */
    suspend fun createPasswordReset(email: String): PasswordResetIssue? {
        val clean = email.trim()
        if (!EMAIL.matches(clean) || clean.length > 254) return null
        val expires = clock.now() + RESET_LIFETIME
        val expiresAt = OffsetDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(expires.toEpochMilliseconds()),
            ZoneOffset.UTC,
        )
        return db.transaction { c ->
            val row = c.query("SELECT id, email FROM student WHERE lower(email) = lower(?)", clean) {
                it.getObject(1, UUID::class.java) to it.getString(2)
            }.singleOrNull() ?: return@transaction null
            val sentThisHour = c.query(
                """
                SELECT codes_sent FROM student_password_reset
                WHERE student_id = ? AND window_started_at > now() - interval '1 hour' FOR UPDATE
                """.trimIndent(),
                row.first,
            ) { it.getInt(1) }.singleOrNull()
            if (sentThisHour != null && sentThisHour >= MAX_RESET_CODES) return@transaction null
            val code = "%06d".format(random.nextInt(1_000_000))
            c.update(
                """
                INSERT INTO student_password_reset (student_id, code_hash, expires_at, attempts, created_at)
                VALUES (?, ?, ?, 0, now())
                ON CONFLICT (student_id)
                DO UPDATE SET code_hash = excluded.code_hash,
                              expires_at = excluded.expires_at,
                              created_at = now(),
                              attempts = CASE WHEN student_password_reset.window_started_at > now() - interval '1 hour'
                                  THEN student_password_reset.attempts ELSE 0 END,
                              codes_sent = CASE WHEN student_password_reset.window_started_at > now() - interval '1 hour'
                                  THEN student_password_reset.codes_sent + 1 ELSE 1 END,
                              window_started_at = CASE
                                  WHEN student_password_reset.window_started_at > now() - interval '1 hour'
                                  THEN student_password_reset.window_started_at ELSE now() END
                """.trimIndent(),
                row.first,
                sessionHash(code),
                expiresAt,
            )
            PasswordResetIssue(row.second, code)
        }
    }

    /**
     * Verifies the 6-digit [code] for [email], replaces the password, clears all reset tokens, and
     * ends active student sessions so old phones must sign in again.
     */
    suspend fun confirmPasswordReset(email: String, code: String, newPassword: String) {
        if (newPassword.length < MIN_PASSWORD_LENGTH) {
            throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.WEAK_PASSWORD)
        }
        val trimmedCode = code.trim()
        val now = clock.now()
        val nextHash = Passwords.queued { hash(newPassword) }
        val ok = db.transaction { c ->
            val studentId = c.query("SELECT id FROM student WHERE lower(email) = lower(?)", email.trim()) {
                it.getObject(1, UUID::class.java)
            }.singleOrNull() ?: return@transaction false
            val resetRow = c.query(
                "SELECT code_hash, expires_at, attempts FROM student_password_reset WHERE student_id = ? FOR UPDATE",
                studentId,
            ) {
                Triple(
                    it.getBytes(1),
                    it.getObject(2, OffsetDateTime::class.java).toInstant().toKotlinInstant(),
                    it.getInt(3),
                )
            }.singleOrNull() ?: return@transaction false

            // the row stays on failure so the hour's counts survive; only success deletes it
            val (expectedHash, expiresAt, attempts) = resetRow
            if (expiresAt <= now || attempts >= MAX_RESET_ATTEMPTS) return@transaction false
            val codeHash = sessionHash(trimmedCode)
            if (trimmedCode.length != 6 || !MessageDigest.isEqual(expectedHash, codeHash)) {
                c.update(
                    "UPDATE student_password_reset SET attempts = attempts + 1 WHERE student_id = ?",
                    studentId,
                )
                return@transaction false
            }

            c.update("UPDATE student SET password_hash = ? WHERE id = ?", nextHash, studentId)
            c.update("DELETE FROM student_password_reset WHERE student_id = ?", studentId)
            c.update("DELETE FROM student_session WHERE student_id = ?", studentId)
            true
        }
        if (!ok) {
            throw ApiProblem(HttpStatusCode.UnprocessableEntity, ErrorCodes.INVALID_RESET_CODE)
        }
    }

    /** Deletes the account; its sessions go with it. */
    suspend fun delete(studentId: UUID) {
        db.transaction { c -> c.update("DELETE FROM student WHERE id = ?", studentId) }
    }

    private fun newSession(c: java.sql.Connection, studentId: UUID): String {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        c.update("INSERT INTO student_session (token_hash, student_id) VALUES (?, ?)", sessionHash(token), studentId)
        return token
    }

    private companion object {
        const val UNIQUE_VIOLATION = "23505"

        /** Wrong codes per account per hour, across all the codes sent in that hour. */
        const val MAX_RESET_ATTEMPTS = 5

        /** Codes sent per account per hour. */
        const val MAX_RESET_CODES = 3
        val RESET_LIFETIME = 15.minutes
    }
}

data class PasswordResetIssue(val email: String, val code: String)

/** Students who never finished choosing are in [total] only. */
data class StudentCounts(val total: Int, val national: Int, val erasmus: Int)

data class StudentAccount(val id: UUID, val email: String, val profile: Profile, val createdAt: kotlin.time.Instant)

/** The first name comes twice, so "Popescu Ana" finds Ana Popescu too. */
private const val STUDENT_MATCH =
    "translate(lower(concat_ws(' ', email, profile ->> 'firstName', profile ->> 'lastName', " +
        "profile ->> 'firstName')), 'ăâîșşțţ', 'aaisstt') LIKE translate(?, 'ăâîșşțţ', 'aaisstt')"
