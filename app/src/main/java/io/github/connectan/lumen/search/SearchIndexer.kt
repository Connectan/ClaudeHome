package io.github.connectan.lumen.search

import android.icu.text.Transliterator
import java.text.Normalizer
import java.util.Locale

/** Precomputed search forms of one app label. */
class SearchKeys(val keys: Array<String>, val sortKey: String, val letter: Char)

/**
 * App-name search without external libraries, using the platform's ICU transliterators:
 *  - substring match on the label (NFKC, case-insensitive)
 *  - kana ⇄ romaji ("ライン" ← "rain", "ちゃっと" → "chatto")
 *  - kanji → pinyin and pinyin initials ("微信" ← "weixin" / "wx")
 * Index forms are built once per app-list change, in the background.
 */
class SearchIndexer {
    private val anyLatin by lazy { tl("Any-Latin; Latin-ASCII; Lower") }
    private val hanLatin by lazy { tl("Han-Latin; Latin-ASCII; Lower") }
    private val kataHira by lazy { tl("Katakana-Hiragana") }
    private val latinHira by lazy { tl("Latin-Hiragana") }

    // Transliterators are not thread-safe: the query path (main thread, while typing) has its own
    // instances, so typing never waits for a background re-index.
    private val qAnyLatin by lazy { tl("Any-Latin; Latin-ASCII; Lower") }
    private val qKataHira by lazy { tl("Katakana-Hiragana") }
    private val queryLock = Any()

    private fun tl(id: String): Transliterator? = try { Transliterator.getInstance(id) } catch (e: Exception) { null }

    @Synchronized
    fun index(label: String, japaneseUi: Boolean): SearchKeys {
        val norm = normalize(label)
        val latin = anyLatin?.transliterate(label)?.let { squash(it.lowercase(Locale.ROOT)) } ?: norm
        val hira = kataHira?.transliterate(norm) ?: norm
        val fromLatin = if (latin.isNotEmpty()) latinHira?.transliterate(latin).orEmpty() else ""
        val hasHan = label.codePoints().anyMatch { isHan(it) }
        val initials = if (hasHan) {
            hanLatin?.transliterate(label).orEmpty().split(WS).filter { it.isNotEmpty() }.joinToString("") { it.take(1) }
        } else ""
        val keys = listOf(norm, latin, hira, fromLatin, initials).filter { it.isNotEmpty() }.distinct().toTypedArray()

        val firstIsHan = label.isNotEmpty() && isHan(label.codePointAt(0))
        val c = latin.firstOrNull()
        // In a Japanese UI, pinyin initials for kanji names would be misleading: group them under '#'.
        val letter = when {
            japaneseUi && firstIsHan -> '#'
            c != null && c in 'a'..'z' -> c.uppercaseChar()
            else -> '#'
        }
        return SearchKeys(keys, latin.ifEmpty { norm }, letter)
    }

    /** What the user typed, plus its hiragana and romaji/pinyin forms. */
    fun queryVariants(query: String): List<String> = synchronized(queryLock) {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        val out = linkedSetOf(q)
        qKataHira?.transliterate(q)?.let { out += it }
        if (q.any { it.code > 0x7F }) qAnyLatin?.transliterate(q)?.let { out += squash(it.lowercase(Locale.ROOT)) }
        return out.filter { it.isNotEmpty() }
    }

    companion object {
        private val WS = Regex("\\s+")

        fun normalize(s: String): String = squash(Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT))

        fun squash(s: String): String = s.filterNot { it.isWhitespace() || it == '-' || it == '·' || it == '.' || it == '\'' }

        private fun isHan(cp: Int) = Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

        /** 0 = no match, higher = better (prefix beats substring). */
        fun score(keys: SearchKeys, variants: List<String>): Int {
            var best = 0
            for (v in variants) for (k in keys.keys) {
                val s = when {
                    k.startsWith(v) -> 3
                    k.contains(v) -> 1
                    else -> 0
                }
                if (s > best) best = s
            }
            return best
        }
    }
}
