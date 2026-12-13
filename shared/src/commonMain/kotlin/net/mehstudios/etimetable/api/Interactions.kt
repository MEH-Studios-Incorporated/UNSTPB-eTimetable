// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** Current state of a [net.mehstudios.etimetable.model.PostPoll] for the signed-in student. */
@Serializable
data class PollState(
    val pollId: String,
    val totalVotes: Int = 0,
    val counts: Map<String, Int> = emptyMap(),
    val myOptionIds: List<String> = emptyList(),
    val closed: Boolean = false,
)

@Serializable
data class PollVoteRequest(val optionIds: List<String>)

/** Current submission state of a [net.mehstudios.etimetable.model.PostForm] for the signed-in student. */
@Serializable
data class FormSubmissionState(
    val formId: String,
    val submitted: Boolean = false,
    val submittedAt: Instant? = null,
    val answers: Map<String, List<String>> = emptyMap(),
)

@Serializable
data class FormSubmitRequest(val answers: Map<String, List<String>>)
