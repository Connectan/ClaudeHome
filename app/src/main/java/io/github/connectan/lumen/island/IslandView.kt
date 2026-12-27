package io.github.connectan.lumen.island

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import io.github.connectan.lumen.R
import io.github.connectan.lumen.mascot.Pet
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A damped spring stepped once per display frame, so it runs at whatever rate the screen runs. */
private class Spring(private val stiffness: Float, private val ratio: Float) {
    var value = 0f
    var target = 0f
    private var velocity = 0f

    val settled get() = abs(value - target) < 0.001f && abs(velocity) < 0.01f

    fun step(dt: Float) {
        val damping = 2f * ratio * sqrt(stiffness)
        var left = dt
        while (left > 0f) {
            val h = min(left, 1f / 240f)
            velocity += (stiffness * (target - value) - damping * velocity) * h
            value += velocity * h
            left -= h
        }
        if (settled) snap()
    }

    fun snap() { value = target; velocity = 0f }
}

/** What the island is showing; [widgetHeight] > 0 means the island opens into the app's own widget. */
class IslandContent(
    val media: NowPlaying?, val nav: NavInfo?, val widgetHeight: Float = 0f,
    val torch: Boolean = false, val hotspot: Boolean = false, val mascot: Mascot = Mascot.AWAY,
    val toy: GlyphToy? = null,
    /** The mascot is switched on and Home is in front: it has a place here even when it is not in. */
    val petHere: Boolean = false,
) {
    /** Something of the phone's own to show, the mascot aside. */
    val something get() = media != null || nav != null || torch || hotspot || toy != null
}

/**
 * Draws the island and its opened card. Screen coordinates throughout, so the small window and the
 * full-screen one paint the pill on exactly the same pixels.
 */
@SuppressLint("ViewConstructor")
class IslandView(context: Context, private val isSheet: Boolean) : View(context) {
    /** The closed pill was tapped; [x] is on the screen. */
    var onTapPill: ((x: Float) -> Unit)? = null
    var onToys: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    /** The route's or the player's part of the open list was tapped. */
    var onOpenNav: (() -> Unit)? = null
    var onOpenPlayer: (() -> Unit)? = null
    /** The mascot (or the faint shape it left behind) at the head of the open list was tapped. */
    var onPet: (() -> Unit)? = null
    /** Swiped along the island: towards its middle (hide) or out from it (bring back). */
    var onSwipe: ((inward: Boolean) -> Unit)? = null
    var onTorchOff: (() -> Unit)? = null
    var onHotspot: (() -> Unit)? = null
    var onProgress: ((Float) -> Unit)? = null
    var onFirstDraw: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private var media: NowPlaying? = null
    private var nav: NavInfo? = null
    private var widgetHeight = 0f
    private var torch = false
    private var hotspot = false
    private var mascot = Mascot.AWAY
    private var petHere = false
    /** When it last came in through, or went out of, the bottom of the pill. */
    private var cameIn = 0L
    private var wentOut = 0L
    private val torchOff = RectF()
    private val hotspotOpen = RectF()
    private val toysOpen = RectF()
    private val navHit = RectF()
    private val playerHit = RectF()
    private val petHit = RectF()
    private val badge = RectF()
    private var toy: GlyphToy? = null
    private var waving = false
    private val art = RectF()
    private val artSrc = android.graphics.Rect()
    private val artClip = Path()
    private val pill = RectF()
    private val card = RectF()
    private val box = RectF()

