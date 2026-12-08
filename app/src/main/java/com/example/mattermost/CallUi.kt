package com.example.mattermost

import android.content.ClipboardManager
import android.content.ClipData
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/** What the screens can ask of the call, which includes asking the user for the microphone first. */
internal class CallActions(val start: (Channel) -> Unit, val toggleMute: () -> Unit)

internal val LocalCallActions = staticCompositionLocalOf { CallActions({}, {}) }

/**
 * Provides [LocalCallActions]: starting or joining a call in a conversation asks the user to confirm where that is
 * needed, leaves a call that is already going, and asks Android for the microphone, but goes on without it: the
 * user can listen to a call with no microphone.
 */
@Composable
internal fun ProvideCallActions(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf<Channel?>(null) }
    var switching by remember { mutableStateOf<Channel?>(null) }
    var joining by remember { mutableStateOf<Channel?>(null) }
    var unmuting by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val allowed = result[Manifest.permission.RECORD_AUDIO] == true || CallService.hasMicrophone(context)
        joining?.let { Calls.join(it, allowed) }
        joining = null
        if (unmuting) {
            unmuting = false
            if (allowed) {
                Calls.setMuted(false, true)
                // The service can use the microphone now that it may.
                CallService.start(context)
            } else Calls.notice = "Allow the microphone in the app’s settings to speak."
        }
    }
    fun ask() {
        permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
    }
    fun proceed(channel: Channel) {
        if (CallService.hasMicrophone(context)) Calls.join(channel, true) else {
            joining = channel
            ask()
        }
    }
    val actions = remember {
        CallActions(
            start = start@{ channel ->
                val active = Calls.active
                when {
                    active?.channelId == channel.id -> Calls.expanded = true
                    active != null -> switching = channel
                    !channel.isDirect && Calls.ongoing(channel.id) == null -> confirm = channel
                    else -> proceed(channel)
                }
            },
            toggleMute = {
                val call = Calls.active
                if (call != null) {
                    if (call.muted && !CallService.hasMicrophone(context)) {
                        unmuting = true
                        ask()
                    } else Calls.setMuted(!call.muted, CallService.hasMicrophone(context))
                }
            },
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalCallActions provides actions) { content() }
    confirm?.let { channel ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            icon = { Icon(AppIcons.Call, null) },
            title = { Text("Start a call?") },
            text = { Text("Everyone in ~${channel.name} will see that there is a call.") },
            confirmButton = { TextButton(onClick = { confirm = null; proceed(channel) }) { Text("Start call") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
    switching?.let { channel ->
        AlertDialog(
            onDismissRequest = { switching = null },
            icon = { Icon(AppIcons.CallEnd, null) },
            title = { Text("Leave the current call?") },
            text = { Text("You are in the call in ${Calls.active?.title.orEmpty()}. Leave it to join the one in ${if (channel.isDirect) channel.name else "~${channel.name}"}?") },
            confirmButton = {
                TextButton(onClick = {
                    switching = null
                    Calls.leave()
                    proceed(channel)
                }) { Text("Leave and join") }
            },
            dismissButton = { TextButton(onClick = { switching = null }) { Text("Stay") } },
        )
    }
}

/** How long a call has been going, as the clock the Calls apps show. */
@Composable
private fun elapsed(since: Long): String {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val seconds = ((now - since) / 1000).coerceAtLeast(0)
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun CallPhase.label(muted: Boolean): String? = when (this) {
    CallPhase.Joining -> "Joining…"
    CallPhase.Reconnecting -> "Reconnecting…"
    CallPhase.Connected -> null
}

private fun people(count: Int): String? = count.takeIf { it > 0 }?.let { if (it == 1) "1 person" else "$it people" }

/** Up to [max] of the people, as faces that overlap, each cut out of [ring] (the colour behind them). */
@Composable
private fun AvatarStack(userIds: List<String>, ring: Color, size: Dp = 24.dp, max: Int = 3) {
    val shown = userIds.distinct().take(max)
    if (shown.isEmpty()) return
    val step = size * 0.7f
    Box(Modifier.height(size).width(size + step * (shown.size - 1))) {
        shown.forEachIndexed { index, id ->
            Box(Modifier.offset(x = step * index).size(size).background(ring, CircleShape).padding(2.dp)) {
                Avatar(Calls.nameOf(id).ifBlank { "?" }, id, size - 4.dp)
            }
        }
    }
}

/** Makes the status bar's icons white while a screen under it is the call's green, and puts them back after. */
@Composable
private fun WhiteStatusIcons() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}

/**
 * The strip across the top of every screen while the user is in a call and the call screen is closed, or a call is
 * ringing: tap it to open the call, or to join.
 */
@Composable
internal fun CallBar(chat: ChatController) {
    val call = Calls.active
    val incoming = Calls.incoming
    if (call != null && !Calls.expanded) {
        val roster = Calls.ongoing(call.channelId)
        val since = roster?.startAt?.takeIf { it > 0 } ?: call.startedAt
        val colors = MaterialTheme.colorScheme
        WhiteStatusIcons()
        Surface(color = colors.callLive, contentColor = colors.onCallLive) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).heightIn(min = 48.dp)
                    .clickable(onClickLabel = "Open the call") { Calls.expanded = true }
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val dimmed = LocalContentColor.current.copy(alpha = 0.8f)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(call.title) }
                        val rest = listOfNotNull(
                            call.phase.label(call.muted),
                            roster?.userIds?.size?.takeIf { it > 1 }?.let { "$it people" },
                            elapsed(since),
                        )
                        withStyle(SpanStyle(color = dimmed)) { append(" · " + rest.joinToString(" · ")) }
                    },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val actions = LocalCallActions.current
                if (call.micAllowed || call.muted) IconButton(onClick = actions.toggleMute) {
                    // Muted is the state worth noticing, so it gets a white disc.
                    if (call.muted) Box(Modifier.size(32.dp).background(colors.onCallLive, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(AppIcons.MicOff, "Unmute", Modifier.size(18.dp), tint = colors.callLive)
                    } else Icon(AppIcons.Mic, "Mute")
                }
                IconButton(onClick = { Calls.leave() }) {
                    Box(Modifier.size(32.dp).background(colors.hangUp, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(AppIcons.CallEnd, "Leave the call", Modifier.size(18.dp), tint = Color.White)
                    }
                }
            }
        }
    } else if (incoming != null && call == null) {
        val title = chat.channelById(incoming.channelId)?.name.orEmpty()
        val actions = LocalCallActions.current
        val colors = MaterialTheme.colorScheme
        Surface(color = colors.callLiveContainer, contentColor = colors.onCallLiveContainer) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "$title is calling",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = { chat.channelById(incoming.channelId)?.let(actions.start) },
                    Modifier.height(36.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.callLive, contentColor = colors.onCallLive),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) { Text("Join") }
                IconButton(onClick = { Calls.dismiss(incoming.channelId) }) { Icon(AppIcons.Close, "Dismiss", Modifier.size(20.dp)) }
            }
        }
    }
}

