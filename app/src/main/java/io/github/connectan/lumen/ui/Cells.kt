package io.github.connectan.lumen.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.animate
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.mascot.perch
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.FolderItem
import io.github.connectan.lumen.data.HomeItem
import io.github.connectan.lumen.data.IconShape
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.graph
import io.github.connectan.lumen.icons.IconShapes
import io.github.connectan.lumen.icons.IconSpec
import kotlin.math.abs
import kotlin.math.min

/** Compose outline using the same path as rendered icons, so folders match app icons. */
class IconOutlineShape(private val shape: IconShape, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val s = min(size.width, size.height)
        return Outline.Generic(IconShapes.path(shape, corner, s).asComposePath())
    }
}

/** Not state: written on placement, read when a gesture needs the icon's position. */
class CoordHolder {
    var coords: LayoutCoordinates? = null
    fun bounds(): Rect? = coords?.takeIf { it.isAttached }?.boundsInRoot()
}

@Composable
fun AppIconImage(app: AppInfo, spec: IconSpec, size: Dp, modifier: Modifier = Modifier) {
    val icons = LocalContext.current.graph.icons
    val key = remember(app.key, app.versionCode, spec) { icons.keyFor(app, spec) }
    var bitmap by remember(key) { mutableStateOf<ImageBitmap?>(icons.peek(key)) }
    if (bitmap == null) LaunchedEffect(key) { bitmap = icons.get(app, spec) }
    val b = bitmap
    if (b != null) Image(bitmap = b, contentDescription = app.label, modifier = modifier.size(size))
    else Spacer(modifier.size(size))
}

@Composable
fun Label(text: String, color: Color, lines: Int, maxWidth: Dp) {
    BasicText(
        text = text,
        style = TextStyle(color = color, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 6.dp).widthIn(max = maxWidth),
    )
}

/** Small "−" in edit mode: remove from Home with one tap. */
@Composable
fun RemoveBadge(modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalColors.current
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(colors.card)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 10.dp, height = 2.dp).background(colors.text))
    }
}

/** One Home / dock / drawer / folder item. */
@Composable
fun ItemCell(
    state: LauncherState,
    item: HomeItem,
    source: Source,
    apps: AppsSnapshot,
    spec: IconSpec,
    settings: LumenSettings,
    labelColor: Color,
    showLabel: Boolean,
    folderId: String? = null,
) {
    when (item) {
        is AppItem -> {
            val app = apps.byKey[item.key] ?: return   // unavailable (e.g. work profile paused)
            AppCell(state, app, item, source, spec, settings, labelColor, showLabel, folderId)
        }
        is FolderItem -> FolderCell(state, item, source, apps, spec, settings, labelColor, showLabel)
    }
}

@Composable
fun AppCell(
    state: LauncherState,
    app: AppInfo,
    item: HomeItem,
    source: Source,
    spec: IconSpec,
    settings: LumenSettings,
    labelColor: Color,
    showLabel: Boolean,
    folderId: String? = null,
) {
    val iconDp = settings.iconSize.dp
    val holder = remember { CoordHolder() }
    val merging = state.drag.target.let { it is DropTarget.Merge && it.targetId == item.id }
    val scale by animateFloatAsState(if (merging) 1.12f else 1f, state.motion(spring(dampingRatio = 0.6f, stiffness = 600f)), label = "merge")
    val removable = state.editMode && (source == Source.PAGE || source == Source.DOCK)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(iconDp)
                .then(if (source == Source.PAGE) Modifier.perch(state, item.id) else Modifier)
                .then(if (source.inLayout) Modifier.landing(state, item.id) else Modifier)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .onPlaced { holder.coords = it }
                .iconGestures(
                    onTap = { if (!(state.editMode && source.inLayout)) state.launch(app, holder.bounds()) },
                    onLongPress = { local ->
                        val c = holder.coords ?: return@iconGestures
                        state.onLongPress(item, app, source, c.boundsInRoot(), c.localToRoot(local), folderId)
                    },
                ),
        ) {
            AppIconImage(app, spec, iconDp)
            if (removable) RemoveBadge(Modifier.align(Alignment.TopStart).offset((-6).dp, (-6).dp)) { state.removeFromHome(item) }
        }
        if (showLabel) Label(app.label, labelColor, settings.labelLines, iconDp + 26.dp)
    }
}

