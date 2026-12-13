package io.github.connectan.lumen.island

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.SizeF

/**
 * The playing app's own player widget, shown inside the opened island. It has its own widget host,
 * which listens only while the card is open. Apps without a player widget get the built-in card.
 */
class IslandWidget(private val ctx: Context) {
    private val manager = AppWidgetManager.getInstance(ctx)
    private val host = AppWidgetHost(ctx, HOST_ID)
    private val ids = ctx.getSharedPreferences("island_widgets", Context.MODE_PRIVATE)

    fun create(pkg: String, widthDp: Int, heightDp: Int): AppWidgetHostView? = runCatching {
        val provider = playerWidget(pkg) ?: return null
        val key = provider.provider.flattenToString()
        var id = ids.getInt(key, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || manager.getAppWidgetInfo(id) == null) {
            id = host.allocateAppWidgetId()
            if (!manager.bindAppWidgetIdIfAllowed(id, provider.profile, provider.provider, null)) {
                host.deleteAppWidgetId(id)
                return null
            }
            ids.edit().putInt(key, id).apply()
        }
        host.startListening()
        host.createView(ctx, id, provider).apply {
            setPadding(0, 0, 0, 0)
            if (Build.VERSION.SDK_INT >= 31) updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp.toFloat(), heightDp.toFloat())))
            else {
                @Suppress("DEPRECATION")
                updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp)
            }
        }
    }.getOrNull()

    fun stop() {
        runCatching { host.stopListening() }
    }

    private fun playerWidget(pkg: String): AppWidgetProviderInfo? =
        manager.getInstalledProvidersForPackage(pkg, Process.myUserHandle())
            .map { it to score(it.provider.className.substringAfterLast('.').lowercase()) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first

    private fun score(name: String): Int = when {
        listOf("cover", "freeform", "shortcut", "search", "quick").any { it in name } -> 0
        "nowplaying" in name || "npv" in name -> 3
        listOf("player", "playback", "media", "music").any { it in name } -> 1
        else -> 0
    }

    private companion object { const val HOST_ID = 0x151A }
}
