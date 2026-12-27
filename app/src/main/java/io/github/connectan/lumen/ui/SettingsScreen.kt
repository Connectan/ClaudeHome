package io.github.connectan.lumen.ui

import io.github.connectan.lumen.data.DrawerAnim
import io.github.connectan.lumen.data.DrawerSpeed
import io.github.connectan.lumen.island.GlyphToys
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.BuildConfig
import io.github.connectan.lumen.R
import io.github.connectan.lumen.Languages
import android.app.Activity
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.Backup
import io.github.connectan.lumen.data.BuiltinCard
import io.github.connectan.lumen.data.DrawerSort
import io.github.connectan.lumen.data.GestureAction
import io.github.connectan.lumen.data.GlassStyle
import io.github.connectan.lumen.data.HomeLayout
import io.github.connectan.lumen.data.IconShape
import io.github.connectan.lumen.data.LabelColor
import io.github.connectan.lumen.data.LumenJson
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.data.MotionSpeed
import io.github.connectan.lumen.data.ThemeMode
import io.github.connectan.lumen.data.WidgetCard
import io.github.connectan.lumen.data.moveSideCard
import io.github.connectan.lumen.data.normalized
import io.github.connectan.lumen.data.setBuiltinCard
import io.github.connectan.lumen.data.sideCards
import io.github.connectan.lumen.icons.IconSpec
import io.github.connectan.lumen.system.Sys
import io.github.connectan.lumen.island.IslandAccess
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.connectan.lumen.island.IslandBus
import io.github.connectan.lumen.island.Mascot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private class Section(val key: String, val glyph: Sym, val title: Int, val summary: Int)

private val SECTIONS = listOf(
    Section("home", Sym.GRID, R.string.sec_home, R.string.sec_home_sum),
    Section("island", Sym.PILL, R.string.island, R.string.island_sub),
    Section("icons", Sym.SQUARE, R.string.sec_icons, R.string.sec_icons_sum),
    Section("drawer", Sym.LIST, R.string.sec_drawer, R.string.sec_drawer_sum),
    Section("side", Sym.PANEL, R.string.sec_side, R.string.sec_side_sum),
    Section("gestures", Sym.UPDOWN, R.string.sec_gestures, R.string.sec_gestures_sum),
    Section("theme", Sym.CONTRAST, R.string.sec_theme, R.string.sec_theme_sum),
    Section("motion", Sym.WAVE, R.string.sec_motion, R.string.sec_motion_sum),
    Section("hidden", Sym.HIDE, R.string.sec_hidden, R.string.sec_hidden_sum),
    Section("backup", Sym.TRANSFER, R.string.sec_backup, R.string.sec_backup_sum),
    Section("language", Sym.GLOBE, R.string.sec_language, R.string.sec_language_sum),
    Section("about", Sym.INFO, R.string.sec_about, R.string.sec_about_sum),
)

