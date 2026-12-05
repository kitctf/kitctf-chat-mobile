package com.example.mattermost

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val light = lightColorScheme(primary = Color(0xFF4355A9), primaryContainer = Color(0xFFDEE1FF))
private val dark = darkColorScheme(primary = Color(0xFFBAC3FF), primaryContainer = Color(0xFF32448D))

@Composable
internal fun MattermostApp(model: AppViewModel) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light) {
        when (val screen = model.screen) {
            is Screen.Connecting -> ConnectScreen(screen, model::editAddress, model::connect)
            is Screen.SignIn -> SignInScreen(screen, model::signIn, model::changeServer)
            is Screen.Browser -> SsoScreen(screen, model::finishSignIn, model::closeBrowser)
            is Screen.Progress -> WelcomeLayout {
                CircularProgressIndicator()
                Text(screen.label)
            }
            is Screen.Channels -> ChannelScreen(screen, model::selectTeam, model::refresh, model::signOut)
        }
    }
}

@Composable
private fun ConnectScreen(state: Screen.Connecting, onEdit: (String) -> Unit, onConnect: () -> Unit) {
    val focus = LocalFocusManager.current
    val enabled = state.address.isNotBlank() && !state.busy
    val submit = {
        focus.clearFocus()
        onConnect()
    }
    WelcomeLayout {
        Text("Mattermost Native", style = MaterialTheme.typography.headlineLarge)
        Text("Connect to your Mattermost server.")
        OutlinedTextField(
            value = state.address,
            onValueChange = onEdit,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Server address") },
            singleLine = true,
            enabled = !state.busy,
            isError = state.error != null,
            supportingText = state.error?.let { error -> { Text(error) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (enabled) submit() }),
        )
        Button(onClick = submit, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
            Text(if (state.busy) "Checking server…" else "Connect")
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun SignInScreen(state: Screen.SignIn, onSignIn: () -> Unit, onChangeServer: () -> Unit) {
    WelcomeLayout {
        Text(state.server.name, style = MaterialTheme.typography.headlineLarge)
        Text(state.server.address.host, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.error?.let { ErrorMessage(it) }
        Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) { Text("Continue with KITCTF SSO") }
        TextButton(onClick = onChangeServer) { Text("Change server") }
    }
}

@Composable
private fun WelcomeLayout(content: @Composable ColumnScope.() -> Unit) {
    Scaffold { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.Start,
                content = content,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelScreen(
    state: Screen.Channels,
    onTeam: (Team) -> Unit,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var teamOpen by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text("Channels", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.username.isNotBlank()) {
                        Text(
                            "@${state.username}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            actions = {
                Box {
                    TextButton(onClick = { menuOpen = true }, enabled = !state.busy) { Text("Options") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Refresh") }, onClick = {
                            menuOpen = false
                            onRefresh()
                        })
                        DropdownMenuItem(text = { Text("Sign out") }, onClick = {
                            menuOpen = false
                            onSignOut()
                        })
                    }
                }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            state.team?.let { selected ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.teams.size > 1) {
                        Box {
                            TextButton(onClick = { teamOpen = true }, enabled = !state.busy) {
                                Text("${selected.name}  ▾")
                            }
                            DropdownMenu(expanded = teamOpen, onDismissRequest = { teamOpen = false }) {
                                state.teams.forEach { team ->
                                    DropdownMenuItem(text = { Text(team.name) }, onClick = {
                                        teamOpen = false
                                        onTeam(team)
                                    })
                                }
                            }
                        }
                    } else {
                        Text(selected.name, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let {
                ErrorMessage(
                    message = it,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    retry = onRefresh,
                )
            }
            if (!state.busy && state.error == null && state.channels.isEmpty()) {
                Column(
                    Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(if (state.team == null) "No teams yet" else "No joined channels",
                        style = MaterialTheme.typography.titleMedium)
                    Text("Channel access comes from your KITCTF groups.")
                }
            }
            LazyColumn {
                items(state.channels, key = { it.id }) { channel ->
                    ListItem(
                        headlineContent = { Text(channel.name) },
                        supportingContent = if (channel.isPrivate) ({ Text("Private channel") }) else null,
                        leadingContent = {
                            Box(
                                modifier = Modifier.size(36.dp).background(
                                    MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp),
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("#", color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        },
                    )
                    HorizontalDivider(Modifier.padding(start = 68.dp))
                }
            }
        }
    }
}

@Composable
private fun ErrorMessage(message: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(message)
            if (retry != null) TextButton(onClick = retry) { Text("Retry") }
        }
    }
}
