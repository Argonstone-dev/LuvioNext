package com.argon.luvionxt.data.lyrics

/** `ttm:agent` types, as both TTML and LyricsPlus name them. */
private const val PERSON = "person"
private const val GROUP = "group"
private const val OTHER = "other"

/** Apple's two reserved voices: everyone at once, and the other singer. */
private const val GROUP_AGENT = "v1000"
private const val OTHER_AGENT = "v2000"

/**
 * Past this share of lines on the right, the whole song is flipped — see
 * [lineAlignments]. Not 100%: a chorus or two sung by the group lands on the
 * left and would otherwise be enough to call it a genuine duet.
 */
private const val MOSTLY_RIGHT = 0.85f

/**
 * Which side of the panel each line is sung from, given the voice that sang it.
 *
 * Not one side per voice: the sides alternate every time the voice changes,
 * which is what keeps a three-way song reading as a conversation instead of
 * putting two of the three on top of each other. A line sung by everyone at
 * once ([GROUP]) belongs to neither side and stays on the left without
 * disturbing whose turn it is.
 *
 * The whole thing is flipped at the end if nearly every line came out on the
 * right. That happens when the song opens on the voice this walk starts the
 * alternation away from, and the result is a song laid out entirely down the
 * right-hand side — correct by the rule, and plainly not what was meant.
 *
 * Shared by every provider that says who is singing, because the answer has to
 * be the same one: the side a line sits on is a property of the song, and a
 * listener who changes provider mid-track should not watch the panel turn
 * itself inside out. [types] maps a voice to `person`, `group` or `other`, and
 * a voice with no declaration is taken for a person.
 */
internal fun lineAlignments(
    singers: List<String?>,
    types: Map<String, String>,
): List<LyricAlignment> {
    var left = true
    var lastVoice: String? = null
    var rightward = 0
    var placed = 0

    val sides = singers.map { singer ->
        if (singer.isNullOrEmpty()) return@map LyricAlignment.Start
        // Apple's two reserved ids carry no declaration of their own.
        val type = types[singer] ?: when (singer) {
            GROUP_AGENT -> GROUP
            OTHER_AGENT -> OTHER
            else -> PERSON
        }
        placed += 1
        if (type == GROUP) return@map LyricAlignment.Start

        when {
            lastVoice == null -> left = type != OTHER
            singer != lastVoice -> left = !left
        }
        lastVoice = singer

        if (!left) rightward += 1
        if (left) LyricAlignment.Start else LyricAlignment.End
    }

    if (placed == 0 || rightward.toFloat() / placed < MOSTLY_RIGHT) return sides
    return sides.map {
        if (it == LyricAlignment.Start) LyricAlignment.End else LyricAlignment.Start
    }
}

private val VOICE_AGENT_PREFIX = Regex("""^\s*(v\d{1,4})\s*:\s*""", RegexOption.IGNORE_CASE)
private val VOICE_AGENT_BARE = Regex("""^\s*v\d{1,4}\s*$""", RegexOption.IGNORE_CASE)

internal fun extractVoiceAgentPrefix(text: String): String? =
    VOICE_AGENT_PREFIX.find(text)?.groupValues?.get(1)?.lowercase()

internal fun stripLeadingVoicePrefix(text: String): String {
    val match = VOICE_AGENT_PREFIX.find(text) ?: return text
    return text.substring(match.range.last + 1).trimStart()
}

internal fun stripWordVoicePrefix(words: List<LyricWord>): List<LyricWord> {
    if (words.isEmpty()) return words
    val first = words.first()
    val match = VOICE_AGENT_PREFIX.find(first.text)
    if (match != null) {
        val remainder = first.text.substring(match.range.last + 1).trimStart()
        return if (remainder.isEmpty()) {
            words.drop(1)
        } else {
            listOf(first.copy(text = remainder)) + words.drop(1)
        }
    }
    if (words.size >= 2 && VOICE_AGENT_BARE.matches(first.text) && words[1].text.startsWith(":")) {
        val second = words[1]
        val remainder = second.text.substring(1).trimStart()
        return if (remainder.isEmpty()) {
            words.drop(2)
        } else {
            listOf(second.copy(text = remainder)) + words.drop(2)
        }
    }
    return words
}

/**
 * Strips Apple/TTML voice-agent prefixes (`v1:`, `v2:`, `v1000:`, `v2000:`)
 * that LRC exports embed at the start of sung lines, and — when the list does
 * not already carry structural duet alignment — feeds the extracted voice IDs
 * into [lineAlignments] so duets keep left/right layout without leaking raw
 * agent tags into the displayed lyrics.
 */
internal fun List<LyricLine>.stripVoiceAgentPrefixes(): List<LyricLine> {
    if (isEmpty()) return this
    var anyPrefix = false
    val singers = ArrayList<String?>(size)
    val cleaned = ArrayList<LyricLine>(size)
    for (line in this) {
        val match = VOICE_AGENT_PREFIX.find(line.text)
        val agent = match?.groupValues?.get(1)?.lowercase()
        val strippedLine = if (match != null) {
            anyPrefix = true
            val newText = line.text.substring(match.range.last + 1).trimStart()
            val newWords = stripWordVoicePrefix(line.words)
            line.copy(text = newText, words = newWords)
        } else {
            line
        }
        val bg = strippedLine.background
        val finalLine = if (bg != null) {
            val bgMatch = VOICE_AGENT_PREFIX.find(bg.text)
            if (bgMatch != null) {
                anyPrefix = true
                strippedLine.copy(
                    background = bg.copy(
                        text = bg.text.substring(bgMatch.range.last + 1).trimStart(),
                        words = stripWordVoicePrefix(bg.words),
                    ),
                )
            } else {
                strippedLine
            }
        } else {
            strippedLine
        }
        // If a line's entire body was just a bare `v1:` tag with no lyric text, drop it.
        if (match != null && finalLine.text.isEmpty() && finalLine.background == null) continue
        singers += agent
        cleaned += finalLine
    }
    if (!anyPrefix) return this
    val alreadyAligned = cleaned.any { it.alignment != LyricAlignment.Start }
    if (alreadyAligned || singers.all { it == null }) return cleaned
    val sides = lineAlignments(singers, emptyMap())
    return cleaned.mapIndexed { index, line ->
        val side = sides[index]
        if (side == line.alignment) line else line.copy(alignment = side)
    }
}
