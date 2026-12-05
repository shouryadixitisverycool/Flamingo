package yos.music.player.code.utils.lrc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YosLyricTextTest {
    @Test
    fun isRtl_detectsArabicAndHebrew() {
        assertTrue(YosLyricText.isRtl("نمشي معاً تحت المطر"))
        assertTrue(YosLyricText.isRtl("שיר קטן"))
    }

    @Test
    fun isRtl_usesTheFirstStrongCharacter() {
        // Leading digits and punctuation are neutral; the Arabic word decides.
        assertTrue(YosLyricText.isRtl("2024 ... نمشي"))
        // An Arabic line that starts with a Latin word is laid out LTR, as Android does.
        assertFalse(YosLyricText.isRtl("OK نمشي"))
        // A right-to-left mark makes the line RTL.
        assertTrue(YosLyricText.isRtl("‏OK"))
    }

    @Test
    fun isRtl_isFalseForLatinAndNeutralText() {
        assertFalse(YosLyricText.isRtl("Paper boats"))
        assertFalse(YosLyricText.isRtl("123 !?"))
        assertFalse(YosLyricText.isRtl(""))
    }

    @Test
    fun lineText_joinsWordsAndSkipsMarkers() {
        val line = listOf(0f to "", 100f to "نمشي", 200f to " معاً", 0f to "")
        assertEquals("نمشي معاً", YosLyricText.lineText(line))
    }
}
