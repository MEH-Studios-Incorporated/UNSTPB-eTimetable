// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.mehstudios.etimetable.android.R

/**
 * Shown while the server needs a newer app than this one (its minAppVersion). The timetable
 * already downloaded stays; the button opens the server's public page with the download links.
 */
@Composable
fun UpdateBar(onUpdate: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        // the colour runs under the status bar, the text starts below it
        modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer)
            .statusBarsPadding().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.update_needed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        TextButton(onClick = onUpdate) {
            Text(stringResource(R.string.update_action), color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}
