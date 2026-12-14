package io.github.connectan.lumen.mascot

import androidx.compose.ui.graphics.drawscope.clipRect
import kotlinx.coroutines.flow.filterNotNull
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.snapshotFlow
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
import kotlin.math.sqrt
import kotlin.random.Random

/** What it can stand on over on the widget page. */
enum class Footing { CAMERA, DATE }

/** Where it is and how it stands; read only while drawing. */
class Pose {
    var at by mutableStateOf(Offset.Unspecified)
    /** On the camera card: [at] is counted from the card's top left, so it scrolls along with it. */
    var footing by mutableStateOf<Footing?>(null)
    val onCard get() = footing != null
    /** It has been over on the widget page: it comes back to Home from above. */
    var away = false
    var scale by mutableStateOf(1f)
    var stride by mutableStateOf(0f)
    var squash by mutableStateOf(0f)
    var face by mutableStateOf(0f)
    var shut by mutableStateOf(false)
    var wave by mutableStateOf(0f)
    var spin by mutableStateOf(0f)
    var startled by mutableStateOf(false)
    var happy by mutableStateOf(false)
    var sit by mutableStateOf(0f)
    var raise by mutableStateOf(0f)
    /** Off its footing for a trick: up in its own heights, aside in its own widths. */
    var lift by mutableStateOf(0f)
    var shift by mutableStateOf(0f)
    var mark by mutableStateOf(Mark.NONE)
    var markAge by mutableStateOf(0f)

    fun calm() {
        stride = 0f; squash = 0f; face = 0f; shut = false; wave = 0f; spin = 0f; startled = false
        happy = false; sit = 0f; raise = 0f; lift = 0f; shift = 0f; mark = Mark.NONE; markAge = 0f
    }
}

enum class PetAct { WANDER, TAPPED, HELD, THROWN }

