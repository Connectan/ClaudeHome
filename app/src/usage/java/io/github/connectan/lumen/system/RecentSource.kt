package io.github.connectan.lumen.system

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.AppsSnapshot

/**
 * Build A ("usage"): recent apps from the system's usage history ("Usage access", granted by the
 * user in system settings), so apps opened any way — notifications, other apps, the system
 * switcher — show up too. Without the grant it falls back to Claude Home's own launch history.
 *
 * Read once each time the recents sheet opens; nothing is collected in the background.
 * Android gives no thumbnails or live window state to a non-system launcher: this is a list of
 * recently used apps, not the system's task switcher.
 */
object RecentSource {
    const val USES_USAGE_ACCESS = true

    private const val WINDOW_MS = 24L * 60 * 60 * 1000

    fun hasAccess(ctx: Context): Boolean {
        val aom = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = aom.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            ctx.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    /** Opens the system page where the user grants usage access (straight to this app where supported). */
    fun accessIntent(ctx: Context): Intent {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
        return if (direct.resolveActivity(ctx.packageManager) != null) direct else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    }

    fun recent(ctx: Context, apps: AppsSnapshot, launched: List<String>, limit: Int): List<AppInfo> {
        if (!hasAccess(ctx)) return RecentCommon.fromLauncherHistory(ctx, apps, launched, limit)
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
            ?: return RecentCommon.fromLauncherHistory(ctx, apps, launched, limit)
        val end = System.currentTimeMillis()
        val last = HashMap<String, Long>()
        try {
            val events = usm.queryEvents(end - WINDOW_MS, end)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last[e.packageName] = e.timeStamp
            }
        } catch (e: Exception) {
            return RecentCommon.fromLauncherHistory(ctx, apps, launched, limit)
        }
        val skip = RecentCommon.homePackages(ctx) + ctx.packageName
        // Usage history covers this profile only; one launcher entry per package.
        val byPkg = apps.list.filter { !it.isWork }.groupBy { it.pkg }
        return last.entries
            .asSequence()
            .filter { it.key !in skip }
            .sortedByDescending { it.value }
            .mapNotNull { byPkg[it.key]?.firstOrNull() }
            .take(limit)
            .toList()
    }
}
