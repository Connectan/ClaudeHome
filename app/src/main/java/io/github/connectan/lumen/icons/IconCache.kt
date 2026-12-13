package io.github.connectan.lumen.icons

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.connectan.lumen.data.AppInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Rendered icons, keyed by (package, user, versionCode, shape, size[, mono colors]).
 * Memory: LruCache. Disk: PNGs in cacheDir/icons. Each icon is rendered once, in the
 * background; an app update changes versionCode and therefore the key.
 */
class IconCache(private val ctx: Context) {
    private val dir = File(ctx.cacheDir, "icons").apply { mkdirs() }

    private val mem = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    private val dispatcher = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "lumen-icons").apply { priority = Thread.NORM_PRIORITY - 2 }
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val inflight = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()
    private var prewarmJob: Job? = null

    fun keyFor(app: AppInfo, spec: IconSpec) = "${app.pkg}_${app.userSerial}_${app.versionCode}_${spec.key}"

    fun peek(key: String): ImageBitmap? = mem.get(key)

    suspend fun get(app: AppInfo, spec: IconSpec): ImageBitmap? {
        val k = keyFor(app, spec)
        mem.get(k)?.let { return it }
        val job = inflight.getOrPut(k) { scope.async { load(app, spec, k) } }
        return try { job.await() } finally { inflight.remove(k, job) }
    }

    private fun load(app: AppInfo, spec: IconSpec, k: String): ImageBitmap? {
        mem.get(k)?.let { return it }
        val f = file(k)
        var bmp: Bitmap? = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        if (bmp == null || bmp.width != spec.sizePx) {
            bmp = runCatching { IconRenderer.render(ctx, app, spec) }.getOrNull() ?: return null
            write(f, bmp)
        }
        return bmp.asImageBitmap().also { mem.put(k, it) }
    }

    /** Render every missing icon to disk once (after app-list or style changes), then drop stale files. */
    fun prewarm(apps: List<AppInfo>, spec: IconSpec) {
        prewarmJob?.cancel()
        prewarmJob = scope.launch {
            val keep = HashSet<String>()
            for (a in apps) {
                ensureActive()
                val k = keyFor(a, spec)
                keep += fileName(k)
                if (mem.get(k) == null && !file(k).exists()) runCatching { get(a, spec) }
            }
            dir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
        }
    }

    fun trim(level: Int) {
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) mem.evictAll() else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) mem.trimToSize(mem.maxSize() / 2)
    }

    private fun fileName(k: String) = k.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".png"
    private fun file(k: String) = File(dir, fileName(k))

    private fun write(f: File, b: Bitmap) {
        runCatching {
            val tmp = File(dir, f.name + ".tmp")
            tmp.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(f)
        }
    }
}
