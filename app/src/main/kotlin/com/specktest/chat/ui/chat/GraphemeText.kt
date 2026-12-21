package com.specktest.chat.ui.chat

import java.text.BreakIterator

/**
 * Text split into grapheme cluster boundaries so typewriter reveal never cuts surrogate pairs or
 * combining marks in half.
 */
class GraphemeText private constructor(
    val text: String,
    private val boundaries: IntArray,
) {
    val unitCount: Int
        get() = boundaries.size - 1

    fun offsetForUnits(units: Int): Int = boundaries[units.coerceIn(0, unitCount)]

    fun substringForUnits(units: Int): String = text.substring(0, offsetForUnits(units))

    companion object {
        fun of(text: String): GraphemeText {
            if (text.isEmpty()) {
                return GraphemeText(text, intArrayOf(0))
            }
            val iterator = BreakIterator.getCharacterInstance()
            iterator.setText(text)
            val offsets = ArrayList<Int>()
            offsets.add(0)
            var boundary = iterator.next()
            while (boundary != BreakIterator.DONE && boundary < text.length) {
                offsets.add(boundary)
                boundary = iterator.next()
            }
            if (offsets.last() != text.length) {
                offsets.add(text.length)
            }
            return GraphemeText(text, offsets.toIntArray())
        }
    }
}
