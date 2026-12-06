package com.example.mattermost

import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun MattermostApp(model: AppViewModel) {
    // Compose listens for the system bars only while something reads them, and stops when nothing does. Leaving
    // the media viewer, which hides the bars, removes its readers just as the bars come back; the listener missed
    // the end of that animation and from then on ignored the bars, laying every screen out under them. Reading
    // them here keeps it listening for as long as the app runs.
    WindowInsets.systemBars
    KitctfTheme {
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
        AppLogo()
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Text("Connect to your Mattermost server.", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Button(onClick = submit, modifier = Modifier.fillMaxWidth().height(48.dp), enabled = enabled) {
            Text(if (state.busy) "Checking server…" else "Connect")
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun SignInScreen(state: Screen.SignIn, onSignIn: () -> Unit, onChangeServer: () -> Unit) {
    WelcomeLayout {
        AppLogo()
        Text(state.server.name, style = MaterialTheme.typography.headlineMedium)
        Text(state.server.address.host, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.error?.let { ErrorMessage(it) }
        Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp)) {
            Text("Continue with KITCTF SSO")
        }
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
    }
}

/** The launcher icon, drawn from its adaptive layers, which Compose can't load as one drawable. */
@Composable
private fun AppLogo() {
    // The layers are 108dp with the icon in the middle 72dp, so draw them at 1.5 times the shown size.
    Box(Modifier.padding(bottom = 12.dp).size(88.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
        Image(painterResource(R.mipmap.ic_launcher_adaptive_back), null, Modifier.requiredSize(132.dp))
        Image(painterResource(R.mipmap.ic_launcher_adaptive_fore), null, Modifier.requiredSize(132.dp))
    }
}
