package yos.music.player.ui.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricWaveTest {
    private fun nanos(seconds: Float) = (seconds * 1_000_000_000L).toLong()

    @Test
    fun springProgress_startsAtRestAndSettlesOnTarget() {
        assertEquals(0f, lyricSpringProgress(-0.1f), 0f)
        assertEquals(0f, lyricSpringProgress(0f), 0f)
        assertTrue(lyricSpringProgress(0.1f) in 0.01f..0.99f)
        assertEquals(1f, lyricSpringProgress(LyricSpringSettleSeconds), 0f)
        // Within 0.1% just before the cut-off, so snapping to 1 there is invisible.
        assertEquals(1f, lyricSpringProgress(LyricSpringSettleSeconds - 0.001f), 0.001f)
    }

    @Test
    fun waveDelay_growsByShrinkingSteps() {
        assertEquals(0f, lyricWaveDelaySeconds(0), 0f)
        assertEquals(0.05f, lyricWaveDelaySeconds(1), 1e-6f)
        assertEquals(0.05f + 0.05f / 1.05f, lyricWaveDelaySeconds(2), 1e-6f)
        val step1 = lyricWaveDelaySeconds(2) - lyricWaveDelaySeconds(1)
        val step2 = lyricWaveDelaySeconds(3) - lyricWaveDelaySeconds(2)
        assertTrue(step2 < step1)
        assertTrue(lyricWaveDelaySeconds(500) <= LyricWaveMaxDelaySeconds)
    }

    @Test
    fun wave_scrollsTheFullDistanceAndThenStops() {
        val wave = LyricWave()
        wave.start(distance = 120f, anchorIndex = 4, nowNanos = 0L)

        var scrolled = 0f
        var time = 0f
        while (wave.isRunning && time < 5f) {
            time += 1f / 60f
            scrolled += wave.scrollDelta(nanos(time))
        }

        assertFalse(wave.isRunning)
        assertEquals(120f, scrolled, 0.01f)
    }

    @Test
    fun wave_linesAboveTheAnchorMoveWithTheListAndLinesBelowTrail() {
        val wave = LyricWave()
        wave.start(distance = 100f, anchorIndex = 5, nowNanos = 0L)
        val now = nanos(0.08f)

        assertEquals(0f, wave.offsetFor(3, now), 0f)
        assertEquals(0f, wave.offsetFor(5, now), 0f)
        val firstBelow = wave.offsetFor(6, now)
        val thirdBelow = wave.offsetFor(8, now)
        assertTrue(firstBelow > 0f)
        assertTrue(thirdBelow > firstBelow)

        // Every line has caught up once the wave is over.
        val end = nanos(LyricSpringSettleSeconds + LyricWaveMaxDelaySeconds + 0.1f)
        wave.scrollDelta(end)
        assertEquals(0f, wave.offsetFor(8, end), 0f)
    }

    @Test
    fun wave_overlappingScrollsAddUp() {
        val wave = LyricWave()
        wave.start(distance = 80f, anchorIndex = 1, nowNanos = 0L)
        var scrolled = wave.scrollDelta(nanos(0.2f))
        val owed = wave.remainingScroll()
        assertEquals(80f, scrolled + owed, 0.01f)

        wave.start(distance = 60f, anchorIndex = 2, nowNanos = nanos(0.2f))
        var time = 0.2f
        while (wave.isRunning && time < 5f) {
            time += 1f / 60f
            scrolled += wave.scrollDelta(nanos(time))
        }

        assertEquals(140f, scrolled, 0.01f)
    }

    @Test
    fun wave_ignoresTinyDistancesAndClearsOnDemand() {
        val wave = LyricWave()
        wave.start(distance = 0.2f, anchorIndex = 0, nowNanos = 0L)
        assertFalse(wave.isRunning)

        wave.start(distance = 50f, anchorIndex = 0, nowNanos = 0L)
        wave.clear()
        assertFalse(wave.isRunning)
        assertEquals(0f, wave.offsetFor(3, nanos(0.1f)), 0f)
    }

    @Test
    fun wave_backwardJumpsDoNotLag() {
        val wave = LyricWave()
        wave.start(distance = -120f, anchorIndex = 4, nowNanos = 0L)
        assertEquals(0f, wave.offsetFor(7, nanos(0.1f)), 0f)

        // With no lag to wait for, it is done as soon as the spring settles.
        assertEquals(-120f, wave.scrollDelta(nanos(LyricSpringSettleSeconds)), 0.01f)
        assertFalse(wave.isRunning)
    }
}
