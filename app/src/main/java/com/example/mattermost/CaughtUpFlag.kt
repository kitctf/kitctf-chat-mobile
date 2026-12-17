package com.example.mattermost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** How long the scene takes to play, once it has started. */
private const val PLAY_MILLIS = 2_300

/** The wait before it starts, which lets the screen it replaced finish leaving. */
private const val PLAY_DELAY_MILLIS = 150L

/**
 * What Catch up ends on: a flag captured. A mound pops up, a flag pole shoots out of it, and a flag like the
 * KITCTF logo's unfurls and flutters while confetti bursts, and then what is left to say. Drawn, not an image, and
 * only the drawing is redone for each frame.
 */
@Composable
internal fun CaughtUp(title: String, body: String, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(PLAY_DELAY_MILLIS)
        progress.animateTo(1f, tween(PLAY_MILLIS, easing = LinearEasing))
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Flag({ progress.value }, Modifier.size(240.dp))
        // The words come in as the flag finishes unfurling.
        val words = Modifier.graphicsLayer {
            val shown = easeOut(stage(progress.value, 0.6f, 0.9f))
            alpha = shown
            translationY = (1f - shown) * 12.dp.toPx()
        }
        Text(title, words, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body.isNotEmpty()) Text(body, words, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
}

private val red = Color(0xFFC62828)
private val ink = Color(0xFF2B2B2B)
private val cloth = Color(0xFFFFFFFF)
private val confetti = listOf(Color(0xFFC62828), Color(0xFF2E7D5B), Color(0xFFFFB300), Color(0xFF42A5F5), Color(0xFFEC407A))

// All of it laid out on a unit square, whatever the size.
private const val GROUND = 0.9f
private const val POLE_X = 0.36f
private const val POLE_TOP = 0.1f
private const val FLAG_W = 0.46f
private const val FLAG_H = 0.27f

@Composable
private fun Flag(progress: () -> Float, modifier: Modifier) {
    val grass = MaterialTheme.colorScheme.caughtUp
    val pole = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        scale(size.minDimension, size.minDimension, pivot = Offset.Zero) {
            drawScene(progress(), grass, pole)
        }
    }
}

private fun DrawScope.drawScene(p: Float, grass: Color, pole: Color) {
    drawMound(p, grass)

    // The pole shoots up out of the mound, a little past where it stops, and the whole flag then wobbles to rest.
    val rise = easeBack(stage(p, 0.14f, 0.5f))
    if (rise <= 0f) return
    val wobbleTime = stage(p, 0.5f, 1f)
    val wobble = 7f * exp(-4f * wobbleTime) * sin(wobbleTime * 3f * 2f * PI.toFloat())
    rotate(wobble, Offset(POLE_X, GROUND)) {
        val top = GROUND - (GROUND - POLE_TOP) * rise
        drawPole(top, pole)
        drawBanner(p, top)
    }
    drawConfetti(p)
}

/** A grassy mound which pops up, squashing and stretching. */
private fun DrawScope.drawMound(p: Float, grass: Color) {
    val pop = easeBack(stage(p, 0f, 0.2f))
    if (pop <= 0f) return
    scale(1f, pop, Offset(0.5f, GROUND)) {
        val mound = Path().apply {
            moveTo(0.06f, GROUND)
            cubicTo(0.16f, 0.74f, 0.84f, 0.74f, 0.94f, GROUND)
            close()
        }
        drawPath(mound, grass)
        val tuft = grass.darker()
        for (x in listOf(0.24f, 0.5f, 0.74f)) {
            drawLine(tuft, Offset(x, 0.86f), Offset(x - 0.012f, 0.83f), 0.007f, StrokeCap.Round)
            drawLine(tuft, Offset(x, 0.86f), Offset(x + 0.012f, 0.835f), 0.007f, StrokeCap.Round)
        }
    }
}

/** The pole, striped like the logo's letters, with a ball on top. */
private fun DrawScope.drawPole(top: Float, color: Color) {
    val stripe = 0.045f
    var y = GROUND
    var dark = true
    while (y > top) {
        val to = maxOf(top, y - stripe)
        drawLine(
            if (dark) color else color.copy(alpha = 0.35f),
            Offset(POLE_X, y), Offset(POLE_X, to), strokeWidth = 0.022f,
        )
        y = to
        dark = !dark
    }
    drawCircle(color, 0.022f, Offset(POLE_X, top))
}

