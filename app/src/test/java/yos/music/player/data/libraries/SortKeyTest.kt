package yos.music.player.data.libraries

import org.junit.Assert.assertEquals
import org.junit.Test

class SortKeyTest {
    @Test
    fun pinyinSortKey_emptyTitleGivesEmptyKey() {
        // A file named ".mp3" has an empty title; ""[0] used to throw.
        assertEquals("", "".pinyinSortKey())
    }

    @Test
    fun pinyinSortKey_usesFirstCharacter() {
        assertEquals("W", "Wolf".pinyinSortKey())
        assertEquals("[", "[Leak] Eargasm".pinyinSortKey())
    }

    @Test
    fun pinyinSortKey_handlesSurrogatePairs() {
        // An emoji is two chars; only the first is used, and it must not throw.
        assertEquals("\uD83D", "🐺 Wolf".pinyinSortKey())
    }

    @Test
    fun pinyinSortKey_convertsHanzi() {
        assertEquals("ZHOU", "周杰伦".pinyinSortKey())
    }
}
