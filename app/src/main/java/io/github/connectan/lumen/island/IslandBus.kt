package io.github.connectan.lumen.island

import androidx.compose.runtime.mutableStateOf
import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.session.MediaController

/** What is playing, as told by the media session callbacks. */
class NowPlaying(
    val pkg: String,
    /** Identity of the player's session: a closed app comes back with a new one. */
    val session: Any,
    val title: String,
    val artist: String,
    val art: Bitmap?,
    /** Colour taken from the artwork, for the level bars. */
    val tint: Int,
    val playing: Boolean,
    val controls: MediaController.TransportControls?,
    val open: PendingIntent?,
)

/** The turn-by-turn step Google Maps is showing in its ongoing notification. */
data class NavInfo(
    /** To the next turn, e.g. "200 m". */
    val distance: String,
    val instruction: String,
    /** What is left of the whole trip, e.g. "12 分 · 3.5 km". */
    val remaining: String,
    /** Maps' own arrow for the next turn. */
    val arrow: Bitmap?,
    val open: PendingIntent?,
)

/** Where the mascot is: nowhere, peeking from the island, out on Home, or on its way back. */
enum class Mascot { AWAY, IN, OUT, RETURNING }

/** The island services, the settings screen and Home meet here. Main thread only. */
object IslandBus {
    var media: NowPlaying? = null
        set(v) { field = v; listener?.invoke() }

    var nav: NavInfo? = null
        set(v) { field = v; listener?.invoke() }

    /** The island settings screen is open: show the pill even with nothing playing. */
    var preview = false
        set(v) { field = v; listener?.invoke() }

    var listener: (() -> Unit)? = null

    /** Claude Home is the app in front. The mascot exists only then, so it cannot touch other apps. */
    var home: Boolean
        get() = homeState.value
        set(v) { if (homeState.value != v) { homeState.value = v; listener?.invoke() } }
    private val homeState = mutableStateOf(false)

    var mascot: Mascot
        get() = mascotState.value
        set(v) { if (mascotState.value != v) { mascotState.value = v; listener?.invoke() } }
    private val mascotState = mutableStateOf(Mascot.AWAY)

    /** Fold the island once the mascot is back in it. */
    var foldAfterReturn = false

    /** The closed pill in screen pixels, for Home to jump out of and back into. */
    val pill = android.graphics.RectF()
}
