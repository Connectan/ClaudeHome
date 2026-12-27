package io.github.connectan.lumen.ui

import io.github.connectan.lumen.data.DrawerAnim
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import io.github.connectan.lumen.data.DrawerSort
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.icons.IconSpec
import io.github.connectan.lumen.search.SearchIndexer
import kotlinx.coroutines.launch

/** Pulling down at the top of the list (or flinging) moves the drawer itself. */
private class DrawerScroll(private val state: LauncherState) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y < 0f && state.drawer.value < 1f) {
            state.dragDrawerBy(available.y)
            return Offset(0f, available.y)
        }
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0f) {
            state.dragDrawerBy(available.y)
            return Offset(0f, available.y)
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (state.drawer.value < 1f) {
            state.settleDrawer(available.y)
            return available
        }
        return Velocity.Zero
    }
}

@Composable
fun Drawer(state: LauncherState, settings: LumenSettings, apps: AppsSnapshot, spec: IconSpec, blur: Boolean) {
    val colors = LocalColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val query = state.query
    val usage by state.graph.usage.counts.collectAsState()
    val byUsage = settings.drawerSort == DrawerSort.USAGE
    // Hidden apps never show in the drawer; "most used" order needs no rail.
    val visible = remember(apps, settings.hidden, byUsage, if (byUsage) usage else null) {
        val l = apps.list.filter { it.key !in settings.hidden }
        if (byUsage) l.sortedByDescending { usage[it.key] ?: 0 } else l
    }
    val variants = remember(query) { if (query.isBlank()) emptyList() else state.graph.search.queryVariants(query) }
    val results = remember(visible, variants) {
        if (variants.isEmpty()) visible
        else visible.mapNotNull { a -> SearchIndexer.score(a.search, variants).takeIf { it > 0 }?.let { a to it } }
            .sortedByDescending { it.second }.map { it.first }
    }
    val letterIndex = remember(visible, byUsage) {
        if (byUsage) emptyMap() else buildMap { visible.forEachIndexed { i, a -> if (!containsKey(a.letter)) put(a.letter, i) } }
    }
    val letters = remember(letterIndex) { letterIndex.keys.toList() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.focusSearch) {
        if (state.focusSearch) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
            state.focusSearch = false
        }
    }
    var railLetter by remember { mutableStateOf<Char?>(null) }
    val conn = remember { DrawerScroll(state) }
    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    // The drawer stays built while shut, so what closing used to throw away is reset here.
    val focusManager = LocalFocusManager.current
    val shut by remember { derivedStateOf { state.drawer.value == 0f } }
    LaunchedEffect(shut) {
        if (shut) {
            keyboard?.hide()
            focusManager.clearFocus()
            gridState.scrollToItem(0)
        }
    }

    // Not placed while shut: nothing of it is drawn or can be touched.
    BoxWithConstraints(
        Modifier.fillMaxSize().layout { m, c ->
            val p = m.measure(c)
            layout(p.width, p.height) { if (!shut) p.place(0, 0) }
        },
    ) {
        val h = constraints.maxHeight.toFloat()
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val v = state.drawer.value.coerceIn(0f, 1f)
                    when (settings.drawerAnim) {
                        DrawerAnim.SLIDE -> translationY = (1f - v) * h * 0.22f
                        DrawerAnim.ZOOM -> { scaleX = 0.9f + 0.1f * v; scaleY = scaleX }
                        DrawerAnim.FADE -> Unit
                    }
                    alpha = v
                    // No off-screen buffer for the fade: less work for the GPU on every frame.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                // Opacity is the user's choice (0–100 %), on top of the optional blur.
                .drawerGlass(settings.drawerOpacity)
                // Touches on empty drawer areas must not fall through to the Home icons beneath.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
        ) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
                // Search header — also a handle: pull it down to close. Gear = settings.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { d -> state.dragDrawerBy(d) },
                            onDragStopped = { v -> state.settleDrawer(v) },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = { state.query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 16.sp),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { results.firstOrNull()?.let { state.launch(it, null) } }),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .glass(RoundedCornerShape(24.dp), GlassRole.FIELD)
                            .padding(horizontal = 20.dp)
                            .focusRequester(focus),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) BasicText(stringResource(R.string.search_hint), style = TextStyle(color = colors.subText, fontSize = 16.sp))
                                inner()
                            }
                        },
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .size(48.dp)
                            .glass(RoundedCornerShape(24.dp), GlassRole.FIELD)
                            .clickable { state.closeDrawer(instant = true); state.openSettings() },
                        contentAlignment = Alignment.Center,
                    ) {
                        SymIcon(Sym.GEAR, colors.text, 22.dp)
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val showRail = query.isEmpty() && letters.size > 1
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (LocalConfiguration.current.screenWidthDp >= 600) settings.drawerCols * 2 else settings.drawerCols),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(end = if (showRail) 22.dp else 0.dp)
                            .nestedScroll(conn),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = navPad + 24.dp),
                    ) {
                        items(results, key = { it.key }) { app ->
                            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.TopCenter) {
                                AppCell(state, app, AppItem(app.key), Source.DRAWER, spec, settings, colors.text, showLabel = true)
                            }
                        }
                    }
                    if (results.isEmpty()) {
                        BasicText(
                            stringResource(R.string.no_results),
                            style = TextStyle(color = colors.subText, fontSize = 15.sp, textAlign = TextAlign.Center),
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
                        )
                    }
                    if (showRail) {
                        AlphabetRail(
                            letters = letters,
                            active = railLetter,
                            modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = navPad),
                        ) { ch ->
                            if (ch != null && ch != railLetter) {
                                letterIndex[ch]?.let { i -> scope.launch { gridState.scrollToItem(i) } }
                                state.haptics.tick()
                            }
                            railLetter = ch
                        }
                    }
                    railLetter?.let { ch ->
                        Box(
                            Modifier.align(Alignment.Center).size(76.dp).glass(RoundedCornerShape(26.dp), GlassRole.CARD),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(ch.toString(), style = TextStyle(color = colors.accent, fontSize = 34.sp, fontWeight = FontWeight.Medium))
                        }
                    }
                }
            }
        }
    }
}

/** A–Z fast-scroll: touch or slide along it to jump. */
@Composable
private fun AlphabetRail(letters: List<Char>, active: Char?, modifier: Modifier, onActive: (Char?) -> Unit) {
    val colors = LocalColors.current
    val callback by rememberUpdatedState(onActive)
    Column(
        modifier
            .width(26.dp)
            .fillMaxHeight()
            .padding(vertical = 12.dp)
            .pointerInput(letters) {
                fun pick(y: Float) {
                    if (letters.isEmpty()) return
                    val i = (y / size.height * letters.size).toInt().coerceIn(0, letters.lastIndex)
                    callback(letters[i])
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        if (!c.pressed) break
                        pick(c.position.y)
                    }
                    callback(null)
                }
            },
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        letters.forEach { ch ->
            BasicText(
                ch.toString(),
                style = TextStyle(
                    color = if (ch == active) colors.accent else colors.subText,
                    fontSize = 10.sp,
                    fontWeight = if (ch == active) FontWeight.Bold else FontWeight.Medium,
                ),
            )
        }
    }
}
