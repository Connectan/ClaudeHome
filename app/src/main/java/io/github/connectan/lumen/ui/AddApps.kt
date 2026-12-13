package io.github.connectan.lumen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.R
import io.github.connectan.lumen.data.AppsSnapshot
import io.github.connectan.lumen.data.HomeLayout
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.data.containsApp
import io.github.connectan.lumen.icons.IconSpec

/** Edit mode's list of apps: tap one to put it on Home. The ones already there are faded. */
@Composable
fun AddApps(state: LauncherState, settings: LumenSettings, apps: AppsSnapshot, layout: HomeLayout, spec: IconSpec) {
    val colors = LocalColors.current
    var query by remember { mutableStateOf("") }
    val list = remember(apps, settings.hidden, query) {
        apps.list.filter { it.key !in settings.hidden && it.label.contains(query.trim(), ignoreCase = true) }
    }
    Column(Modifier.fillMaxSize().background(colors.drawer.copy(alpha = 1f)).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.add_apps_title), color = colors.text, fontSize = 24.sp, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.edit_done), colors.accent, androidx.compose.ui.graphics.Color.White) { state.screen = Screen.HOME }
        }
        OutlinedTextField(
            query, { query = it }, singleLine = true,
            placeholder = { Text(stringResource(R.string.add_apps_search)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        LazyVerticalGrid(
            GridCells.Adaptive(80.dp),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(list, key = { it.key }) { app ->
                val there = layout.containsApp(app.key)
                Column(
                    Modifier.alpha(if (there) 0.35f else 1f).clickable(enabled = !there) { state.addFromPicker(app) }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box { AppIconImage(app, spec, settings.iconSize.dp) }
                    Text(
                        if (there) stringResource(R.string.added) else app.label,
                        color = colors.text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
