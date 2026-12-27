package io.github.connectan.lumen.data

import io.github.connectan.lumen.BuildConfig

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable

@Serializable enum class IconShape { CIRCLE, ROUNDED_SOFT, ROUNDED_SHARP, SQUARE }
@Serializable enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }
@Serializable enum class DrawerSort { NAME, USAGE }
@Serializable enum class GestureAction { NONE, DRAWER, SEARCH, NOTIFICATIONS, SETTINGS, RECENTS }
@Serializable enum class LabelColor { AUTO, LIGHT, DARK }
@Serializable enum class MotionSpeed { SLOW, NORMAL, FAST }
@Serializable enum class DrawerSpeed { NORMAL, FAST, FASTEST }
@Serializable enum class DrawerAnim { SLIDE, ZOOM, FADE }
/** Surface style: flat panels (default), frosted glass, or clear "liquid" glass. */
@Serializable enum class GlassStyle { NONE, FROSTED, LIQUID }

@Serializable
data class LumenSettings(
    // Icons
    val shape: IconShape = IconShape.ROUNDED_SOFT,
    /** 0 = square corners … 1 = fully round. */
    val corner: Float = 0.5f,
    val iconSize: Int = 54,
    val monochrome: Boolean = false,
    /** Glyph-style dot-matrix icons (white LED dots on black, like Glyph Forge). */
    val glyphIcons: Boolean = BuildConfig.NOTHING,
    // Home
    val rows: Int = 6,
    val cols: Int = 4,
    val dockCount: Int = 4,
    val labels: Boolean = true,
    val freePlace: Boolean = false,
    /** Nothing edition: show the running Glyph Toy on the island. */
    val glyphToy: Boolean = true,
    val labelLines: Int = 1,
    val labelColor: LabelColor = LabelColor.AUTO,
    val indicator: Boolean = true,
    val autoAddNew: Boolean = false,
    val sideCard: Boolean = true,
    /** Pill under the camera for charging, headphones, ringer mode and playback (Home only). */
    val island: Boolean = true,
    /** The mascot in the island: off unless asked for, since it animates. */
    val mascot: Boolean = false,
    val mascotName: String = "",
    /** Island position (offset from the camera centre) and size, in dp. */
    val islandX: Int = 0,
    val islandY: Int = 0,
    val islandWidth: Int = 118,
    val islandHeight: Int = 32,
    /** How long the island takes to fade out when the screen goes off. */
    val islandFadeMs: Int = 1000,
    // Drawer
    val drawerCols: Int = 4,
    val drawerSort: DrawerSort = DrawerSort.NAME,
    val drawerKeyboard: Boolean = false,
    /** Drawer background opacity, 0 = fully see-through … 1 = solid. */
    val drawerOpacity: Float = 0.92f,
    val hidden: Set<String> = emptySet(),
    // Side card
    val musicApp: String = "",
    // Gestures
    val swipeUp: GestureAction = GestureAction.DRAWER,
    val swipeDown: GestureAction = GestureAction.NOTIFICATIONS,
    val doubleTap: GestureAction = GestureAction.NONE,
    /** Dragging an app shows two zones: top-left = split screen, top-right = floating window. */
    val windowZones: Boolean = true,
    // Look & motion
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Int = DEFAULT_ACCENT,
    /** Legacy drawer-blur switch (v1–v2.2). Read once to pick the initial glass style; no longer shown. */
    val blur: Boolean = false,
    val glass: GlassStyle = GlassStyle.LIQUID,
    /** Glass strength 0 … 1 (frost / blur amount, or edge light and clarity for liquid glass). */
    val glassLevel: Float = 0.6f,
    /** App icons follow the glass style too (rendered once into the icon cache). */
    val glassIcons: Boolean = true,
    val motion: MotionSpeed = MotionSpeed.NORMAL,
    val drawerSpeed: DrawerSpeed = DrawerSpeed.FAST,
    val drawerAnim: DrawerAnim = DrawerAnim.SLIDE,
    val reduceMotion: Boolean = false,
) {
    fun sanitized() = copy(
        corner = corner.coerceIn(0f, 1f),
        iconSize = iconSize.coerceIn(40, 72),
        labelLines = labelLines.coerceIn(1, 2),
        rows = rows.coerceIn(3, 8),
        cols = cols.coerceIn(3, 6),
        dockCount = dockCount.coerceIn(3, 5),
        drawerCols = drawerCols.coerceIn(3, 6),
        drawerOpacity = drawerOpacity.coerceIn(0f, 1f),
        glassLevel = glassLevel.coerceIn(0f, 1f),
        islandX = islandX.coerceIn(-150, 150),
        islandY = islandY.coerceIn(-20, 40),
        islandWidth = islandWidth.coerceIn(80, 220),
        islandHeight = islandHeight.coerceIn(20, 48),
        islandFadeMs = islandFadeMs.coerceIn(0, 3000),
    )

    companion object {
        const val DEFAULT_ACCENT = 0xFFD97757.toInt()
        val ACCENTS = listOf(
            0xFFD97757, 0xFF4F8CFF, 0xFF34A37A, 0xFF8E7CF0,
            0xFFE5A33B, 0xFFE0607E, 0xFF2BB3C0, 0xFF8A8F98,
        ).map { it.toInt() }
    }
}

