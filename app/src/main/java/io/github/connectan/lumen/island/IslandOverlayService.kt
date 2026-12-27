package io.github.connectan.lumen.island

import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import io.github.connectan.lumen.BuildConfig
import io.github.connectan.lumen.R
import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.appwidget.AppWidgetHostView
import android.os.PowerManager
import android.os.SystemClock
import android.widget.FrameLayout
import android.app.KeyguardManager
import android.database.ContentObserver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.camera2.CameraManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * Draws the island over other apps, around the camera. It is an accessibility service only because
 * that is the one overlay allowed to cover the status bar and receive taps there. It cannot read
 * window content, and it subscribes to nothing except "a window opened", and that only while the
 * card is open (to close it when its widget opens the app). No window exists unless something is
 * playing, Maps is navigating, the torch or hotspot is on, or (mascot switched on) Home is in front.
 */
class IslandOverlayService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var settings = LumenSettings()
    private lateinit var wm: WindowManager

    private var pill: IslandView? = null
    private var sheet: FrameLayout? = null
    private var card: IslandView? = null
    private var sheetWidget: AppWidgetHostView? = null
    private var sheetPkg: String? = null
    private var widgets: IslandWidget? = null
    /** Swiped away: only an invisible spot on the camera is left, to swipe it back. */
    private var dismissed = false
    /** The mascot was put away along with it, and comes back with it. */
    private var tucked = false
    private var wasPlaying = false
    private val torches = HashSet<String>()
    private var hotspot = false
    /** Nothing edition: the toy running now, and the look for it that is under way (if any). */
    private var toy: GlyphToy? = null
    private var toyOn = false
    private var toyCheck: Job? = null
    /** When Home last came to the front and looked for a toy (so that coming back often costs nothing). */
    private var homeLook = 0L
    private var wasHome = false
    /** Nothing's toy manager changed something: look again. No loop, only the system telling us. */
    private val toyChange = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { if (toyOn) lookForToy(300L, 1200L) }
    }
    /** The pill window is only the invisible swipe spot at the moment. */
    private var spotOnly = false
    private val foldMascot = Runnable { IslandBus.mascot = Mascot.AWAY }

    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (if (enabled) torches.add(cameraId) else torches.remove(cameraId)) refresh()
        }
    }

    private val accessPoint = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val on = intent.getIntExtra("wifi_state", 0) == AP_ENABLED
            if (on != hotspot) { hotspot = on; refresh() }
        }
    }
    /**
     * The session that was just playing. A paused one is shown only if it is this very session, and
     * only for a moment: players keep a paused session alive long after their app was closed, and
     * some (Spotify) make a new paused one a few seconds after being swiped away.
     */
    private var recent: Any? = null
    /** When [recent] paused. Wall time including sleep: a posted delay stands still while the phone sleeps. */
    private var pausedAt = 0L
    private val expirePaused: Runnable = Runnable {
        // Not from under the user's finger: wait while the card is open.
        if (sheet != null) { pausedAt = SystemClock.elapsedRealtime(); main.postDelayed(expirePaused, PAUSED_MS) }
        else { recent = null; refresh() }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    override fun onServiceConnected() {
        wm = getSystemService(WindowManager::class.java)
        widgets = IslandWidget(this)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch { graph.settings.flow.collect { settings = it; refresh() } }
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        IslandBus.listener = { refresh() }
        watchWindows(false)
        if (BuildConfig.NOTHING) runCatching { contentResolver.registerContentObserver(GlyphToys.PROVIDER, true, toyChange) }
        getSystemService(CameraManager::class.java).registerTorchCallback(torch, main)
        // Sticky where the system keeps the last state; otherwise the next change tells.
        ContextCompat.registerReceiver(this, accessPoint, IntentFilter(AP_CHANGED), ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    private fun shutdown() {
        if (scope == null) return
        scope?.cancel(); scope = null
        IslandBus.listener = null
        runCatching { unregisterReceiver(screen) }
        runCatching { contentResolver.unregisterContentObserver(toyChange) }
        runCatching { unregisterReceiver(accessPoint) }
        getSystemService(CameraManager::class.java).unregisterTorchCallback(torch)
        main.removeCallbacksAndMessages(null)
        remove(pill); pill = null
        removeSheet()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Subscribed only for the apps AppGuard names, and, while the card is open, for any app:
        // a tap in the widget brought its app to the front.
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // Opened from somewhere other than Home (a notification, recents): switches this service off too.
        if (event.packageName?.toString() in AppGuard.PACKAGES && AppGuard.pause(this)) return
        if (event.packageName?.toString() == sheetPkg && event.className?.contains("Activity") == true) collapse()
    }

    /**
     * Nothing edition only (the other edition's service does not ask to hear keys). Every key is passed
     * on untouched; the Glyph button is the one the toy look is tied to. Quick: the system waits for this.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (BuildConfig.NOTHING && event.scanCode == GLYPH_SCAN_CODE && event.repeatCount == 0) main.post { glyphButton() }
        return false
    }

    override fun onInterrupt() = Unit

    private fun watchWindows(on: Boolean) {
        val info = serviceInfo ?: return
        val guard = AppGuard.allowed(this)
        info.eventTypes = if (on || guard) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        // With the card closed the system only tells about the named apps: nothing else wakes this.
        info.packageNames = if (on) null else if (guard) AppGuard.PACKAGES.toTypedArray() else null
        serviceInfo = info
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refresh()
    }

    private fun content(): IslandContent =
        IslandContent(
            IslandBus.media?.takeIf { it.playing || it.session == recent }, IslandBus.nav,
            torch = torches.isNotEmpty(), hotspot = hotspot, mascot = mascot(), toy = toy,
            petHere = settings.mascot && IslandBus.home,
        )

    /** The mascot as this window sees it: gone whenever another app is in front. */
    private fun mascot() = if (settings.mascot && IslandBus.home) IslandBus.mascot else Mascot.AWAY

    /** Brings the windows in line with what should be visible. Runs only on an event. */
    private fun refresh() {
        if (scope == null) return
        val media = IslandBus.media
        val playing = media?.playing == true
        // Its session is gone (app closed): nothing to keep showing.
        if (media == null || (!playing && media.session != recent)) recent = null
        if (playing) {
            recent = media?.session
            main.removeCallbacks(expirePaused)
        } else if (wasPlaying) {
            pausedAt = SystemClock.elapsedRealtime()
            main.postDelayed(expirePaused, PAUSED_MS)
        }
        wasPlaying = playing
        if (!playing && recent != null && SystemClock.elapsedRealtime() - pausedAt >= PAUSED_MS) recent = null

        // Screen off includes the always-on display: nothing may be drawn there.
        val off = !getSystemService(PowerManager::class.java).isInteractive
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (off) {
            watchToys(false)
            fadeAway()
            return
        }
        // Back on before the fade finished.
        for (v in listOfNotNull(pill, sheet)) { v.animate().cancel(); v.alpha = 1f }
        watchToys(!locked && settings.island)
        // Back on Home (say, from Nothing's toy manager, which does not always tell anyone): one more look.
        val home = IslandBus.home
        if (home && !wasHome && toyOn && SystemClock.elapsedRealtime() - homeLook > HOME_LOOK_GAP_MS) {
            homeLook = SystemClock.elapsedRealtime()
            lookForToy(300L)
        }
        wasHome = home
        val content = content()
        if (!content.something) dismissed = false
        val mascotHere = settings.mascot && IslandBus.home
        val show = IslandBus.preview || content.something || content.mascot != Mascot.AWAY
        if (!settings.island || locked || !portrait || !(show || mascotHere)) {
            removeSheet()
            pill?.let { p -> p.hide { if (pill === p) { remove(p); pill = null } } }
            return
        }
        val rect = pillRect()
        // Swiped away, or nothing to show on Home with the mascot switched on: only the swipe spot.
        spotOnly = !show || (dismissed && !IslandBus.preview && content.mascot == Mascot.AWAY)
        val p = pill ?: newView(expanded = false).also {
            pill = it
            wm.addView(it, params(if (spotOnly) spot(rect) else rect))
        }
        fit(p, rect, content)
        IslandBus.pill.set(rect)
        p.bind(content, rect)
        if (spotOnly) {
            removeSheet()
            p.setWaving(false)
            p.hide { if (pill === p && spotOnly) wm.updateViewLayout(p, params(spot(RectF(IslandBus.pill)))) }
            return
        }
        wm.updateViewLayout(p, params(rect))
        p.show()
        card?.bind(IslandContent(content.media, content.nav, sheetWidget?.layoutParams?.height?.toFloat() ?: 0f, content.torch, content.hotspot, content.mascot, content.toy, content.petHere), rect)
    }

    /**
     * Where the invisible swipe-back target sits: wider than the island and reaching from the top
     * edge to below it, so the finger does not have to land on the camera.
     */
    private fun spot(rect: RectF): RectF {
        val d = resources.displayMetrics.density
        return RectF(rect.left - 24 * d, 0f, rect.right + 24 * d, rect.bottom + 16 * d)
    }

    private fun newView(expanded: Boolean) = IslandView(this, expanded).also { v ->
        v.onTapPill = { x -> tapPill(x) }
        v.onToys = { GlyphToys.openManager(this); collapse() }
        v.onSwipe = { inward -> swipe(inward) }
        v.onTorchOff = { torches.toList().forEach { runCatching { getSystemService(CameraManager::class.java).setTorchMode(it, false) } }; collapse() }
        v.onHotspot = { openHotspot() }
        v.onClose = { collapse() }
        v.onOpenNav = { openApp(route = true) }
        v.onOpenPlayer = { openApp(route = false) }
        v.onPet = { tapOpenPet() }
    }

    private fun tapPill(x: Float) {
        if (spotOnly) return
        val c = content()
        // A tap on the mascot's own end of the island is for the mascot, whatever else is showing.
        val onMascot = x < IslandBus.pill.left + IslandBus.pill.height() * 1.6f
        when {
            onMascot && c.mascot == Mascot.IN -> IslandBus.mascot = Mascot.OUT
            c.something -> expand()
            c.mascot == Mascot.IN -> IslandBus.mascot = Mascot.OUT
            c.mascot == Mascot.OUT -> { IslandBus.foldAfterReturn = false; IslandBus.mascot = Mascot.RETURNING }
        }
    }

    /** The mascot's place in the open list: send it out onto Home, call it back, or call it in. */
    private fun tapOpenPet() {
        when (mascot()) {
            // The list closes first, so that it is seen jumping out of the island.
            Mascot.IN -> collapse { if (IslandBus.home) IslandBus.mascot = Mascot.OUT }
            Mascot.OUT -> { IslandBus.foldAfterReturn = false; IslandBus.mascot = Mascot.RETURNING }
            Mascot.AWAY -> if (settings.mascot && IslandBus.home) IslandBus.mascot = Mascot.IN
            Mascot.RETURNING -> Unit
        }
    }

    /** [inward] puts things away; on the hidden spot any sideways swipe brings something out. */
    private fun swipe(inward: Boolean) {
        val mascotHere = settings.mascot && IslandBus.home
        main.removeCallbacks(foldMascot)
        if (spotOnly) {
            val back = !dismissed || tucked
            dismissed = false
            tucked = false
            if (back && mascotHere) IslandBus.mascot = Mascot.IN
            refresh()
            return
        }
        if (!inward) return
        if (mascotHere && (IslandBus.mascot == Mascot.OUT || IslandBus.mascot == Mascot.RETURNING)) {
            if (content().something) { dismissed = true; tucked = true }
            if (IslandBus.mascot == Mascot.OUT) {
                // It gets back in first; Home says when, and the island folds then.
                IslandBus.foldAfterReturn = true
                IslandBus.mascot = Mascot.RETURNING
                // Folds anyway if Home never answers.
                main.postDelayed(foldMascot, RETURN_LIMIT_MS)
                return
            }
            // Swiped again while it was still on its way: fold now.
            IslandBus.foldAfterReturn = false
        }
        if (mascotHere && IslandBus.mascot != Mascot.AWAY) tucked = true
        if (content().something) dismissed = true
        if (mascotHere) IslandBus.mascot = Mascot.AWAY
        refresh()
    }

    private fun openHotspot() {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        runCatching { startActivity(Intent("android.settings.TETHER_SETTINGS").addFlags(flags)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(flags)) } }
        collapse()
    }

    private fun openApp(route: Boolean) {
        val c = content()
        val target = if (route) c.nav?.open else c.media?.open
        val sent = target != null && runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                target.send(ActivityOptions.makeBasic().apply {
                    pendingIntentBackgroundActivityStartMode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                }.toBundle())
            } else target.send()
        }.isSuccess
        val pkg = c.media?.pkg
        if (!sent && !route && pkg != null) {
            packageManager.getLaunchIntentForPackage(pkg)?.let { runCatching { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        collapse()
    }

    private fun expand() {
        if (sheet != null) return
        val p = pill ?: return
        val content = content()
        if (!content.something) return
        // Opens from exactly where the closed pill is, widened or not.
        val rect = RectF(IslandBus.pill)
        val v = newView(expanded = true)
        val frame = FrameLayout(this)
        frame.addView(v, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        v.bind(content, rect)

        // The player's own widget, when the app has one and music is all there is; otherwise the list.
        val d = resources.displayMetrics.density
        val widthPx = resources.displayMetrics.widthPixels - 2 * IslandView.WIDGET_SIDE_DP * d
        val widget = content.media?.takeIf { content.nav == null && !content.torch && !content.hotspot && content.toy == null }
            ?.let { widgets?.create(it.pkg, (widthPx / d).toInt(), WIDGET_DP) }
        if (widget != null) {
            val height = WIDGET_DP * d
            v.bind(IslandContent(content.media, content.nav, height), rect)
            val spec = FrameLayout.LayoutParams(widthPx.toInt(), height.toInt()).apply {
                leftMargin = v.cardRect.left.toInt()
                topMargin = rect.top.toInt()
            }
            frame.addView(widget, spec)
            // The island turns into the widget, which fills the growing shape: scaled to its width, cut off at its bottom edge.
            var shown = height
            var corner = IslandView.WIDGET_CORNER_DP * d
            widget.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, shown.toInt(), corner)
            }
            widget.clipToOutline = true
            widget.alpha = 0f
            widget.pivotX = 0f
            widget.pivotY = 0f
            val shape = RectF()
            v.onProgress = { o ->
                val t = o.coerceIn(0f, 1.04f)
                v.growth(t, shape)
                val k = shape.width() / spec.width
                widget.translationX = shape.left - spec.leftMargin
                widget.translationY = shape.top - spec.topMargin
                widget.scaleX = k
                widget.scaleY = k
                shown = min(spec.height.toFloat(), shape.height() / k)
                corner = v.radius(t, shape) / k
                widget.invalidateOutline()
                widget.alpha = ((t - 0.2f) / 0.6f).coerceIn(0f, 1f)
            }
        }
        sheet = frame
        card = v
        sheetWidget = widget
        sheetPkg = content.media?.pkg
        // The full-screen window takes over once it has drawn, so nothing flickers.
        v.onFirstDraw = { main.post { p.visibility = View.INVISIBLE; p.setWaving(false); v.expand() } }
        wm.addView(frame, params(null))
        if (widget != null) watchWindows(true)
    }

    private fun collapse(then: (() -> Unit)? = null) {
        val frame = sheet ?: return
        val v = card ?: return
        v.collapse {
            pill?.visibility = View.VISIBLE
            pill?.setWaving(IslandBus.media?.playing == true && IslandBus.nav == null && !spotOnly)
            main.postDelayed({ if (sheet === frame) removeSheet(); then?.invoke() }, 32)
        }
    }

    private fun removeSheet() {
        val frame = sheet ?: return
        sheet = null
        card = null
        sheetWidget = null
        sheetPkg = null
        remove(frame)
        widgets?.stop()
        watchWindows(false)
        pill?.visibility = View.VISIBLE
    }

    /**
     * The screen takes a moment to go dark after the power button: the island fades along with it
     * and its windows are removed once it is invisible.
     */
    private fun fadeAway() {
        fun fade(v: View, done: () -> Unit) {
            // Holds on while the screen is still bright, then drops off with it.
            v.animate().alpha(0f).setDuration(settings.islandFadeMs.toLong()).setInterpolator(AccelerateInterpolator(2f)).withEndAction(done)
        }
        sheet?.let { v -> fade(v) { if (sheet === v) removeSheet() } }
        pill?.let { v -> fade(v) { if (pill === v) { remove(v); pill = null } } }
    }

    private fun remove(v: View?) {
        if (v != null && v.isAttachedToWindow) runCatching { wm.removeViewImmediate(v) }
    }

    /** Window for the pill ([rect]) or, with null, the full screen that catches the closing tap. */
    private fun params(rect: RectF?) = WindowManager.LayoutParams(
        rect?.width()?.toInt() ?: WindowManager.LayoutParams.MATCH_PARENT,
        rect?.height()?.toInt() ?: WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = rect?.left?.toInt() ?: 0
        y = rect?.top?.toInt() ?: 0
        if (Build.VERSION.SDK_INT >= 30) {
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        // Full refresh rate for the morph; the window is gone again when it is closed.
        @Suppress("DEPRECATION")
        if (rect == null) preferredRefreshRate = wm.defaultDisplay.supportedModes.maxOf { it.refreshRate }
    }

    /** Pill in screen pixels: centred on the camera hole, moved and sized by the settings. */
    private fun pillRect(): RectF {
        val d = resources.displayMetrics.density
        val dm = resources.displayMetrics
        var cx = dm.widthPixels / 2f
        var cy = 0f
        if (Build.VERSION.SDK_INT >= 30) {
            val insets: WindowInsets = wm.maximumWindowMetrics.windowInsets
            val cut = insets.displayCutout?.boundingRectTop
            if (cut != null && !cut.isEmpty) {
                cx = cut.exactCenterX()
                cy = cut.exactCenterY()
            }
        }
        val h = settings.islandHeight * d
        if (cy == 0f) {
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            cy = if (id > 0) resources.getDimensionPixelSize(id) / 2f else h
        }
        val w = settings.islandWidth * d
        cx += settings.islandX * d
        cy += settings.islandY * d
        return RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /**
     * Whether toys are looked for at all: only while the phone is unlocked with the screen on. Coming
     * into that state, one look; after that, only when the Glyph button is pressed (nothing announces
     * a toy starting or stopping, and there is no loop running in between).
     */
    private fun watchToys(on: Boolean) {
        val wanted = BuildConfig.NOTHING && on && settings.glyphToy && GlyphToys.allowed(this)
        if (wanted == toyOn) return
        toyOn = wanted
        toyCheck?.cancel()
        toyCheck = null
        if (!wanted) { toy = null; return }
        lookForToy(0L)
    }

    /** The Glyph button (scan code 251) was pressed or let go: the toy it started takes a moment to be bound. */
    private fun glyphButton() {
        if (toyOn) lookForToy(400L, 1200L, 2500L)
    }

    /** Looks for the running toy after each of these times (ms from now), and shows what it finds. */
    private fun lookForToy(vararg after: Long) {
        toyCheck?.cancel()
        toyCheck = scope?.launch {
            val packages = withContext(Dispatchers.IO) { GlyphToys.packages(this@IslandOverlayService) }
            var last = 0L
            for (at in after) {
                delay(at - last)
                last = at
                val now = withContext(Dispatchers.IO) { GlyphToys.running(this@IslandOverlayService, packages) }
                if (now?.component != toy?.component) { toy = now; refresh() }
            }
        }
    }

    /** Widens the pill, evenly about the camera, until what it shows sits beside the hole. */
    private fun fit(v: IslandView, rect: RectF, content: IslandContent) {
        val d = resources.displayMetrics.density
        val cut = if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.windowInsets.displayCutout?.boundingRectTop else null
        val camera = if (cut == null || cut.isEmpty) 14 * d else minOf(cut.width() / 2f, 18 * d)
        val centre = rect.centerX()
        val half = minOf(v.halfNeeded(content, rect.height(), camera + 4 * d), centre - 8 * d, resources.displayMetrics.widthPixels - centre - 8 * d)
        if (half > rect.width() / 2f) { rect.left = centre - half; rect.right = centre + half }
    }

    private companion object {
        /** The longest the island waits for the mascot to get back in. */
        const val RETURN_LIMIT_MS = 1500L
        const val WIDGET_DP = 280
        /** Coming back to Home looks for a toy at most this often. */
        const val HOME_LOOK_GAP_MS = 10_000L
        /** The Glyph button on Nothing phones. */
        const val GLYPH_SCAN_CODE = 251
        const val AP_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        const val AP_ENABLED = 13
        /** A paused player stays reachable this long, then the island leaves. */
        const val PAUSED_MS = 20_000L
    }
}