    private val appear = Spring(520f, 0.78f)
    private val open = Spring(460f, 0.82f)
    private var ticking = false
    private var lastFrame = 0L
    private var whenSettled: (() -> Unit)? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16 * d; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFA0A0A6.toInt(); textSize = 13 * d }
    private val path = Path()
    private val navPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val white = android.graphics.PorterDuffColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN)

    private val prev = RectF()
    private val play = RectF()
    private val next = RectF()

    private val origin = IntArray(2)

    private val animationsOff
        get() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!ticking) return
            val dt = if (lastFrame == 0L) 1f / 120f else min((now - lastFrame) / 1e9f, 1f / 30f)
            lastFrame = now
            appear.step(dt)
            open.step(dt)
            onProgress?.invoke(open.value)
            invalidate()
            val settled = appear.settled && open.settled
            if (settled) {
                val done = whenSettled
                whenSettled = null
                done?.invoke()
            }
            // The level bars keep the frames coming for as long as something is playing.
            if (settled && !waving) ticking = false
            else Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun animateNow(done: (() -> Unit)? = null) {
        whenSettled = done
        if (animationsOff) { appear.snap(); open.snap() }
        startTicking()
    }

    private fun startTicking() {
        if (!ticking) {
            ticking = true
            lastFrame = 0L
            Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    /** The card under the pill, in screen pixels. */
    val cardRect: RectF get() = card

    fun bind(content: IslandContent, rect: RectF) {
        media = content.media
        nav = content.nav
        widgetHeight = content.widgetHeight
        torch = content.torch
        hotspot = content.hotspot
        toy = content.toy
        val now = android.os.SystemClock.uptimeMillis()
        // In and out through the bottom of the closed pill; the open list just shows where it is.
        if (!isSheet && content.mascot == Mascot.IN && mascot != Mascot.IN) cameIn = now
        if (!isSheet && content.mascot != Mascot.IN && mascot == Mascot.IN) wentOut = now
        mascot = content.mascot
        petHere = content.petHere
        pill.set(rect)
        val screenW = resources.displayMetrics.widthPixels
        val w = if (widgetHeight > 0f) screenW - 2 * WIDGET_SIDE_DP * d else min(screenW - 24 * d, 380 * d)
        val left = (pill.centerX() - w / 2f).coerceIn(12 * d, maxOf(12 * d, screenW - w - 12 * d))
        // The list starts under the camera: one part for each thing that is on.
        val rows = (if (torch) 1 else 0) + (if (hotspot) 1 else 0) + (if (toy != null) 1 else 0)
        val body = if (widgetHeight > 0f) widgetHeight - pill.height() else
            ((if (nav != null) NAV_DP else 0) + (if (media != null) MEDIA_DP else 0) + rows * ROW_DP + 8) * d
        val x = if (widgetHeight > 0f) WIDGET_SIDE_DP * d else left
        card.set(x, pill.top, x + w, pill.bottom + body)
        setWaving(!isSheet && media?.playing == true && nav == null)
        invalidate()
    }

    fun setWaving(on: Boolean) {
        waving = on && !animationsOff
        if (waving && isAttachedToWindow) startTicking()
    }

    fun show() {
        if (appear.target == 1f) return
        appear.target = 1f
        animateNow()
    }

    fun hide(done: () -> Unit) {
        appear.target = 0f
        animateNow(done)
    }

    fun expand() {
        appear.value = 1f; appear.target = 1f
        open.target = 1f
        animateNow()
    }

    fun collapse(done: () -> Unit) {
        open.target = 0f
        animateNow(done)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isSheet) { appear.value = 1f; appear.target = 1f }
        if (waving) startTicking()
    }

    override fun onDetachedFromWindow() {
        ticking = false
        Choreographer.getInstance().removeFrameCallback(frame)
        super.onDetachedFromWindow()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(origin)
        canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())

        val a = appear.value.coerceIn(0f, 1.05f)
        val o = open.value.coerceIn(0f, 1.04f)
        // Appearing: grows sideways out of the camera.
        val closedW = lerp(pill.height(), pill.width(), a)
        box.set(
            lerp(pill.centerX() - closedW / 2f, card.left, o),
            pill.top,
            lerp(pill.centerX() + closedW / 2f, card.right, o),
            lerp(pill.bottom, card.bottom, o),
        )
        val radius = radius(o, box)
        fill.color = Color.BLACK
        // The widget covers the whole shape once open: the black goes, so no rim is left around it.
        val cover = if (widgetHeight > 0f) (1f - (o - 0.8f) / 0.2f).coerceIn(0f, 1f) else 1f
        fill.alpha = (255 * (a * 3f).coerceIn(0f, 1f) * cover).toInt()
        canvas.drawRoundRect(box, radius, radius, fill)

        canvas.save()
        path.rewind()
        path.addRoundRect(box, radius, radius, Path.Direction.CW)
        canvas.clipPath(path)
        val m = media
        val closedAlpha = ((1f - o * 3f) * a).coerceIn(0f, 1f)
        if (closedAlpha > 0f) drawClosed(canvas, m, closedAlpha)
        val openAlpha = ((o - 0.4f) / 0.6f).coerceIn(0f, 1f)
        // The widget is its own view: the built-in card is drawn only without one.
        if (openAlpha > 0f && widgetHeight == 0f) {
            drawList(canvas, m, openAlpha)
        }
        // The mascot stays through opening and closing: it slides with the left edge instead of fading.
        drawMascot(canvas, (a * 3f).coerceIn(0f, 1f) * cover, o)
        canvas.restore()

        onFirstDraw?.let { onFirstDraw = null; it() }
    }

    /** The shape between the island ([o] = 0) and the opened card ([o] = 1), in screen pixels. */
    fun growth(o: Float, out: RectF) {
        out.set(
            lerp(pill.left, card.left, o),
            pill.top,
            lerp(pill.right, card.right, o),
            lerp(pill.bottom, card.bottom, o),
        )
    }

    fun radius(o: Float, shape: RectF): Float {
        val open = if (widgetHeight > 0f) WIDGET_CORNER_DP else 30
        return min(shape.height() / 2f, lerp(pill.height() / 2f, open * d, o.coerceIn(0f, 1f)))
    }

    /** How many different things are on: the closed pill shows the first and counts the rest. */
    private fun count(m: Any?, n: Any?, torch: Boolean, hotspot: Boolean, toy: Any?) =
        listOf(m != null, n != null, torch, hotspot, toy != null).count { it }

    private val petWidth get() = pill.height() * 0.68f / Pet.aspect

    /**
     * Half the width the closed pill needs for [content] at this height, measured from the middle of the
     * camera [camera] wide on each side: the wider end decides, so the pill stays centred on the hole.
     */
    fun halfNeeded(content: IslandContent, height: Float, camera: Float): Float {
        if (!content.something) return 0f
        val icon = height - 8 * d
        val pet = if (content.mascot == Mascot.IN) height * 0.68f / Pet.aspect + 5 * d else 0f
        val left = 6 * d + pet + icon + 6 * d
        val more = count(content.media, content.nav, content.torch, content.hotspot, content.toy) - 1
        navPaint.textSize = 12 * d
        val info = when {
            content.nav != null -> { navPaint.textSize = 13 * d; navPaint.measureText(content.nav.distance) }
            content.media != null -> BARS_DP * d
            else -> min(navPaint.measureText(label(content.torch, content.hotspot, content.toy)), LABEL_DP * d)
        }
        val right = info + (if (more > 0) BADGE_DP * d + 6 * d else 0f) + 10 * d
        return camera + maxOf(left, right)
    }

    private fun label(torch: Boolean, hotspot: Boolean, toy: GlyphToy?): String = when {
        torch -> context.getString(R.string.island_torch)
        hotspot -> context.getString(R.string.island_hotspot)
        else -> toy?.name.orEmpty()
    }

    /** One thing on each side of the camera: the foremost one's picture and state, and "+N" for the rest. */
    private fun drawClosed(c: Canvas, m: NowPlaying?, alpha: Float) {
        val n = nav
        val more = count(m, n, torch, hotspot, toy) - 1
        if (more < 0) return
        val size = pill.height() - 8 * d
        val room = if (mascot == Mascot.IN) petWidth + 5 * d else 0f
        art.set(box.left + 6 * d + room, pill.top + 4 * d, box.left + 6 * d + room + size, pill.top + 4 * d + size)
        val cy = pill.centerY()
        var end = box.right - 10 * d
        if (more > 0) {
            badge.set(end - BADGE_DP * d, cy - 8 * d, end, cy + 8 * d)
            fill.color = 0xFF2A2A2E.toInt()
            fill.alpha = (255 * alpha).toInt()
            c.drawRoundRect(badge, 8 * d, 8 * d, fill)
            navPaint.textSize = 11 * d
            navPaint.alpha = (255 * alpha).toInt()
            val text = "+$more"
            c.drawText(text, badge.centerX() - navPaint.measureText(text) / 2f, cy - (navPaint.ascent() + navPaint.descent()) / 2f, navPaint)
            end = badge.left - 6 * d
        }
        fun words(text: String, textSize: Float) {
            navPaint.textSize = textSize
            navPaint.alpha = (255 * alpha).toInt()
            val cut = TextUtils.ellipsize(text, navPaint, LABEL_DP * d, TextUtils.TruncateAt.END).toString()
            c.drawText(cut, end - navPaint.measureText(cut), cy - (navPaint.ascent() + navPaint.descent()) / 2f, navPaint)
        }
        when {
            n != null -> { drawArrow(c, n, art, alpha); words(n.distance, 13 * d) }
            m != null -> { drawArt(c, m, art, size / 2f, alpha); drawBars(c, m, end, size, alpha) }
            else -> {
                if (torch) drawTorch(c, art.centerX(), cy, size * 0.8f, alpha)
                else if (hotspot) drawAp(c, art.centerX(), cy, size * 0.8f, alpha)
                else toy?.let { drawToy(c, it, art.centerX(), cy, size, alpha) }
                words(label(torch, hotspot, toy), 12 * d)
            }
        }
    }

    /** Level bars ending at [end]: they move while playing and rest when paused. */
    private fun drawBars(c: Canvas, m: NowPlaying, end: Float, size: Float, alpha: Float) {
        val barW = 2.5f * d
        var x = end - BARS_DP * d
        fill.color = m.tint
        fill.alpha = (255 * alpha).toInt()
        val t = android.os.SystemClock.uptimeMillis() % 100_000L / 1000f
        for (i in 0 until 4) {
            val k = when {
                !m.playing -> 0.2f
                waving -> 0.55f + 0.3f * sin(t * BAR_SPEED[i] + i * 1.7f) + 0.15f * sin(t * BAR_SPEED[i] * 2.3f + i)
                else -> BAR_REST[i]
            }
            val h = maxOf(barW, size * 0.62f * k)
            c.drawRoundRect(x, pill.centerY() - h / 2f, x + barW, pill.centerY() + h / 2f, barW / 2f, barW / 2f, fill)
            x += barW + 2 * d
        }
    }

    /**
     * The mascot's place is the pill's left end, closed or open. Home: it leaves through the bottom and
     * comes back the same way. While it is not in, the open list keeps a faint shape of it to call it back.
     */
    private fun drawMascot(c: Canvas, alpha: Float, o: Float) {
        petHit.setEmpty()
        val leaving = android.os.SystemClock.uptimeMillis() - wentOut < PET_DOOR_MS
        if (isSheet && (petHere || mascot == Mascot.IN) && widgetHeight == 0f) petHit.set(box.left, pill.top, box.left + petWidth + 28 * d, pill.bottom + 4 * d)
        val x = box.left + 7 * d + 9 * d * o.coerceIn(0f, 1f)
        if (mascot == Mascot.IN || leaving) drawPet(c, x, alpha)
        else if (isSheet && petHere && widgetHeight == 0f) {
            val width = petWidth
            Pet.draw(context, c, x + width / 2f, pill.bottom - pill.height() * 0.16f, width, alpha = alpha * o.coerceIn(0f, 1f) * 0.3f)
        }
    }

    /** The toy's own picture, or a small square of LED dots when it has none. */
    private fun drawToy(c: Canvas, running: GlyphToy, cx: Float, cy: Float, s: Float, alpha: Float) {
        val icon = running.icon
        if (icon != null) {
            icon.setBounds((cx - s / 2).toInt(), (cy - s / 2).toInt(), (cx + s / 2).toInt(), (cy + s / 2).toInt())
            icon.alpha = (255 * alpha).toInt()
            icon.draw(c)
            return
        }
        fill.color = Color.WHITE
        fill.alpha = (255 * alpha).toInt()
        for (i in -1..1) for (j in -1..1) c.drawCircle(cx + i * s * 0.3f, cy + j * s * 0.3f, s * 0.11f, fill)
    }

    /**
     * The companion at home: it waves, blinks, steps, smiles, sits and hails at a few frames a
     * second, which is all pixel art needs.
     */
    private fun drawPet(c: Canvas, left: Float, alpha: Float) {
        val width = petWidth
        // Counted from when it got home, so the cycle starts at its beginning.
        val tick = ((android.os.SystemClock.uptimeMillis() - cameIn) / PET_FRAME_MS % 64).toInt()
        val wave = if (tick in 4..9 || tick in 40..45) (if (tick % 2 == 0) 1f else -0.4f) else 0f
        val stride = if (tick in 16..23 || tick in 40..45) (tick % 8 + 1) * 0.5f else 0f
        val face = when (tick) { in 24..27 -> -1f; in 28..30 -> 1f; in 56..58 -> 1f; in 59..61 -> -1f; else -> 0f }
        val sit = if (tick in 48..54) 0.7f else 0f
        val raise = if (tick in 56..61) (if (tick % 2 == 0) 1f else 0.6f) else 0f
        // Through the door: up from under the lower edge, or down out of it.
        val rest = pill.bottom - pill.height() * 0.16f
        val below = pill.bottom + width * Pet.aspect
        val now = android.os.SystemClock.uptimeMillis()
        val coming = (now - cameIn) / PET_DOOR_MS.toFloat()
        val going = (now - wentOut) / PET_DOOR_MS.toFloat()
        val away = when {
            animationsOff -> 0f
            mascot != Mascot.IN -> going.coerceIn(0f, 1f).let { it * it }
            coming < 1f -> (1f - coming.coerceAtLeast(0f)).let { it * it }
            else -> 0f
        }
        Pet.draw(context, c, left + width / 2f, rest + (below - rest) * away, width, stride = stride,
            face = face, shut = tick == 12 || tick == 14 || tick in 51..52, alpha = alpha, wave = wave,
            happy = tick in 4..11 || tick in 56..63, sit = sit, raise = raise)
        if (!animationsOff && appear.target == 1f) {
            if (coming < 1f || (mascot != Mascot.IN && going < 1f)) postInvalidateOnAnimation() else postInvalidateDelayed(PET_FRAME_MS)
        }
    }

    /** A hand torch: lamp head, body, three rays. */
    private fun drawTorch(c: Canvas, cx: Float, cy: Float, s: Float, alpha: Float) {
        fill.color = 0xFFFFD45A.toInt()
        fill.alpha = (255 * alpha).toInt()
        path.rewind()
        path.moveTo(cx - s * 0.3f, cy - s * 0.12f)
        path.lineTo(cx + s * 0.3f, cy - s * 0.12f)
        path.lineTo(cx + s * 0.16f, cy + s * 0.1f)
        path.lineTo(cx - s * 0.16f, cy + s * 0.1f)
        path.close()
        c.drawPath(path, fill)
        c.drawRoundRect(cx - s * 0.16f, cy + s * 0.1f, cx + s * 0.16f, cy + s * 0.5f, s * 0.06f, s * 0.06f, fill)
        for (i in -1..1) {
            val x = cx + i * s * 0.22f
            c.drawRoundRect(x - s * 0.04f, cy - s * 0.46f + abs(i) * s * 0.06f, x + s * 0.04f, cy - s * 0.24f + abs(i) * s * 0.06f, s * 0.04f, s * 0.04f, fill)
        }
    }

    /** An access point: a dot with two waves above it. */
    private fun drawAp(c: Canvas, cx: Float, cy: Float, s: Float, alpha: Float) {
        fill.color = 0xFF5AC8FA.toInt()
        fill.alpha = (255 * alpha).toInt()
        val base = cy + s * 0.3f
        c.drawCircle(cx, base, s * 0.1f, fill)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = s * 0.12f
        fill.strokeCap = Paint.Cap.ROUND
        for (r in floatArrayOf(0.34f, 0.62f)) c.drawArc(cx - s * r, base - s * r, cx + s * r, base + s * r, 225f, 90f, false, fill)
        fill.style = Paint.Style.FILL
    }

    /** Everything that is on, one under the other: route, music, then the switches. */
    private fun drawList(c: Canvas, m: NowPlaying?, alpha: Float) {
        torchOff.setEmpty(); hotspotOpen.setEmpty(); toysOpen.setEmpty(); navHit.setEmpty(); playerHit.setEmpty()
        prev.setEmpty(); play.setEmpty(); next.setEmpty()
        var y = pill.bottom + 4 * d
        var first = true
        fun part(height: Int, draw: (top: Float) -> Unit) {
            if (!first) {
                fill.color = Color.WHITE
                fill.alpha = (30 * alpha).toInt()
                c.drawRect(card.left + 18 * d, y, card.right - 18 * d, y + d, fill)
            }
            first = false
            draw(y)
            y += height * d
        }
        nav?.let { n -> part(NAV_DP) { top -> navHit.set(card.left, top, card.right, top + NAV_DP * d); drawNav(c, n, top, alpha) } }
        if (m != null) part(MEDIA_DP) { top -> playerHit.set(card.left, top, card.right, top + MEDIA_DP * d); drawPlayer(c, m, top, alpha) }
        fun row(label: String, button: Int, hit: RectF, icon: (Float, Float) -> Unit) = part(ROW_DP) { top ->
            val cy = top + ROW_DP * d / 2f
            icon(card.left + 34 * d, cy)
            titlePaint.alpha = (255 * alpha).toInt()
            val base = cy - (titlePaint.ascent() + titlePaint.descent()) / 2f
            c.drawText(TextUtils.ellipsize(label, titlePaint, card.width() - 58 * d - 104 * d, TextUtils.TruncateAt.END).toString(), card.left + 58 * d, base, titlePaint)
            hit.set(card.right - 96 * d, cy - 18 * d, card.right - 16 * d, cy + 18 * d)
            fill.color = 0xFF2A2A2E.toInt()
            fill.alpha = (255 * alpha).toInt()
            c.drawRoundRect(hit, 18 * d, 18 * d, fill)
            val text = context.getString(button)
            c.drawText(text, hit.centerX() - titlePaint.measureText(text) / 2f, base, titlePaint)
        }
        toy?.let { running -> row(running.name, R.string.island_toys, toysOpen) { x, cy -> drawToy(c, running, x, cy, 26 * d, alpha) } }
        if (torch) row(context.getString(R.string.island_torch), R.string.island_off, torchOff) { x, cy -> drawTorch(c, x, cy, 24 * d, alpha) }
        if (hotspot) row(context.getString(R.string.island_hotspot), R.string.island_open, hotspotOpen) { x, cy -> drawAp(c, x, cy, 24 * d, alpha) }
    }

    private fun drawArrow(c: Canvas, n: NavInfo, r: RectF, alpha: Float) {
        val b = n.arrow ?: return
        image.alpha = (255 * alpha).toInt()
        // Maps draws the arrow in its own colour; white reads on black.
        image.colorFilter = white
        c.drawBitmap(b, null, r, image)
        image.colorFilter = null
    }

    private fun drawNav(c: Canvas, n: NavInfo, top: Float, alpha: Float) {
        art.set(card.left + 18 * d, top + 12 * d, card.left + 70 * d, top + 64 * d)
        drawArrow(c, n, art, alpha)
        val textX = art.right + 16 * d
        val textW = card.right - 18 * d - textX
        fun line(text: String, paint: TextPaint, y: Float) {
            paint.alpha = (255 * alpha).toInt()
            c.drawText(TextUtils.ellipsize(text, paint, textW, TextUtils.TruncateAt.END).toString(), textX, y, paint)
        }
        navPaint.textSize = 22 * d
        line(n.distance, navPaint, top + 26 * d)
        line(n.instruction, titlePaint, top + 48 * d)
        line(n.remaining, artistPaint, top + 67 * d)
    }

    private fun drawArt(c: Canvas, m: NowPlaying?, r: RectF, corner: Float, alpha: Float) {
        val b = m?.art
        if (b == null) {
            fill.color = 0xFF2A2A2E.toInt()
            fill.alpha = (255 * alpha).toInt()
            c.drawRoundRect(r, corner, corner, fill)
            return
        }
        c.save()
        artClip.rewind()
        artClip.addRoundRect(r, corner, corner, Path.Direction.CW)
        c.clipPath(artClip)
        image.alpha = (255 * alpha).toInt()
        val side = min(b.width, b.height)
        artSrc.set((b.width - side) / 2, (b.height - side) / 2, (b.width + side) / 2, (b.height + side) / 2)
        c.drawBitmap(b, artSrc, r, image)
        c.restore()
    }

    private fun drawPlayer(c: Canvas, m: NowPlaying, top: Float, alpha: Float) {
        art.set(card.left + 18 * d, top + 8 * d, card.left + 74 * d, top + 64 * d)
        drawArt(c, m, art, 12 * d, alpha)
        val textX = art.right + 14 * d
        val textW = card.right - 18 * d - textX
        titlePaint.alpha = (255 * alpha).toInt()
        artistPaint.alpha = (255 * alpha).toInt()
        c.drawText(TextUtils.ellipsize(m.title, titlePaint, textW, TextUtils.TruncateAt.END).toString(), textX, art.centerY() - 4 * d, titlePaint)
        c.drawText(TextUtils.ellipsize(m.artist, artistPaint, textW, TextUtils.TruncateAt.END).toString(), textX, art.centerY() + 17 * d, artistPaint)
        drawControls(c, m, art.bottom + 8 * d + 24 * d, alpha)
    }

    private fun drawControls(c: Canvas, m: NowPlaying?, cy: Float, alpha: Float) {
        val cx = card.centerX()
        prev.set(cx - 100 * d, cy - 24 * d, cx - 52 * d, cy + 24 * d)
        play.set(cx - 24 * d, cy - 24 * d, cx + 24 * d, cy + 24 * d)
        next.set(cx + 52 * d, cy - 24 * d, cx + 100 * d, cy + 24 * d)
        fill.color = Color.WHITE
        fill.alpha = (255 * alpha).toInt()
        drawSkip(c, prev.centerX(), cy, -1f)
        drawSkip(c, next.centerX(), cy, 1f)
        if (m?.playing == true) {
            c.drawRoundRect(cx - 9 * d, cy - 11 * d, cx - 3 * d, cy + 11 * d, 2 * d, 2 * d, fill)
            c.drawRoundRect(cx + 3 * d, cy - 11 * d, cx + 9 * d, cy + 11 * d, 2 * d, 2 * d, fill)
        } else {
            triangle(c, cx + 2 * d, cy, 22 * d, 1f)
        }
    }

    private fun triangle(c: Canvas, cx: Float, cy: Float, size: Float, dir: Float) {
        path.rewind()
        path.moveTo(cx - dir * size * 0.4f, cy - size / 2f)
        path.lineTo(cx + dir * size * 0.45f, cy)
        path.lineTo(cx - dir * size * 0.4f, cy + size / 2f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun drawSkip(c: Canvas, cx: Float, cy: Float, dir: Float) {
        triangle(c, cx - dir * 3 * d, cy, 16 * d, dir)
        val x = cx + dir * 8 * d
        c.drawRoundRect(x - 1.5f * d, cy - 8 * d, x + 1.5f * d, cy + 8 * d, 1.5f * d, 1.5f * d, fill)
    }

    private var downX = 0f
    private var downY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX
        val y = e.rawY
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = x; downY = y
            if (isSheet && !card.contains(x, y)) onClose?.invoke()
            return true
        }
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val dx = x - downX
        // The hidden island answers to a shorter swipe.
        val slop = (if (!isSheet && appear.target == 0f) 10 else 18) * d
        val moved = abs(dx) > slop || abs(y - downY) > slop
        if (!isSheet) {
            if (!moved) onTapPill?.invoke(x)
            // Starting on the left half and going right (or the mirror image) is "from the end inwards".
            else if (abs(dx) > abs(y - downY)) onSwipe?.invoke((downX < pill.centerX()) == (dx > 0))
            return true
        }
        if (moved || !card.contains(downX, downY) || open.target == 0f) return true
        val m = media
        val buttons = widgetHeight == 0f && m != null
        if (widgetHeight > 0f) return true
        when {
            petHit.contains(x, y) -> onPet?.invoke()
            torchOff.contains(x, y) -> onTorchOff?.invoke()
            hotspotOpen.contains(x, y) -> onHotspot?.invoke()
            toysOpen.contains(x, y) -> onToys?.invoke()
            buttons && prev.contains(x, y) -> m?.controls?.skipToPrevious()
            buttons && next.contains(x, y) -> m?.controls?.skipToNext()
            buttons && play.contains(x, y) -> if (m?.playing == true) m.controls?.pause() else m?.controls?.play()
            navHit.contains(x, y) -> onOpenNav?.invoke()
            playerHit.contains(x, y) -> onOpenPlayer?.invoke()
        }
        return true
    }

    companion object {
        /** Margin of the opened widget from the screen's sides. */
        const val WIDGET_SIDE_DP = 8
        const val WIDGET_CORNER_DP = 28
        private const val ROW_DP = 52
        private const val NAV_DP = 76
        private const val MEDIA_DP = 128
        /** The closed pill: width of the level bars, of the "+N" chip, and the most a name may take. */
        private const val BARS_DP = 16
        private const val BADGE_DP = 22
        private const val LABEL_DP = 88
        private const val PET_FRAME_MS = 140L
        private const val PET_DOOR_MS = 200L
        private val BAR_SPEED = floatArrayOf(7.1f, 9.3f, 6.2f, 8.4f)
        private val BAR_REST = floatArrayOf(0.45f, 0.95f, 0.65f, 0.8f)
    }
}
