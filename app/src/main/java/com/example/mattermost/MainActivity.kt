package com.example.mattermost

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var model: AppViewModel

    // Whether notifications are allowed changes what the server is told about this device.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.syncPush() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = ViewModelProvider(this)[AppViewModel::class.java]
        if (savedInstanceState == null) model.receiveIntent(intent)
        setContent { MattermostApp(model) }
        askForNotifications()
    }

    override fun onStart() {
        super.onStart()
        Foreground.visible = true
        model.syncPush()
    }

    override fun onStop() {
        Foreground.visible = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.receiveIntent(intent)
    }

    /** Asks once for the permission to show notifications, when the user is signed in and has seen the app. */
    private fun askForNotifications() {
        if (!Push.available && !BuildConfig.LOCAL_DEV) return
        val store = PushStore(this)
        if (store.askedPermission || !Push.needsPermission(this)) return
        lifecycleScope.launch {
            snapshotFlow { model.screen is Screen.Channels }.first { it }
            store.askedPermission = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
