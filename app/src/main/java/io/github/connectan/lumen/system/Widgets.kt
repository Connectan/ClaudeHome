package io.github.connectan.lumen.system

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.hypot

/**
 * App widget hosting. The host only listens for widget updates while Home is visible
 * (start/stop are tied to the activity), so hidden widgets cost nothing.
 */
class WidgetHostManager(private val ctx: Context) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(ctx)
    private val _changed = MutableStateFlow(0)

    /** Bumped when installed widget providers change (an app with widgets was updated or removed). */
    val changed: StateFlow<Int> = _changed

    val host: AppWidgetHost = object : AppWidgetHost(ctx, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            LumenWidgetView(context)

        override fun onProvidersChanged() {
            _changed.value++
        }
    }

    fun info(id: Int): AppWidgetProviderInfo? = try { manager.getAppWidgetInfo(id) } catch (e: Exception) { null }

    /** All widget providers, in every profile, sorted by app then widget name. */
    fun providers(): List<AppWidgetProviderInfo> {
        val la = ctx.getSystemService(LauncherApps::class.java)
        val pm = ctx.packageManager
        return la.profiles.flatMap { manager.getInstalledProvidersForProfile(it) }
            .sortedWith(compareBy({ appLabel(it) }, { it.loadLabel(pm) }))
    }

    fun appLabel(info: AppWidgetProviderInfo): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString()
    } catch (e: Exception) {
        info.provider.packageName
    }

    fun allocate(): Int = host.allocateAppWidgetId()
    fun delete(id: Int) = try { host.deleteAppWidgetId(id) } catch (_: Exception) {}

    /** Drops widget ids the host holds but the layout no longer references (e.g. after an import). */
    fun prune(used: Set<Int>) {
        try { host.appWidgetIds.filter { it !in used }.forEach(::delete) } catch (_: Exception) {}
    }

    fun startListening() = try { host.startListening() } catch (_: Exception) {}
    fun stopListening() = try { host.stopListening() } catch (_: Exception) {}

    companion object {
        const val HOST_ID = 0x4C55
    }
}

/**
 * Widget view that reports a long press (for its menu) without breaking the widget's own taps
 * and scrolling. The long-press check is a one-shot delay during a touch, cancelled on move/up.
 */
class LumenWidgetView(context: Context) : AppWidgetHostView(context) {
    var onLongPress: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val check = Runnable {
        fired = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress?.invoke()
        cancelLongPress()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        return fired
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        // Taken even where the widget has nothing to press: otherwise nothing more of this finger is
        // heard (that it moved, lifted, or the page took it), and every touch ends up a long press.
        return fired || super.onTouchEvent(ev) || onLongPress != null
    }

    private fun track(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                downX = ev.rawX; downY = ev.rawY
                handler.removeCallbacks(check)
                if (onLongPress != null) handler.postDelayed(check, ViewConfiguration.getLongPressTimeout().toLong())
            }
            // On the screen, not in the view: a page being swiped carries the view along with the finger.
            MotionEvent.ACTION_MOVE -> if (hypot(ev.rawX - downX, ev.rawY - downY) > slop) handler.removeCallbacks(check)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(check)
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(check)
        super.onDetachedFromWindow()
    }
}