/** Whether [CallBar] has something to show, which takes the space of the status bar. */
internal val callBarShowing: Boolean
    get() = (Calls.active != null && !Calls.expanded) || (Calls.incoming != null && Calls.active == null)

/** The call screen: who is in the call, and the buttons that go with it. It slides up over the chat. */
@Composable
internal fun CallScreen(chat: ChatController) {
    AnimatedVisibility(
        visible = Calls.active != null && Calls.expanded,
        enter = slideInVertically(tween(300, easing = LinearOutSlowInEasing)) { it } + fadeIn(tween(200)),
        exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
    ) {
        val call = Calls.active ?: return@AnimatedVisibility
        CallScreenBody(call)
    }
}

@Composable
private fun CallScreenBody(call: ActiveCall) {
    BackHandler { Calls.expanded = false }
    val roster = Calls.ongoing(call.channelId)
    val me = Calls.myId
    val people = roster?.participants.orEmpty()
    LaunchedEffect(people.map { it.userId }.toSet()) { Calls.know(people.map { it.userId }) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            Calls.forgetTimeLeft()
        }
    }
    val ordered = people.sortedWith(
        compareBy<CallParticipant>({ if (it.raisedHand > 0) 0 else 1 }, { if (it.raisedHand > 0) it.raisedHand else 0 })
            .thenBy { if (it.sessionId == call.sessionId) 0 else 1 }
            .thenBy { Calls.nameOf(it.userId).lowercase() },
    )
    var leaving by remember { mutableStateOf(false) }
    var routes by remember { mutableStateOf(false) }
    val since = roster?.startAt?.takeIf { it > 0 } ?: call.startedAt
    val mine = people.firstOrNull { it.sessionId == call.sessionId }
    val iAmHost = roster != null && roster.hostId == me && me.isNotEmpty()
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize().semantics { }, color = colors.surface) {
        Column(
            Modifier.fillMaxSize()
                // A wash of the call's green fades out from the top, so that the screen has a colour.
                .background(Brush.verticalGradient(0f to colors.callLiveContainer.copy(alpha = 0.55f), 0.4f to colors.surface, 1f to colors.surface))
                .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                IconButton(onClick = { Calls.expanded = false }, Modifier.align(Alignment.CenterStart)) { Icon(AppIcons.Collapse, "Back to the chat") }
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(call.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    val trouble = call.phase != CallPhase.Connected
                    Surface(
                        shape = CircleShape,
                        color = if (call.phase == CallPhase.Reconnecting) colors.errorContainer else colors.callLiveContainer,
                        contentColor = if (call.phase == CallPhase.Reconnecting) colors.onErrorContainer else colors.onCallLiveContainer,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // Tabular figures, so that the digits don't make the pill twitch every second.
                            Text(
                                call.phase.label(call.muted) ?: elapsed(since),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }
            }
            if (roster?.sharing?.isNotEmpty() == true) {
                val sharer = people.firstOrNull { it.sessionId == roster.sharing }
                Text(
                    "${sharer?.let { Calls.nameOf(it.userId) }.orEmpty().ifBlank { "Someone" }} is sharing their screen, which this app can’t show.",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (people.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    if (call.phase == CallPhase.Joining) "Joining…" else "Waiting for others to join.",
                    Modifier.padding(32.dp),
                    textAlign = TextAlign.Center,
                    color = colors.onSurfaceVariant,
                )
            } else if (ordered.size <= 4) {
                // Few people: big tiles in the middle of the screen, two to a row.
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    ordered.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (pair.size == 1) Spacer(Modifier.weight(0.5f))
                            pair.forEach { person ->
                                ParticipantTile(
                                    person, you = person.sessionId == call.sessionId, host = roster?.hostId == person.userId,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(0.5f))
                        }
                    }
                }
            } else LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(ordered, key = { it.sessionId }) { person ->
                    ParticipantRow(
                        person, you = person.sessionId == call.sessionId, host = roster?.hostId == person.userId,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            if (!call.micAllowed && call.muted) Text(
                "The microphone is off for this app, so you can listen but not speak.",
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val actions = LocalCallActions.current
                CallButton(
                    onClick = actions.toggleMute,
                    label = "Mute",
                    on = call.muted,
                ) {
                    AnimatedContent(
                        call.muted,
                        transitionSpec = { (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.7f)) togetherWith fadeOut(tween(100)) },
                        label = "microphone",
                    ) { muted -> Icon(if (muted) AppIcons.MicOff else AppIcons.Mic, null) }
                }
                Box {
                    val route = call.route
                    // With two outputs this is a speaker switch, as in a phone call. With more, it names
                    // the one in use and opens the list.
                    val switch = route != null && call.routes.size <= 2 && call.routes.any { it.kind == RouteKind.Speaker }
                    CallButton(
                        onClick = {
                            if (switch) call.routes.firstOrNull { it != route }?.let(Calls::route) else routes = true
                        },
                        label = if (switch) "Speaker" else route?.name ?: "Speaker",
                        on = if (switch) route?.kind == RouteKind.Speaker else null,
                    ) { Icon(if (switch || route == null || route.kind == RouteKind.Speaker) AppIcons.Speaker else AppIcons.Headset, null) }
                    val context = LocalContext.current
                    var wanted by remember { mutableStateOf<CallRoute?>(null) }
                    // Android lets an app use a Bluetooth headset only once the user has allowed it.
                    val bluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
                        wanted?.let { if (allowed) Calls.route(it) else Calls.notice = "Allow nearby devices in the app’s settings to use Bluetooth." }
                        wanted = null
                    }
                    DropdownMenu(expanded = routes, onDismissRequest = { routes = false }) {
                        call.routes.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.name + if (option == call.route) " ✓" else "") },
                                onClick = {
                                    routes = false
                                    val needs = option.kind == RouteKind.Bluetooth && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                                    if (needs) {
                                        wanted = option
                                        bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                    } else Calls.route(option)
                                },
                            )
                        }
                    }
                }
                CallButton(
                    onClick = { Calls.setHandRaised((mine?.raisedHand ?: 0L) == 0L) },
                    label = if ((mine?.raisedHand ?: 0L) > 0) "Lower hand" else "Raise hand",
                    tone = if ((mine?.raisedHand ?: 0L) > 0) CallTone.Warm else CallTone.Plain,
                ) { Icon(AppIcons.Hand, null) }
                CallButton(
                    onClick = { if (iAmHost && people.size > 1) leaving = true else Calls.leave() },
                    label = "Leave",
                    tone = CallTone.Danger,
                ) { Icon(AppIcons.CallEnd, null) }
            }
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        icon = { Icon(AppIcons.CallEnd, null) },
        title = { Text("Leave the call?") },
        text = { Text("You started this call. You can leave it running for the others, or end it for everyone.") },
        confirmButton = {
            TextButton(
                onClick = { leaving = false; Calls.endForEveryone() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("End for everyone") }
        },
        dismissButton = { TextButton(onClick = { leaving = false; Calls.leave() }) { Text("Just leave") } },
    )
}

