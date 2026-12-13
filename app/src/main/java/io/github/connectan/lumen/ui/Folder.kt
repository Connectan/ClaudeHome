package io.github.connectan.lumen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.FolderItem
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.icons.IconSpec
import kotlin.math.max
import kotlin.math.min

/**
 * An open folder: a large rounded card that grows out of the folder tile (spring),
 * 3 × 3 apps per page, name editable in place.
 */
@Composable
fun FolderOverlay(state: LauncherState, open: OpenFolder, folder: FolderItem, apps: AppsSnapshot, spec: IconSpec, settings: LumenSettings) {
    val colors = LocalColors.current
    val list = remember(folder.apps, apps) { folder.apps.mapNotNull { apps.byKey[it] } }
    val pageCount = max(1, (list.size + 8) / 9)
    val progress = open.progress

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rootW = constraints.maxWidth.toFloat()
        val rootH = constraints.maxHeight.toFloat()
        // Dim behind the card — only while a folder is open.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .background(colors.scrim)
                .pointerInput(Unit) { detectTapGestures { state.closeFolder() } },
        )
        val cardW = min(maxWidth.value - 40f, 360f).dp
        Column(
            Modifier
                .align(Alignment.Center)
                .width(cardW)
                .graphicsLayer {
                    val v = progress.value
                    val o = open.origin
                    val sx = if (size.width > 0f && o.width > 0f) o.width / size.width else 0.2f
                    val sy = if (size.height > 0f && o.height > 0f) o.height / size.height else 0.2f
                    scaleX = lerp(sx, 1f, v)
                    scaleY = lerp(sy, 1f, v)
                    translationX = if (o.width > 0f) (o.center.x - rootW / 2f) * (1f - v) else 0f
                    translationY = if (o.height > 0f) (o.center.y - rootH / 2f) * (1f - v) else 0f
                    alpha = (v * 1.8f).coerceIn(0f, 1f)
                    shape = RoundedCornerShape(32.dp)
                    clip = true
                }
                .glass(RoundedCornerShape(32.dp), GlassRole.CARD)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 14.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FolderName(state, folder)
            Spacer(Modifier.height(14.dp))
            val pager = rememberPagerState { pageCount }
            HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth(), key = { it }) { page ->
                Column {
                    for (r in 0 until 3) Row(Modifier.fillMaxWidth()) {
                        for (c in 0 until 3) {
                            val app = list.getOrNull(page * 9 + r * 3 + c)
                            Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
                                if (app != null) {
                                    AppCell(state, app, AppItem(app.key), Source.FOLDER, spec, settings, colors.text, showLabel = true, folderId = folder.id)
                                }
                            }
                        }
                    }
                }
            }
            if (pageCount > 1) {
                Spacer(Modifier.height(6.dp))
                PageIndicator(pager, colors.accent, colors.subText)
            }
        }
    }
}

@Composable
private fun FolderName(state: LauncherState, folder: FolderItem) {
    val colors = LocalColors.current
    val focus = LocalFocusManager.current
    var text by remember(folder.id) { mutableStateOf(folder.name) }
    val latest by rememberUpdatedState(text)
    fun commit() {
        val t = latest.trim()
        if (t.isNotEmpty() && t != folder.name) state.renameFolder(folder.id, t)
    }
    DisposableEffect(folder.id) { onDispose { commit() } }
    BasicTextField(
        value = text,
        onValueChange = { text = it.take(30) },
        singleLine = true,
        textStyle = TextStyle(color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .onFocusChanged { if (!it.isFocused) commit() },
    )
}
