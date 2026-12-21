package com.specktest.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphemeTextTest {

    @Test
    fun `empty text has zero units and empty prefix`() {
        val text = GraphemeText.of("")
        assertEquals(0, text.unitCount)
        assertEquals("", text.substringForUnits(0))
        assertEquals("", text.substringForUnits(5))
    }

    @Test
    fun `plain ascii and chinese count one unit per character`() {
        val ascii = GraphemeText.of("abc")
        assertEquals(3, ascii.unitCount)
        assertEquals("ab", ascii.substringForUnits(2))
        assertEquals(0, ascii.offsetForUnits(-1))
        assertEquals("abc", ascii.substringForUnits(99))

        val chinese = GraphemeText.of("你好世界")
        assertEquals(4, chinese.unitCount)
        assertEquals("你好", chinese.substringForUnits(2))
        assertEquals("", chinese.substringForUnits(0))
    }

    @Test
    fun `emoji surrogate pairs are never split`() {
        val source = "a😀b"
        val text = GraphemeText.of(source)
        assertEquals(3, text.unitCount)
        assertEquals("a", text.substringForUnits(1))
        assertEquals("a😀", text.substringForUnits(2))
        assertEquals(source, text.substringForUnits(3))

        for (units in 0..text.unitCount) {
            val prefix = text.substringForUnits(units)
            assertFalse("prefix must not end with unpaired high surrogate", prefix.endsWithUnpairedHighSurrogate())
            assertTrue(source.startsWith(prefix))
        }
    }

    @Test
    fun `combining marks stay attached to their base character`() {
        val source = "e\u0301x"
        val text = GraphemeText.of(source)
        assertEquals(2, text.unitCount)
        assertEquals("e\u0301", text.substringForUnits(1))
        assertEquals(source, text.substringForUnits(2))
    }

    @Test
    fun `mixed markdown and emoji boundaries are monotonic and valid`() {
        val source = "## 标题\n\n**加粗** 😀\n- 列表"
        val text = GraphemeText.of(source)
        var previous = 0
        for (units in 0..text.unitCount) {
            val offset = text.offsetForUnits(units)
            assertTrue(offset >= previous)
            assertTrue(offset in 0..source.length)
            assertFalse(source.substring(0, offset).endsWithUnpairedHighSurrogate())
            previous = offset
        }
        assertEquals(source.length, text.offsetForUnits(text.unitCount))
        assertEquals(source, text.substringForUnits(text.unitCount))
    }

    @Test
    fun `every unit covers non empty text without overlapping boundaries`() {
        val source = "你好a😀e\u0301!"
        val text = GraphemeText.of(source)
        assertTrue(text.unitCount > 0)
        var cursor = 0
        for (units in 1..text.unitCount) {
            val end = text.offsetForUnits(units)
            assertTrue(end > cursor)
            cursor = end
        }
        assertEquals(source.length, cursor)
    }

    private fun String.endsWithUnpairedHighSurrogate(): Boolean {
        if (isEmpty()) return false
        return Character.isHighSurrogate(this[length - 1])
    }
}
