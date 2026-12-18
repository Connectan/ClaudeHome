package io.github.connectan.lumen.ui

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.connectan.lumen.BuildConfig
import io.github.connectan.lumen.R
import io.github.connectan.lumen.mascot.Pet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A wallpaper inside the APK: a picture from assets, with the companion placed on it for some. */
private class Bundled(val file: String, val mascot: Boolean = false)

private val BUNDLED = (if (BuildConfig.NOTHING) {
    listOf("orbit", "paperdot", "tide", "spark-dot").map { Bundled(it) } +
        listOf(Bundled("orbit", mascot = true), Bundled("paperdot", mascot = true))
} else emptyList()) + listOf("clay", "contour", "dunes", "haze", "paper", "slate", "spark").map { Bundled(it) } +
    listOf(Bundled("paper", mascot = true), Bundled("slate", mascot = true), Bundled("dunes", mascot = true))

private fun load(ctx: Context, w: Bundled, sample: Int): Bitmap {
    val options = BitmapFactory.Options().apply { inSampleSize = sample; inMutable = w.mascot }
    val bitmap = ctx.assets.open("wallpapers/${w.file}.png").use { BitmapFactory.decodeStream(it, null, options)!! }
    if (w.mascot) {
        // Low on the screen, between where icons sit and the dock.
        val canvas = Canvas(bitmap)
        val size = bitmap.width * 0.3f
        Pet.draw(ctx, canvas, bitmap.width * 0.5f, bitmap.height * 0.76f, size, skinned = false)
    }
    return bitmap
}

@Composable
fun WallpaperPicker(state: LauncherState) {
    val colors = LocalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<Bundled?>(null) }

    fun apply(w: Bundled, which: Int) {
        chosen = null
        val app = ctx.applicationContext
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { WallpaperManager.getInstance(app).setBitmap(load(app, w, 1), null, true, which) }.isSuccess
            }
            Toast.makeText(app, if (ok) R.string.wallpaper_set else R.string.wallpaper_failed, Toast.LENGTH_SHORT).show()
        }
    }

    Box(Modifier.fillMaxSize().background(colors.drawer.copy(alpha = 1f))) {
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            Modifier.fillMaxSize().systemBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.wallpapers), color = colors.text, fontSize = 28.sp, modifier = Modifier.padding(vertical = 12.dp))
            }
            items(BUNDLED) { w ->
                val thumb by produceState<Bitmap?>(null, w) { value = withContext(Dispatchers.IO) { load(ctx, w, 4) } }
                Box(Modifier.fillMaxWidth().aspectRatio(9f / 20f).clip(RoundedCornerShape(16.dp)).background(colors.card).clickable { chosen = w }) {
                    thumb?.let { Image(it.asImageBitmap(), w.file, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(R.string.wallpaper_other), color = colors.accent, fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().clickable {
                        runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), ctx.getString(R.string.wallpaper))) }
                    }.padding(vertical = 14.dp),
                )
            }
        }
        chosen?.let { w ->
            Box(Modifier.fillMaxSize().background(colors.scrim).clickable { chosen = null }, contentAlignment = Alignment.BottomCenter) {
                Column(Modifier.systemBarsPadding().padding(16.dp).clip(RoundedCornerShape(26.dp)).background(colors.card).padding(8.dp)) {
                    Row {
                        listOf(
                            R.string.wallpaper_home to WallpaperManager.FLAG_SYSTEM,
                            R.string.wallpaper_lock to WallpaperManager.FLAG_LOCK,
                            R.string.wallpaper_both to (WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK),
                        ).forEach { (label, which) ->
                            Text(stringResource(label), color = colors.text, fontSize = 15.sp, modifier = Modifier.clickable { apply(w, which) }.padding(horizontal = 18.dp, vertical = 14.dp))
                        }
                    }
                }
            }
        }
    }
}
