// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.datetime.toLocalDateTime
import net.mehstudios.etimetable.android.R
import net.mehstudios.etimetable.android.data.SyncPart
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import kotlin.time.Instant

/**
 * The thin bar of docs/screens.md, shown while there is no connection or, with [serverDown],
 * while the phone is online but the last sync could not reach the server. [partsFailed], when
 * the rest of the sync came through, names what did not.
 */
@Composable
fun OfflineBar(
    checkedAt: Instant?,
    serverDown: Boolean,
    modifier: Modifier = Modifier,
    partsFailed: Set<SyncPart> = emptySet(),
) {
    val text = if (partsFailed.isNotEmpty()) {
        stringResource(
            R.string.sync_partly,
            partsFailed.sorted().map {
                stringResource(
                    when (it) {
                        SyncPart.TIMETABLE -> R.string.sync_part_timetable
                        SyncPart.ANNOUNCEMENTS -> R.string.sync_part_announcements
                        SyncPart.EVENTS -> R.string.sync_part_events
                        SyncPart.PROFILE -> R.string.sync_part_profile
                    },
                )
            }.joinToString(", "),
        )
    } else if (checkedAt == null) {
        stringResource(if (serverDown) R.string.server_down else R.string.offline_never)
    } else {
        val at = checkedAt.toLocalDateTime(FacultyTimeZone)
        stringResource(
            if (serverDown) R.string.server_down_since else R.string.offline_since,
            "${at.date.longLabel(capitalized = false)}, ${at.time.toString().take(5)}",
        )
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = Color(0xFFEDEDED),
        modifier = modifier.fillMaxWidth().background(Color(0xFF292929)).padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
