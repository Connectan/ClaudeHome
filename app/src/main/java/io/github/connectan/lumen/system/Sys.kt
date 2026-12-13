package io.github.connectan.lumen.system

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.AppInfo

/** Thin wrappers around platform calls. Everything here runs only in response to a user action. */
object Sys {

    private fun la(ctx: Context) = ctx.getSystemService(LauncherApps::class.java)

    /** [boundsInView]: icon bounds relative to [view] (the Compose root). */
    private fun screenRect(view: View, boundsInView: Rect?): Rect? {
        if (boundsInView == null) return null
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return Rect(boundsInView).apply { offset(loc[0], loc[1]) }
    }

    /** Opens the app, growing it out of the icon (scale-up from its position). */
    fun launch(view: View, app: AppInfo, boundsInView: Rect?) {
        val ctx = view.context
        val opts = boundsInView?.let {
            ActivityOptions.makeScaleUpAnimation(view, it.left, it.top, it.width(), it.height()).toBundle()
        }
        try {
            la(ctx).startMainActivity(app.component, app.user, screenRect(view, boundsInView), opts)
        } catch (e: Exception) {
            Toast.makeText(ctx, R.string.launch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // ── split screen / floating window ──────────────────────────────────────

    /** WindowConfiguration.WINDOWING_MODE_FREEFORM (not in the public SDK). */
    private const val WINDOWING_MODE_FREEFORM = 5

    /**
     * Nothing OS has its own "pop-up view": windowing mode 101, the one its launcher uses. Plain
     * freeform is off on those phones, so it is tried first.
     */
    private const val WINDOWING_MODE_NOTHING_POPUP = 101
    private const val WINDOWING_MODE_FULLSCREEN = 1
    /** Long enough for the app's window to be up before it is switched to the pop-up. */
    private const val POPUP_SWITCH_MS = 700L

    private fun nothingPopup(ctx: Context): Boolean =
        Build.MANUFACTURER.equals("Nothing", ignoreCase = true) && ctx.packageManager.hasSystemFeature("com.nothing.feature")

    /** True when the system can show apps in free-floating windows (often a developer option on phones). */
    fun freeformSupported(ctx: Context): Boolean =
        nothingPopup(ctx) || ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT) ||
            // Developer option "Enable freeform windows" (Settings.Global key, hidden in the SDK).
            Settings.Global.getInt(ctx.contentResolver, "enable_freeform_support", 0) != 0

    /**
     * Opens the app next to what is on screen (split screen) with the platform's launch-adjacent flag.
     * Work-profile apps can only be started through LauncherApps, which takes no flags: they open normally.
     */
    fun launchSplit(view: View, app: AppInfo) {
        val ctx = view.context
        if (app.user != Process.myUserHandle()) {
            Toast.makeText(ctx, R.string.split_work_profile, Toast.LENGTH_SHORT).show()
            launch(view, app, null); return
        }
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            ctx.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(ctx, R.string.launch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Nothing's pop-up view only takes over a task that is already on screen. A task started straight
     * in that mode keeps full-screen bounds: the window flies off the top and home turns black. So the
     * app opens full screen first and is then moved into the pop-up. The second start is allowed from
     * the background because this is the default home app.
     */
    private fun launchNothingPopup(ctx: Context, app: AppInfo) {
        fun start(mode: Int): Boolean = try {
            // The mode goes in the options bundle because the setter is a hidden API.
            val opts = ActivityOptions.makeBasic().toBundle()
            opts.putInt("android.activity.windowingMode", mode)
            la(ctx).startMainActivity(app.component, app.user, null, opts)
            true
        } catch (e: Exception) {
            Toast.makeText(ctx, R.string.launch_failed, Toast.LENGTH_SHORT).show()
            false
        }
        if (start(WINDOWING_MODE_FULLSCREEN)) {
            Handler(Looper.getMainLooper()).postDelayed({ start(WINDOWING_MODE_NOTHING_POPUP) }, POPUP_SWITCH_MS)
        }
    }

    /**
     * Opens the app in a floating window: launch bounds plus the freeform windowing mode.
     * Where the system has no freeform support the app opens full screen and a hint explains why.
     */
    fun launchFloating(view: View, app: AppInfo) {
        val ctx = view.context
        if (!freeformSupported(ctx)) {
            // Passing freeform options anyway leaves some systems with a half-resized task: open normally.
            Toast.makeText(ctx, R.string.float_unsupported, Toast.LENGTH_LONG).show()
            launch(view, app, null); return
        }
        if (nothingPopup(ctx)) {
            launchNothingPopup(ctx, app)
            return
        }
        val dm = ctx.resources.displayMetrics
        val w = (minOf(dm.widthPixels, dm.heightPixels) * 0.8f).toInt()
        val h = minOf((w * 1.5f).toInt(), (dm.heightPixels * 0.7f).toInt())
        val left = (dm.widthPixels - w) / 2
        val top = ((dm.heightPixels - h) * 0.35f).toInt()
        val opts = ActivityOptions.makeBasic().setLaunchBounds(Rect(left, top, left + w, top + h))
        setLaunchWindowingMode(opts, WINDOWING_MODE_FREEFORM)
        try {
            la(ctx).startMainActivity(app.component, app.user, null, opts.toBundle())
        } catch (e: Exception) {
            Toast.makeText(ctx, R.string.launch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /** Hidden API: where it is not reachable only the launch bounds are passed (enough on desktop-style displays). */
    private fun setLaunchWindowingMode(opts: ActivityOptions, mode: Int): Boolean = try {
        ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType).invoke(opts, mode)
        true
    } catch (e: Throwable) {
        false
    }

    fun appInfo(view: View, app: AppInfo, boundsInView: Rect?) {
        try {
            la(view.context).startAppDetailsActivity(app.component, app.user, screenRect(view, boundsInView), null)
        } catch (e: Exception) {
            Toast.makeText(view.context, R.string.launch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    fun uninstall(view: View, app: AppInfo, boundsInView: Rect?) {
        if (app.user != Process.myUserHandle()) {
            // Work-profile apps are removed from their details screen.
            appInfo(view, app, boundsInView); return
        }
        try {
            view.context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            appInfo(view, app, boundsInView)
        }
    }

    /** Shortcuts are only available while we are the default launcher. */
    fun shortcuts(ctx: Context, app: AppInfo): List<ShortcutInfo> {
        val la = la(ctx)
        if (!la.hasShortcutHostPermission()) return emptyList()
        return try {
            val q = LauncherApps.ShortcutQuery()
                .setPackage(app.pkg)
                .setActivity(app.component)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
                )
            la.getShortcuts(q, app.user).orEmpty()
                .filter { it.isEnabled }
                .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
                .take(4)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** All shortcuts an app publishes (e.g. a camera app's "Selfie", "Portrait", "Video"). */
    fun shortcutsForPackage(ctx: Context, pkg: String, user: android.os.UserHandle): List<ShortcutInfo> {
        val la = la(ctx)
        if (!la.hasShortcutHostPermission()) return emptyList()
        return try {
            val q = LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
            la.getShortcuts(q, user).orEmpty().filter { it.isEnabled }
                .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
                .take(6)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun shortcutIcon(ctx: Context, s: ShortcutInfo, sizePx: Int): Bitmap? = try {
        la(ctx).getShortcutIconDrawable(s, ctx.resources.displayMetrics.densityDpi)?.let { toBitmap(it, sizePx) }
    } catch (e: Exception) {
        null
    }

    fun startShortcut(view: View, s: ShortcutInfo, boundsInView: Rect?) {
        try {
            la(view.context).startShortcut(s, screenRect(view, boundsInView), null)
        } catch (e: Exception) {
            Toast.makeText(view.context, R.string.launch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /** Pull down the notification shade. Hidden API: silently does nothing where unsupported. */
    @SuppressLint("WrongConstant", "PrivateApi")
    fun expandNotifications(ctx: Context): Boolean = try {
        val sbm = ctx.getSystemService("statusbar")
        sbm.javaClass.getMethod("expandNotificationsPanel").invoke(sbm)
        true
    } catch (e: Throwable) {
        false
    }

    /** True when the user turned animations off (animator duration scale 0). */
    fun animationsOff(ctx: Context): Boolean =
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    fun isDefaultHome(ctx: Context): Boolean {
        val rm = ctx.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleAvailable(RoleManager.ROLE_HOME) && rm.isRoleHeld(RoleManager.ROLE_HOME)
    }

    fun requestHomeRoleIntent(ctx: Context): Intent {
        val rm = ctx.getSystemService(RoleManager::class.java)
        return if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) rm.createRequestRoleIntent(RoleManager.ROLE_HOME)
        else Intent(Settings.ACTION_HOME_SETTINGS)
    }

    fun blurSupported(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 31 && ctx.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true

    fun toBitmap(d: Drawable, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(b))
        return b
    }
}
