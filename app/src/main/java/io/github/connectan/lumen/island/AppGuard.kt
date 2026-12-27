package io.github.connectan.lumen.island

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Some apps (PayPay) refuse to work while any accessibility service is on. Opening one switches them
 * all off, and coming back to Home puts exactly those back. No watching and no timer: it happens on the
 * launch from Home, on the island's "this app came to the front" event, and when Home resumes.
 *
 * Needs WRITE_SECURE_SETTINGS, granted by hand with adb. Without it nothing here does anything.
 */
object AppGuard {
    val PACKAGES = setOf("jp.ne.paypay.android.app")

    private const val PREFS = "app_guard"
    private const val KEY = "off"

    /** Switched off for a launch from a Home that is still on screen: not to be put back yet. */
    @Volatile private var leaving = false

    /** Home is off the screen: the next time it resumes is a real return. */
    fun left() { leaving = false }

    fun allowed(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Switches every accessibility service off, remembering which were on. True if any were. */
    fun pause(ctx: Context, fromHome: Boolean = false): Boolean {
        if (!allowed(ctx)) return false
        val on = read(ctx)
        if (on.isEmpty()) return false
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Saved before switching off: this process's own service goes with the rest.
        val kept = prefs.getString(KEY, null).orEmpty().split(':').filter { it.isNotEmpty() }
        if (!prefs.edit().putString(KEY, (kept + on).distinct().joinToString(":")).commit()) return false
        leaving = fromHome
        return runCatching { write(ctx, emptyList()) }.isSuccess
    }

    /** Puts back what [pause] switched off, beside anything switched on in the meantime. */
    fun resume(ctx: Context) {
        // Home resumes once more while the app is still starting; putting it back then would show the warning.
        if (leaving) return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val off = prefs.getString(KEY, null) ?: return
        if (!allowed(ctx)) return
        val all = (read(ctx) + off.split(':').filter { it.isNotEmpty() })
            .distinctBy { ComponentName.unflattenFromString(it) ?: it }
            // An app removed in the meantime leaves nothing behind.
            .filter { name ->
                val c = ComponentName.unflattenFromString(name) ?: return@filter false
                runCatching { ctx.packageManager.getPackageInfo(c.packageName, 0) }.isSuccess
            }
        if (runCatching { write(ctx, all) }.isSuccess) prefs.edit().remove(KEY).apply()
    }

    private fun read(ctx: Context): List<String> =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').filter { it.isNotEmpty() }

    private fun write(ctx: Context, names: List<String>) {
        Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, names.joinToString(":"))
        Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, if (names.isEmpty()) 0 else 1)
    }
}