/** Every setting of the launcher, grouped. Reachable from Home (long-press), the drawer (gear) and its own app icon. */
@Composable
fun SettingsScreen(state: LauncherState, settings: LumenSettings, apps: AppsSnapshot, layout: HomeLayout, spec: IconSpec) {
    val g = state.graph
    val colors = LocalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun update(f: (LumenSettings) -> LumenSettings) { scope.launch { g.settings.update(f) } }
    fun toast(res: Int) = Toast.makeText(ctx, res, Toast.LENGTH_SHORT).show()
    val section = state.settingsSection

    var isDefault by remember { mutableStateOf(Sys.isDefaultHome(ctx)) }
    val roleRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { isDefault = Sys.isDefaultHome(ctx) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val backup = Backup(settings = settings, layout = g.layout.state.value)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(LumenJson.encodeToString(Backup.serializer(), backup).encodeToByteArray()) }
                }.isSuccess
            }
            toast(if (ok) R.string.export_done else R.string.import_failed)
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val backup = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                    LumenJson.decodeFromString(Backup.serializer(), text).takeIf { it.format == "lumen-backup" }
                }.getOrNull()
            }
            if (backup == null) toast(R.string.import_failed) else {
                val s = backup.settings.sanitized()
                g.settings.replace(s)
                g.layout.replace(backup.layout.normalized(s.rows, s.cols, s.dockCount))
                toast(R.string.import_done)
            }
        }
    }
    var confirmReset by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val bars = WindowInsets.systemBars.asPaddingValues()
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = bars.calculateTopPadding() + 8.dp, bottom = bars.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable { state.onBack() }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SymIcon(Sym.BACK, colors.accent, 18.dp)
                    Text(stringResource(R.string.back), color = colors.accent, fontSize = 15.sp)
                }
                val title = SECTIONS.firstOrNull { it.key == section }?.title ?: R.string.settings_title
                Text(stringResource(title), fontSize = 30.sp, fontWeight = FontWeight.Medium, color = colors.text, modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp))
            }
            when (section) {
                null -> hub(state, isDefault) { roleRequest.launch(Sys.requestHomeRoleIntent(ctx)) }
                "home" -> homeSection(settings, ::update)
                "island" -> islandSection(settings, ::update)
                "icons" -> iconSection(settings, apps, spec, ::update)
                "drawer" -> drawerSection(settings, ::update)
                "side" -> sideSection(state, settings, layout, ::update)
                "gestures" -> gestureSection(settings, ::update)
                "theme" -> themeSection(state, settings, Sys.blurSupported(ctx), ::update)
                "motion" -> motionSection(settings, state.systemAnimationsOff, ::update)
                "hidden" -> hiddenSection(settings, apps, spec, ::update)
                "backup" -> backupSection(
                    onExport = { exporter.launch("claude-home-backup.json") },
                    onImport = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    onReset = { confirmReset = true },
                )
                "language" -> languageSection()
                "about" -> aboutSection()
            }
        }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(stringResource(R.string.reset_layout)) },
        text = { Text(stringResource(R.string.reset_layout_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                confirmReset = false
                g.layout.state.value.allWidgetIdsForReset().forEach { g.widgets.delete(it) }
                g.layout.replace(HomeLayout())
                state.screen = Screen.HOME
            }) { Text(stringResource(R.string.reset)) }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun HomeLayout.allWidgetIdsForReset(): List<Int> =
    pages.flatMap { p -> p.widgets.map { it.widgetId } } + side.filterIsInstance<WidgetCard>().map { it.widget.widgetId }

// ── hub ──────────────────────────────────────────────────────────────────────

private fun LazyListScope.hub(state: LauncherState, isDefault: Boolean, requestDefault: () -> Unit) {
    if (!isDefault) item {
        Card(Modifier.clickable(onClick = requestDefault)) {
            Text(stringResource(R.string.set_default_title), color = LocalColors.current.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.set_default_sub), color = LocalColors.current.subText, fontSize = 13.sp)
        }
    }
    item {
        Card {
            SECTIONS.forEachIndexed { i, s ->
                if (i > 0) Divider()
                SectionRow(s) { state.settingsSection = s.key }
            }
        }
    }
    item {
        Card {
            ActionRow(stringResource(R.string.wallpaper)) { state.openWallpaperPicker() }
            Divider()
            ActionRow(stringResource(R.string.add_widget_home)) { state.openWidgetPicker(WidgetTarget.Home(state.currentHomePage.coerceAtLeast(0))) }
            Divider()
            ActionRow(stringResource(R.string.edit_home)) { state.screen = Screen.HOME; state.enterEdit() }
        }
    }
}

@Composable
private fun SectionRow(s: Section, onClick: () -> Unit) {
    val colors = LocalColors.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(colors.field), contentAlignment = Alignment.Center) {
            SymIcon(s.glyph, colors.accent, 20.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(s.title), color = colors.text, fontSize = 16.sp)
            Text(stringResource(s.summary), color = colors.subText, fontSize = 12.sp, maxLines = 1)
        }
        SymIcon(Sym.FORWARD, colors.subText, 18.dp)
    }
}

// ── sections ─────────────────────────────────────────────────────────────────

