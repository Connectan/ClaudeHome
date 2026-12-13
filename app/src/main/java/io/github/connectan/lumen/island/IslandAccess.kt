package io.github.connectan.lumen.island

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** The two permissions the island needs. Only the user can switch them on, in system settings. */
object IslandAccess {
    /** (overlay service enabled, media access granted) */
    fun read(ctx: Context): Pair<Boolean, Boolean> {
        val overlay = ComponentName(ctx, IslandOverlayService::class.java)
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == overlay }
        val media = ctx.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(ctx, IslandMediaService::class.java)) == true
        return enabled to media
    }

    fun overlaySettings() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    fun mediaSettings() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
}
