package com.argon.luvionxt.data.lyrics

/**
 * Enhanced ("A2") LRC — a normal LRC line with a stamp in front of each word:
 *
 * ```
 * [00:27.39]<00:27.39>I <00:27.54>been <00:27.74>tryna <00:28.07>call
 * ```
 *
 * This is what Musixmatch's rich sync becomes, and it is what SimpMusic
 * serves. Only starts are written down, so each word runs until the next one
 * begins, and the last word of a line until the next line does.
 */
object EnhancedLrc {

    private val LINE = Regex("""^\[(\d{1,3}):(\d{2})[.:](\d{2,3})](.*)$""")
    private val WORD = Regex("""<(\d{1,3}):(\d{2})[.:](\d{2,3})>([^<]*)""")

    /** Empty when [lrc] carries no word stamps — the caller can then fall back. */
    fun parse(lrc: String): List<LyricLine> {
        val rows = lrc.lineSequence()
            .mapNotNull { line -> LINE.matchEntire(line.trim()) }
            .map { match ->
                Row(
                    timeMs = stamp(match.groupValues[1], match.groupValues[2], match.groupValues[3]),
                    words = WORD.findAll(match.groupValues[4]).toList(),
                    plain = match.groupValues[4].trim(),
                )
            }
            .sortedBy { it.timeMs }
            .toList()
        // Nothing word-stamped in here: this is an ordinary LRC file and the
        // caller is better served parsing it as one.
        if (rows.none { it.words.isNotEmpty() }) return emptyList()

        val parsed = ArrayList<Pair<LyricLine, String?>>(rows.size)
        rows.forEachIndexed { index, row ->
            val leadingAgent = extractVoiceAgentPrefix(row.plain)
            if (row.words.isEmpty()) {
                val decoded = decodeEntities(row.plain)
                val agent = leadingAgent ?: extractVoiceAgentPrefix(decoded)
                val cleanText = stripLeadingVoicePrefix(decoded)
                if (cleanText.isNotEmpty()) parsed += LyricLine(row.timeMs, cleanText) to agent
                return@forEachIndexed
            }
            // A word runs until the next one starts; the last runs until the
            // next line does. Without a next line — the closing word of the
            // song — give it a beat rather than zero, or its sweep never runs.
            val lineEnd = rows.getOrNull(index + 1)?.timeMs
                ?: (stamp(row.words.last()) + TAIL_MS)

            // Kept as written, spacing and all: a run with no space after it
            // is a syllable of a word that carries on into the next one.
            val runs = row.words.mapIndexed { i, match ->
                val wordStart = stamp(match)
                val wordEnd = row.words.getOrNull(i + 1)?.let { stamp(it) } ?: lineEnd
                TimedRun(wordStart, wordEnd, decodeEntities(match.groupValues[4]))
            }
            val rawWords = wordsFromRuns(runs)
            if (rawWords.isEmpty()) return@forEachIndexed
            val rawText = rawWords.joinToString(" ") { it.text }
            val agent = leadingAgent ?: extractVoiceAgentPrefix(rawText)
            val cleanWords = stripWordVoicePrefix(rawWords)
            val cleanText = stripLeadingVoicePrefix(rawText)
            if (cleanText.isEmpty()) return@forEachIndexed
            val line = LyricLine(
                timeMs = minOf(row.timeMs, cleanWords.firstOrNull()?.startMs ?: row.timeMs),
                text = cleanText,
                words = cleanWords,
            )
            parsed += line to agent
        }
        val withSides = if (parsed.any { it.second != null }) {
            val sides = lineAlignments(parsed.map { it.second }, emptyMap())
            parsed.mapIndexed { idx, (line, _) ->
                val side = sides[idx]
                if (side == line.alignment) line else line.copy(alignment = side)
            }
        } else {
            parsed.map { it.first }
        }
        return withSides.withInstrumentalGaps()
    }

    private class Row(val timeMs: Long, val words: List<MatchResult>, val plain: String)

    private fun stamp(match: MatchResult): Long =
        stamp(match.groupValues[1], match.groupValues[2], match.groupValues[3])

    private fun stamp(minutes: String, seconds: String, fraction: String): Long {
        // Two digits mean centiseconds, three mean milliseconds.
        val fractionMs = if (fraction.length == 3) fraction.toLong() else fraction.toLong() * 10
        return minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fractionMs
    }

    /**
     * SimpMusic serves its rich sync HTML-escaped, so an apostrophe arrives as
     * `&#x27;` and would be sung literally. Metrolist shipped that bug; this
     * is the fix.
     */
    fun decodeEntities(text: String): String {
        if ('&' !in text) return text
        return text
            .replace(Regex("&#x([0-9a-fA-F]+);")) { codePoint(it, 16) }
            .replace(Regex("&#(\\d+);")) { codePoint(it, 10) }
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            // Last, so "&amp;#x27;" doesn't decode twice into an apostrophe.
            .replace("&amp;", "&")
    }

    /**
     * The character a numeric entity names, emoji included (a Char holds only
     * half of one); an entity naming no character is left as written.
     */
    private fun codePoint(match: MatchResult, radix: Int): String {
        val value = match.groupValues[1].toIntOrNull(radix)
        return if (value != null && Character.isValidCodePoint(value)) String(Character.toChars(value)) else match.value
    }

    private const val TAIL_MS = 800L
}