private fun LazyListScope.homeSection(s: LumenSettings, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item {
        Card {
            StepperRow(stringResource(R.string.rows), s.rows, 3..8) { v -> update { it.copy(rows = v) } }
            Divider()
            StepperRow(stringResource(R.string.cols), s.cols, 3..6) { v -> update { it.copy(cols = v) } }
            Divider()
            StepperRow(stringResource(R.string.dock_count), s.dockCount, 3..5) { v -> update { it.copy(dockCount = v) } }
        }
    }
    item {
        Card {
            SwitchRow(stringResource(R.string.free_place), stringResource(R.string.free_place_sub), s.freePlace) { v -> update { it.copy(freePlace = v) } }
            Divider()
            SwitchRow(stringResource(R.string.labels), null, s.labels) { v -> update { it.copy(labels = v) } }
            Divider()
            ChoiceRow(stringResource(R.string.label_lines), listOf("1", "2"), s.labelLines - 1) { i -> update { it.copy(labelLines = i + 1) } }
            Divider()
            val modes = LabelColor.entries
            ChoiceRow(
                stringResource(R.string.label_color),
                listOf(stringResource(R.string.auto), stringResource(R.string.white), stringResource(R.string.black)),
                modes.indexOf(s.labelColor),
            ) { i -> update { it.copy(labelColor = modes[i]) } }
            Divider()
            SwitchRow(stringResource(R.string.page_indicator), null, s.indicator) { v -> update { it.copy(indicator = v) } }
            Divider()
            SwitchRow(stringResource(R.string.auto_add), stringResource(R.string.auto_add_sub), s.autoAddNew) { v -> update { it.copy(autoAddNew = v) } }
        }
    }
}

private fun LazyListScope.iconSection(s: LumenSettings, apps: AppsSnapshot, spec: IconSpec, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item {
        // Live preview with real icons, re-rendered for the current shape and size.
        Card {
            val sample = apps.list.take(5)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                sample.forEach { AppIconImage(it, spec, s.iconSize.dp) }
            }
        }
    }
    item {
        Card {
            Text(stringResource(R.string.icon_shape), color = LocalColors.current.text, fontSize = 15.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                listOf(
                    IconShape.CIRCLE to R.string.shape_circle,
                    IconShape.ROUNDED_SOFT to R.string.shape_soft,
                    IconShape.ROUNDED_SHARP to R.string.shape_sharp,
                    IconShape.SQUARE to R.string.shape_square,
                ).forEach { (shape, label) ->
                    ShapeOption(shape, s.corner, stringResource(label), s.shape == shape) { update { it.copy(shape = shape) } }
                }
            }
            if (s.shape == IconShape.ROUNDED_SOFT || s.shape == IconShape.ROUNDED_SHARP) {
                Divider()
                SliderRow(stringResource(R.string.corner), s.corner, 0.05f..1f, 0, { "${(it * 100).roundToInt()}%" }) { v -> update { it.copy(corner = v) } }
            }
            Divider()
            SliderRow(stringResource(R.string.icon_size), s.iconSize.toFloat(), 40f..72f, 15, { "${it.roundToInt()} dp" }) { v -> update { it.copy(iconSize = v.roundToInt()) } }
            if (BuildConfig.NOTHING) {
                Divider()
                SwitchRow(stringResource(R.string.glyph_icons), stringResource(R.string.glyph_icons_sub), s.glyphIcons) { v -> update { it.copy(glyphIcons = v) } }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                Divider()
                SwitchRow(stringResource(R.string.monochrome), stringResource(R.string.monochrome_sub), s.monochrome) { v -> update { it.copy(monochrome = v) } }
            }
        }
    }
}

