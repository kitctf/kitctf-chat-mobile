package com.example.mattermost

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** "until 18:00", for what ends by itself. */
@Composable
internal fun until(time: Long): String =
    "until " + untilLabel(time, System.currentTimeMillis(), DateFormat.is24HourFormat(LocalContext.current))

/**
 * What the channel list says about the user next to their name, if anything is out of the ordinary, and whether it
 * keeps notifications from them, which is worth pointing out.
 */
@Composable
internal fun ownStatusLine(account: Account?): Pair<String, Boolean>? {
    account ?: return null
    val now = System.currentTimeMillis()
    if (account.doNotDisturb(now)) {
        val end = if (account.dndUntil > 0) " " + until(account.dndUntil) else ""
        return "do not disturb$end" to true
    }
    account.customAt(now)?.let { status ->
        val glyph = LocalEmojis.current.glyph(status.emoji)
        return listOfNotNull(glyph, status.text.ifBlank { null }).joinToString(" ").ifBlank { ":${status.emoji}:" } to false
    }
    return account.status.takeIf { it == "away" || it == "offline" }?.let { it to false }
}

/**
 * The user's own sheet: their team, status and profile, what notifies them, the app's settings and signing out.
 * Without [chat], which has what the server says about the user, it only holds what works without it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun YouSheet(
    chat: ChatController?,
    state: Screen.Channels,
    onDismiss: () -> Unit,
    onTeam: (Team) -> Unit,
    onSetStatus: () -> Unit,
    onEditProfile: () -> Unit,
    onNotifications: () -> Unit,
    onSettings: () -> Unit,
    onSignOut: () -> Unit,
) {
    val username = state.username
    val settings = chat?.settings
    LaunchedEffect(settings) { settings?.load() }
    val account = settings?.account
    var leaving by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            val name = account?.nickname?.ifBlank { null } ?: account?.fullName?.ifBlank { null } ?: username
            Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Avatar(name, settings?.userId ?: username, 56.dp, picture = settings != null)
                Column {
                    Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("@$username", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (state.teams.size > 1) {
                Text("Team", Modifier.padding(start = 24.dp, top = 16.dp), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                for (team in state.teams) {
                    val current = team.id == state.team?.id
                    SheetRow(team.name, { RadioButton(selected = current, onClick = null) }, enabled = !state.busy) {
                        if (current) onDismiss() else onTeam(team)
                    }
                }
            }
            if (settings != null && account == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp))
            else if (settings != null && account != null) {
                if (account.customOffered) CustomStatusRow(account, onSetStatus, settings::clearCustomStatus)
                val dnd = account.doNotDisturb(System.currentTimeMillis())
                Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Status", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Segments(listOf("online" to "Online", "away" to "Away", "offline" to "Offline"),
                        if (dnd) "" else account.status) { settings.setStatus(it) }
                    Text("Do not disturb", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    if (dnd) Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (account.dndUntil > 0) "On " + until(account.dndUntil) else "On until you turn it off",
                                Modifier.weight(1f))
                            FilledTonalButton(onClick = { settings.setStatus("online") }) { Text("Turn off") }
                        }
                    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fun pause(end: Long) = settings.setStatus("dnd", end)
                        for (duration in listOf(StatusDuration.HalfHour, StatusDuration.Hour, StatusDuration.FourHours)) {
                            AssistChip(onClick = { pause(duration.expires(System.currentTimeMillis())) },
                                label = { Text(duration.label) })
                        }
                        AssistChip(onClick = { pause(tomorrowMorning(System.currentTimeMillis())) },
                            label = { Text("Until tomorrow") })
                        AssistChip(onClick = { pause(0) }, label = { Text("Until I turn it off") })
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            if (settings != null) {
                SheetRow("Edit profile", { Icon(Icons.Filled.Edit, null) }, onClick = onEditProfile)
                SheetRow("Notifications", { Icon(AppIcons.Notifications, null) }, onClick = onNotifications)
            }
            SheetRow("Settings", { Icon(Icons.Filled.Settings, null) }, onClick = onSettings)
            SheetRow("Sign out", { Icon(AppIcons.Logout, null) }, enabled = !state.busy) { leaving = true }
        }
    }
    // Asked first, as the row is easy to hit and signing in again means going through SSO.
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Sign out?") },
        confirmButton = { TextButton(onClick = onSignOut) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Cancel") } },
    )
}

@Composable
private fun CustomStatusRow(account: Account, set: () -> Unit, clear: () -> Unit) {
    val status = account.customAt(System.currentTimeMillis())
    Surface(
        onClick = set,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            EmojiGlyph(status?.emoji ?: "slightly_smiling_face", 22.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp)) {
                Text(status?.text?.ifBlank { null } ?: if (status == null) "Set a status" else ":${status.emoji}:",
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (status != null && status.expires > 0) Text(until(status.expires),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (status != null) IconButton(onClick = clear) { Icon(Icons.Filled.Close, "Clear status", Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun SheetRow(title: String, icon: @Composable () -> Unit, enabled: Boolean = true, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = icon,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp),
    )
}
