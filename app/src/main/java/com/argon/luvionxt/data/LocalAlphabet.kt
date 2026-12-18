package com.argon.luvionxt.data

import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** A single script-grouped alphabet for display ordering and jump labels. */
internal class LocalAlphabet(private val locale: Locale, private val ignoreThe: Boolean) {
    /**
     * Contiguous script groups in display order. Separating scripts guarantees that
     * Hiragana (`あ`), Katakana (`ア`), Han (`漢`), Hangul (`한`), Cyrillic (`А`),
     * Greek (`Α`), etc. never interleave and each script sorts with its own locale rules.
     */
    internal enum class ScriptGroup(val railLabel: String?, val scriptLocale: Locale?) {
        SYMBOL("#", null),
        LATIN(null, null),
        GREEK("Α", Locale.forLanguageTag("el")),
        CYRILLIC("А", Locale.forLanguageTag("ru")),
        ARABIC("ع", Locale.forLanguageTag("ar")),
        HEBREW("א", Locale.forLanguageTag("he")),
        DEVANAGARI("अ", Locale.forLanguageTag("hi")),
        THAI("ก", Locale.forLanguageTag("th")),
        HANGUL("한", Locale.KOREAN),
        HIRAGANA("あ", Locale.JAPANESE),
        KATAKANA("ア", Locale.JAPANESE),
        HAN("漢", Locale.JAPANESE),
        OTHER("…", null),
    }

    private val latinPrimary = Collator.getInstance(locale).apply {
        strength = Collator.PRIMARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }
    private val latinTertiary = Collator.getInstance(locale).apply {
        strength = Collator.TERTIARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }
    private val scriptCollators = ConcurrentHashMap<ScriptGroup, Collator>()
    private val labelCache = ConcurrentHashMap<Int, String>()

    private fun collatorFor(group: ScriptGroup): Collator = scriptCollators.computeIfAbsent(group) { g ->
        Collator.getInstance(g.scriptLocale ?: locale).apply {
            strength = Collator.TERTIARY
            decomposition = Collator.CANONICAL_DECOMPOSITION
        }
    }

    fun key(name: String): String {
        val trimmed = name.trimStart()
        if (!ignoreThe || !trimmed.startsWith("The", ignoreCase = true) ||
            trimmed.getOrNull(3)?.isWhitespace() != true
        ) return trimmed
        return trimmed.drop(4).trimStart().ifEmpty { trimmed }
    }

    internal fun scriptGroup(keyText: String): ScriptGroup {
        if (keyText.isEmpty()) return ScriptGroup.SYMBOL
        val c0 = keyText[0]
        if (c0 in 'A'..'Z' || c0 in 'a'..'z') return ScriptGroup.LATIN
        if (c0.code < 128) return ScriptGroup.SYMBOL
        val first = Normalizer.normalize(keyText.take(4), Normalizer.Form.NFC).codePointAt(0)
        // U+3006 (〆, ideographic closing mark) is classified as OTHER_LETTER in Unicode
        // but belongs under `#` rather than creating its own rail bucket.
        if (!Character.isLetter(first) || first == 0x3006) return ScriptGroup.SYMBOL
        return when (Character.UnicodeScript.of(first)) {
            Character.UnicodeScript.LATIN -> ScriptGroup.LATIN
            Character.UnicodeScript.GREEK -> ScriptGroup.GREEK
            Character.UnicodeScript.CYRILLIC -> ScriptGroup.CYRILLIC
            Character.UnicodeScript.ARABIC -> ScriptGroup.ARABIC
            Character.UnicodeScript.HEBREW -> ScriptGroup.HEBREW
            Character.UnicodeScript.DEVANAGARI -> ScriptGroup.DEVANAGARI
            Character.UnicodeScript.THAI -> ScriptGroup.THAI
            Character.UnicodeScript.HANGUL -> ScriptGroup.HANGUL
            Character.UnicodeScript.HIRAGANA -> ScriptGroup.HIRAGANA
            Character.UnicodeScript.KATAKANA -> ScriptGroup.KATAKANA
            Character.UnicodeScript.HAN -> ScriptGroup.HAN
            else -> ScriptGroup.OTHER
        }
    }

    fun compare(left: String, right: String): Int {
        val lk = key(left)
        val rk = key(right)
        val lg = scriptGroup(lk)
        val rg = scriptGroup(rk)
        if (lg != rg) return lg.ordinal - rg.ordinal
        if (lg == ScriptGroup.LATIN) {
            val primary = synchronized(latinPrimary) { latinPrimary.compare(lk, rk) }
            if (primary != 0) return primary
            return synchronized(latinTertiary) { latinTertiary.compare(lk, rk) }
        }
        val c = collatorFor(lg)
        return synchronized(c) { c.compare(lk, rk) }
    }

    fun label(name: String): String {
        val k = key(name)
        if (k.isEmpty()) return "#"
        val c0 = k[0]
        // Fast O(1) ASCII path for 95%+ of titles (zero Normalizer, Regex, or Collator overhead).
        if (c0 in 'A'..'Z' && (k.length == 1 || Character.getType(k[1]) != Character.NON_SPACING_MARK.toInt())) {
            return ASCII_LABELS[c0 - 'A']
        }
        if (c0 in 'a'..'z' && (k.length == 1 || Character.getType(k[1]) != Character.NON_SPACING_MARK.toInt())) {
            return ASCII_LABELS[c0 - 'a']
        }
        if (c0.code < 128 && !c0.isLetter()) return "#"

        val group = scriptGroup(k)
        group.railLabel?.let { return it }

        val text = Normalizer.normalize(k, Normalizer.Form.NFC)
        if (text.isEmpty()) return "#"
        val first = text.codePointAt(0)
        return labelCache.computeIfAbsent(first) { cp ->
            val original = String(Character.toChars(Character.toUpperCase(cp)))
            val base = Normalizer.normalize(original, Normalizer.Form.NFD)
                .replace(COMBINING_MARKS, "")
            val same = synchronized(latinPrimary) { latinPrimary.compare(original, base) == 0 }
            if (same) base else original
        }
    }

    private companion object {
        val COMBINING_MARKS = Regex("\\p{M}+")
        val ASCII_LABELS = Array(26) { ('A' + it).toString() }
    }
}