private fun LazyListScope.drawerSection(s: LumenSettings, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item {
        Card {
            StepperRow(stringResource(R.string.drawer_cols), s.drawerCols, 3..6) { v -> update { it.copy(drawerCols = v) } }
            Divider()
            ChoiceRow(
                stringResource(R.string.drawer_anim),
                listOf(stringResource(R.string.drawer_anim_slide), stringResource(R.string.drawer_anim_zoom), stringResource(R.string.drawer_anim_fade)),
                DrawerAnim.entries.indexOf(s.drawerAnim),
            ) { i -> update { it.copy(drawerAnim = DrawerAnim.entries[i]) } }
            Divider()
            ChoiceRow(
                stringResource(R.string.drawer_speed),
                listOf(stringResource(R.string.drawer_speed_normal), stringResource(R.string.drawer_speed_fast), stringResource(R.string.drawer_speed_fastest)),
                DrawerSpeed.entries.indexOf(s.drawerSpeed),
            ) { i -> update { it.copy(drawerSpeed = DrawerSpeed.entries[i]) } }
            Divider()
            val sorts = DrawerSort.entries
            ChoiceRow(stringResource(R.string.drawer_sort), listOf(stringResource(R.string.sort_name), stringResource(R.string.sort_usage)), sorts.indexOf(s.drawerSort)) { i ->
                update { it.copy(drawerSort = sorts[i]) }
            }
            Divider()
            SwitchRow(stringResource(R.string.drawer_keyboard), stringResource(R.string.drawer_keyboard_sub), s.drawerKeyboard) { v -> update { it.copy(drawerKeyboard = v) } }
        }
    }
    item {
        Card {
            // 0 % = the wallpaper shows through completely, 100 % = solid background.
            SliderRow(stringResource(R.string.drawer_opacity), s.drawerOpacity, 0f..1f, 99, { "${(it * 100).roundToInt()}%" }) { v ->
                update { it.copy(drawerOpacity = v) }
            }
            Text(stringResource(R.string.drawer_opacity_sub), color = LocalColors.current.subText, fontSize = 12.sp)
        }
    }
}

private fun LazyListScope.sideSection(
    state: LauncherState,
    s: LumenSettings,
    layout: HomeLayout,
    update: (((LumenSettings) -> LumenSettings)) -> Unit,
) {
    val g = state.graph
    item {
        Card {
            SwitchRow(stringResource(R.string.side_enable), stringResource(R.string.side_enable_sub), s.sideCard) { v -> update { it.copy(sideCard = v) } }
        }
    }
    item {
        Card {
            Text(stringResource(R.string.side_cards), color = LocalColors.current.text, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            BuiltinCard.ALL.forEach { kind ->
                val shown = layout.side.any { it is BuiltinCard && it.kind == kind }
                SwitchRow(stringResource(R.string.card_camera), null, shown) { v ->
                    g.layout.update { it.setBuiltinCard(kind, v) }
                }
            }
            if (layout.sideCards.isNotEmpty()) {
                Divider()
                Text(stringResource(R.string.card_order), color = LocalColors.current.subText, fontSize = 13.sp)
                layout.sideCards.forEach { card ->
                    val name = when (card) {
                        is BuiltinCard -> stringResource(R.string.card_camera)
                        is WidgetCard -> g.widgets.info(card.widget.widgetId)?.loadLabel(LocalContext.current.packageManager) ?: stringResource(R.string.widget)
                    }
                    OrderRow(name, onUp = { g.layout.update { it.moveSideCard(card.key, -1) } }, onDown = { g.layout.update { it.moveSideCard(card.key, +1) } })
                }
            }
            Divider()
            ActionRow(stringResource(R.string.add_widget_side)) { state.openWidgetPicker(WidgetTarget.Side) }
        }
    }
}

private fun LazyListScope.gestureSection(s: LumenSettings, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item { Card { GestureRow(stringResource(R.string.swipe_up), s.swipeUp) { a -> update { it.copy(swipeUp = a) } } } }
    item { Card { GestureRow(stringResource(R.string.swipe_down), s.swipeDown) { a -> update { it.copy(swipeDown = a) } } } }
    item { Card { GestureRow(stringResource(R.string.double_tap), s.doubleTap) { a -> update { it.copy(doubleTap = a) } } } }
    item {
        Card {
            SwitchRow(stringResource(R.string.window_zones), stringResource(R.string.window_zones_sub), s.windowZones) { v ->
                update { it.copy(windowZones = v) }
            }
            Divider()
            Text(stringResource(R.string.window_zones_note), color = LocalColors.current.subText, fontSize = 12.sp)
            Divider()
            Text(stringResource(R.string.recents_gesture_note), color = LocalColors.current.subText, fontSize = 12.sp)
        }
    }
}

@Composable
private fun GestureRow(title: String, value: GestureAction, onPick: (GestureAction) -> Unit) {
    val colors = LocalColors.current
    Text(title, color = colors.text, fontSize = 15.sp)
    Spacer(Modifier.height(6.dp))
    GestureAction.entries.forEach { a ->
        val label = stringResource(
            when (a) {
                GestureAction.NONE -> R.string.g_none
                GestureAction.DRAWER -> R.string.g_drawer
                GestureAction.SEARCH -> R.string.g_search
                GestureAction.NOTIFICATIONS -> R.string.g_notifications
                GestureAction.SETTINGS -> R.string.g_settings
                GestureAction.RECENTS -> R.string.g_recents
            },
        )
        RadioRow(label, a == value) { onPick(a) }
    }
}

private fun LazyListScope.themeSection(state: LauncherState, s: LumenSettings, blurSupported: Boolean, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item {
        Card {
            val modes = ThemeMode.entries
            ChoiceRow(
                null,
                listOf(stringResource(R.string.theme_system), stringResource(R.string.theme_light), stringResource(R.string.theme_dark), stringResource(R.string.theme_black)),
                modes.indexOf(s.theme),
            ) { i -> update { it.copy(theme = modes[i]) } }
            Divider()
            Text(stringResource(R.string.accent), color = LocalColors.current.text, fontSize = 15.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                LumenSettings.ACCENTS.forEach { c ->
                    val selected = c == s.accent
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                            .border(if (selected) 3.dp else 0.dp, if (selected) LocalColors.current.text else Color.Transparent, CircleShape)
                            .clickable { update { it.copy(accent = c) } },
                    )
                }
            }
        }
    }
    item {
        Card {
            val styles = GlassStyle.entries
            ChoiceRow(
                stringResource(R.string.glass_design),
                listOf(stringResource(R.string.glass_none), stringResource(R.string.glass_frosted), stringResource(R.string.glass_liquid)),
                styles.indexOf(s.glass),
            ) { i -> update { it.copy(glass = styles[i]) } }
            if (s.glass != GlassStyle.NONE) {
                Divider()
                SliderRow(stringResource(R.string.glass_level), s.glassLevel, 0f..1f, 19, { "${(it * 100).roundToInt()}%" }) { v ->
                    update { it.copy(glassLevel = v) }
                }
                Divider()
                SwitchRow(stringResource(R.string.glass_icons), stringResource(R.string.glass_icons_sub), s.glassIcons) { v ->
                    update { it.copy(glassIcons = v) }
                }
            }
            Divider()
            Text(
                stringResource(
                    when {
                        s.glass == GlassStyle.NONE -> R.string.glass_note_none
                        blurSupported -> R.string.glass_note_blur
                        else -> R.string.glass_note_noblur
                    },
                ),
                color = LocalColors.current.subText, fontSize = 12.sp,
            )
        }
    }
    item {
        Card {
            ActionRow(stringResource(R.string.wallpaper)) { state.openWallpaperPicker() }
        }
    }
}

