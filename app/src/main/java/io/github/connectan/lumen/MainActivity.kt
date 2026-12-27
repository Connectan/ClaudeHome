package io.github.connectan.lumen

import android.appwidget.AppWidgetHostView
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalView
import io.github.connectan.lumen.data.WidgetItem
import io.github.connectan.lumen.data.addPageWidget
import io.github.connectan.lumen.data.addSideWidget
import io.github.connectan.lumen.data.normalized
import io.github.connectan.lumen.system.Haptics
import io.github.connectan.lumen.system.Sys
import io.github.connectan.lumen.ui.LauncherRoot
import io.github.connectan.lumen.ui.LauncherState
import io.github.connectan.lumen.ui.LumenTheme
import io.github.connectan.lumen.ui.Screen
import io.github.connectan.lumen.ui.WidgetActions
import io.github.connectan.lumen.ui.WidgetTarget
import io.github.connectan.lumen.island.AppGuard
import io.github.connectan.lumen.island.IslandBus
import java.util.Locale
import kotlin.math.ceil

/** The only activity: Home. The window is transparent so the system wallpaper shows through. */
class MainActivity : ComponentActivity(), WidgetActions {
    private var state: LauncherState? = null
    private val wallpaperDarkText = mutableStateOf(false)
    private var locale: Locale? = null
    private var openSettingsOnStart = false

    /** A widget id waiting for the bind permission or its configuration screen. */
    private var pending: Pair<Int, WidgetTarget>? = null
    private lateinit var bindLauncher: ActivityResultLauncher<Intent>