/** What a call button says by its colour. */
private enum class CallTone { Plain, On, Warm, Danger }

@Composable
private fun CallButton(
    onClick: () -> Unit,
    label: String,
    tone: CallTone = CallTone.Plain,
    /** For a switch, whether it is on. Its label stays the same either way. */
    on: Boolean? = null,
    icon: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val colors = when (if (on == true) CallTone.On else tone) {
            CallTone.Danger -> IconButtonDefaults.filledIconButtonColors(containerColor = scheme.hangUp, contentColor = Color.White)
            // A switch that is on stands out: the accent's pink, and on the dark scheme a light disc, since its red is Leave's.
            CallTone.On -> if (isSystemInDarkTheme()) IconButtonDefaults.filledIconButtonColors(containerColor = scheme.inverseSurface, contentColor = scheme.inverseOnSurface)
            else IconButtonDefaults.filledIconButtonColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)
            CallTone.Warm -> IconButtonDefaults.filledIconButtonColors(containerColor = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer)
            CallTone.Plain -> IconButtonDefaults.filledIconButtonColors(containerColor = scheme.surfaceContainerHighest, contentColor = scheme.onSurface)
        }
        // Leave is wider, so that it can't be taken for one of the others.
        FilledIconButton(
            onClick = onClick,
            Modifier.size(width = if (tone == CallTone.Danger) 88.dp else 64.dp, height = 64.dp).semantics {
                contentDescription = label
                if (on != null) toggleableState = ToggleableState(on)
            },
            shape = RoundedCornerShape(50),
            colors = colors,
        ) { icon() }
        Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

