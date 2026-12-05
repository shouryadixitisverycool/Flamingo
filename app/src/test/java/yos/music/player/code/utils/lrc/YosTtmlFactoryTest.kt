package yos.music.player.code.utils.lrc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YosTtmlFactoryTest {
    @Test
    fun formatTtmlEntries_parsesWordTimedAppleMusicLyrics() {
        val ttml = """
            <?xml version='1.0' encoding='utf-8'?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word" xml:lang="en">
              <head>
                <metadata>
                  <ttm:agent type="person" xml:id="v1"/>
                  <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                    <translations>
                      <translation type="subtitle" xml:lang="en-US">
                        <text for="L1">Hello subtitle</text>
                      </translation>
                    </translations>
                    <transliterations>
                      <transliteration xml:lang="ko-Latn">
                        <text for="L1"><span xmlns="http://www.w3.org/ns/ttml" begin="1.000" end="1.500">hel</span> <span xmlns="http://www.w3.org/ns/ttml" begin="1.500" end="2.000">lo</span></text>
                      </transliteration>
                    </transliterations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body dur="3:00.000">
                <div begin="1.000" end="2.000">
                  <p begin="1.000" end="2.000" itunes:key="L1" ttm:agent="v1"><span begin="1.000" end="1.500">Hel</span><span begin="1.500" end="2.000">lo</span></p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)

        assertNotNull(result)
        result!!
        assertTrue(result.isTtml)
        assertEquals(1, result.entries.size)
        assertEquals(1000f, result.entries[0][0].first, 0.1f)
        assertEquals("Hel", result.entries[0][1].second)
        assertEquals(1500f, result.entries[0][1].first, 0.1f)
        assertEquals("lo", result.entries[0][2].second)
        assertEquals(2000f, result.endTimes[0], 0.1f)
        assertEquals("hel lo", result.transliterations[0])
        assertEquals("Hello subtitle", result.subtitles[0])
        assertFalse(result.otherSideForLines[0])
    }

    @Test
    fun formatTtmlEntries_parsesLineTimedLyricsAndV2Agent() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body dur="00:03:40.750">
                <div begin="00:00:03.730" end="00:03:40.750">
                  <p begin="00:00:03.730" end="00:00:08.110" ttm:agent="v2">Basahin mo na ang lahat</p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)

        assertNotNull(result)
        result!!
        assertEquals(3730f, result.entries[0][0].first, 0.1f)
        assertEquals("Basahin mo na ang lahat", result.entries[0][1].second)
        assertEquals(8110f, result.endTimes[0], 0.1f)
        assertTrue(result.otherSideForLines[0])
    }

    @Test
    fun formatTtmlEntries_rejectsNonTtmlText() {
        val result = YosTtmlFactory().formatTtmlEntries("[00:01.00]Hello")

        assertNull(result)
    }

    @Test
    fun formatTtmlEntries_splitsBackgroundVocalsIntoTheirOwnLine() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word">
              <body>
                <div>
                  <p begin="10.000" end="13.000" itunes:key="L1" ttm:agent="v1">
                    <span begin="10.000" end="10.400">Paper</span>
                    <span begin="10.400" end="11.000">boats</span>
                    <span ttm:role="x-bg">
                      <span begin="11.200" end="11.900">(sail</span>
                      <span begin="11.900" end="13.500">away)</span>
                    </span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!

        val main = result.entries[0]
        assertEquals(listOf("", "Paper", " boats", ""), main.map { it.second })
        assertEquals(11000f, main[2].first, 0.1f)

        val background = result.backgroundEntries[0]!!
        assertEquals(listOf("", "sail", " away"), background.map { it.second })
        assertEquals(11200f, background[0].first, 0.1f)
        assertEquals(11900f, background[1].first, 0.1f)
        assertEquals(13500f, background[2].first, 0.1f)
        // The background runs past the <p> end, so the line stays active until it finishes.
        assertEquals(13500f, result.endTimes[0], 0.1f)
    }

    @Test
    fun formatTtmlEntries_leavesBackgroundNullForPlainLines() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1.000" end="2.000"><span begin="1.000" end="2.000">Hi</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!

        assertEquals(1, result.backgroundEntries.size)
        assertNull(result.backgroundEntries[0])
    }

    @Test
    fun formatTtmlEntries_keepsLineTimedBackgroundOutOfMainText() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="5.000" end="8.000">Count the stars <span ttm:role="x-bg" begin="6.500" end="8.000">(one, two)</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!

        assertEquals("Count the stars", YosLyricText.lineText(result.entries[0]))
        val background = result.backgroundEntries[0]!!
        assertEquals("one, two", YosLyricText.lineText(background))
        assertEquals(6500f, background[0].first, 0.1f)
    }

    @Test
    fun formatTtmlEntries_promotesBackgroundOnlyLineToMainLine() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="20.000" end="21.000"><span ttm:role="x-bg"><span begin="20.000" end="20.500">(la</span> <span begin="20.500" end="21.000">la)</span></span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!

        assertEquals(1, result.entries.size)
        assertEquals("la la", YosLyricText.lineText(result.entries[0]))
        assertNull(result.backgroundEntries[0])
    }

    @Test
    fun formatTtmlEntries_keepsArabicWordsInLogicalOrder() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xml:lang="ar">
              <body><div>
                <p begin="2.000" end="4.000">
                  <span begin="2.000" end="2.600">نمشي</span>
                  <span begin="2.600" end="3.100">معاً</span>
                  <span begin="3.100" end="3.400">تحت</span>
                  <span begin="3.400" end="4.000">المطر</span>
                  <span ttm:role="x-bg"><span begin="4.000" end="4.800">(معاً)</span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!

        val main = result.entries[0]
        assertEquals(listOf("", "نمشي", " معاً", " تحت", " المطر", ""), main.map { it.second })
        assertEquals(listOf(2000f, 2600f, 3100f, 3400f, 4000f, 2000f), main.map { it.first })
        assertTrue(YosLyricText.isRtl(YosLyricText.lineText(main)))

        val background = result.backgroundEntries[0]!!
        assertEquals("معاً", YosLyricText.lineText(background))
        assertTrue(YosLyricText.isRtl(YosLyricText.lineText(background)))
    }

    @Test
    fun formatTtmlEntries_startsLaterBackgroundWordsAtTheirOwnBegin() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1.000" end="7.000">
                  <span begin="1.000" end="2.000">Hey</span>
                  <span ttm:role="x-bg" begin="1.000"><span begin="1.500" end="2.000">(oh)</span></span>
                  <span ttm:role="x-bg"><span begin="5.000" end="6.000">(ah)</span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!

        // Each word's start is the previous pair's time, so a later word gets a start marker.
        val background = result.backgroundEntries[0]!!
        assertEquals(listOf("", "", "oh", "", " ah"), background.map { it.second })
        assertEquals(listOf(1000f, 1500f, 2000f, 5000f, 6000f), background.map { it.first })
    }

    @Test
    fun formatTtmlEntries_startsPromotedLineFirstWordAtItsOwnBegin() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="20.000" end="24.000"><span ttm:role="x-bg"><span begin="23.000" end="24.000">(la)</span></span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val main = YosTtmlFactory().formatTtmlEntries(ttml)!!.entries[0]

        // The line starts at the <p> begin like other lines; the word starts at its own begin.
        assertEquals(listOf("", "", "la", ""), main.map { it.second })
        assertEquals(listOf(20000f, 23000f, 24000f, 20000f), main.map { it.first })
    }

    @Test
    fun formatTtmlEntries_stripsOnlyParenthesesThatWrapTheWholeLine() {
        fun backgroundText(spans: String): String {
            val ttml = """
                <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                  <body><div>
                    <p begin="1.000" end="4.000"><span begin="1.000" end="2.000">Hi</span> $spans</p>
                  </div></body>
                </tt>
            """.trimIndent()
            return YosLyricText.lineText(YosTtmlFactory().formatTtmlEntries(ttml)!!.backgroundEntries[0]!!)
        }

        assertEquals(
            "(ooh) (ah)",
            backgroundText("""<span ttm:role="x-bg"><span begin="2.000" end="3.000">(ooh)</span> <span begin="3.000" end="4.000">(ah)</span></span>""")
        )
        // One parenthetical split over two background spans.
        assertEquals(
            "oh oh",
            backgroundText("""<span ttm:role="x-bg"><span begin="2.000" end="3.000">(oh</span></span><span ttm:role="x-bg"><span begin="3.000" end="4.000">oh)</span></span>""")
        )
        // "(" in a span of its own.
        assertEquals(
            "ooh",
            backgroundText("""<span ttm:role="x-bg"><span begin="2.000" end="2.100">(</span> <span begin="2.100" end="4.000">ooh)</span></span>""")
        )
    }

    @Test
    fun formatTtmlEntries_keepsWordsApartAroundBackgroundSpanWhitespace() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1.000" end="4.000"><span begin="1.000" end="2.000">light</span><span ttm:role="x-bg"> <span begin="2.000" end="3.000">(light)</span></span><span begin="3.000" end="4.000">up</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!

        assertEquals("light up", YosLyricText.lineText(result.entries[0]))
    }

    @Test
    fun formatTtmlEntries_keepsTimingMarkersOnPromotedLines() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="10.000" end="16.000"><span ttm:role="x-bg"><span begin="10.000" end="10.500">(</span> <span begin="10.500" end="11.200">oh</span> <span begin="14.000" end="15.500">oh)</span></span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val main = YosTtmlFactory().formatTtmlEntries(ttml)!!.entries[0]

        assertEquals(listOf("", "", "oh", "", " oh", ""), main.map { it.second })
        assertEquals(listOf(10000f, 10500f, 11200f, 14000f, 15500f, 10000f), main.map { it.first })
        // The view drops the trailing marker; what is left must not read as an empty line.
        assertFalse(main.dropLast(1).all { it.second.isBlank() })
    }

    @Test
    fun formatTtmlEntries_clampsPromotedTimesToTheLineBegin() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="20.000" end="23.000"><span ttm:role="x-bg" begin="18.000" end="24.000"><span begin="19.000" end="21.000">(la</span> <span begin="21.000" end="23.000">la)</span></span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val result = YosTtmlFactory().formatTtmlEntries(ttml)!!
        val main = result.entries[0]

        // The container starts at 18 s and the first word at 19 s, both before the <p>.
        assertEquals(listOf("", "la", " la", ""), main.map { it.second })
        assertEquals(listOf(20000f, 21000f, 23000f, 20000f), main.map { it.first })
        // The container's own end, past the <p> end and the last word, ends the line.
        assertEquals(24000f, result.endTimes[0], 0.1f)
    }

    @Test
    fun formatTtmlEntries_joinsBackgroundSpansWithOneSpace() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1.000" end="4.000"><span begin="1.000" end="2.000">Hi</span> <span ttm:role="x-bg"><span begin="2.000" end="3.000">oh </span><span begin="3.000" end="3.100"> </span></span><span ttm:role="x-bg"><span begin="3.100" end="3.200"> </span><span begin="3.200" end="4.000"> ah</span></span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val background = YosTtmlFactory().formatTtmlEntries(ttml)!!.backgroundEntries[0]!!

        assertEquals("oh ah", YosLyricText.lineText(background))
    }

    @Test
    fun formatTtmlEntries_keepsOuterTimingOfSpansAroundUntimedSpans() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1.000" end="4.000"><span begin="1.000" end="3.000"><span>word</span></span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val main = YosTtmlFactory().formatTtmlEntries(ttml)!!.entries[0]

        assertEquals(listOf("", "word", ""), main.map { it.second })
        assertEquals(3000f, main[1].first, 0.1f)
    }
}
