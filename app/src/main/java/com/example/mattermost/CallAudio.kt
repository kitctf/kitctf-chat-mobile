package com.example.mattermost

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager

/** Where a call's sound goes. */
internal enum class RouteKind(val label: String) {
    Earpiece("Phone"),
    Speaker("Speaker"),
    Headset("Headset"),
    Bluetooth("Bluetooth"),
}

internal data class CallRoute(val kind: RouteKind, val name: String, val deviceId: Int = -1)

/**
 * Puts the phone in call mode while a call lasts and chooses where its sound goes. From Android 12 on, that is any of
 * the devices the system offers for calls; before it, the phone's speaker or earpiece, with a wired headset taking
 * over when it is plugged in.
 */
internal class CallAudio(context: Context, private val changed: (List<CallRoute>, CallRoute) -> Unit) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private var previousMode = AudioManager.MODE_NORMAL
    private var previousSpeaker = false
    private var focus: AudioFocusRequest? = null
    private var running = false
    // At the ear the screen goes dark, so that a cheek can't press anything.
    private val proximity = context.getSystemService(PowerManager::class.java)
        .takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
        ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "chat:call")
        ?.apply { setReferenceCounted(false) }
    private val executor = context.mainExecutor
    private var deviceListener: Any? = null
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = publish()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = publish()
    }

    fun start() {
        if (running) return
        running = true
        previousMode = manager.mode
        previousSpeaker = manager.isSpeakerphoneOn
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            ).setOnAudioFocusChangeListener { }.build()
        focus = request
        manager.requestAudioFocus(request)
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        manager.registerAudioDeviceCallback(devices, null)
        // The system takes a moment to move the sound, and can move it by itself.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnCommunicationDeviceChangedListener { publish() }
            manager.addOnCommunicationDeviceChangedListener(executor, listener)
            deviceListener = listener
        }
        // A headset when there is one, else the speaker: nobody holds a phone to their ear on a chat app's call.
        val routes = routes()
        select((routes.firstOrNull { it.kind == RouteKind.Headset } ?: routes.firstOrNull { it.kind == RouteKind.Bluetooth }
            ?: routes.first { it.kind == RouteKind.Speaker }))
    }

    fun stop() {
        if (!running) return
        running = false
        manager.unregisterAudioDeviceCallback(devices)
        atEar(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (deviceListener as? AudioManager.OnCommunicationDeviceChangedListener)?.let(manager::removeOnCommunicationDeviceChangedListener)
            deviceListener = null
            manager.clearCommunicationDevice()
        } else manager.isSpeakerphoneOn = previousSpeaker
        manager.mode = previousMode
        focus?.let { manager.abandonAudioFocusRequest(it) }
        focus = null
    }

    fun select(route: CallRoute) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val device = manager.availableCommunicationDevices.firstOrNull { it.id == route.deviceId }
            if (device != null) runCatching { manager.setCommunicationDevice(device) }
        } else {
            manager.isSpeakerphoneOn = route.kind == RouteKind.Speaker
        }
        publish()
    }

    fun routes(): List<CallRoute> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val routes = manager.availableCommunicationDevices.mapNotNull { device ->
                val kind = when (device.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> RouteKind.Earpiece
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> RouteKind.Speaker
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> RouteKind.Headset
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_HEARING_AID -> RouteKind.Bluetooth
                    else -> null
                }
                kind?.let { CallRoute(it, device.productName?.toString()?.takeIf { name -> name.isNotBlank() && it != RouteKind.Speaker && it != RouteKind.Earpiece } ?: it.label, device.id) }
            }
            if (routes.isNotEmpty()) return routes.sortedBy { it.kind.ordinal }
        }
        val wired = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        }
        return buildList {
            add(CallRoute(RouteKind.Earpiece, RouteKind.Earpiece.label))
            add(CallRoute(RouteKind.Speaker, RouteKind.Speaker.label))
            if (wired) add(CallRoute(RouteKind.Headset, RouteKind.Headset.label))
        }
    }

    private fun current(routes: List<CallRoute>): CallRoute {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.communicationDevice?.let { device -> routes.firstOrNull { it.deviceId == device.id }?.let { return it } }
        }
        // Wired headsets take over by themselves while the speaker is off.
        val headset = routes.firstOrNull { it.kind == RouteKind.Headset }
        return when {
            manager.isSpeakerphoneOn -> routes.first { it.kind == RouteKind.Speaker }
            headset != null -> headset
            else -> routes.firstOrNull { it.kind == RouteKind.Earpiece } ?: routes.first()
        }
    }

    private fun publish() {
        if (!running) return
        val routes = routes()
        val current = current(routes)
        atEar(current.kind == RouteKind.Earpiece)
        changed(routes, current)
    }

    /** Lets the proximity sensor switch the screen off while the call plays through the earpiece. */
    @SuppressLint("WakelockTimeout") // Held as long as the call is at the earpiece, and released with it.
    private fun atEar(listening: Boolean) {
        val lock = proximity ?: return
        if (listening) lock.acquire()
        else if (lock.isHeld) lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }
}
