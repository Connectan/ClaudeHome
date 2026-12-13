package io.github.connectan.lumen.system

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.AppsSnapshot

/** Shared by both recent-app sources (build A: usage history, build B: launcher history). */
object RecentCommon {

    /** Apps opened from Claude Home, newest first ([launched] = app keys). */
    fun fromLauncherHistory(ctx: Context, apps: AppsSnapshot, launched: List<String>, limit: Int): List<AppInfo> {
        val self = ctx.packageName
        return launched.asSequence().mapNotNull { apps.byKey[it] }.filter { it.pkg != self }.take(limit).toList()
    }

    /** Home apps (launchers) — never listed as "recent apps". */
    fun homePackages(ctx: Context): Set<String> = try {
        ctx.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            .mapTo(HashSet()) { it.activityInfo.packageName } + "com.android.systemui"
    } catch (e: Exception) {
        setOf("com.android.systemui")
    }
}
