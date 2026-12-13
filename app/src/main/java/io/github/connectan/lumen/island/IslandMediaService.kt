package io.github.connectan.lumen.island

import android.app.Notification
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.connectan.lumen.R
import io.github.connectan.lumen.system.Sys
import java.util.Locale

/**
 * Android hands out media sessions (title, artist, artwork) only to notification listeners, and
 * Maps gives its turn-by-turn step only as a notification, which Android files under both
 * "ongoing" and "alerting". Everything that is not Google Maps navigation is dropped on arrival
 * without being read. It runs when one of the two changes, and otherwise sleeps.
 */
class IslandMediaService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private var sessions: MediaSessionManager? = null
    private val watched = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private var order: List<MediaController> = emptyList()
    private var shown: List<Any>? = null

    private val onSessions = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    override fun onListenerConnected() {
        val m = getSystemService(MediaSessionManager::class.java) ?: return
        val me = ComponentName(this, IslandMediaService::class.java)
        sessions = m
        runCatching {
            m.addOnActiveSessionsChangedListener(onSessions, me, main)
            watch(m.getActiveSessions(me))
        }
        // Navigation that was already running.
        runCatching { activeNotifications?.forEach(::onNotificationPosted) }
    }

    private var navKey: String? = null

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn?.takeIf { it.packageName == MAPS }?.notification ?: return
        if (n.category != Notification.CATEGORY_NAVIGATION || n.flags and Notification.FLAG_ONGOING_EVENT == 0) return
        val x = n.extras
        fun text(k: String) = x.getCharSequence(k)?.toString()?.trim().orEmpty()
        val title = text(Notification.EXTRA_TITLE)
        if (title.isEmpty()) return
        // The route's length and how far along it we are, in metres (the notification's progress bar).
        val total = x.getInt(Notification.EXTRA_PROGRESS_MAX)
        val left = if (total > 0) meters((total - x.getInt(Notification.EXTRA_PROGRESS)).coerceAtLeast(0)) else ""
        // Near a turn the title can start with the distance to it ("200 m ..."); the pill shows that.
        val turn = TURN.find(title)
        val info = NavInfo(
            distance = turn?.groupValues?.get(1) ?: left,
            instruction = turn?.groupValues?.get(2)?.ifEmpty { text(Notification.EXTRA_TEXT) } ?: title,
            remaining = listOf(
                if (left.isEmpty()) "" else getString(R.string.island_nav_left, left),
                if (turn == null) text(Notification.EXTRA_TEXT) else "",
                text(Notification.EXTRA_SUB_TEXT),
            ).filter { it.isNotEmpty() }.joinToString(" · "),
            arrow = n.getLargeIcon()?.loadDrawable(this)?.let { Sys.toBitmap(it, 144) },
            open = n.contentIntent,
        )
        navKey = sbn.key
        // Maps reposts every second or so: only a visible change is worth a redraw.
        val old = IslandBus.nav
        if (old == null || old.distance != info.distance || old.instruction != info.instruction ||
            old.remaining != info.remaining || old.arrow?.sameAs(info.arrow) != true
        ) IslandBus.nav = info
    }

    private fun meters(m: Int): String =
        if (m >= 1000) String.format(Locale.getDefault(), "%.1f km", m / 1000f) else "${m / 10 * 10} m"

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn?.key != navKey || navKey == null) return
        navKey = null
        IslandBus.nav = null
    }

    override fun onListenerDisconnected() = release()

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    private fun release() {
        sessions?.removeOnActiveSessionsChangedListener(onSessions)
        sessions = null
        navKey = null
        IslandBus.nav = null
        watch(emptyList())
    }

    private fun watch(list: List<MediaController>) {
        order = list
        val live = list.map { it.sessionToken }.toSet()
        watched.keys.filter { it !in live }.forEach { t -> watched.remove(t)?.let { (c, cb) -> c.unregisterCallback(cb) } }
        list.forEach { c ->
            if (c.sessionToken !in watched) {
                val cb = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
                    override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
                }
                c.registerCallback(cb, main)
                watched[c.sessionToken] = c to cb
            }
        }
        publish()
    }

    private fun publish() {
        val c = order.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: order.firstOrNull()
        val md = c?.metadata
        val state = c?.playbackState?.state
        if (c == null || md == null || state == null || state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) {
            shown = null
            IslandBus.media = null
            return
        }
        val title = (md.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: md.getText(MediaMetadata.METADATA_KEY_TITLE))?.toString().orEmpty()
        val artist = (md.getText(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))?.toString().orEmpty()
        val playing = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        // Some players report their position every second: only a visible change is worth a redraw.
        val hasArt = ART_KEYS.any { md.containsKey(it) }
        val key = listOf(c.sessionToken, title, artist, playing, hasArt)
        if (key == shown && IslandBus.media != null) return
        shown = key
        val art = artwork(md) ?: appIcon(c.packageName)
        IslandBus.media = NowPlaying(
            pkg = c.packageName,
            session = c.sessionToken,
            title = title,
            artist = artist,
            art = art,
            tint = tintOf(art),
            playing = playing,
            controls = c.transportControls,
            open = c.sessionActivity,
        )
    }

    private fun artwork(md: MediaMetadata): Bitmap? {
        listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            .forEach { k -> md.getBitmap(k)?.let { return it } }
        // Local files only: the app has no network permission.
        val uri = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .firstNotNullOfOrNull { md.getString(it) }?.let(Uri::parse)?.takeIf { it.scheme == "content" } ?: return null
        return runCatching { contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream) }.getOrNull()
    }

    private companion object {
        const val MAPS = "com.google.android.apps.maps"
        val TURN = Regex("""^\s*([0-9][0-9.,]*\s?(?:km|mi|ft|m))(?![a-zA-Z])\s*[-–・·、,:]?\s*(.*)$""")
        val ART_KEYS = listOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON,
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        )
    }

    private fun appIcon(pkg: String): Bitmap? = try {
        Sys.toBitmap(packageManager.getApplicationIcon(pkg), 192)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun tintOf(b: Bitmap?): Int {
        if (b == null) return Color.WHITE
        val soft = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        val one = Bitmap.createScaledBitmap(soft, 1, 1, true)
        val hsv = FloatArray(3)
        Color.colorToHSV(one.getPixel(0, 0), hsv)
        hsv[2] = maxOf(hsv[2], 0.85f) // readable on black
        return Color.HSVToColor(hsv)
    }
}