private fun LazyListScope.motionSection(s: LumenSettings, systemOff: Boolean, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item {
        Card {
            val speeds = MotionSpeed.entries
            ChoiceRow(
                stringResource(R.string.motion_speed),
                listOf(stringResource(R.string.speed_slow), stringResource(R.string.speed_normal), stringResource(R.string.speed_fast)),
                speeds.indexOf(s.motion),
            ) { i -> update { it.copy(motion = speeds[i]) } }
            Divider()
            SwitchRow(stringResource(R.string.reduce_motion), stringResource(R.string.reduce_motion_sub), s.reduceMotion) { v -> update { it.copy(reduceMotion = v) } }
            if (systemOff) {
                Divider()
                Text(stringResource(R.string.system_anim_off), color = LocalColors.current.subText, fontSize = 12.sp)
            }
        }
    }
}

private fun LazyListScope.hiddenSection(s: LumenSettings, apps: AppsSnapshot, spec: IconSpec, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item { Text(stringResource(R.string.hidden_note), color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp)) }
    items(apps.list, key = { it.key }) { app ->
        val hidden = app.key in s.hidden
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LocalColors.current.card)
                .clickable { update { it.copy(hidden = if (hidden) it.hidden - app.key else it.hidden + app.key) } }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconImage(app, spec, 36.dp)
            Spacer(Modifier.width(12.dp))
            Text(app.label, color = LocalColors.current.text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
            Switch(checked = hidden, onCheckedChange = { v -> update { it.copy(hidden = if (v) it.hidden + app.key else it.hidden - app.key) } })
        }
    }
}

