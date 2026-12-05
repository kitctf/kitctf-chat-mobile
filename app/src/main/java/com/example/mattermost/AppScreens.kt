package com.example.mattermost

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
            is Screen.Channels -> SignedInScreen(screen, model)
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
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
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

@Composable
internal fun ErrorMessage(message: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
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
