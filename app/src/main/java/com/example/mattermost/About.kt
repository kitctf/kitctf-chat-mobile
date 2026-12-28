package com.example.mattermost

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val RELEASES = "https://github.com/kitctf/kitctf-chat-mobile/releases"

/** The release, as Obtainium and Android's app info show it. */
internal val appVersion: String get() = BuildConfig.VERSION_NAME

/** What identifies this build, for a bug report or for checking that two phones run the same one. */
internal val buildDetails: String
    get() = "KITCTF Chat $appVersion (commit ${BuildConfig.COMMIT}, build ${BuildConfig.VERSION_CODE}), " +
        "Android ${Build.VERSION.RELEASE}"

/** Which build this is, and where the releases are. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { BackButton(onClose) }, title = { Text("About") })
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "KITCTF Chat",
                Modifier.fillMaxWidth().padding(top = 24.dp),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                "Version $appVersion",
                Modifier.fillMaxWidth().padding(bottom = 16.dp),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            SettingsGroup("This build") {
                AboutLine("Release", appVersion)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AboutLine("Commit", BuildConfig.COMMIT)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AboutLine("Build number", BuildConfig.VERSION_CODE.toString())
            }
            SettingsGroup("More") {
                SettingRow(AppIcons.Copy, "Copy version details", "For a bug report") {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Version", buildDetails))
                    // Android 13 and later show their own confirmation.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    }
                }
                HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingRow(AppIcons.Link, "Releases and source", "github.com/kitctf/kitctf-chat-mobile") {
                    browser.openUri(RELEASES)
                }
            }
        }
    }
}

@Composable
private fun AboutLine(title: String, value: String) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