/** Export file: settings plus the Home layout. */
@Serializable
data class Backup(
    val format: String = "lumen-backup",
    val version: Int = 2,
    val settings: LumenSettings,
    val layout: HomeLayout,
)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsStore(ctx: Context) {
    private val ds = ctx.applicationContext.dataStore

    private object K {
        val shape = stringPreferencesKey("shape")
        val corner = floatPreferencesKey("corner")
        val iconSize = intPreferencesKey("icon_size")
        val mono = booleanPreferencesKey("monochrome")
        val glyph = booleanPreferencesKey("glyph_icons")
        val rows = intPreferencesKey("rows")
        val cols = intPreferencesKey("cols")
        val dock = intPreferencesKey("dock_count")
        val labels = booleanPreferencesKey("labels")
        val freePlace = booleanPreferencesKey("free_place")
        val glyphToy = booleanPreferencesKey("glyph_toy")
        val labelLines = intPreferencesKey("label_lines")
        val labelColor = stringPreferencesKey("label_color")
        val indicator = booleanPreferencesKey("indicator")
        val autoAdd = booleanPreferencesKey("auto_add_new")
        val sideCard = booleanPreferencesKey("side_card")
        val island = booleanPreferencesKey("island")
        val mascot = booleanPreferencesKey("mascot")
        val mascotName = stringPreferencesKey("mascot_name")
        val islandX = intPreferencesKey("island_x")
        val islandY = intPreferencesKey("island_y")
        val islandWidth = intPreferencesKey("island_w")
        val islandHeight = intPreferencesKey("island_h")
        val islandFadeMs = intPreferencesKey("island_fade_ms")
        val drawerCols = intPreferencesKey("drawer_cols")
        val drawerSort = stringPreferencesKey("drawer_sort")
        val drawerKeyboard = booleanPreferencesKey("drawer_keyboard")
        val drawerOpacity = floatPreferencesKey("drawer_opacity")
        val hidden = stringSetPreferencesKey("hidden")
        val musicApp = stringPreferencesKey("music_app")
        val swipeUp = stringPreferencesKey("swipe_up")
        val swipeDown = stringPreferencesKey("swipe_down")
        val doubleTap = stringPreferencesKey("double_tap")
        val windowZones = booleanPreferencesKey("window_zones")
        val theme = stringPreferencesKey("theme")
        val accent = intPreferencesKey("accent")
        val blur = booleanPreferencesKey("blur")
        val glass = stringPreferencesKey("glass")
        val glassLevel = floatPreferencesKey("glass_level")
        val glassIcons = booleanPreferencesKey("glass_icons")
        val motion = stringPreferencesKey("motion")
        val drawerSpeed = stringPreferencesKey("drawer_speed")
        val drawerAnim = stringPreferencesKey("drawer_anim")
        val reduceMotion = booleanPreferencesKey("reduce_motion")
    }

    val flow: Flow<LumenSettings> = ds.data.map(::read).distinctUntilChanged()

    /** Read once at startup so the first frame already uses the right grid and icon shape. */
    fun currentBlocking(): LumenSettings = runBlocking { flow.first() }

    suspend fun update(transform: (LumenSettings) -> LumenSettings) {
        ds.edit { p -> write(p, transform(read(p)).sanitized()) }
    }

    suspend fun replace(s: LumenSettings) = update { s }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: default

    private fun read(p: Preferences): LumenSettings {
        val d = LumenSettings()
        return LumenSettings(
            shape = p.enum(K.shape, d.shape),
            corner = p[K.corner] ?: d.corner,
            iconSize = p[K.iconSize] ?: d.iconSize,
            monochrome = p[K.mono] ?: d.monochrome,
            glyphIcons = p[K.glyph] ?: d.glyphIcons,
            rows = p[K.rows] ?: d.rows,
            cols = p[K.cols] ?: d.cols,
            dockCount = p[K.dock] ?: d.dockCount,
            labels = p[K.labels] ?: d.labels,
            labelLines = p[K.labelLines] ?: d.labelLines,
            labelColor = p.enum(K.labelColor, d.labelColor),
            indicator = p[K.indicator] ?: d.indicator,
            freePlace = p[K.freePlace] ?: d.freePlace,
            glyphToy = p[K.glyphToy] ?: d.glyphToy,
            autoAddNew = p[K.autoAdd] ?: d.autoAddNew,
            sideCard = p[K.sideCard] ?: d.sideCard,
            island = p[K.island] ?: d.island,
            mascot = p[K.mascot] ?: d.mascot,
            mascotName = p[K.mascotName] ?: d.mascotName,
            islandX = p[K.islandX] ?: d.islandX,
            islandY = p[K.islandY] ?: d.islandY,
            islandWidth = p[K.islandWidth] ?: d.islandWidth,
            islandHeight = p[K.islandHeight] ?: d.islandHeight,
            islandFadeMs = p[K.islandFadeMs] ?: d.islandFadeMs,
            drawerCols = p[K.drawerCols] ?: d.drawerCols,
            drawerSort = p.enum(K.drawerSort, d.drawerSort),
            drawerKeyboard = p[K.drawerKeyboard] ?: d.drawerKeyboard,
            drawerOpacity = p[K.drawerOpacity] ?: d.drawerOpacity,
            hidden = p[K.hidden] ?: d.hidden,
            musicApp = p[K.musicApp] ?: d.musicApp,
            swipeUp = p.enum(K.swipeUp, d.swipeUp),
            swipeDown = p.enum(K.swipeDown, d.swipeDown),
            doubleTap = p.enum(K.doubleTap, d.doubleTap),
            windowZones = p[K.windowZones] ?: d.windowZones,
            theme = p.enum(K.theme, d.theme),
            accent = p[K.accent] ?: d.accent,
            blur = p[K.blur] ?: d.blur,
            // Someone who had the old drawer blur on starts with frosted glass.
            glass = p.enum(K.glass, if (p[K.blur] == true) GlassStyle.FROSTED else d.glass),
            glassLevel = p[K.glassLevel] ?: d.glassLevel,
            glassIcons = p[K.glassIcons] ?: d.glassIcons,
            motion = p.enum(K.motion, d.motion),
            drawerSpeed = p.enum(K.drawerSpeed, d.drawerSpeed),
            drawerAnim = p.enum(K.drawerAnim, d.drawerAnim),
            reduceMotion = p[K.reduceMotion] ?: d.reduceMotion,
        ).sanitized()
    }

    private fun write(p: MutablePreferences, s: LumenSettings) {
        p[K.shape] = s.shape.name
        p[K.corner] = s.corner
        p[K.iconSize] = s.iconSize
        p[K.mono] = s.monochrome
        p[K.glyph] = s.glyphIcons
        p[K.rows] = s.rows
        p[K.cols] = s.cols
        p[K.dock] = s.dockCount
        p[K.labels] = s.labels
        p[K.labelLines] = s.labelLines
        p[K.labelColor] = s.labelColor.name
        p[K.indicator] = s.indicator
        p[K.freePlace] = s.freePlace
        p[K.glyphToy] = s.glyphToy
        p[K.autoAdd] = s.autoAddNew
        p[K.sideCard] = s.sideCard
        p[K.island] = s.island
        p[K.mascot] = s.mascot
        p[K.mascotName] = s.mascotName
        p[K.islandX] = s.islandX
        p[K.islandY] = s.islandY
        p[K.islandWidth] = s.islandWidth
        p[K.islandHeight] = s.islandHeight
        p[K.islandFadeMs] = s.islandFadeMs
        p[K.drawerCols] = s.drawerCols
        p[K.drawerSort] = s.drawerSort.name
        p[K.drawerKeyboard] = s.drawerKeyboard
        p[K.drawerOpacity] = s.drawerOpacity
        p[K.hidden] = s.hidden
        p[K.musicApp] = s.musicApp
        p[K.swipeUp] = s.swipeUp.name
        p[K.swipeDown] = s.swipeDown.name
        p[K.doubleTap] = s.doubleTap.name
        p[K.windowZones] = s.windowZones
        p[K.theme] = s.theme.name
        p[K.accent] = s.accent
        p[K.blur] = s.blur
        p[K.glass] = s.glass.name
        p[K.glassLevel] = s.glassLevel
        p[K.glassIcons] = s.glassIcons
        p[K.motion] = s.motion.name
        p[K.drawerSpeed] = s.drawerSpeed.name
        p[K.drawerAnim] = s.drawerAnim.name
        p[K.reduceMotion] = s.reduceMotion
    }
}