@Composable
fun FolderCell(
    state: LauncherState,
    folder: FolderItem,
    source: Source,
    apps: AppsSnapshot,
    spec: IconSpec,
    settings: LumenSettings,
    labelColor: Color,
    showLabel: Boolean,
) {
    val iconDp = settings.iconSize.dp
    val holder = remember { CoordHolder() }
    val merging = state.drag.target.let { it is DropTarget.Merge && it.targetId == folder.id }
    val scale by animateFloatAsState(if (merging) 1.12f else 1f, state.motion(spring(dampingRatio = 0.6f, stiffness = 600f)), label = "merge")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(iconDp)
                .then(if (source == Source.PAGE) Modifier.perch(state, folder.id) else Modifier)
                .then(if (source.inLayout) Modifier.landing(state, folder.id) else Modifier)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .onPlaced { holder.coords = it }
                .iconGestures(
                    onTap = { state.openFolder(folder, holder.bounds() ?: Rect.Zero) },
                    onLongPress = { local ->
                        val c = holder.coords ?: return@iconGestures
                        state.onLongPress(folder, null, source, c.boundsInRoot(), c.localToRoot(local))
                    },
                ),
        ) {
            FolderTile(folder, apps, spec, settings, iconDp)
            if (state.editMode) RemoveBadge(Modifier.align(Alignment.TopStart).offset((-6).dp, (-6).dp)) { state.removeFromHome(folder) }
        }
        if (showLabel) Label(folder.name, labelColor, settings.labelLines, iconDp + 26.dp)
    }
}

/** Folder tile: the icon shape on a soft plate with a 3×3 preview of its apps. */
@Composable
fun FolderTile(folder: FolderItem, apps: AppsSnapshot, spec: IconSpec, settings: LumenSettings, size: Dp) {
    val colors = LocalColors.current
    val shape = remember(settings.shape, settings.corner) { IconOutlineShape(settings.shape, settings.corner) }
    val mini = size * 0.22f
    val gap = size * 0.045f
    val list = remember(folder.apps, apps) { folder.apps.mapNotNull { apps.byKey[it] }.take(9) }
    Box(Modifier.size(size).glass(shape, GlassRole.PANEL), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (r in 0 until 3) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (c in 0 until 3) {
                    val a = list.getOrNull(r * 3 + c)
                    if (a != null) AppIconImage(a, spec, mini) else Spacer(Modifier.size(mini))
                }
            }
        }
    }
}

/** Dots that follow the finger while swiping; drawn only — idle pages never redraw it. */
@Composable
fun PageIndicator(
    pager: PagerState,
    active: Color,
    inactive: Color,
    offset: Int = 0,
    count: Int = pager.pageCount,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(width = (count * 14).dp, height = 6.dp)) {
        val pos = pager.currentPage + pager.currentPageOffsetFraction - offset
        val step = 14.dp.toPx()
        val r = 3.dp.toPx()
        for (i in 0 until count) {
            val d = (1f - abs(pos - i)).coerceIn(0f, 1f)
            drawCircle(lerp(inactive.copy(alpha = inactive.alpha * 0.4f), active, d), r, Offset(step * i + step / 2f, size.height / 2f))
        }
    }
}

/** Flies an icon that was just dropped from under the finger into its cell. Runs once; idle costs nothing. */
@Composable
private fun Modifier.landing(state: LauncherState, id: String): Modifier {
    val fly = remember { Fly() }
    val scope = rememberCoroutineScope()
    return onPlaced { c ->
        val l = state.landed
        if (l != null && l.id == id && SystemClock.uptimeMillis() - l.at < 600) {
            state.landed = null
            fly.from = l.topLeft - c.positionInRoot()
            fly.left = 1f
            scope.launch {
                animate(1f, 0f, animationSpec = spring(dampingRatio = 0.72f, stiffness = state.stiff(520f), visibilityThreshold = 0.002f)) { v, _ -> fly.left = v }
            }
        }
    }.graphicsLayer {
        val k = fly.left
        translationX = fly.from.x * k
        translationY = fly.from.y * k
        scaleX = 1f + 0.18f * k
        scaleY = scaleX
    }
}

private class Fly {
    var from = Offset.Zero
    var left by mutableFloatStateOf(0f)
}
