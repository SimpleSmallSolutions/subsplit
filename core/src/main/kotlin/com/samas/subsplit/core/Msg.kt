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
        // Plain substitution instead of MessageFormat: no surprises with apostrophes or digit grouping
        return PLACEHOLDER.replace(pattern) { m -> args.getOrNull(m.groupValues[1].toInt())?.toString() ?: m.value }
    }

    /** Like [t] without arguments, but null when no language file has the key. */
    fun opt(key: String): String? = tables.getValue(lang).getProperty(key) ?: tables.getValue(Lang.EN).getProperty(key)

    /** Keys of one language file; used by tests to keep the two files in step. */
    internal fun keys(l: Lang): Set<String> = tables.getValue(l).stringPropertyNames()

    private val PLACEHOLDER = Regex("\\{(\\d+)}")
}