/** The flag at the top of the pole, unfurling to the right and rippling as it settles. */
private fun DrawScope.drawBanner(p: Float, top: Float) {
    val open = easeOut(stage(p, 0.4f, 0.72f))
    if (open <= 0f) return
    val x0 = POLE_X + 0.014f
    val y0 = top + 0.02f
    val width = FLAG_W * open
    // Whipping about as it unfurls, settling to a slight ripple.
    val settle = stage(p, 0.7f, 1f)
    val amplitude = 0.008f + 0.03f * (1f - settle)
    val phase = p * 26f
    fun ripple(along: Float) = amplitude * along * sin(along * 7f * open - phase)
    fun at(along: Float, down: Float) = Offset(x0 + width * along, y0 + FLAG_H * down + ripple(along))
    val steps = 10

    val outline = Path().apply {
        moveTo(at(0f, 0f).x, at(0f, 0f).y)
        for (s in 1..steps) at(s / steps.toFloat(), 0f).let { lineTo(it.x, it.y) }
        // Swallow-tailed.
        at(0.9f, 0.5f).let { lineTo(it.x, it.y) }
        at(1f, 1f).let { lineTo(it.x, it.y) }
        for (s in steps downTo 0) at(s / steps.toFloat(), 1f).let { lineTo(it.x, it.y) }
        close()
    }
    drawPath(outline, cloth)
    // The red band along the pole, slanted, as in the logo.
    val band = Path().apply {
        moveTo(at(0f, 0f).x, at(0f, 0f).y)
        for (s in 1..3) at(0.3f * s / 3f, 0f).let { lineTo(it.x, it.y) }
        for (s in 3 downTo 0) at(0.12f * s / 3f, 1f).let { lineTo(it.x, it.y) }
        close()
    }
    drawPath(band, red)
    drawPath(outline, red, style = Stroke(0.01f, join = StrokeJoin.Round))

    // C, T and F in strokes, so that they follow the cloth, once it has unfurled.
    val letters = stage(p, 0.62f, 0.76f)
    if (letters <= 0f) return
    val h = 0.09f
    val w = 0.06f
    val gap = 0.026f
    val start = 0.37f
    fun letter(index: Int): Float = start + index * (w + gap) / FLAG_W
    fun lift(along: Float, down: Float, across: Float = 0f) = Offset(
        x0 + FLAG_W * (along + across / FLAG_W),
        y0 + FLAG_H * 0.5f - h / 2f + h * down + ripple(along),
    )
    val tint = ink.copy(alpha = letters)
    // C
    val c = letter(0)
    val arc = Path().apply {
        val centre = lift(c, 0.5f, w / 2f)
        for (s in 0..14) {
            val angle = (45f + 270f * s / 14f) * PI.toFloat() / 180f
            val point = Offset(centre.x + cos(angle) * w / 2f * 1.1f, centre.y - sin(angle) * h / 2f)
            if (s == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
        }
    }
    drawPath(arc, tint, style = Stroke(0.017f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    // T
    val t = letter(1)
    drawLine(tint, lift(t, 0f), lift(t, 0f, w), 0.017f, StrokeCap.Round)
    drawLine(tint, lift(t, 0f, w / 2f), lift(t, 1f, w / 2f), 0.017f, StrokeCap.Round)
    // F
    val f = letter(2)
    drawLine(tint, lift(f, 0f), lift(f, 1f), 0.017f, StrokeCap.Round)
    drawLine(tint, lift(f, 0f), lift(f, 0f, w), 0.017f, StrokeCap.Round)
    drawLine(tint, lift(f, 0.5f), lift(f, 0.5f, w * 0.8f), 0.017f, StrokeCap.Round)
}

/** Bits of confetti, thrown up from the flag as it is raised and falling back, gone by the end. */
private fun DrawScope.drawConfetti(p: Float) {
    val time = stage(p, 0.6f, 1f)
    if (time <= 0f || time >= 1f) return
    val origin = Offset(POLE_X + FLAG_W * 0.55f, POLE_TOP + 0.1f)
    for (k in 0 until 28) {
        // The same throw every time, spread about the straight up.
        val spread = ((k * 0.37f) % 1f - 0.5f) * 2.6f
        val angle = -PI.toFloat() / 2f + spread
        val speed = 0.7f + 0.5f * ((k * 0.61f) % 1f)
        val gravity = 1.5f
        val x = origin.x + cos(angle) * speed * time * 0.7f
        val y = origin.y + sin(angle) * speed * time * 0.7f + 0.5f * gravity * time * time * 0.7f
        val fade = 1f - stage(time, 0.7f, 1f)
        val size = 0.018f + 0.014f * ((k * 0.29f) % 1f)
        rotate((k * 47f + time * 540f * (if (k % 2 == 0) 1f else -1f)), Offset(x, y)) {
            drawRect(
                confetti[k % confetti.size].copy(alpha = fade),
                Offset(x - size, y - size / 2f), Size(size * 2f, size),
            )
        }
    }
}

private fun Color.darker(): Color = Color(red * 0.78f, green * 0.78f, blue * 0.78f, alpha)

/** How far along [value] is between [from] and [to], from 0 to 1. */
private fun stage(value: Float, from: Float, to: Float): Float = ((value - from) / (to - from)).coerceIn(0f, 1f)

private fun easeOut(t: Float): Float = 1f - (1f - t).pow(3)

/** Overshoots a little before settling, which gives a pop. */
private fun easeBack(t: Float): Float {
    if (t <= 0f) return 0f
    val c1 = 1.70158f
    val c3 = c1 + 1f
    return 1f + c3 * (t - 1f).pow(3) + c1 * (t - 1f).pow(2)
}
