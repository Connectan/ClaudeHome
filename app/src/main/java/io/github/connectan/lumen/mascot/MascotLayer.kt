package io.github.connectan.lumen.mascot

import android.content.res.Configuration
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import io.github.connectan.lumen.island.IslandBus
import io.github.connectan.lumen.island.Mascot
import io.github.connectan.lumen.ui.LauncherState
import io.github.connectan.lumen.ui.Screen
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Where it is and how it stands; read only while drawing. */
class Pose {
    var at by mutableStateOf(Offset.Unspecified)
    var scale by mutableStateOf(1f)
    var stride by mutableStateOf(0f)
    var squash by mutableStateOf(0f)
    var face by mutableStateOf(0f)
    var shut by mutableStateOf(false)
    var wave by mutableStateOf(0f)
    var spin by mutableStateOf(0f)
    var startled by mutableStateOf(false)

    fun calm() { stride = 0f; squash = 0f; face = 0f; shut = false; wave = 0f; spin = 0f; startled = false }
}

enum class PetAct { WANDER, TAPPED, HELD, THROWN }

/** The companion's state shared between its drawing and the finger. */
class PetControl {
    val pose = Pose()
    var act by mutableStateOf(PetAct.WANDER)
    /** On screen and out: it can be touched. */
    var touchable = false
    var width = 0f
    var velocity = Offset.Zero
    /** Where it stood when it was picked up: it goes back there. */
    var pickedUp = Offset.Unspecified

    fun hit(p: Offset): Boolean {
        val at = pose.at
        if (!touchable || at == Offset.Unspecified) return false
        val h = width * Pet.ASPECT
        val slack = width * 0.2f
        return p.x in (at.x - width / 2 - slack)..(at.x + width / 2 + slack) && p.y in (at.y - h - slack)..(at.y + slack / 4)
    }
}

/**
 * Taps and flings on the companion. Only a finger that lands on it is taken (before anything under
 * it sees the touch); every other touch passes through.
 */
fun Modifier.petTouch(pet: PetControl): Modifier = pointerInput(pet) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!pet.hit(down.position)) return@awaitEachGesture
        down.consume()
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var held = false
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            change.consume()
            tracker.addPosition(change.uptimeMillis, change.position)
            if (!change.pressed) break
            if (!held && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                held = true
                pet.pickedUp = pet.pose.at
                pet.act = PetAct.HELD
            }
            if (held) pet.pose.at = change.position + Offset(0f, pet.width * Pet.ASPECT * 0.6f)
        }
        if (held) {
            val v = tracker.calculateVelocity()
            pet.velocity = Offset(v.x, v.y)
            pet.act = PetAct.THROWN
        } else pet.act = PetAct.TAPPED
    }
}

/** Something on Home the companion can stand on (its top edge): an icon or a widget. */
fun Modifier.perch(state: LauncherState, key: String): Modifier = composed {
    DisposableEffect(key) { onDispose { state.perches.remove(key) } }
    onGloballyPositioned { state.perches[key] = it.boundsInRoot() }
}

/** After this many moves it dozes off, so a Home left open stops drawing. A tap wakes it. */
private const val MOVES_BEFORE_SLEEP = 40

/**
 * The companion running around Home, on the tops of the icons, the widgets and the dock and nowhere
 * else. It lives in Claude Home's own window, so nothing of it can appear over another app, and it
 * moves only while that window is in front.
 */