/** An avatar that glows green while its person talks: a ring that fades in, and a halo that spreads out. */
@Composable
private fun SpeakingAvatar(name: String, userId: String, speaking: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.callAccent
    val ring by animateColorAsState(if (speaking) accent else Color.Transparent, tween(150), label = "speaking ring")
    Box(modifier.size(size + 12.dp), contentAlignment = Alignment.Center) {
        if (speaking) {
            val spread by rememberInfiniteTransition(label = "halo").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1200, easing = LinearOutSlowInEasing)),
                label = "halo spread",
            )
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = 1f + 0.22f * spread
                    scaleY = 1f + 0.22f * spread
                    alpha = 0.35f * (1f - spread)
                }.background(accent, CircleShape),
            )
        }
        Box(Modifier.fillMaxSize().border(3.dp, ring, CircleShape).padding(6.dp)) { Avatar(name, userId, size) }
    }
}

/** A small pill under a person's name. */
@Composable
private fun Chip(container: Color, content: Color, text: String? = null, icon: Painter? = null, description: String? = null) {
    Surface(shape = CircleShape, color = container, contentColor = content) {
        Row(
            Modifier.height(24.dp).padding(horizontal = if (text != null) 10.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Icon(icon, description, Modifier.size(14.dp))
            if (text != null) Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** A person in a call with few people in it: a tile with a large face. */
@Composable
private fun ParticipantTile(person: CallParticipant, you: Boolean, host: Boolean, modifier: Modifier = Modifier) {
    val name = Calls.nameOf(person.userId).ifBlank { "…" }
    val speaking = person.voice && person.unmuted
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.semantics(mergeDescendants = true) { if (speaking) contentDescription = "$name, speaking" },
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.bubble,
        border = BorderStroke(1.dp, if (speaking) colors.callAccent else colors.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SpeakingAvatar(name, person.userId, speaking, 88.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                if (you) "$name (you)" else name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (speaking) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            // Always as tall as a chip, so that a tile doesn't jump when someone mutes.
            Row(Modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (host) Chip(colors.secondaryContainer, colors.onSecondaryContainer, text = "Host")
                if (person.raisedHand > 0) Chip(colors.tertiaryContainer, colors.onTertiaryContainer, icon = AppIcons.Hand, description = "Hand raised")
                if (!person.unmuted) Chip(colors.surfaceVariant, colors.onSurfaceVariant, icon = AppIcons.MicOff, description = "Muted")
                person.reaction?.let { Text(it.emoji, style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}

/** A person in a call with many people in it: a row, so that the list can go on. */
@Composable
private fun ParticipantRow(person: CallParticipant, you: Boolean, host: Boolean, modifier: Modifier = Modifier) {
    val name = Calls.nameOf(person.userId).ifBlank { "…" }
    val speaking = person.voice && person.unmuted
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SpeakingAvatar(name, person.userId, speaking, 44.dp)
        Column(Modifier.weight(1f)) {
            Text(
                if (you) "$name (you)" else name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (speaking) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (host) Text("Host", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        person.reaction?.let { Text(it.emoji, style = MaterialTheme.typography.titleLarge) }
        if (person.raisedHand > 0) Icon(AppIcons.Hand, "Hand raised", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.tertiary)
        if (!person.unmuted) Icon(AppIcons.MicOff, "Muted", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
    }
}

/** The line in a conversation that tells that a call is running in it, with the way to join. */
@Composable
internal fun CallStrip(channel: Channel) {
    val call = Calls.ongoing(channel.id) ?: return
    // The bar above says so, and has the buttons, while the user is in the call.
    if (Calls.active?.channelId == channel.id) return
    val actions = LocalCallActions.current
    LaunchedEffect(call.userIds) { Calls.know(call.userIds) }
    val since = call.startAt.takeIf { it > 0 } ?: System.currentTimeMillis()
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.callLiveContainer, contentColor = colors.onCallLiveContainer) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Join the call") { actions.start(channel) }
                .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AvatarStack(call.userIds, colors.callLiveContainer)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Call") }
                    append(" · " + listOfNotNull(people(call.userIds.distinct().size), elapsed(since)).joinToString(" · "))
                },
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Button(
                onClick = { actions.start(channel) },
                Modifier.height(36.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.callLive, contentColor = colors.onCallLive),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) { Text("Join") }
        }
    }
}

/**
 * The post that announces a call: a green card with the way to join while it runs, and a quiet line with how long it
 * lasted after.
 */
@Composable
internal fun CallPostCard(post: Post, call: CallPost, channel: Channel) {
    val running = call.endAt == 0L
    val actions = LocalCallActions.current
    val live = Calls.ongoing(channel.id)
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(call.participants) { Calls.know(call.participants) }
    if (!running) {
        // Nine of these in a row were nine bubbles; a line each is quieter.
        val names = call.participants.map { Calls.nameOf(it) }.filter { it.isNotBlank() }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.CallEnd, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(
                listOfNotNull(
                    "Call ended",
                    callLength(call.endAt - call.startAt),
                    names.takeIf { it.isNotEmpty() }?.let { n -> n.take(3).joinToString(", ") + if (n.size > 3) " +${n.size - 3}" else "" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(shape = MaterialTheme.shapes.large, color = colors.callLiveContainer, contentColor = colors.onCallLiveContainer) {
            Row(
                Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AvatarStack(live?.userIds.orEmpty(), colors.callLiveContainer, size = 32.dp)
                Column(Modifier.weight(1f, fill = false)) {
                    Text("${post.author} started a call", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            listOfNotNull(people(live?.userIds?.distinct()?.size ?: 0), "Running").take(1).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onCallLiveContainer.copy(alpha = 0.8f),
                        )
                    }
                }
                if (live != null) Button(
                    onClick = { actions.start(channel) },
                    Modifier.height(36.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.callLive, contentColor = colors.onCallLive),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                ) { Text(if (Calls.active?.channelId == channel.id) "Open" else "Join") }
            }
        }
    }
}

/** Says that a call's audio didn't connect, with the details to pass on to someone who can tell why. */
@Composable
internal fun CallFailureDialog(failure: CallFailure, close: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Call failed") },
        text = { Text(failure.message) },
        confirmButton = {
            TextButton(onClick = {
                val report = "KITCTF Chat ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}\n${failure.details}"
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Call details", report))
                close()
            }) { Text("Copy details") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } },
    )
}

private fun callLength(millis: Long): String? {
    if (millis <= 0) return null
    val minutes = millis / 60_000
    return when {
        minutes < 1 -> "Less than a minute"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}
