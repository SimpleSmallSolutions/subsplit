package com.samas.subsplit.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MsgTest {
    @After fun reset() { Msg.lang = Msg.Lang.EN }

    /** A key present in one language only would silently show English (or the key) to the user. */
    @Test fun sameKeysInBothLanguages() {
        assertEquals(Msg.keys(Msg.Lang.EN), Msg.keys(Msg.Lang.RU))
        assertTrue(Msg.keys(Msg.Lang.EN).size > 100)
    }

    /** A translation that drops or adds a placeholder loses a value or prints a stray {n}. */
    @Test fun samePlaceholders() {
        val ph = Regex("\\{\\d+}")
        fun set(l: Msg.Lang, k: String): Set<String> { Msg.lang = l; return ph.findAll(Msg.t(k)).map { it.value }.toSet() }
        for (k in Msg.keys(Msg.Lang.EN)) assertEquals(k, set(Msg.Lang.EN, k), set(Msg.Lang.RU, k))
    }

    @Test fun switchAndFormat() {
        assertEquals("  checked 50 of 1200", Msg.t("log.progress", 50, 1200))      // no digit grouping, leading spaces kept
        assertEquals("Exit: GE", Group.country("ge").title.replace(Links.flag("GE") + " ", ""))
        Msg.lang = Msg.Lang.RU
        assertTrue(Group.RU.title != Msg.keys(Msg.Lang.RU).first() && Group.RU.title.any { it.code > 0x400 })
        assertEquals("no.such.key", Msg.t("no.such.key")); assertEquals(null, Msg.opt("no.such.key"))
    }

    @Test fun formatEdgeCases() {
        assertEquals("tag \"{1}\": the group {1} has no own servers, the rule will go through proxy", Msg.t("warn.tag_empty_group", "{1}"))
        assertEquals("ge: empty, keeping the previous list", Msg.t("log.keep_previous", "ge", "extra"))
        assertEquals("{0}: empty, keeping the previous list", Msg.t("log.keep_previous"))
    }

    /** Android's regex engine is stricter than the JVM's, so the core sticks to patterns that are safe on both. */
    @Test fun noRiskyRegexInSources() {
        val src = File("src/main/kotlin")
        org.junit.Assume.assumeTrue(src.isDirectory)
        val literal = Regex("Regex\\(\"((?:[^\"\\\\]|\\\\.)*)\"")
        src.walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            literal.findAll(f.readText()).forEach { m ->
                val p = m.groupValues[1].replace(Regex("\\\\\\\\[{}]"), "")           // drop escaped braces
                val bare = Regex("\\{\\d+(,\\d*)?\\}").replace(p, "")                  // drop {n} / {n,m} quantifiers
                assertTrue("${f.name}: unescaped brace in regex ${m.groupValues[1]}", '{' !in bare && '}' !in bare)
            }
        }
    }

    /** Every key used in the sources exists, and every key in the files is used. */
    @Test fun keysMatchSources() {
        val src = File("src/main/kotlin")
        org.junit.Assume.assumeTrue(src.isDirectory)
        val text = src.walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val used = Regex("\"((?:group|source|ruleset|err|stage|log|skip|unsup|warn|rules|tmpl|backup)\\.[a-z0-9_]+)\"")
            .findAll(text).map { it.groupValues[1] }.toSet()
        val defined = Msg.keys(Msg.Lang.EN).filter { !it.startsWith("svc") }.toSet()
        assertEquals(emptySet<String>(), used - defined)
        assertEquals(emptySet<String>(), defined - used)
        ServiceCatalog.all.forEach { s -> assertTrue(s.key, s.title.isNotEmpty() && !s.group.startsWith("svcgroup.")) }
    }
}
