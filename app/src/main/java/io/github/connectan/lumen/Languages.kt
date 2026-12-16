package io.github.connectan.lumen

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The language of the app, which can differ from the phone's. From Android 13 on the system keeps it (and
 * offers it in its own per-app language settings); before that it is kept here and applied to the activity.
 */
object Languages {
    class Lang(val tag: String, val name: String)

    /** Each in its own language, so it can be found whatever the current one is. */
    val ALL = listOf(
        Lang("en", "English"),
        Lang("ja", "日本語"),
        Lang("zh-CN", "简体中文"),
        Lang("zh-TW", "繁體中文"),
        Lang("ko", "한국어"),
        Lang("es", "Español"),
        Lang("fr", "Français"),
        Lang("de", "Deutsch"),
        Lang("pt-BR", "Português (Brasil)"),
        Lang("ru", "Русский"),
    )

    private const val PREFS = "language"
    private const val KEY = "tag"

    private fun saved(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()

    /** The tag chosen in the app, or "" for following the phone. */
    fun current(ctx: Context): String {
        val tag = if (Build.VERSION.SDK_INT >= 33) {
            ctx.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else it[0].toLanguageTag() }
        } else saved(ctx)
        if (tag.isEmpty()) return ""
        val l = Locale.forLanguageTag(tag)
        return ALL.firstOrNull { val a = Locale.forLanguageTag(it.tag); a.language == l.language && (a.country == l.country || l.country.isEmpty() || ALL.count { b -> b.tag.startsWith(l.language) } == 1) }?.tag ?: ""
    }

    /** For activities before Android 13: the chosen language over the phone's. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = saved(base)
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    /** "" follows the phone. */
    fun apply(activity: Activity, tag: String) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else activity.recreate()
    }
}
