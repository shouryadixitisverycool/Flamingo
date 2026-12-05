package yos.music.player.code.utils.lrc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YosLrcFactoryTest {
    private fun parse(lrc: String) = YosLrcFactory().formatLrcEntries(lrc)

    private fun List<Pair<Float, String>>.text() = joinToString("") { it.second }

    @Test
    fun formatLrcEntries_parsesPlainLines() {
        val entries = parse("[00:01.00]line one\n[00:06.50]line two")

        assertEquals(2, entries.size)
        assertEquals(1000f, entries[0].first().first)
        assertEquals("line one", entries[0].text())
        assertEquals(6500f, entries[1].first().first)
        assertEquals("line two", entries[1].text())
    }

    @Test
    fun formatLrcEntries_closingBracketBeforeTimestampKeepsLineText() {
        // A stray "]" ahead of the first "[" used to throw StringIndexOutOfBoundsException,
        // and any prefix before the first "[" used to drop the text after the timestamp.
        val entries = parse("]oops[00:01.00]line one\n[00:06.00]line two")

        assertEquals(2, entries.size)
        assertEquals(1000f, entries[0].first().first)
        assertEquals("line one", entries[0].text())
        assertEquals(6000f, entries[1].first().first)
        assertEquals("line two", entries[1].text())
    }

    @Test
    fun formatLrcEntries_strayBracketOnNextLineDoesNotThrow() {
        // The look-ahead for a timestamp-only line read the next line with the same
        // unordered bracket search.
        val entries = parse("[00:01.00]\nnote] see [00:02.00]line two\n[00:09.00]line three")

        assertEquals(2, entries.size)
        assertEquals(2000f, entries[0].first().first)
        assertEquals("line two", entries[0].text())
        assertEquals(9000f, entries[1].first().first)
        assertEquals("line three", entries[1].text())
    }

    @Test
    fun formatLrcEntries_preservesWordTimedLyrics() {
        val entries = parse("[00:01.00]Hel[00:01.50]lo[00:02.00]")

        assertEquals(1, entries.size)
        assertEquals(1000f, entries[0].first().first)
        assertEquals("Hello", entries[0].text())
    }

    @Test
    fun formatLrcEntries_preservesLeadingEndTimedSyllables() {
        val entries = parse("Hello[00:05.00]\n你[00:10.50]好[00:11.00]")

        assertEquals(2, entries.size)
        assertEquals(5000f, entries[0].first().first)
        assertEquals("Hello", entries[0].text())
        assertEquals(10500f, entries[1].first().first)
        assertEquals("你好", entries[1].text())
    }

    @Test
    fun formatLrcEntries_ignoresInvalidTimestamps() {
        val entries = parse(
            "[00:NaN]bad\n[00:Infinity]worse\n[00:1e36]overflow\n[-01:00]negMin\n[00:-5]negSec\n[00:03.00]good"
        )

        assertEquals(1, entries.size)
        assertEquals(3000f, entries[0].first().first)
        assertEquals("good", entries[0].text())
    }

    @Test
    fun formatLrcEntries_largeMinutesDoNotOverflowToNegative() {
        val entries = parse("[100000000:00]long")

        assertEquals(1, entries.size)
        assertTrue(entries[0].first().first.isFinite())
        assertTrue(entries[0].first().first > 0f)
    }

    @Test
    fun formatLrcEntries_unsyncedLyricsGiveNoEntries() {
        // Leaks often carry unsynced, Genius-style lyrics with section headers.
        val entries = parse("[Intro: Tyler, The Creator]\nWolf\n[Verse 1]\nSome words")

        assertTrue(entries.isEmpty())
    }

    @Test
    fun formatLrcEntries_everyEntryHasAMainLineAndTrailingSlot() {
        // YosLyricView reads lines.first() and lines.dropLast(1).first(), so each entry
        // needs at least two pairs.
        val entries = parse(
            "[ar:Test Artist]\n[00:01.00]Speaker: \n[00:02.00]\n[00:08.00]text[00:09.00]\n]x[00:10.00]y"
        )

        assertTrue(entries.isNotEmpty())
        entries.forEach { assertTrue("entry $it", it.size >= 2) }
    }

    @Test
    fun formatLrcEntries_emptyInputGivesNoEntries() {
        assertTrue(parse("").isEmpty())
        assertTrue(parse("\n\n").isEmpty())
    }
}