    private val wallpaperListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) wallpaperDarkText.value = supportsDarkText(colors)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Languages.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        locale = resources.configuration.locales[0]
        openSettingsOnStart = isSettingsEntry(intent)
        val g = graph
        val initial = g.settings.currentBlocking()

        bindLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val p = pending ?: return@registerForActivityResult
            if (r.resultCode == RESULT_OK) configureOrPlace(p.first, p.second) else cancelPending()
        }

        // Label color follows the wallpaper; updated by callback, never polled.
        val wm = WallpaperManager.getInstance(this)
        wallpaperDarkText.value = supportsDarkText(runCatching { wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull())
        wm.addOnColorsChangedListener(wallpaperListener, Handler(Looper.getMainLooper()))

        setContent {
            val settings by g.settings.flow.collectAsState(initial = initial)
            LumenTheme(settings) {
                val scope = rememberCoroutineScope()
                val view = LocalView.current
                val st = remember {
                    LauncherState(g, scope, Haptics(this, view), view).also {
                        it.systemAnimationsOff = Sys.animationsOff(this)
                        it.widgetActions = this
                        if (openSettingsOnStart) it.openSettings()
                    }
                }
                SideEffect { state = st }
                LauncherRoot(st, settings, wallpaperDarkText.value, window)
            }
        }
    }

    // ── refresh rate ────────────────────────────────────────────────────────
    // Full rate while the screen is being touched and for a moment after (animations settling);
    // otherwise the system decides, so an idle Home costs nothing extra.

    private val rate = Handler(Looper.getMainLooper())
    private val relax = Runnable { setMode(0) }

    @Suppress("DEPRECATION")
    private fun boost(forMs: Long?) {
        rate.removeCallbacks(relax)
        val d = windowManager.defaultDisplay
        val best = d.supportedModes
            .filter { it.physicalWidth == d.mode.physicalWidth && it.physicalHeight == d.mode.physicalHeight }
            .maxByOrNull { it.refreshRate }
        setMode(best?.modeId ?: 0)
        if (forMs != null) rate.postDelayed(relax, forMs)
    }

    private fun setMode(id: Int) {
        val lp = window.attributes
        if (lp.preferredDisplayModeId == id) return
        lp.preferredDisplayModeId = id
        window.attributes = lp
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> boost(null)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> boost(SETTLE_MS)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onStart() {
        super.onStart()
        graph.widgets.startListening()   // widgets update only while Home is visible
    }

    override fun onStop() {
        graph.widgets.stopListening()
        AppGuard.left()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        state?.systemAnimationsOff = Sys.animationsOff(this)
        boost(SETTLE_MS) // returning from an app animates too
        IslandBus.home = true
        AppGuard.resume(this) // back from PayPay: accessibility as it was
    }

    override fun onPause() {
        IslandBus.home = false
        super.onPause()
    }

    /** Split screen: Home may stay resumed while another app is the one being used. */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        IslandBus.home = isTopResumedActivity
    }

    /** Home pressed while Home is showing, or the "Claude Home settings" icon tapped. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isSettingsEntry(intent)) state?.openSettings() else state?.onHome()
    }

    private fun isSettingsEntry(i: Intent?) = i?.component?.className?.endsWith("SettingsEntry") == true

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val l = newConfig.locales[0]
        if (l != locale) {
            locale = l
            graph.apps.reload() // labels and search forms follow the language
        }
    }

    override fun onDestroy() {
        WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallpaperListener)
        super.onDestroy()
    }

    // ── widgets ─────────────────────────────────────────────────────────────

    override fun requestAddWidget(info: AppWidgetProviderInfo, target: WidgetTarget) {
        val w = graph.widgets
        val id = w.allocate()
        pending = id to target
        if (w.manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) {
            configureOrPlace(id, target)
        } else {
            // System dialog: "Allow Claude Home to create widgets?"
            bindLauncher.launch(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile),
            )
        }
    }

    override fun reconfigureWidget(widgetId: Int) {
        pending = null
        // The host starts the configure screen through the system, so it also works for
        // non-exported activities and work-profile widgets.
        runCatching { graph.widgets.host.startAppWidgetConfigureActivityForResult(this, widgetId, 0, REQ_RECONFIGURE, null) }
    }

    private fun configureOrPlace(id: Int, target: WidgetTarget) {
        val info = graph.widgets.info(id) ?: return cancelPending()
        val optional = (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0
        if (info.configure != null && !optional) {
            pending = id to target
            try {
                graph.widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIGURE, null)
            } catch (e: Exception) {
                place(id, target)
            }
        } else {
            place(id, target)
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIGURE) {
            val p = pending ?: return
            if (resultCode == RESULT_OK) place(p.first, p.second) else cancelPending()
        }
    }

    private companion object {
        const val SETTLE_MS = 2500L
        const val REQ_CONFIGURE = 0x51
        const val REQ_RECONFIGURE = 0x52
    }

    private fun place(id: Int, target: WidgetTarget) {
        pending = null
        val g = graph
        val info = g.widgets.info(id) ?: return
        val s = g.currentSettings.value
        val dm = resources.displayMetrics
        val minHDp = info.minHeight / dm.density
        // Same rule as stock launchers: the widget's preferred cell count, and never less than its minimum height.
        val targetCells = if (Build.VERSION.SDK_INT >= 31) info.targetCellHeight else 0
        val pad = AppWidgetHostView.getDefaultPaddingForWidget(this, info.provider, null)
        val needDp = minHDp + (pad.top + pad.bottom) / dm.density
        // Height of one Home grid row: the screen minus status bar, dock and navigation (about 180 dp).
        val cellDp = ((resources.configuration.screenHeightDp - 180f) / s.rows).coerceAtLeast(60f)
        val item = WidgetItem(
            widgetId = id,
            provider = info.provider.flattenToString(),
            rows = maxOf(targetCells, ceil(needDp / cellDp).toInt()).coerceIn(1, (s.rows - 1).coerceAtLeast(1)),
            heightDp = maxOf(needDp + 16f, targetCells * 100f).toInt().coerceIn(96, 520),
        )
        g.layout.update {
            when (target) {
                is WidgetTarget.Home -> it.addPageWidget(target.page, item).normalized(s.rows, s.cols, s.dockCount)
                WidgetTarget.Side -> it.addSideWidget(item)
            }
        }
        state?.let { st ->
            st.screen = Screen.HOME
            st.settingsSection = null
        }
    }

    private fun cancelPending() {
        pending?.let { graph.widgets.delete(it.first) }
        pending = null
    }

    private fun supportsDarkText(c: WallpaperColors?): Boolean {
        if (c == null) return false
        return if (Build.VERSION.SDK_INT >= 31) {
            (c.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
        } else {
            c.primaryColor.luminance() > 0.6f
        }
    }
}