@Composable
fun MascotLayer(state: LauncherState, enabled: Boolean, pet: PetControl) {
    val phase = IslandBus.mascot
    val front = IslandBus.home
    val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val visible = enabled && front && portrait && state.screen == Screen.HOME && state.drawer.value == 0f &&
        state.folder == null && !state.recents && !state.homeMenu && state.menu == null && !state.editMode
    val pose = pet.pose
    val density = LocalDensity.current
    val size = with(density) { 52.dp.toPx() }
    val view = LocalView.current
    pet.width = size
    pet.touchable = visible && phase == Mascot.OUT
    val page = state.pager?.currentPage

    // Without this it would stay out with nowhere to be seen.
    LaunchedEffect(enabled) { if (!enabled) { pose.at = Offset.Unspecified; IslandBus.mascot = Mascot.AWAY } }

    LaunchedEffect(phase, visible, pet.act, page) {
        if (phase == Mascot.AWAY || phase == Mascot.IN) {
            pose.at = Offset.Unspecified; pose.calm(); pet.act = PetAct.WANDER
            return@LaunchedEffect
        }
        if (!visible) {
            // Nowhere to animate it (another layer is up, or sideways): put it straight back, so the island can fold.
            if (phase == Mascot.RETURNING) {
                pose.at = Offset.Unspecified
                IslandBus.mascot = if (IslandBus.foldAfterReturn) Mascot.AWAY else Mascot.IN
                IslandBus.foldAfterReturn = false
            }
            return@LaunchedEffect
        }

        val height = size * Pet.ASPECT
        fun dp(v: Float) = with(density) { v.dp.toPx() }
        fun screenTop(): Float {
            val at = IntArray(2)
            view.getLocationOnScreen(at)
            return IslandBus.pill.bottom - at[1]
        }
        /** Under the island with its head at the island's lower edge: the door, never behind it. */
        val inHouse = IslandBus.pill.height() * 0.68f / Pet.ASPECT / size
        fun door(): Offset {
            val at = IntArray(2)
            view.getLocationOnScreen(at)
            val pill = IslandBus.pill
            return Offset(pill.left + dp(7f) + size * inHouse / 2f - at[0], pill.bottom - at[1] + height * inHouse)
        }
        /** The dock's top edge, without its rounded ends. */
        fun dock(): Rect = state.dockRect.let { if (it.isEmpty) it else it.deflate(dp(14f)).copy(top = it.top) }
        /** The highest its feet may go: clear of the island and the status bar, not just touching them. */
        fun ceiling(): Float = screenTop() + height * 1.2f + dp(30f)
        fun perches(): List<Rect> {
            val top = ceiling()
            return (state.perches.values + dock())
                .filter { it.width > 1f && it.center.x in 0f..view.width.toFloat() && it.top >= top }
        }
        fun under(p: Offset) = perches().firstOrNull { abs(it.top - p.y) < dp(3f) && p.x >= it.left && p.x <= it.right }
        fun spotOn(r: Rect): Offset {
            val edge = minOf(r.width / 2f, size * 0.25f)
            return Offset(r.left + edge + Random.nextFloat() * (r.width - 2 * edge).coerceAtLeast(0f), r.top)
        }

        /** A jump along an arc that keeps its head below the island: a high one is lowered to fit, not cut flat. */
        suspend fun hop(to: Offset, high: Float, ms: Int) {
            val from = pose.at
            val ceiling = ceiling()
            val rise = minOf(high, maxOf((from.y + to.y) / 2f - ceiling, dp(24f)))
            pose.face = if (to.x < from.x) -1f else 1f
            animate(0f, 1f, animationSpec = tween(110)) { t, _ -> pose.squash = sin(t * 3.1416f) * 0.6f }
            animate(0f, 1f, animationSpec = tween(ms, easing = LinearEasing)) { t, _ ->
                val y = from.y + (to.y - from.y) * t - rise * 4f * t * (1f - t)
                pose.at = Offset(from.x + (to.x - from.x) * t, maxOf(y, minOf(ceiling, to.y)))
                pose.squash = -0.3f * abs(1f - 2f * t)
            }
            animate(0f, 1f, animationSpec = tween(150)) { t, _ -> pose.squash = sin(t * 3.1416f) * 0.7f }
            pose.squash = 0f
        }

        /** Gravity from where it is at [v], bouncing off the sides, until it lands on something. */
        suspend fun fall(v: Offset) {
            var vx = v.x.coerceIn(-dp(2200f), dp(2200f))
            var vy = v.y.coerceIn(-dp(2200f), dp(2200f))
            var last = 0L
            var bounced = false
            var time = 0f
            pose.startled = true
            while (time < 5f) {
                val now = withFrameNanos { it }
                val dt = if (last == 0L) 1f / 120f else ((now - last) / 1e9f).coerceAtMost(1f / 30f)
                last = now; time += dt
                vy += dp(2400f) * dt
                var x = pose.at.x + vx * dt
                var y = pose.at.y + vy * dt
                if (x < size / 2f || x > view.width - size / 2f) { x = x.coerceIn(size / 2f, view.width - size / 2f); vx = -vx * 0.6f }
                val ceiling = ceiling()
                if (y < ceiling && vy < 0f) { y = ceiling; vy = -vy * 0.4f }
                val before = pose.at.y
                val ground = if (vy > 0f) perches().filter { x >= it.left && x <= it.right && before <= it.top + 1f && y >= it.top }.minByOrNull { it.top } else null
                pose.spin += vx * dt * 0.35f
                pose.wave = sin(time * 30f)
                if (ground != null) {
                    pose.at = Offset(x, ground.top)
                    if (bounced || vy < dp(500f)) break
                    bounced = true
                    vy = -vy * 0.32f; vx *= 0.5f
                } else pose.at = Offset(x, y)
                // Missed everything: climb back to the nearest thing to stand on.
                if (y > view.height + height) break
            }
            pose.spin = 0f; pose.wave = 0f; pose.startled = false
            if (under(pose.at) == null) {
                val near = perches().minByOrNull { hypot(it.center.x - pose.at.x, it.top - pose.at.y) } ?: return
                hop(spotOn(near), size, 520)
            }
            animate(0f, 1f, animationSpec = tween(220)) { t, _ -> pose.squash = sin(t * 3.1416f) * 0.9f }
            pose.squash = 0f
        }

        if (phase == Mascot.RETURNING) {
            pet.act = PetAct.WANDER
            if (pose.at != Offset.Unspecified) {
                // Straight up into the door from below, slowing as it arrives: it never passes behind the island.
                val from = pose.at
                val to = door()
                val fromScale = pose.scale
                pose.calm()
                pose.face = if (to.x < from.x) -1f else 1f
                animate(0f, 1f, animationSpec = tween(460, easing = LinearEasing)) { t, _ ->
                    val e = 1f - (1f - t) * (1f - t)
                    pose.at = Offset(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * e)
                    pose.scale = fromScale + (inHouse - fromScale) * t
                    pose.squash = -0.25f * (1f - t)
                }
            }
            pose.at = Offset.Unspecified
            IslandBus.mascot = Mascot.IN
            if (IslandBus.foldAfterReturn) {
                IslandBus.foldAfterReturn = false
                // A moment in the doorway, then the island folds over it.
                view.postDelayed({ if (IslandBus.mascot == Mascot.IN) IslandBus.mascot = Mascot.AWAY }, 520)
            }
            return@LaunchedEffect
        }

        when (pet.act) {
            PetAct.HELD -> {
                var t = 0f
                pose.startled = true
                pose.scale = 1f
                while (true) {
                    withFrameNanos { }
                    t += 0.05f
                    pose.stride = t * 3f
                    pose.wave = sin(t * 9f)
                    pose.spin = sin(t * 5f) * 7f
                }
            }
            PetAct.THROWN -> {
                pose.calm()
                fall(pet.velocity)
                // Dizzy for a moment, then back to where it was picked up.
                pose.shut = true
                repeat(4) { pose.face = if (it % 2 == 0) -1f else 1f; pose.spin = pose.face * 9f; delay(130) }
                pose.calm()
                delay(150)
                val home = pet.pickedUp
                if (home != Offset.Unspecified && under(home) != null) hop(home, size * 1.6f, 640)
                pet.pickedUp = Offset.Unspecified
                pet.act = PetAct.WANDER
                return@LaunchedEffect
            }
            PetAct.TAPPED -> {
                pose.calm()
                pose.startled = true
                hop(pose.at, size * 0.9f, 360)
                pose.startled = false
                pose.face = 0f
                animate(0f, 1f, animationSpec = tween(800, easing = LinearEasing)) { t, _ -> pose.wave = sin(t * 6f * 3.1416f) }
                pose.wave = 0f
                pet.act = PetAct.WANDER
                return@LaunchedEffect
            }
            PetAct.WANDER -> Unit
        }

        pose.calm()
        if (pose.at == Offset.Unspecified) {
            // Out of the door: a drop, so it is never behind the island.
            delay(200)
            val from = door()
            pose.at = from; pose.scale = inHouse
            val to = perches().minByOrNull { it.top + abs(it.center.x - from.x) * 0.3f }?.let(::spotOn) ?: return@LaunchedEffect
            animate(0f, 1f, animationSpec = tween(520, easing = LinearEasing)) { t, _ ->
                pose.at = Offset(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t * t)
                pose.scale = inHouse + (1f - inHouse) * t
                pose.squash = -0.3f * t
            }
            animate(0f, 1f, animationSpec = tween(160)) { t, _ -> pose.squash = sin(t * 3.1416f) * 0.7f }
            pose.squash = 0f
        }
        pose.scale = 1f
        delay(250) // pages settle and report where things are
        repeat(MOVES_BEFORE_SLEEP) {
            val here = under(pose.at)
            if (here == null) { fall(Offset.Zero); delay(400) }
            val ground = under(pose.at)
            val roll = Random.nextInt(10)
            when {
                ground != null && roll < 3 -> {          // walk along what it is standing on
                    val from = pose.at
                    val to = spotOn(ground).x
                    val steps = abs(to - from.x) / (size * 0.3f)
                    pose.face = if (to < from.x) -1f else 1f
                    animate(0f, 1f, animationSpec = tween((steps * 120).toInt().coerceAtLeast(240), easing = LinearEasing)) { t, _ ->
                        pose.stride = t * steps + 0.001f
                        pose.at = Offset(from.x + (to - from.x) * t, from.y)
                    }
                    pose.stride = 0f
                }
                roll < 8 -> {          // a big leap to anywhere else on Home, the dock often
                    val at = pose.at
                    val others = perches().filter { it != ground }
                    val next = others.firstOrNull { it == dock() && Random.nextInt(10) < 4 } ?: others.randomOrNull()
                    if (next != null) {
                        val to = spotOn(next)
                        val far = hypot(to.x - at.x, to.y - at.y) / view.height
                        hop(to, size * 2.4f + abs(to.y - at.y) * 0.35f, 560 + (far * 420).toInt())
                    }
                }
                else -> {              // look around, blink, wave
                    pose.face = -1f; delay(350); pose.face = 1f; delay(350); pose.face = 0f
                    pose.shut = true; delay(130); pose.shut = false
                    if (Random.nextBoolean()) animate(0f, 1f, animationSpec = tween(900, easing = LinearEasing)) { t, _ ->
                        pose.wave = sin(t * 6f * 3.1416f)
                    }
                    pose.wave = 0f
                }
            }
            delay(500L + Random.nextLong(2200))
        }
        pose.face = 0f
        pose.shut = true
    }

    if (visible && (phase == Mascot.OUT || phase == Mascot.RETURNING)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            val at = pose.at
            if (at != Offset.Unspecified) drawIntoCanvas {
                Pet.draw(
                    view.context, it.nativeCanvas, at.x, at.y, size * pose.scale, pose.stride, pose.squash, pose.face,
                    pose.shut, wave = pose.wave, spin = pose.spin, startled = pose.startled,
                )
            }
        }
    }
}
