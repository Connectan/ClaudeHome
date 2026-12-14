package io.github.connectan.lumen.mascot

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** Things it does where it stands. They move only the drawing, never its footing. */
enum class Trick { LOOK, WAVE, HOPS, BACKFLIP, DANCE, STRETCH, SIT, NAP, SHIVER, HEADSTAND, SALUTE, LOVE }

private const val TAU = (2 * PI).toFloat()
private const val HALF = PI.toFloat()

/** [frame] gets 0 … 1 over [ms], one call per frame; with animations off it jumps to the end. */
internal suspend fun over(ms: Int, frame: (Float) -> Unit) =
    animate(0f, 1f, animationSpec = tween(ms, easing = LinearEasing)) { t, _ -> frame(t) }

suspend fun Pose.perform(trick: Trick) {
    when (trick) {
        Trick.LOOK -> {
            face = -1f; delay(300); face = 1f; delay(300); face = 0f
            repeat(2) { shut = true; delay(90); shut = false; delay(110) }
        }
        Trick.WAVE -> {
            happy = true
            over(900) { wave = sin(it * 3 * TAU) }
        }
        Trick.HOPS -> {
            happy = true
            mark = Mark.NOTE
            val count = 2 + Random.nextInt(2)
            over(count * 320) {
                val beat = abs(sin(it * count * HALF))
                lift = beat * 0.55f
                squash = (0.35f - beat) * 0.6f
                wave = beat
                markAge = it
            }
        }
        Trick.BACKFLIP -> {
            over(120) { squash = sin(it * HALF / 2) * 0.7f }
            val back = if (Random.nextBoolean()) 1f else -1f
            over(520) {
                lift = sin(it * HALF) * 0.95f
                spin = -360f * back * it
                squash = -0.2f * sin(it * HALF)
                wave = 1f
            }
            spin = 0f; wave = 0f
            // Pleased with the landing.
            happy = true
            over(160) { squash = sin(it * HALF) * 0.8f }
            delay(450)
        }
        Trick.DANCE -> {
            happy = true
            mark = Mark.NOTE
            over(2200) {
                val s = sin(it * 4 * TAU)
                shift = s * 0.14f
                spin = s * 11f
                stride = 0.001f + it * 12f
                wave = s
                lift = abs(sin(it * 8 * HALF)) * 0.12f
                markAge = (it * 3f) % 1f
            }
        }
        Trick.STRETCH -> {
            shut = true
            over(1100) { squash = -sin(it * HALF) * 0.8f; wave = sin(it * HALF) }
            shut = false
        }
        Trick.SIT -> {
            over(220) { sit = it }
            delay(300); face = -1f; delay(450); face = 1f; delay(450); face = 0f
            shut = true; delay(110); shut = false
            delay(300)
            over(180) { sit = 1f - it }
        }
        Trick.NAP -> {
            over(260) { sit = it }
            shut = true
            mark = Mark.SLEEP
            over(2600) { squash = sin(it * 2 * TAU) * 0.12f; markAge = (it * 2f) % 1f }
            // Wakes with a start.
            mark = Mark.BANG; markAge = 0f
            shut = false; startled = true; sit = 0f
            over(500) { lift = sin(minOf(1f, it * 1.6f) * HALF) * 0.6f; markAge = it }
            startled = false
        }
        Trick.SHIVER -> {
            startled = true
            over(700) { shift = sin(it * 14 * HALF) * 0.06f; squash = 0.15f }
            startled = false
        }
        Trick.HEADSTAND -> {
            over(260) { spin = 180f * it; lift = sin(it * HALF) * 0.5f }
            over(900) { stride = 0.001f + it * 6f; shift = sin(it * 3 * TAU) * 0.04f }
            stride = 0f
            over(260) { spin = 180f + 180f * it; lift = sin(it * HALF) * 0.5f }
        }
        Trick.SALUTE -> {
            happy = true
            over(160) { raise = it }
            over(600) { raise = 1f + sin(it * 3 * TAU) * 0.35f }
            over(160) { raise = 1f - it }
        }
        Trick.LOVE -> {
            mark = Mark.HEART
            happy = true
            over(1000) { spin = sin(it * 2 * TAU) * 7f; markAge = it }
        }
    }
    calm()
}
