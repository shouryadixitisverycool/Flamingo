package yos.music.player.code.utils.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class FadeChannelTest {
    private val eps = 1e-4f

    @Test
    fun linearRampReachesTargetAndRunsCallbackOnce() {
        val channel = FadeChannel(0f)
        var done = 0
        channel.rampTo(1f, 200L, nowMs = 1_000L) { done++ }
        assertEquals(0f, channel.value, eps)
        assertTrue(channel.isRamping)
        assertEquals(1f, channel.target, eps)

        channel.tick(1_100L)
        assertEquals(0.5f, channel.value, eps)
        assertEquals(0, done)

        channel.tick(1_200L)
        assertEquals(1f, channel.value, eps)
        assertFalse(channel.isRamping)
        assertEquals(1, done)

        channel.tick(1_300L)
        assertEquals(1, done)
    }

    @Test
    fun newRampStartsFromCurrentValueAndDropsOldCallback() {
        val channel = FadeChannel(1f)
        var paused = false
        channel.rampTo(0f, 200L, nowMs = 0L) { paused = true }
        channel.tick(100L)
        assertEquals(0.5f, channel.value, eps)

        // Play pressed halfway through the pause fade.
        channel.rampTo(1f, 200L, nowMs = 100L)
        channel.tick(400L)
        assertEquals(1f, channel.value, eps)
        assertFalse(paused)
    }

    @Test
    fun setCancelsRampAndCallback() {
        val channel = FadeChannel(1f)
        var called = false
        channel.rampTo(0f, 200L, nowMs = 0L) { called = true }
        channel.set(0.3f)
        channel.tick(500L)
        assertEquals(0.3f, channel.value, eps)
        assertFalse(called)
        assertFalse(channel.isRamping)
    }

    @Test
    fun zeroLengthRampFinishesImmediately() {
        val channel = FadeChannel(1f)
        var called = false
        channel.rampTo(0f, 0L, nowMs = 0L) { called = true }
        assertEquals(0f, channel.value, eps)
        assertTrue(called)
    }

    @Test
    fun callbackMayStartTheNextRamp() {
        // The skip dip: fade down, run the skip, fade back up.
        val channel = FadeChannel(1f)
        var skipped = false
        channel.rampTo(0f, 100L, nowMs = 0L) {
            skipped = true
            channel.rampTo(1f, 200L, nowMs = 100L)
        }
        channel.tick(100L)
        assertTrue(skipped)
        assertTrue(channel.isRamping)
        assertEquals(0f, channel.value, eps)
        channel.tick(200L)
        assertEquals(0.5f, channel.value, eps)
        channel.tick(300L)
        assertEquals(1f, channel.value, eps)
    }

    @Test
    fun tickBeforeStartHoldsTheStartValue() {
        val ramp = GainRamp(from = 0.2f, to = 1f, durationMs = 100L, startMs = 1_000L, curve = FadeCurve.LINEAR)
        assertEquals(0.2f, ramp.valueAt(900L), eps)
    }

    @Test
    fun equalPowerCurvesKeepPowerConstant() {
        for (i in 0..10) {
            val t = i / 10f
            val fadeIn = FadeCurve.EQUAL_POWER_IN.shape(t)
            // The outgoing track ramps 1 -> 0 along EQUAL_POWER_OUT.
            val fadeOut = 1f - FadeCurve.EQUAL_POWER_OUT.shape(t)
            assertEquals(1f, fadeIn * fadeIn + fadeOut * fadeOut, eps)
        }
        val half = sqrt(0.5f)
        assertEquals(half, FadeCurve.EQUAL_POWER_IN.shape(0.5f), eps)
    }

    @Test
    fun curvesClampProgress() {
        assertEquals(0f, FadeCurve.LINEAR.shape(-1f), eps)
        assertEquals(1f, FadeCurve.EQUAL_POWER_IN.shape(2f), eps)
        assertEquals(1f, FadeCurve.EQUAL_POWER_OUT.shape(2f), eps)
    }
}
