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
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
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
 * What Catch up ends on: a flag captured. A mound pops up, the flag from the KITCTF logo is pulled up out of it,
 * unfurls and flutters while confetti bursts, and then what is left to say. Drawn, not an image, and only the
 * drawing is redone for each frame.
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
        Flag({ progress.value }, Modifier.size(260.dp))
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

private val red = Color(0xFFBD1421)
private val confetti = listOf(Color(0xFFC62828), Color(0xFF2E7D5B), Color(0xFFFFB300), Color(0xFF42A5F5), Color(0xFFEC407A))

// The scene is laid out on a unit square, whatever the size. The logo is drawn in its own coordinates and scaled to
// stand behind the mound.
private const val GROUND = 0.9f
private const val BASE_Y = 0.78f
private const val LOGO_SCALE = 0.0047f
private val ink = Color.Black

@Composable
private fun Flag(progress: () -> Float, modifier: Modifier) {
    val grass = MaterialTheme.colorScheme.caughtUp
    val kit = MaterialTheme.colorScheme.onSurface
    val logo = remember { LogoFlag() }
    Canvas(modifier) {
        scale(size.minDimension, size.minDimension, pivot = Offset.Zero) {
            drawScene(progress(), grass, kit, logo)
        }
    }
}

private fun DrawScope.drawScene(p: Float, grass: Color, kit: Color, logo: LogoFlag) {
    // The logo comes up from behind the mound a piece at a time, a little past where it stops, K, I, T and then
    // the flag, which unfurls. The whole of it then wobbles to rest.
    val wobbleTime = stage(p, 0.5f, 1f)
    val wobble = 4f * exp(-4f * wobbleTime) * sin(wobbleTime * 3f * 2f * PI.toFloat())
    clipRect(0f, 0f, 1f, GROUND) {
        rotate(wobble, Offset(0.5f, BASE_Y)) {
            withTransform({
                translate(0.5f - LogoFlag.CENTRE_X * LOGO_SCALE, BASE_Y - LogoFlag.BOTTOM * LOGO_SCALE)
                scale(LOGO_SCALE, LOGO_SCALE, Offset.Zero)
            }) {
                fun lift(start: Float) = (1f - easeBack(stage(p, start, start + 0.26f))) * (LogoFlag.HEIGHT + 30f)
                logo.kit.forEachIndexed { i, letter ->
                    withTransform({ translate(0f, lift(0.1f + 0.06f * i)) }) { drawPath(letter, kit) }
                }
                withTransform({ translate(0f, lift(0.28f)) }) { drawLogoFlag(p, logo) }
            }
        }
    }
    drawMound(p, grass)
    drawConfetti(p)
}

/** A grassy mound which pops up, squashing and stretching. */
private fun DrawScope.drawMound(p: Float, grass: Color) {
    val pop = easeBack(stage(p, 0f, 0.2f))
    if (pop <= 0f) return
    scale(1f, pop, Offset(0.5f, GROUND)) {
        val mound = Path().apply {
            moveTo(0f, GROUND)
            cubicTo(0.1f, 0.72f, 0.9f, 0.72f, 1f, GROUND)
            close()
        }
        drawPath(mound, grass)
        val tuft = grass.darker()
        for (x in listOf(0.16f, 0.84f)) {
            drawLine(tuft, Offset(x, 0.87f), Offset(x - 0.012f, 0.84f), 0.007f, StrokeCap.Round)
            drawLine(tuft, Offset(x, 0.87f), Offset(x + 0.012f, 0.845f), 0.007f, StrokeCap.Round)
        }
    }
}

/** How many strips the cloth is cut into to make it wave. */
private const val STRIPS = 16

/**
 * The logo's flag, in the logo's coordinates. The cloth is revealed from the wedge to the right, and while it
 * is, it whips about and settles. Whipping is done by shearing strips of it, each joined to the next, and when it
 * has settled it is drawn in one piece, exactly as in the logo.
 */
private fun DrawScope.drawLogoFlag(p: Float, logo: LogoFlag) {
    val open = easeOut(stage(p, 0.5f, 0.78f))
    val amplitude = 6f * (1f - stage(p, 0.72f, 1f))
    val letters = ink.copy(alpha = stage(p, 0.66f, 0.8f))

    fun layers() {
        drawPath(logo.cloth, Color(0xFFFEFEFE))
        drawPath(logo.red, red)
        if (letters.alpha > 0f) for (letter in logo.letters) drawPath(letter, letters)
    }
    if (open >= 1f && amplitude < 0.05f) {
        layers()
        return
    }

    // The wedge below the cloth does not move.
    clipRect(0f, LogoFlag.WEDGE_Y - 1f, 300f, 300f) { layers() }

    val left = 73f
    // The cloth is uncovered by a line leaning like the wedge's edge, which it starts out along, so that the
    // wedge on its own has a clean edge.
    val shift = (LogoFlag.CLOTH_RIGHT - LogoFlag.CLOTH_LEFT + 30f) * open
    fun edge(y: Float) = LogoFlag.CLOTH_LEFT + LogoFlag.EDGE_LEAN * (y - LogoFlag.CLOTH_TOP) + shift
    val uncovered = Path().apply {
        moveTo(0f, 0f)
        lineTo(edge(0f), 0f)
        lineTo(edge(LogoFlag.WEDGE_Y + 2f), LogoFlag.WEDGE_Y + 2f)
        lineTo(0f, LogoFlag.WEDGE_Y + 2f)
        close()
    }
    val width = (LogoFlag.CLOTH_RIGHT - left) / STRIPS
    val phase = p * 26f
    fun offset(x: Float): Float {
        val along = ((x - LogoFlag.CLOTH_LEFT) / (LogoFlag.CLOTH_RIGHT - LogoFlag.CLOTH_LEFT)).coerceAtLeast(0f)
        return amplitude * along * sin(along * 7f * open - phase)
    }
    clipPath(uncovered) {
        for (i in 0 until STRIPS) {
            val from = left + i * width
            val to = from + width
            val lower = offset(from)
            val slope = (offset(to) - lower) / width
            withTransform({
                // Shear: y moves with x. In a Compose matrix those are entries 1 and 13.
                transform(Matrix().apply {
                    values[1] = slope
                    values[13] = lower - slope * from
                })
            }) {
                // A little past the strip, so that no seams show.
                clipRect(from, 0f, to + 0.6f, LogoFlag.WEDGE_Y + 2f) { layers() }
            }
        }
    }
}

/** Bits of confetti, thrown up from the flag as it is raised and falling back, gone by the end. */
private fun DrawScope.drawConfetti(p: Float) {
    val time = stage(p, 0.6f, 1f)
    if (time <= 0f || time >= 1f) return
    val origin = Offset(0.67f, 0.3f)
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
