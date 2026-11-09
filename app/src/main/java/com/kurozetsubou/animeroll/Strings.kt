package com.kurozetsubou.animeroll

import android.content.Context
import android.content.res.Resources
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Translations. Texts live in res/values/strings.xml (English, the fallback) and res/values-<code>/strings.xml.
 * The language is the system one unless the user picked another in Profile (saved in prefs, applied in attachBaseContext).
 * To add a language: see TRANSLATIONS.md.
 */
object L {
    lateinit var res: Resources
    private const val KEY = "lang"

    private fun prefs(c: Context) = c.getSharedPreferences("animeroll", Context.MODE_PRIVATE)

    /** Chosen language tag ("it", "pt-BR"...) or null for the system language. */
    fun chosen(c: Context): String? = prefs(c).getString(KEY, null)
    fun choose(c: Context, tag: String?) { prefs(c).edit().putString(KEY, tag).apply() }

    /** Context whose resources use the chosen language (called from Activity.attachBaseContext). */
    fun wrap(base: Context): Context {
        val tag = chosen(base) ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val cfg = android.content.res.Configuration(base.resources.configuration)
        cfg.setLocale(locale)
        return base.createConfigurationContext(cfg)
    }

    /** Languages declared in res/xml/locales_config.xml (the same list the Android 13+ per-app language screen uses). */
    fun available(c: Context): List<String> = runCatching {
        val out = mutableListOf<String>()
        c.resources.getXml(R.xml.locales_config).use { p ->
            while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (p.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && p.name == "locale")
                    p.getAttributeValue("http://schemas.android.com/apk/res/android", "name")?.let { out.add(it) }
            }
        }
        out
    }.getOrDefault(listOf("en"))

    /** A language's own name ("Italiano"). */
    fun nativeName(tag: String): String = Locale.forLanguageTag(tag).let { it.getDisplayName(it).replaceFirstChar { c -> c.uppercase(it) } }
}

fun tr(@StringRes id: Int, vararg args: Any): String = L.res.getString(id, *args)
fun trn(@StringRes id: Int, n: Int, vararg args: Any): String = L.res.getQuantityString(id, n, *args)

val LIST_STATUSES = listOf("CURRENT", "PLANNING", "COMPLETED", "PAUSED", "DROPPED", "REPEATING")

/** Label of a list status (same for AniList and MyAnimeList). */
fun listStatusLabel(s: String): String = when (s) {
    "CURRENT" -> tr(R.string.st_watching); "PLANNING" -> tr(R.string.st_planning); "COMPLETED" -> tr(R.string.st_completed)
    "PAUSED" -> tr(R.string.st_paused); "DROPPED" -> tr(R.string.st_dropped); "REPEATING" -> tr(R.string.st_rewatching); else -> s
}
