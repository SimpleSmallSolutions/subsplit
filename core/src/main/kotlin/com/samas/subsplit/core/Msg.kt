package com.samas.subsplit.core

import java.util.Properties

/**
 * User-facing texts produced by the core: check log, errors, warnings, list titles.
 * The core has no Android resources, so the texts live in property files next to the classes
 * (subsplit/messages.properties, subsplit/messages_ru.properties). The app sets [lang] from the
 * phone locale; anything that runs without the app gets English.
 */
object Msg {
    enum class Lang(internal val file: String) { EN("messages.properties"), RU("messages_ru.properties") }

    @Volatile var lang: Lang = Lang.EN

    private val tables: Map<Lang, Properties> by lazy { Lang.values().associateWith(::load) }

    // Properties.load(InputStream) reads ISO-8859-1; the files are UTF-8, hence the explicit reader
    private fun load(l: Lang): Properties = Properties().apply {
        Msg::class.java.getResourceAsStream("/subsplit/${l.file}")?.use { load(it.reader(Charsets.UTF_8)) }
    }

    /** Text for [key] in the current language; `{0}`, `{1}`… are replaced with [args]. Falls back to English, then to the key. */
    fun t(key: String, vararg args: Any?): String {
        val pattern = tables.getValue(lang).getProperty(key) ?: tables.getValue(Lang.EN).getProperty(key) ?: return key
        if (args.isEmpty()) return pattern
        return format(pattern, args)
    }

    /**
     * Replaces `{n}` with args[n] in one pass, by hand. Not MessageFormat (apostrophes, digit grouping)
     * and not a regex: Android's regex engine (ICU) rejects patterns the JVM accepts, such as an
     * unescaped `}`, and the JVM unit tests cannot catch that. 0.10.0 crashed on start because of it.
     */
    private fun format(pattern: String, args: Array<out Any?>): String {
        val out = StringBuilder(pattern.length + 16 * args.size)
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            val close = if (c == '{') pattern.indexOf('}', i + 1) else -1
            val index = if (close > i + 1) pattern.substring(i + 1, close).toIntOrNull() else null
            if (index != null && index in args.indices) { out.append(args[index].toString()); i = close + 1 }
            else { out.append(c); i++ }
        }
        return out.toString()
    }

    /** Like [t] without arguments, but null when no language file has the key. */
    fun opt(key: String): String? = tables.getValue(lang).getProperty(key) ?: tables.getValue(Lang.EN).getProperty(key)

    /** Keys of one language file; used by tests to keep the two files in step. */
    internal fun keys(l: Lang): Set<String> = tables.getValue(l).stringPropertyNames()
}
