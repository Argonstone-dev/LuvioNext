package com.argon.luvionxt.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceAgentPrefixTest {

    @Test
    fun `LrcLib strips v1 and v2 prefixes and preserves duet alignment`() {
        val lrc = """
            [00:05.00] v1: First singer line
            [00:10.00] v2: Second singer line
            [00:15.00] v1000: Together chorus
        """.trimIndent()

        val lines = LrcLib.parseLrc(lrc).filterNot { it.isGap }
        assertEquals(
            listOf("First singer line", "Second singer line", "Together chorus"),
            lines.map { it.text },
        )
        assertEquals(
            listOf(LyricAlignment.Start, LyricAlignment.End, LyricAlignment.Start),
            lines.map { it.alignment },
        )
    }

    @Test
    fun `EnhancedLrc strips v1 and v2 before or inside word stamps`() {
        val lrc = """
            [00:05.00] v1: <00:05.00>Hello <00:05.50>world
            [00:10.00]<00:10.00>v2: Answer <00:10.50>back
            [00:15.00] v1: Plain fallback line
        """.trimIndent()

        val lines = EnhancedLrc.parse(lrc).filterNot { it.isGap }
        assertEquals(
            listOf("Hello world", "Answer back", "Plain fallback line"),
            lines.map { it.text },
        )
        assertEquals(
            listOf(LyricAlignment.Start, LyricAlignment.End, LyricAlignment.Start),
            lines.map { it.alignment },
        )
        assertEquals(listOf("Answer", "back"), lines[1].words.map { it.text })
    }

    @Test
    fun `non-agent text without colon is untouched`() {
        val lrc = """
            [00:05.00] V8 engine roaring
            [00:10.00] V2 rocket in the sky
        """.trimIndent()

        val lines = LrcLib.parseLrc(lrc).filterNot { it.isGap }
        assertEquals(
            listOf("V8 engine roaring", "V2 rocket in the sky"),
            lines.map { it.text },
        )
    }
}
