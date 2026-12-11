package com.example.mattermost

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** A screen of the signed-in app: what Back can lead to, and what [ChatController.screen] says is showing. */
internal sealed interface ScreenSpec {
    val id: String

    data class Info(val info: ChannelInfo) : ScreenSpec { override val id get() = "info" }
    data class Conversation(val target: ChatTarget) : ScreenSpec { override val id get() = target.key }
    data object Inbox : ScreenSpec { override val id get() = "threads" }
    data class CatchUpCards(val state: CatchUp) : ScreenSpec { override val id get() = "catch-up" }
    data class Search(val state: MessageSearch) : ScreenSpec { override val id get() = "search" }
    data object Directory : ScreenSpec { override val id get() = "directory" }
}

/** The screen that shows when these are open, the one on top first. */
internal fun screenOf(
    info: ChannelInfo?,
    target: ChatTarget?,
    inbox: Boolean,
    catchUp: CatchUp?,
    search: MessageSearch?,
): ScreenSpec = when {
    info != null -> ScreenSpec.Info(info)
    // A new screen for each conversation, rather than the last one's parts reused.
    target != null -> ScreenSpec.Conversation(target)
    inbox -> ScreenSpec.Inbox
    catchUp != null -> ScreenSpec.CatchUpCards(catchUp)
    search != null -> ScreenSpec.Search(search)
    else -> ScreenSpec.Directory
}

/** True for a screen drawn only to be seen under another one while Back is dragged: it mustn't count as being read. */
internal val LocalPeeking = compositionLocalOf { false }

/**
 * The back gesture as it goes: the screen on top moves away from the edge it was swiped from as the system's progress
 * says, shrinking and fading until it is all but gone at the end; the screen that Back leads to shows behind it. Read
 * where things are drawn, so that dragging doesn't recompose either screen.
 */
internal class BackGesture {
    /** The screen under the one being dragged; null while no gesture is going, or when Back doesn't leave this screen. */
    var below by mutableStateOf<ScreenSpec?>(null)
        private set

    /** How far the gesture has come, 0 to 1: how much of the screen on top is gone. */
    var travel by mutableFloatStateOf(0f)
        private set
    private var edge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)

    private var started = false

    fun move(event: BackEventCompat, screenBelow: () -> ScreenSpec?) {
        if (!started) {
            started = true
            below = screenBelow()
        }
        edge = event.swipeEdge
        travel = event.progress.coerceIn(0f, 1f)
    }

    /** Lets the screen go, so that what's below takes its place. */
    suspend fun finish() {
        if (below == null) return
        // The rest of the way takes as long as it is far, within reason.
        animate(travel, 1f, animationSpec = tween((LEAVE_MS * (1f - travel)).toInt().coerceAtLeast(MIN_LEAVE_MS),
            easing = FastOutSlowInEasing)) { value, _ -> travel = value }
    }

    /** The gesture was called off: the screen comes back. */
    suspend fun cancel() = withContext(NonCancellable) {
        if (below != null) {
            animate(travel, 0f, animationSpec = tween(RETURN_MS, easing = FastOutSlowInEasing)) { value, _ -> travel = value }
        }
        reset()
    }

    fun reset() {
        below = null
        travel = 0f
        started = false
    }

    /** Moves the screen on top with the finger. */
    fun top(): Modifier = Modifier.graphicsLayer {
        if (below == null) return@graphicsLayer
        val t = travel
        val side = if (edge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        val scale = 1f - SHRINK * t
        scaleX = scale
        scaleY = scale
        translationX = side * size.width * SLIDE * t
        alpha = (1f - FADE * t).coerceIn(0f, 1f)
        // Rounded from the start, as the screen stops being the whole display.
        shape = RoundedCornerShape(CORNER.dp.toPx() * (t * 6f).coerceAtMost(1f))
        clip = true
    }

    /** Darkens the screen below until it is revealed. */
    fun beneath(): Modifier = Modifier.drawWithContent {
        drawContent()
        drawRect(Color.Black, alpha = SCRIM * (1f - travel))
    }

    private companion object {
        const val SHRINK = 0.2f
        const val SLIDE = 0.5f
        const val FADE = 0.95f
        const val CORNER = 28
        const val SCRIM = 0.3f
        const val LEAVE_MS = 260
        const val MIN_LEAVE_MS = 90
        const val RETURN_MS = 180
    }
}