private fun LazyListScope.backupSection(onExport: () -> Unit, onImport: () -> Unit, onReset: () -> Unit) {
    item {
        Card {
            ActionRow(stringResource(R.string.export_settings), onClick = onExport)
            Divider()
            ActionRow(stringResource(R.string.import_settings), onClick = onImport)
            Divider()
            ActionRow(stringResource(R.string.reset_layout), onClick = onReset)
        }
    }
}

private fun LazyListScope.languageSection() {
    item {
        val ctx = LocalContext.current
        var chosen by remember { mutableStateOf(Languages.current(ctx)) }
        Card {
            RadioRow(stringResource(R.string.language_system), chosen.isEmpty()) {
                chosen = ""; (ctx as? Activity)?.let { Languages.apply(it, "") }
            }
            Languages.ALL.forEach { lang ->
                Divider()
                RadioRow(lang.name, chosen == lang.tag) {
                    chosen = lang.tag; (ctx as? Activity)?.let { Languages.apply(it, lang.tag) }
                }
            }
        }
    }
}

private fun LazyListScope.aboutSection() {
    item {
        Card {
            Text(stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME, color = LocalColors.current.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.about_power), color = LocalColors.current.subText, fontSize = 13.sp)
        }
    }
}

private fun LazyListScope.islandSection(s: LumenSettings, update: (((LumenSettings) -> LumenSettings)) -> Unit) {
    item {
        val ctx = LocalContext.current
        var granted by remember { mutableStateOf(IslandAccess.read(ctx)) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { granted = IslandAccess.read(ctx) }
        // The pill stays on screen while this page is open, so changes are visible at once.
        DisposableEffect(Unit) {
            val life = (ctx as? ComponentActivity)?.lifecycle
            val watch = LifecycleEventObserver { _, e ->
                if (e == Lifecycle.Event.ON_RESUME) IslandBus.preview = true
                if (e == Lifecycle.Event.ON_PAUSE) IslandBus.preview = false
            }
            life?.addObserver(watch) // replays ON_RESUME when already resumed
            onDispose { life?.removeObserver(watch); IslandBus.preview = false }
        }
        Card {
            SwitchRow(stringResource(R.string.island), stringResource(R.string.island_sub), s.island) { v -> update { it.copy(island = v) } }
            Divider()
            var naming by remember { mutableStateOf(false) }
            SwitchRow(s.mascotName.ifBlank { stringResource(R.string.mascot) }, stringResource(R.string.mascot_sub), s.mascot) { v ->
                if (!v) IslandBus.mascot = Mascot.AWAY
                update { it.copy(mascot = v) }
            }
            Divider()
            ActionRow(stringResource(R.string.mascot_name)) { naming = true }
            HomeExtras.dock?.let { Divider(); it.SettingsRows(s.mascot) }
            if (BuildConfig.NOTHING) {
                Divider()
                val context = LocalContext.current
                SwitchRow(
                    stringResource(R.string.glyph_toy),
                    stringResource(if (GlyphToys.allowed(context)) R.string.glyph_toy_sub else R.string.glyph_toy_locked),
                    s.glyphToy,
                ) { v -> update { it.copy(glyphToy = v) } }
                Divider()
                ActionRow(stringResource(R.string.glyph_toy_manage)) { GlyphToys.openManager(context) }
            }
            if (naming) {
                var name by remember { mutableStateOf(s.mascotName) }
                AlertDialog(
                    onDismissRequest = { naming = false },
                    title = { Text(stringResource(R.string.mascot_name)) },
                    text = { OutlinedTextField(name, { name = it.take(20) }, singleLine = true) },
                    confirmButton = { TextButton({ update { it.copy(mascotName = name.trim()) }; naming = false }) { Text(stringResource(android.R.string.ok)) } },
                )
            }
            Divider()
            ActionRow(stringResource(if (granted.first) R.string.island_overlay_on else R.string.island_overlay_off)) { ask.launch(IslandAccess.overlaySettings()) }
            Divider()
            ActionRow(stringResource(if (granted.second) R.string.island_media_on else R.string.island_media_off)) { ask.launch(IslandAccess.mediaSettings()) }
        }
    }
    item {
        Card {
            SliderRow(stringResource(R.string.island_x), s.islandX.toFloat(), -150f..150f, 0, { "${it.roundToInt()} dp" }) { v -> update { it.copy(islandX = v.roundToInt()) } }
            SliderRow(stringResource(R.string.island_y), s.islandY.toFloat(), -20f..40f, 0, { "${it.roundToInt()} dp" }) { v -> update { it.copy(islandY = v.roundToInt()) } }
            SliderRow(stringResource(R.string.island_w), s.islandWidth.toFloat(), 80f..220f, 0, { "${it.roundToInt()} dp" }) { v -> update { it.copy(islandWidth = v.roundToInt()) } }
            SliderRow(stringResource(R.string.island_h), s.islandHeight.toFloat(), 20f..48f, 0, { "${it.roundToInt()} dp" }) { v -> update { it.copy(islandHeight = v.roundToInt()) } }
            SliderRow(stringResource(R.string.island_fade), s.islandFadeMs / 1000f, 0f..3f, 29, { "%.1f s".format(it) }) { v -> update { it.copy(islandFadeMs = (v * 10).roundToInt() * 100) } }
            ActionRow(stringResource(R.string.island_reset)) {
                update { val d = LumenSettings(); it.copy(islandX = d.islandX, islandY = d.islandY, islandWidth = d.islandWidth, islandHeight = d.islandHeight) }
            }
        }
    }
}

// ── building blocks ──────────────────────────────────────────────────────────

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(LocalColors.current.card).then(modifier)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        content = content,
    )
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(1.dp).background(LocalColors.current.divider))
}

