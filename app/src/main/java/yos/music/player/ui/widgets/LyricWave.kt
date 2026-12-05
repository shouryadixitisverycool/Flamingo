package yos.music.player.ui.widgets

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableLongStateOf
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Apple Music style lyric scroll. When the focused line changes, the list scrolls along a
 * spring. The focused line and everything above it follow that spring directly; every line
 * below it starts a little later than the one above, so the lines underneath trail behind in a
 * wave and settle one after another.
 *
 * The list itself is scrolled by [scrollDelta]; each line is then placed [offsetFor] lower so it
 * appears where its own delayed spring has got to. Overlapping scrolls
 * (a new line before the last wave settled) are summed, so motion stays continuous.
 */
@Stable
internal class LyricWave {
    private class Kick(val startNanos: Long, val distance: Float, val anchorIndex: Int)

    private val kicks = ArrayList<Kick>()
    private var appliedScroll = 0f

    /** Frame time of the last step. Lines read it while being placed, so they move every wave frame. */
    val frameNanos = mutableLongStateOf(0L)

    val isRunning: Boolean get() = kicks.isNotEmpty()

    /**
     * Scroll still owed by waves that haven't finished, measured against what [scrollDelta] has
     * handed out so far. That keeps it exact whether or not this frame's step has run yet.
     */
    fun remainingScroll(): Float {
        var total = 0f
        kicks.forEach { total += it.distance }
        return total - appliedScroll
    }

    fun start(distance: Float, anchorIndex: Int, nowNanos: Long) {
        if (abs(distance) < 0.5f) return
        kicks += Kick(nowNanos, distance, anchorIndex)
        frameNanos.longValue = nowNanos
    }

    /** Drops every wave at once, for user scrolls and jumps. */
    fun clear() {
        kicks.clear()
        appliedScroll = 0f
        frameNanos.longValue = frameNanos.longValue + 1
    }

    /**
     * Advances to [nowNanos] and returns how far the list should scroll this frame. Waves whose
     * last line has settled are removed.
     */
    fun scrollDelta(nowNanos: Long): Float {
        frameNanos.longValue = nowNanos
        var target = 0f
        kicks.forEach { target += it.distance * lyricSpringProgress(seconds(nowNanos - it.startNanos)) }
        val delta = target - appliedScroll
        appliedScroll = target

        val iterator = kicks.iterator()
        while (iterator.hasNext()) {
            val kick = iterator.next()
            // Only forward waves lag, so a backward one is done when its spring settles.
            val settleSeconds = if (kick.distance > 0f) {
                LyricSpringSettleSeconds + LyricWaveMaxDelaySeconds
            } else {
                LyricSpringSettleSeconds
            }
            if (seconds(nowNanos - kick.startNanos) >= settleSeconds) {
                // Settled: its full distance is part of appliedScroll; take it out of both.
                appliedScroll -= kick.distance
                iterator.remove()
            }
        }
        if (kicks.isEmpty()) appliedScroll = 0f
        return delta
    }

    /**
     * Vertical offset for the lyric line at [lineIndex], in px. Only forward waves lag: on a
     * backward jump the lines below would be drawn above their slots and leave a gap at the
     * bottom of the list, where the next line isn't composed yet.
     */
    fun offsetFor(lineIndex: Int, nowNanos: Long): Float {
        var offset = 0f
        kicks.forEach { kick ->
            val rowsBelow = lineIndex - kick.anchorIndex
            if (rowsBelow > 0 && kick.distance > 0f) {
                val elapsed = seconds(nowNanos - kick.startNanos)
                offset += kick.distance * (
                    lyricSpringProgress(elapsed) -
                        lyricSpringProgress(elapsed - lyricWaveDelaySeconds(rowsBelow))
                    )
            }
        }
        return offset
    }

    private fun seconds(nanos: Long): Float = nanos / 1_000_000_000f
}

// Spring used by upstream Flamingo's lyric wave: mass 0.9, damping 15, stiffness 90.
private const val SpringMass = 0.9f
private const val SpringDamping = 15f
private const val SpringStiffness = 90f
private val SpringOmega = sqrt(SpringStiffness / SpringMass)
private val SpringZeta = SpringDamping / (2f * sqrt(SpringStiffness * SpringMass))
private val SpringOmegaDamped = SpringOmega * sqrt(1f - SpringZeta * SpringZeta)

/** Past this point the spring is within 0.1% of its target. */
internal const val LyricSpringSettleSeconds = 1.0f

private const val WaveBaseDelaySeconds = 0.05f
private const val WaveDelayDecay = 1.05f

/** Upper bound of [lyricWaveDelaySeconds], the sum of the whole geometric series. */
internal val LyricWaveMaxDelaySeconds = WaveBaseDelaySeconds * WaveDelayDecay / (WaveDelayDecay - 1f)

/**
 * How far a spring released at time 0 has travelled towards its target, 0 at rest and 1 at the
 * target. It overshoots slightly before settling.
 */
internal fun lyricSpringProgress(seconds: Float): Float {
    if (seconds <= 0f) return 0f
    if (seconds >= LyricSpringSettleSeconds) return 1f
    val decay = exp(-SpringZeta * SpringOmega * seconds)
    val remaining = decay * (
        cos(SpringOmegaDamped * seconds) +
            (SpringZeta * SpringOmega / SpringOmegaDamped) * sin(SpringOmegaDamped * seconds)
        )
    return 1f - remaining
}

/**
 * Start delay of the line [rowsBelow] rows under the focused line: 50 ms for the first, and each
 * following line adds a step 1.05 times smaller than the one before.
 */
internal fun lyricWaveDelaySeconds(rowsBelow: Int): Float {
    if (rowsBelow <= 0) return 0f
    // Clamped because float rounding can land a hair above the series limit, and the wave
    // relies on that limit to know when every line has settled.
    return (WaveBaseDelaySeconds * (1f - WaveDelayDecay.pow(-rowsBelow)) / (1f - 1f / WaveDelayDecay))
        .coerceAtMost(LyricWaveMaxDelaySeconds)
}