/** Where it has to stand: Home's own things, the widget page's card, or between the two. */
private enum class Place { HOME, CARD, OFF }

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
    /** Where the camera card is, and where the list it scrolls in begins. */
    var card: () -> Rect? = { null }
    var listTop: () -> Float = { 0f }
    /** Something lies over Home (the app drawer): it goes on living behind it, out of reach. */
    var covered: () -> Boolean = { false }

    /** [Pose.at] on the screen. */
    fun screenAt(): Offset {
        val at = pose.at
        if (!pose.onCard || at == Offset.Unspecified) return at
        return at + (card()?.topLeft ?: Offset(0f, -100_000f))
    }

    /** Off the card, staying where it is on the screen. */
    fun leaveCard() {
        if (!pose.onCard) return
        pose.at = screenAt()
        pose.footing = null
    }

    fun hit(p: Offset): Boolean {
        val at = screenAt()
        if (!touchable || covered() || at == Offset.Unspecified || (pose.onCard && at.y <= listTop())) return false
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
                pet.pickedUp = pet.screenAt()
                pet.leaveCard()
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
private const val MOVES_BEFORE_SLEEP = 150

/** What it may do next on Home, and how often compared with the others. */
private enum class Move(val weight: Int) { WALK(8), DASH(7), MOONWALK(4), ROLL(4), BUNNY(6), LEAP(18), FLIP(10), PARKOUR(8), TRICK(35) }

private fun nextMove(last: Move?): Move {
    // Never the same travel twice running; tricks may follow each other, each a different one.
    val choices = Move.entries.filter { it != last || it == Move.TRICK }
    var roll = Random.nextInt(choices.sumOf { it.weight })
    return choices.first { roll -= it.weight; roll < 0 }
}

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
    val visible = enabled && front && portrait && state.screen == Screen.HOME &&
        state.folder == null && !state.recents && !state.homeMenu && state.menu == null && !state.editMode
    val pose = pet.pose
    val density = LocalDensity.current
    val size = with(density) { 52.dp.toPx() }
    /** How far below the list's top edge the date rests. */
    val dateRoom = with(density) { 42.dp.toPx() }
    val view = LocalView.current
    pet.width = size
    pet.touchable = visible && phase == Mascot.OUT
    /** Where a footing of the widget page is now; null when there is no such thing. */
    fun rectOf(footing: Footing): Rect? = when (footing) {
        Footing.CAMERA -> state.cameraCard
        // Its box has a little room above the letters.
        Footing.DATE -> state.dateLine?.let { it.translate(0f, it.height * 0.12f) }
    }
    pet.card = { pose.footing?.let(::rectOf) }
    pet.listTop = { state.sideTop }
    pet.covered = { state.drawer.value > 0f }
    /**
     * Which footing it has. CARD: the widget page, where it lives on the camera card only (from the
     * moment a swipe sets off towards it). OFF: that page is sliding away under it, until it has got
     * down to Home by itself.
     */
    var place by remember { mutableStateOf(if (state.currentHomePage < 0) Place.CARD else Place.HOME) }
    val pager = state.pager
    LaunchedEffect(pager, state.sideOffset) {
        if (pager == null) return@LaunchedEffect
        // Whether the widget page has come all the way in: only then can it be said to be leaving.
        var arrived = place == Place.CARD
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { at ->
            val home = state.sideOffset.toFloat()
            // Two panes: the side card can show beside Home, which is not leaving it.
            if (home == 0f || state.panesShown > 1) {
                place = if (home != 0f && state.currentHomePage < 0) Place.CARD else Place.HOME
                return@collect
            }
            if (at <= home - 0.97f) arrived = true
            val before = place
            place = when (before) {
                Place.HOME -> if (at < home - 0.12f) Place.CARD else before
                Place.CARD -> if ((arrived && at > home - 0.94f) || at > home - 0.08f) Place.OFF else before
                Place.OFF -> if (at < home - 0.98f) Place.CARD else before
            }
            if (place != Place.CARD || before == Place.HOME) arrived = false
        }
    }
    val onSide = place == Place.CARD
    /** The page shown: what it stands on goes away when this changes. */
    fun pages() = snapshotFlow { state.pager?.currentPage }.drop(1)

    // Without this it would stay out with nowhere to be seen.
    LaunchedEffect(enabled) { if (!enabled) { pose.at = Offset.Unspecified; pose.footing = null; IslandBus.mascot = Mascot.AWAY } }

    LaunchedEffect(phase, visible, pet.act, place) {
        if (phase == Mascot.AWAY || phase == Mascot.IN) {
            pose.at = Offset.Unspecified; pose.footing = null; pose.away = false; pose.calm(); pet.act = PetAct.WANDER
            return@LaunchedEffect
        }
        if (!visible) {
            // Nowhere to animate it (another layer is up, or sideways): put it straight back, so the island can fold.
            if (phase == Mascot.RETURNING) {
                pose.at = Offset.Unspecified
                pose.footing = null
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
        /** The dock's top edge, without its rounded ends. On the widget page the dock is faded away. */
        fun dock(): Rect = state.dockRect.let {
            if (it.isEmpty || onSide) Rect.Zero else it.deflate(dp(14f)).copy(top = it.top)
        }
        /** The highest its feet may go: clear of the island and the status bar, not just touching them. */
        fun ceiling(): Float = screenTop() + height * 1.2f + dp(30f)
        fun perches(): List<Rect> {
            // The widget page's footings count as long as they are not scrolled away.
            val top = if (onSide) state.sideTop else ceiling()
            val footings = if (onSide) Footing.entries.mapNotNull(::rectOf) else state.perches.values + dock()
            return footings
                .filter { it.width > 1f && it.center.x in 0f..view.width.toFloat() && it.top >= top }
        }
        fun under(p: Offset) = perches().firstOrNull { abs(it.top - p.y) < dp(3f) && p.x >= it.left && p.x <= it.right }
        fun spotOn(r: Rect): Offset {
            val edge = minOf(r.width / 2f, size * 0.25f)
            return Offset(r.left + edge + Random.nextFloat() * (r.width - 2 * edge).coerceAtLeast(0f), r.top)
        }

        /** A jump along an arc that keeps its head below the island: a high one is lowered to fit, not cut flat. */
        suspend fun hop(to: Offset, high: Float, ms: Int, flips: Int = 0) {
            val from = pose.at
            val ceiling = ceiling()
            val rise = minOf(high, maxOf((from.y + to.y) / 2f - ceiling, dp(24f)))
            pose.face = if (to.x < from.x) -1f else 1f
            animate(0f, 1f, animationSpec = tween(110)) { t, _ -> pose.squash = sin(t * 3.1416f) * 0.6f }
            animate(0f, 1f, animationSpec = tween(ms, easing = LinearEasing)) { t, _ ->
                val y = from.y + (to.y - from.y) * t - rise * 4f * t * (1f - t)
                pose.at = Offset(from.x + (to.x - from.x) * t, maxOf(y, minOf(ceiling, to.y)))
                pose.squash = -0.3f * abs(1f - 2f * t)
                pose.spin = 360f * flips * t * pose.face
                pose.wave = if (flips > 0) 1f else 0f
            }
            pose.spin = 0f; pose.wave = 0f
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

        /** The top edge of what it stands on here, counted from that thing itself. */
        fun cardTop(): Rect? = pose.footing?.let(::rectOf)?.let { Rect(0f, 0f, it.width, 0f) }
        fun inView(r: Rect) = r.top >= state.sideTop && r.top < view.height

        fun insetOn(r: Rect) = minOf(r.width / 2f, size / 2f)
        fun along(r: Rect) = insetOn(r) + Random.nextFloat() * (r.width - 2 * insetOn(r)).coerceAtLeast(0f)

        /** Standing on the footing under it, to be counted from that from now on. */
        fun settle() {
            val (footing, rect) = Footing.entries.mapNotNull { f -> rectOf(f)?.let { f to it } }
                .minByOrNull { abs(it.second.top - pose.at.y) } ?: return
            pose.at = Offset((pose.at.x - rect.left).coerceIn(insetOn(rect), rect.width - insetOn(rect)), 0f)
            pose.footing = footing
        }

        /** The other footing of this page, when it is there to be jumped to. */
        fun elsewhere(): Footing? = Footing.entries.firstOrNull { it != pose.footing && rectOf(it)?.let(::inView) == true }

        /** From the card to the date or back: crouch, an arc (sometimes turning over), and a soft landing. */
        suspend fun crossTo(other: Footing) {
            val to = rectOf(other) ?: return
            val from = pet.screenAt()
            val x = along(to)
            pose.calm()
            pose.face = if (to.left + x < from.x) -1f else 1f
            over(160) { pose.squash = sin(it * 1.5708f) * 0.9f }
            // Counted from where it is going, so both ends scroll along with the page.
            pose.footing = other
            val startX = from.x - to.left
            val startY = from.y - to.top
            pose.at = Offset(startX, startY)
            val top = minOf(from.y, to.top)
            val high = maxOf(dp(16f), minOf(dp(60f), top - ceiling())) + abs(startY) / 2f
            val flip = if (Random.nextBoolean()) 360f * pose.face else 0f
            pose.happy = true
            over(600) {
                pose.at = Offset(startX + (x - startX) * it, startY * (1f - it) - high * 4f * it * (1f - it))
                pose.squash = -0.4f * abs(1f - 2f * it)
                pose.spin = flip * it
                pose.wave = 1f - it
            }
            pose.spin = 0f
            pose.at = Offset(x, 0f)
            over(260) { pose.squash = sin(it * 3.1416f) * 0.9f }
            delay(200)
            pose.calm()
        }

        /**
         * From one page's footing to the other's in one piece: it drops under its own weight to the
         * foot of the screen, crouches there while the page arrives, and springs up in an arc onto
         * [target] (on the screen, followed while it flies).
         */
        suspend fun boing(target: suspend () -> (() -> Offset)?) {
            pet.leaveCard()
            pose.calm()
            val out = pose.at == Offset.Unspecified
            val from = if (out) door() else pose.at
            val small = if (out) inHouse else 1f
            pose.at = from
            pose.scale = small
            val gravity = dp(4200f)
            val floor = view.height - dp(28f)
            if (from.y < floor) {
                // A small start upwards, as it feels the ground go.
                val v0 = if (from.y > 0f) -dp(480f) else 0f
                val time = (-v0 + sqrt(v0 * v0 + 2f * gravity * (floor - from.y))) / gravity
                pose.startled = true
                over((time * 1000).toInt()) {
                    val t = it * time
                    pose.at = Offset(from.x, from.y + v0 * t + gravity * t * t / 2f)
                    val speed = v0 + gravity * t
                    pose.squash = -0.35f * (abs(speed) / (v0 + gravity * time))
                    pose.wave = minOf(1f, it * 3f)
                    pose.scale = small + (1f - small) * minOf(1f, it * 2f)
                }
            }
            pose.calm()
            pose.scale = 1f
            val foot = Offset(from.x.coerceIn(size / 2f, view.width - size / 2f), floor)
            pose.at = foot
            // Lands, and gathers itself while the page comes to rest.
            over(130) { pose.squash = sin(it * 1.5708f) }
            pose.shut = true
            snapshotFlow { state.pager?.isScrollInProgress == true }.first { !it }
            delay(140)
            val aim = target() ?: return
            val goal = aim()
            val top = minOf(goal.y - dp(24f), maxOf(goal.y - dp(90f), ceiling()))
            val up = sqrt(2f * (floor - top) / gravity)
            val down = sqrt(2f * (goal.y - top) / gravity)
            pose.shut = false
            pose.happy = true
            pose.face = if (goal.x < foot.x) -1f else 1f
            over(((up + down) * 1000).toInt()) {
                val t = it * (up + down)
                val moved = aim() - goal
                pose.at = Offset(foot.x + (goal.x - foot.x) * it, top + gravity * (t - up) * (t - up) / 2f) + moved * it
                // Long while fast, round again at the top.
                pose.squash = -0.6f * abs(t - up) / up
                pose.wave = 1f - it
            }
            pose.face = 0f
            pose.wave = 0f
            pose.at = aim()
            over(320) { pose.squash = sin(it * 6.2832f) * (1f - it) * 0.9f }
        }

        suspend fun springToCard() {
            var x = 0f
            var chosen = Footing.DATE
            boing {
                // The page reports itself once it is there. The camera card first, the date when there is none
                // (or only the date is in view).
                snapshotFlow { state.cameraCard ?: state.dateLine }.filterNotNull().first()
                val present = Footing.entries.filter { rectOf(it) != null }
                chosen = present.firstOrNull { inView(rectOf(it)!!) } ?: present.first()
                val start = rectOf(chosen)!!
                x = along(start)
                val aim: () -> Offset = {
                    val now = rectOf(chosen) ?: start
                    // Scrolled away above: it flies off after it, and is there when it comes back.
                    Offset(now.left + x, maxOf(now.top, -size))
                }
                aim
            }
            pose.at = Offset(x, 0f)
            pose.footing = chosen
            delay(250)
            pose.calm()
        }

        /**
         * Back on Home: down from the top of the screen onto the dock, beside the island rather than
         * behind it. Wherever it was on the widget page (scrolled far off, even) does not matter.
         */
        suspend fun dropHome() {
            // Still riding the card out until the page is in place; caught mid-air, it is out of sight.
            if (!pose.onCard) pose.at = Offset.Unspecified
            snapshotFlow { state.pager?.isScrollInProgress == true }.first { !it }
            delay(120)
            val ground = dock().takeIf { !it.isEmpty } ?: perches().maxByOrNull { it.top } ?: return
            val half = size / 2f
            val beside = listOf(ground.left + half to IslandBus.pill.left - half, IslandBus.pill.right + half to ground.right - half)
                .filter { (from, to) -> to >= from }
            val (from, to) = beside.randomOrNull() ?: (ground.left + half to maxOf(ground.left + half, ground.right - half))
            val x = from + Random.nextFloat() * (to - from)
            val top = -height
            pose.calm()
            pose.footing = null
            pose.away = false
            pose.scale = 1f
            val gravity = dp(4200f)
            val time = sqrt(2f * (ground.top - top) / gravity)
            pose.at = Offset(x, top)
            pose.startled = true
            over((time * 1000).toInt()) {
                pose.at = Offset(x, top + (ground.top - top) * it * it)
                pose.squash = -0.35f * it
                pose.wave = 1f
            }
            pose.calm()
            pose.happy = true
            // One small bounce, then it settles.
            over(260) { pose.squash = sin(it * 3.1416f) * 0.9f }
            over(220) { pose.lift = sin(it * 3.1416f) * 0.35f }
            over(140) { pose.squash = sin(it * 3.1416f) * 0.35f }
            delay(200)
            pose.calm()
        }

        /** It was in sight on the card: the edge of the screen shoves it along until there is no card left. */
        suspend fun pushedOff() {
            var here = pet.screenAt()
            if (pose.onCard) {
                pose.at = Offset(pose.at.x, 0f)
                var last = 0L
                var steps = 0f
                while (true) {
                    val now = withFrameNanos { it }
                    val dt = if (last == 0L) 0f else (now - last) / 1e9f
                    last = now
                    val card = pet.card() ?: break
                    if (card.top < -view.height) break // the page is gone
                    var x = card.left + pose.at.x
                    if (x < size / 2f) {
                        // Against the edge: it digs its heels in and is carried along the card.
                        x = size / 2f
                        pose.at = Offset(x - card.left, 0f)
                        steps += dt * 14f
                        pose.stride = steps
                        pose.startled = true
                        pose.face = -1f
                        pose.spin = 11f
                        pose.squash = 0.2f
                    }
                    here = Offset(x, card.top)
                    if (card.right - x < size * 0.3f) break
                }
                pose.footing = null
                pose.at = here
            }
            pose.calm()
            pose.scale = 1f
            val ground = dock().takeIf { !it.isEmpty } ?: return
            val from = pose.at
            // Knocked a little away from the edge as it goes over.
            val x = (from.x + dp(70f)).coerceIn(ground.left + size / 2f, ground.right - size / 2f)
            val gravity = dp(3600f)
            val v0 = -dp(420f)
            val time = (-v0 + sqrt(v0 * v0 + 2f * gravity * maxOf(0f, ground.top - from.y))) / gravity
            pose.startled = true
            over((time * 1000).toInt()) {
                val t = it * time
                pose.at = Offset(from.x + (x - from.x) * it, from.y + v0 * t + gravity * t * t / 2f)
                pose.spin = 24f * sin(it * 6.2832f)
                pose.wave = sin(it * 25f)
            }
            pose.calm()
            over(280) { pose.squash = sin(it * 3.1416f) * 1f }
            // Shakes it off.
            pose.shut = true
            over(420) { pose.shift = sin(it * 6f * 3.1416f) * 0.07f * (1f - it) }
            pose.calm()
        }

        if (phase == Mascot.RETURNING) {
            pet.act = PetAct.WANDER
            pet.leaveCard()
            // Nothing to fly from if the card carried it off the screen.
            if (pose.at != Offset.Unspecified && pose.at.y < 0f) pose.at = Offset.Unspecified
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
                pose.calm()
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
                if (onSide) {
                    if (under(pose.at) != null) settle() else springToCard()
                }
                // Dizzy for a moment, then back to where it was picked up.
                pose.shut = true
                repeat(4) { pose.face = if (it % 2 == 0) -1f else 1f; pose.spin = pose.face * 9f; delay(130) }
                pose.calm()
                delay(150)
                val home = pet.pickedUp
                if (!onSide && home != Offset.Unspecified && under(home) != null) hop(home, size * 1.6f, 640)
                pet.pickedUp = Offset.Unspecified
                pet.act = PetAct.WANDER
                return@LaunchedEffect
            }
            PetAct.TAPPED -> {
                pose.calm()
                // Caught in the air: it lands first.
                if (onSide) { if (!pose.onCard) springToCard() } else if (under(pose.at) == null) fall(Offset.Zero)
                // A different answer each time. A jump needs the screen's own footing, not the card's.
                when (if (onSide) 1 + Random.nextInt(3) else Random.nextInt(4)) {
                    0 -> {
                        pose.startled = true
                        hop(pose.at, size * 0.9f, 360)
                        pose.startled = false
                        pose.face = 0f
                        pose.happy = true
                        pose.perform(Trick.WAVE)
                    }
                    1 -> pose.perform(Trick.BACKFLIP)
                    2 -> pose.perform(Trick.HOPS)
                    else -> pose.perform(Trick.LOVE)
                }
                pose.calm()
                pet.act = PetAct.WANDER
                return@LaunchedEffect
            }
            PetAct.WANDER -> Unit
        }

        pose.calm()
        if (onSide) {
            pose.away = true
            if (pose.footing?.let(::rectOf) == null && pose.onCard) { pose.footing = null; pose.at = Offset.Unspecified }
            if (!pose.onCard) springToCard() else pose.at = Offset(pose.at.x, 0f)
        } else if (place == Place.OFF) {
            val here = pet.screenAt()
            val inSight = pose.away && here != Offset.Unspecified && here.y > state.sideTop && here.y < view.height
            if (inSight) pushedOff() else if (pose.away) dropHome()
            pose.away = false
            place = Place.HOME
            return@LaunchedEffect
        } else if (pose.away) dropHome()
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
        /** To [x] along what it stands on, [frame] adding how it looks on the way. */
        suspend fun go(x: Float, msPerStep: Int, frame: (t: Float, steps: Float, dir: Float) -> Unit) {
            val from = pose.at
            val steps = (abs(x - from.x) / (size * 0.3f)).coerceAtLeast(2f)
            val dir = if (x < from.x) -1f else 1f
            over((steps * msPerStep).toInt().coerceAtLeast(320)) { t ->
                pose.at = Offset(from.x + (x - from.x) * t, from.y)
                frame(t, steps, dir)
            }
        }

        suspend fun leap(flips: Int) {
            val at = pose.at
            val ground = under(at)
            val others = perches().filter { it != ground }
            val next = others.firstOrNull { it == dock() && Random.nextInt(10) < 3 } ?: others.randomOrNull() ?: return
            val to = spotOn(next)
            val far = hypot(to.x - at.x, to.y - at.y) / view.height
            hop(to, size * 2.4f + abs(to.y - at.y) * 0.35f, 520 + (far * 400).toInt(), flips)
        }

        var last: Move? = null
        var lastTrick: Trick? = null
        var moves = 0
        while (true) {
            if (moves++ >= MOVES_BEFORE_SLEEP) {
                // Asleep, drawing nothing new, until the page under it is swapped.
                pose.face = 0f
                pose.sit = 1f
                pose.shut = true
                pages().first()
                pose.calm()
                delay(250)
                moves = 0
            }
            if (!onSide && under(pose.at) == null) { fall(Offset.Zero); delay(400) }
            val ground = if (onSide) cardTop() else under(pose.at)
            var move = nextMove(last)
            // The card is all there is on the widget page: nowhere to leap to.
            val other = if (onSide) elsewhere() else null
            // Here a leap goes between the card and the date; with only one of them, it does a trick.
            if (onSide && other == null && move in listOf(Move.LEAP, Move.FLIP, Move.PARKOUR)) move = Move.TRICK
            // Travel needs something wide enough under its feet.
            if (move in listOf(Move.WALK, Move.DASH, Move.MOONWALK, Move.ROLL, Move.BUNNY) && (ground == null || ground.width < size * 1.1f)) {
                move = if (onSide || Random.nextBoolean()) Move.TRICK else Move.LEAP
            }
            last = move
            when (move) {
                Move.WALK -> go(spotOn(ground!!).x, 100) { t, steps, dir -> pose.face = dir; pose.stride = t * steps + 0.001f }
                Move.DASH -> {
                    go(spotOn(ground!!).x, 55) { t, steps, dir -> pose.face = dir; pose.stride = t * steps + 0.001f; pose.spin = 12f * dir }
                    // Skids to a stop.
                    over(300) { pose.spin = pose.face * (12f * (1f - it) - 14f * sin(it * 3.1416f)); pose.squash = sin(it * 3.1416f) * 0.6f }
                }
                Move.MOONWALK -> go(spotOn(ground!!).x, 170) { t, steps, dir -> pose.face = -dir; pose.stride = t * steps + 0.001f; pose.spin = -6f * dir }
                Move.ROLL -> go(spotOn(ground!!).x, 120) { t, _, dir ->
                    pose.spin = 360f * dir * t
                    // Its corners are wider than it is tall: ride up on them.
                    pose.lift = abs(sin(t * 6.2832f)) * 0.25f
                    pose.shut = true
                }
                Move.BUNNY -> go(spotOn(ground!!).x, 130) { t, steps, dir ->
                    val beat = abs(sin(t * maxOf(2, (steps / 2f).toInt()) * 3.1416f))
                    pose.face = dir
                    pose.lift = beat * 0.5f
                    pose.squash = (0.3f - beat) * 0.6f
                }
                Move.LEAP -> if (other != null) crossTo(other) else leap(0)
                Move.FLIP -> if (other != null) crossTo(other) else leap(1)
                Move.PARKOUR -> if (other != null) crossTo(other) else repeat(2 + Random.nextInt(2)) { leap(if (it == 1) 1 else 0); delay(70) }
                Move.TRICK -> {
                    val trick = Trick.entries.filter { it != lastTrick }.random()
                    lastTrick = trick
                    pose.perform(trick)
                }
            }
            pose.calm()
            // A rest, cut short by a page change (after which the page needs a moment to settle).
            if (withTimeoutOrNull(150L + Random.nextLong(900)) { pages().first() } != null) delay(250)
        }
    }

    if (visible && (phase == Mascot.OUT || phase == Mascot.RETURNING)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            val at = pet.screenAt()
            // On the card it is cut off where the card is, as it scrolls up.
            if (at != Offset.Unspecified) clipRect(top = when (pose.footing) {
                null -> 0f
                Footing.CAMERA -> state.sideTop
                // The date is at the very top of the list, so standing on it reaches above that edge.
                // The room it has there closes up as the date is scrolled away, so they go out of sight together.
                Footing.DATE -> state.sideTop - size * (((state.dateLine?.top ?: state.sideTop) - state.sideTop) / dateRoom).coerceIn(0f, 1f)
            }) { drawIntoCanvas {
                val body = size * pose.scale
                Pet.draw(
                    view.context, it.nativeCanvas, at.x + pose.shift * body, at.y - pose.lift * body * Pet.ASPECT, body,
                    pose.stride, pose.squash, pose.face, pose.shut, wave = pose.wave, spin = pose.spin, startled = pose.startled,
                    happy = pose.happy, sit = pose.sit, raise = pose.raise, mark = pose.mark, markAge = pose.markAge,
                )
            } }
        }
    }
}
