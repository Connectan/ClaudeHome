package io.github.connectan.lumen.ui

import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import android.app.SearchManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.MediaStore
import android.text.format.DateFormat
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.BuiltinCard
import io.github.connectan.lumen.data.sideCards
import io.github.connectan.lumen.data.HomeLayout
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.data.WidgetCard
import io.github.connectan.lumen.icons.IconSpec
import io.github.connectan.lumen.system.Sys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Locale

/**
 * The page left of Home: date, music, camera and any widgets the user added.
 * Nothing here ticks: the date is read when the page is composed, music state arrives by callback.
 */
@Composable
fun SideCardPage(
    state: LauncherState,
    layout: HomeLayout,
    settings: LumenSettings,
    apps: AppsSnapshot,
    spec: IconSpec,
    labelColor: Color,
) {
    val colors = LocalColors.current
    // Removed, not just scrolled away: nothing to stand on there any more.
    SideEffect { if (layout.sideCards.none { it is BuiltinCard && it.kind == BuiltinCard.CAMERA }) state.cameraCard = null }
    LazyColumn(
        Modifier.fillMaxSize().onGloballyPositioned { state.sideTop = it.positionInRoot().y },
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "date") {
            DisposableEffect(Unit) { onDispose { state.dateLine = state.dateLine?.translate(0f, -100_000f) } }
            // Headroom for the companion, which stands on the date.
            DateHeader(labelColor, room = if (settings.mascot && settings.island) 30.dp else 0.dp) { state.dateLine = Rect(it.positionInRoot(), it.size.toSize()) }
        }
        items(layout.sideCards, key = { it.key }) { card ->
            when (card) {
                is BuiltinCard -> when (card.kind) {
                    // The mascot stands on this card, and on nothing else on this page.
                    BuiltinCard.CAMERA -> Box(Modifier.onGloballyPositioned { state.cameraCard = Rect(it.positionInRoot(), it.size.toSize()) }) {
                        DisposableEffect(Unit) { onDispose { state.cameraCard = state.cameraCard?.translate(0f, -100_000f) } }
                        CameraCard(state, apps, spec)
                    }
                }
                is WidgetCard -> HostedWidget(state, card.widget, onSide = true, modifier = Modifier.fillMaxWidth().height(card.widget.heightDp.dp))
            }
        }
        item(key = "actions") {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                PillButton(stringResource(R.string.add_widget), null, labelColor) { state.openWidgetPicker(WidgetTarget.Side) }
                PillButton(stringResource(R.string.edit_cards), null, labelColor) { state.openSettings("side") }
            }
        }
    }
}

@Composable
private fun DateHeader(labelColor: Color, room: Dp, onPlaced: (LayoutCoordinates) -> Unit) {
    val locale = Locale.getDefault()
    val text = remember(locale) {
        DateFormat.format(DateFormat.getBestDateTimePattern(locale, "MMMMdEEEE"), Date()).toString()
    }
    BasicText(
        text,
        style = TextStyle(color = labelColor, fontSize = 26.sp, fontWeight = FontWeight.Medium),
        modifier = Modifier.padding(start = 6.dp, top = 8.dp + room, bottom = 4.dp).onGloballyPositioned(onPlaced),
    )
}

@Composable
fun SideCardFrame(title: String, trailing: String? = null, onTrailing: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val colors = LocalColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(26.dp), GlassRole.CARD, flat = colors.card.copy(alpha = if (colors.black) 1f else 0.92f))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(title, style = TextStyle(color = colors.subText, fontSize = 13.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
            if (trailing != null && onTrailing != null) {
                BasicText(
                    trailing,
                    style = TextStyle(color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onTrailing).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

// ── Camera ───────────────────────────────────────────────────────────────────

/**
 * One tap opens the phone's own camera app. Its modes come from the camera app itself: photo,
 * video, plus the shortcuts it publishes (selfie, portrait, … — whatever that maker offers).
 */
@Composable
private fun CameraCard(state: LauncherState, apps: AppsSnapshot, spec: IconSpec) {
    val ctx = LocalContext.current
    val colors = LocalColors.current
    val iconPx = with(LocalDensity.current) { 22.dp.roundToPx() }
    val cameraPkg = remember {
        ctx.packageManager.resolveActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it != "android" }
    }
    val cameraApp = remember(cameraPkg, apps) { apps.list.firstOrNull { it.pkg == cameraPkg && !it.isWork } }
    val shortcuts by produceState(initialValue = emptyList<Pair<ShortcutInfo, ImageBitmap?>>(), cameraPkg) {
        val pkg = cameraPkg ?: return@produceState
        value = withContext(Dispatchers.Default) {
            Sys.shortcutsForPackage(ctx, pkg, Process.myUserHandle()).map { it to Sys.shortcutIcon(ctx, it, iconPx)?.asImageBitmap() }
        }
    }
    val photo = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
    val video = Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)

    SideCardFrame(stringResource(R.string.card_camera), stringResource(R.string.open), { state.startIntent(Intent(photo)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (cameraApp != null) AppIconImage(cameraApp, spec, 44.dp, Modifier.clickable { state.startIntent(Intent(photo)) })
            Spacer(Modifier.width(12.dp))
            BasicText(cameraApp?.label ?: stringResource(R.string.card_camera), style = TextStyle(color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Medium))
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip(stringResource(R.string.cam_photo), null) { state.startIntent(Intent(photo)) }
            ModeChip(stringResource(R.string.cam_video), null) { state.startIntent(Intent(video)) }
            shortcuts.forEach { (s, icon) ->
                ModeChip(s.shortLabel?.toString() ?: "", icon) { Sys.startShortcut(state.view, s, null) }
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, icon: ImageBitmap?, onClick: () -> Unit) {
    val colors = LocalColors.current
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).background(colors.field).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        BasicText(label, style = TextStyle(color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}