@Composable
private fun ShapeOption(shape: IconShape, corner: Float, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    val outline = remember(shape, corner) { IconOutlineShape(shape, corner) }
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp).clip(outline).background(if (selected) colors.accent else colors.field))
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 11.sp, color = if (selected) colors.accent else colors.subText, maxLines = 1)
    }
}

@Composable
private fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, format: (Float) -> String, onCommit: (Float) -> Unit) {
    val colors = LocalColors.current
    // Local value while dragging; written to DataStore once, on release.
    var v by remember(value) { mutableFloatStateOf(value) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = colors.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(format(v), color = colors.subText, fontSize = 13.sp)
    }
    Slider(value = v, onValueChange = { v = it }, valueRange = range, steps = steps, onValueChangeFinished = { onCommit(v) })
}

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = LocalColors.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp)) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = colors.text, fontSize = 15.sp)
            if (sub != null) Text(sub, color = colors.subText, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (selected) colors.accent else colors.subText, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(colors.accent)) }
        Spacer(Modifier.width(12.dp))
        Text(label, color = colors.text, fontSize = 15.sp)
    }
}

@Composable
private fun OrderRow(name: String, onUp: () -> Unit, onDown: () -> Unit) {
    val colors = LocalColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = colors.text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
        StepButton(Sym.UP, true, onUp)
        Spacer(Modifier.width(8.dp))
        StepButton(Sym.DOWN, true, onDown)
    }
}

@Composable
private fun StepperRow(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val colors = LocalColors.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(title, color = colors.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        StepButton(Sym.MINUS, value > range.first) { onChange(value - 1) }
        Text(value.toString(), color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(40.dp), textAlign = TextAlign.Center)
        StepButton(Sym.PLUS, value < range.last) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(sym: Sym, enabled: Boolean, onClick: () -> Unit) {
    val colors = LocalColors.current
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(colors.field).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SymIcon(sym, if (enabled) colors.text else colors.subText.copy(alpha = 0.4f), 18.dp)
    }
}

@Composable
private fun ChoiceRow(title: String?, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = LocalColors.current
    if (title != null) {
        Text(title, color = colors.text, fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.field).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) colors.card else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) colors.accent else colors.subText, fontSize = 13.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ActionRow(text: String, onClick: () -> Unit) {
    Text(text, color = LocalColors.current.accent, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp))
}

