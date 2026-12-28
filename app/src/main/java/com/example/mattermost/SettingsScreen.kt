package com.example.mattermost

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

/** What belongs to the app and this sign-in rather than to a conversation. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(model: AppViewModel, chat: ChatController?, username: String, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    // Allowing links happens in Android's settings, so it is looked at again on coming back from there.
    var linksNeedApproval by remember { mutableStateOf(chatLinksNeedApproval(context)) }
    LifecycleResumeEffect(Unit) {
        linksNeedApproval = chatLinksNeedApproval(context)
        onPauseOrDispose {}
    }
    var choosingNotifications by rememberSaveable { mutableStateOf(false) }
    if (choosingNotifications && chat != null) {
        NotifyPreferencesScreen(chat) { choosingNotifications = false }
        return
    }
    var editingProfile by rememberSaveable { mutableStateOf(false) }
    if (editingProfile && chat != null) {
        ProfileEditScreen(chat) { editingProfile = false }
        return
    }
    var showingAbout by rememberSaveable { mutableStateOf(false) }
    if (showingAbout) {
        AboutScreen { showingAbout = false }
        return
    }
    val server = BuildConfig.DEFAULT_SERVER.substringAfter("://")
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { BackButton(onClose) }, title = { Text("Settings") })
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (linksNeedApproval) SettingsGroup("Links") {
                SettingRow(
                    AppIcons.Link, "Open chat links in this app",
                    "Allow $server links under Open by default",
                ) { openLinkSettings(context) }
            }
            SettingsGroup("Notifications") {
                val registers = Push.available || BuildConfig.LOCAL_DEV
                if (chat != null) {
                    SettingRow(AppIcons.Mention, "Notify me about", "Messages, mentions and threads") {
                        choosingNotifications = true
                    }
                    if (registers) HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (registers) {
                    SettingRow(
                        AppIcons.Notifications, "Android notification settings",
                        "Sounds, and whether this app may notify at all",
                    ) { Push.openSettings(context) }
                    HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    SettingRow(
                        rememberVectorPainter(Icons.Filled.Refresh), "Re-register notifications",
                        "Re-register with Firebase Cloud Messaging",
                        onClick = model::registerNotifications,
                    )
                }
            }
            if (username.isNotBlank()) SettingsGroup("Account") {
                ListItem(
                    headlineContent = { Text("Signed in as @$username") },
                    supportingContent = { Text(server) },
                    leadingContent = { Avatar(username, chat?.settings?.userId ?: username, 40.dp, picture = chat != null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = if (chat == null) Modifier
                    else Modifier.clickable(onClickLabel = "Edit profile") { editingProfile = true },
                )
            }
            SettingsGroup("About") {
                SettingRow(AppIcons.Info, "About KITCTF Chat", "Version $appVersion") { showingAbout = true }
            }
            // Apart from the rest and in the colour of a warning, since it ends the session.
            Button(
                onClick = model::signOut,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Icon(AppIcons.Logout, null, Modifier.size(20.dp))
                Text("Sign out", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** A heading over rows that sit together on one surface. */
@Composable
internal fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            Modifier.padding(start = 16.dp, top = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column { content() }
        }
    }
}

@Composable
internal fun SettingRow(icon: Painter, title: String, details: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(details) },
        leadingContent = {
            Box(
                Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
