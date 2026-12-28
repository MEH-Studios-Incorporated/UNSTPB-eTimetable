// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.ui.profile

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.mehstudios.etimetable.android.R
import net.mehstudios.etimetable.android.ui.components.PageBar
import net.mehstudios.etimetable.android.ui.components.tryOpen
import org.json.JSONObject

/** A library the app ships, with its license; [text] names a license file in assets/licenses. */
private data class Notice(
    val name: String,
    val version: String,
    val license: String,
    val url: String?,
    val text: String?,
)

// licenses whose full text ships with the app; the others open their page
private val LICENSE_TEXTS = mapOf("Apache-2.0" to "Apache-2.0.txt", "OFL-1.1" to "LibreFranklin-OFL.txt")

/** Every library in the app, from the list the AboutLibraries Gradle plugin writes at build time. */
private fun notices(context: Context): List<Notice> {
    val json = context.resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use {
        JSONObject(it.readText())
    }
    val licenses = json.getJSONObject("licenses")
    val libraries = json.getJSONArray("libraries")
    val found = (0 until libraries.length()).map { i ->
        val library = libraries.getJSONObject(i)
        val id = library.optJSONArray("licenses")?.optString(0).orEmpty()
        val license = licenses.optJSONObject(id)
        Notice(
            name = library.optString("name").ifBlank { library.getString("uniqueId") },
            version = library.optString("artifactVersion"),
            license = license?.optString("name")?.ifBlank { null } ?: id,
            url = license?.optString("url")?.ifBlank { null } ?: library.optString("website").ifBlank { null },
            text = LICENSE_TEXTS[id],
        )
    }
    // the font is not a Gradle dependency, so the plugin does not see it
    val font = Notice("Libre Franklin", "", "SIL Open Font License 1.1", null, LICENSE_TEXTS["OFL-1.1"])
    return (found + font).distinctBy { it.name to it.version }.sortedBy { it.name.lowercase() }
}

@Composable
internal fun LicensesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val notices = remember { notices(context) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = open != null) { open = null }

    val file = open
    if (file != null) {
        val text = remember(file) { context.assets.open("licenses/$file").bufferedReader().use { it.readText() } }
        Column(Modifier.fillMaxSize()) {
            PageBar(stringResource(R.string.licenses), onBack = { open = null })
            Text(
                text,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.licenses), onBack)
        LazyColumn(Modifier.weight(1f)) {
            item {
                Text(
                    stringResource(R.string.licenses_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(notices, key = { it.name + it.version }) { notice ->
                Column(
                    Modifier.fillMaxWidth().clickable(enabled = notice.text != null || notice.url != null) {
                        if (notice.text != null) open = notice.text else notice.url?.let(uri::tryOpen)
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(notice.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        listOf(notice.version, notice.license).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(Modifier.padding(start = 16.dp))
            }
        }
    }
}
