package io.github.connectan.lumen.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.AppInfo
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.icons.IconSpec
import io.github.connectan.lumen.system.RecentSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Recent apps": a row of cards. Long-press a card and pull it up — the window zones appear
 * (top-left = split screen, top-right = floating window); tap opens the app normally.
 *
 * Build A reads the system usage history (with the user's "Usage access" grant), build B the
 * apps opened from Claude Home. Either way the list is read once when the sheet opens.
 */
@Composable
fun RecentsSheet(state: LauncherState, apps: AppsSnapshot, spec: IconSpec, settings: LumenSettings) {
    val ctx = LocalContext.current
    val colors = LocalColors.current
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, state.motion(spring(dampingRatio = 0.84f, stiffness = state.stiff(520f)))) }
    val access = remember { RecentSource.hasAccess(ctx) }
    var list by remember { mutableStateOf<List<AppInfo>?>(null) }
    LaunchedEffect(apps) {
        val launched = state.graph.usage.recent.value
        list = withContext(Dispatchers.Default) { RecentSource.recent(ctx, apps, launched, LIMIT) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }
            .background(colors.scrim)
            .pointerInput(Unit) { detectTapGestures { state.closeRecents() } },
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 16.dp)
                .fillMaxWidth()
                .graphicsLayer { translationY = (1f - appear.value) * 90.dp.toPx() }
                .glass(RoundedCornerShape(30.dp), GlassRole.CARD)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(vertical = 18.dp),
        ) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                BasicText(
                    stringResource(R.string.g_recents),
                    style = TextStyle(color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    stringResource(
                        when {
                            RecentSource.USES_USAGE_ACCESS && access -> R.string.recents_from_usage
                            else -> R.string.recents_from_launcher
                        },
                    ) + "\n" + stringResource(R.string.recents_hint),
                    style = TextStyle(color = colors.subText, fontSize = 12.sp, lineHeight = 17.sp),
                )
            }
            if (RecentSource.USES_USAGE_ACCESS && !access) {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .padding(horizontal = 14.dp)
                        .fillMaxWidth()
                        .glass(RoundedCornerShape(20.dp), GlassRole.FIELD)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        stringResource(R.string.recents_access_body),
                        style = TextStyle(color = colors.text, fontSize = 12.sp, lineHeight = 17.sp),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    PillButton(stringResource(R.string.recents_access_button), colors.accent, Color.White) {
                        state.closeRecents()
                        RecentSource.accessIntent(ctx)?.let { state.startIntent(it) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            val items = list
            when {
                items == null -> Spacer(Modifier.height(settings.iconSize.dp + 52.dp))
                items.isEmpty() -> BasicText(
                    stringResource(R.string.recents_empty),
                    style = TextStyle(color = colors.subText, fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                )
                else -> LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items, key = { it.key }) { app ->
                        Box(
                            Modifier
                                .width(settings.iconSize.dp + 44.dp)
                                .glass(RoundedCornerShape(22.dp), GlassRole.FIELD)
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            AppCell(state, app, AppItem(app.key), Source.RECENTS, spec, settings, colors.text, showLabel = true)
                        }
                    }
                }
            }
        }
    }
}

private const val LIMIT = 12
