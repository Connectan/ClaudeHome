package io.github.connectan.lumen.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/**
 * How often each app was opened from this launcher, and which were opened last — counted on the
 * device only, written when an app is launched (never in the background). Used for "most used"
 * drawer order and for the "recent apps" sheet.
 */
class UsageStore(ctx: Context, private val scope: CoroutineScope, private val io: CoroutineDispatcher) {
    private val file = AtomicFile(File(ctx.filesDir, "usage.json"))
    private val recentFile = AtomicFile(File(ctx.filesDir, "recent.json"))
    private val serializer = MapSerializer(String.serializer(), Int.serializer())
    private val recentSerializer = ListSerializer(String.serializer())
    private val _counts = MutableStateFlow(read())
    val counts: StateFlow<Map<String, Int>> = _counts
    private val _recent = MutableStateFlow(readRecent())

    /** App keys opened from Claude Home, newest first. */
    val recent: StateFlow<List<String>> = _recent

    private fun read(): Map<String, Int> = try {
        LumenJson.decodeFromString(serializer, file.readFully().decodeToString())
    } catch (e: Exception) {
        emptyMap()
    }

    private fun readRecent(): List<String> = try {
        LumenJson.decodeFromString(recentSerializer, recentFile.readFully().decodeToString())
    } catch (e: Exception) {
        emptyList()
    }

    fun record(key: String) {
        val next = _counts.value.toMutableMap().apply { this[key] = (this[key] ?: 0) + 1 }
        _counts.value = next
        val recent = (listOf(key) + _recent.value.filter { it != key }).take(MAX_RECENT)
        _recent.value = recent
        val text = LumenJson.encodeToString(serializer, next)
        val recentText = LumenJson.encodeToString(recentSerializer, recent)
        scope.launch(io) {
            write(file, text)
            write(recentFile, recentText)
        }
    }

    private fun write(f: AtomicFile, text: String) {
        val out = f.startWrite()
        try {
            out.write(text.encodeToByteArray()); f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
        }
    }

    private companion object {
        const val MAX_RECENT = 24
    }
}
