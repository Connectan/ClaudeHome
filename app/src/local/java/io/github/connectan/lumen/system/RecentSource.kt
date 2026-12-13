package io.github.connectan.lumen.system

import android.content.Context
import android.content.Intent
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.AppsSnapshot

/**
 * Build B ("local"): recent apps = apps opened from Claude Home itself, newest first.
 * No permission at all; the list is the launcher's own launch history (kept on the device).
 */
object RecentSource {
    /** This build never asks for usage access. */
    const val USES_USAGE_ACCESS = false

    fun hasAccess(ctx: Context): Boolean = true

    fun accessIntent(ctx: Context): Intent? = null

    /** [launched]: keys of apps opened from Claude Home, newest first. Called only when the recents sheet opens. */
    fun recent(ctx: Context, apps: AppsSnapshot, launched: List<String>, limit: Int): List<AppInfo> =
        RecentCommon.fromLauncherHistory(ctx, apps, launched, limit)
}
