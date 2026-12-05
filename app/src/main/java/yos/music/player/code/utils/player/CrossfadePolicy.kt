package yos.music.player.code.utils.player

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * What the crossfade scheduler needs to know about a track. Durations are in
 * milliseconds; 0 or less means unknown.
 */
data class CrossfadeTrack(
    val durationMs: Long,
    val albumId: Long? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
)

/**
 * When to crossfade out of the current track, as positions in that track.
 *
 * At [preparePositionMs] the engine loads the current track into the second
 * player, paused at [startPositionMs]. At [startPositionMs] that player takes
 * over the tail while the main player moves to the next track. Both fades last
 * [durationMs] of media time.
 */
data class CrossfadePlan(
    val durationMs: Long,
    val startPositionMs: Long,
    val preparePositionMs: Long,
)

/** Pure scheduling rules for crossfade. No Android or player types, so it runs in JVM tests. */
object CrossfadePolicy {
    /** Choices on the settings page. 0 is off. */
    val DURATION_OPTIONS_MS: List<Long> = listOf(0L) + (1..12).map { it * 1_000L }

    /** How far ahead of the crossfade the second player loads and buffers the tail. */
    const val PREPARE_LEAD_MS = 3_000L

    /** Crossfades shorter than this sound like a glitch, so short tracks get none. */
    const val MIN_DURATION_MS = 500L

    /**
     * How far the player may be from [CrossfadePlan.startPositionMs] when the
     * start tick arrives. Further away means the user seeked or the main thread
     * stalled too far past the prepared tail, so skip the crossfade cleanly.
     */
    const val START_TOLERANCE_MS = 250L

    /**
     * Returns the crossfade plan for the current track, or null to let it end
     * normally (gapless or with a gap, whatever the files have).
     *
     * @param next the track that plays after this one, or null at the end of the queue.
     * @param settingMs the crossfade length the user picked; 0 is off.
     * @param repeatOne true when the current track repeats.
     * @param stopAfterCurrent true when playback stops at the end of this track,
     *   such as the sleep timer's "end of track" option.
     */
    fun plan(
        current: CrossfadeTrack,
        next: CrossfadeTrack?,
        settingMs: Long,
        keepAlbumsGapless: Boolean,
        repeatOne: Boolean,
        stopAfterCurrent: Boolean,
    ): CrossfadePlan? {
        if (settingMs <= 0L || next == null || repeatOne || stopAfterCurrent) return null
        if (current.durationMs <= 0L) return null
        if (keepAlbumsGapless && isGaplessAlbumTransition(current, next)) return null

        // Never let a fade cover more than half of either track.
        var durationMs = minOf(settingMs, current.durationMs / 2)
        if (next.durationMs > 0L) durationMs = minOf(durationMs, next.durationMs / 2)
        if (durationMs < MIN_DURATION_MS) return null

        val startPositionMs = current.durationMs - durationMs
        return CrossfadePlan(
            durationMs = durationMs,
            startPositionMs = startPositionMs,
            preparePositionMs = (startPositionMs - PREPARE_LEAD_MS).coerceAtLeast(0L),
        )
    }

    /**
     * What the engine should do now, given the plan for the current track.
     *
     * @param tailPrepared true when the second player holds this plan's tail
     *   (same track, same start position).
     * @param tailReady true when that player has buffered enough to start.
     */
    fun step(
        plan: CrossfadePlan?,
        positionMs: Long,
        tailPrepared: Boolean,
        tailReady: Boolean,
    ): CrossfadeStep {
        val release = if (tailPrepared) CrossfadeStep.RELEASE_TAIL else CrossfadeStep.NONE
        if (plan == null) return release
        return when {
            positionMs < plan.preparePositionMs -> CrossfadeStep.NONE
            positionMs < plan.startPositionMs ->
                if (tailPrepared) CrossfadeStep.NONE else CrossfadeStep.PREPARE_TAIL
            // Seeked past the start, or the tail took too long to buffer: let the
            // track end normally.
            positionMs > plan.startPositionMs + START_TOLERANCE_MS -> release
            !tailPrepared -> CrossfadeStep.NONE
            tailReady -> CrossfadeStep.START
            else -> CrossfadeStep.NONE
        }
    }

    /**
     * How long the engine can wait before the next scheduling check: [nearMs]
     * from shortly before the prepare position until past the start window,
     * otherwise up to [farMs].
     */
    fun nextCheckDelayMs(plan: CrossfadePlan?, positionMs: Long, nearMs: Long, farMs: Long): Long {
        if (plan == null) return farMs
        if (positionMs > plan.startPositionMs + START_TOLERANCE_MS) return farMs
        val untilStart = plan.startPositionMs - positionMs
        if (untilStart in 1 until nearMs) return untilStart
        val untilPrepare = plan.preparePositionMs - positionMs
        return if (untilPrepare <= farMs) nearMs else farMs
    }

    /**
     * True when [next] immediately follows [current] in the same album (next
     * track on the same disc, or track 1 of the next disc), so albums mastered
     * for gapless playback stay gapless. Shuffled, repeated, or untagged tracks
     * still crossfade.
     */
    fun isGaplessAlbumTransition(current: CrossfadeTrack, next: CrossfadeTrack): Boolean {
        if (!sameAlbum(current, next)) return false
        val currentTrack = current.trackNumber?.takeIf { it > 0 } ?: return false
        val nextTrack = next.trackNumber?.takeIf { it > 0 } ?: return false
        val currentDisc = current.discNumber?.takeIf { it > 0 } ?: 1
        val nextDisc = next.discNumber?.takeIf { it > 0 } ?: 1
        return (nextDisc == currentDisc && nextTrack == currentTrack + 1) ||
            (nextDisc == currentDisc + 1 && nextTrack == 1)
    }

    private fun sameAlbum(a: CrossfadeTrack, b: CrossfadeTrack): Boolean {
        val idA = a.albumId?.takeIf { it > 0L }
        val idB = b.albumId?.takeIf { it > 0L }
        if (idA != null && idB != null) return idA == idB
        val albumA = a.album.normalized() ?: return false
        val albumB = b.album.normalized() ?: return false
        if (albumA != albumB) return false
        val artistA = a.albumArtist.normalized()
        val artistB = b.albumArtist.normalized()
        return artistA == null || artistB == null || artistA == artistB
    }

    private fun String?.normalized(): String? = this?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
}

enum class CrossfadeStep {
    NONE,

    /** Load the current track into the second player, paused at the plan's start position. */
    PREPARE_TAIL,

    /** Hand the tail to the second player and move the main player to the next track. */
    START,

    /** Stop the second player; the prepared tail won't be used. */
    RELEASE_TAIL,
}

/** Shape of a volume ramp over its progress, from 0 at the start to 1 at the end. */
enum class FadeCurve {
    LINEAR,

    /** Rises fast, then levels off. Paired with [EQUAL_POWER_OUT] it keeps loudness steady through a crossfade. */
    EQUAL_POWER_IN,

    /** Falls slowly, then drops. The mirror of [EQUAL_POWER_IN]. */
    EQUAL_POWER_OUT;

    fun shape(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> t
            EQUAL_POWER_IN -> sin(t * PI / 2).toFloat()
            EQUAL_POWER_OUT -> 1f - cos(t * PI / 2).toFloat()
        }
    }
}

/** A volume ramp from [from] to [to] that starts at [startMs] and lasts [durationMs]. */
class GainRamp(
    val from: Float,
    val to: Float,
    val durationMs: Long,
    val startMs: Long,
    val curve: FadeCurve,
) {
    fun isFinished(nowMs: Long): Boolean = durationMs <= 0L || nowMs - startMs >= durationMs

    fun valueAt(nowMs: Long): Float {
        if (isFinished(nowMs)) return to
        val progress = (nowMs - startMs).coerceAtLeast(0L).toFloat() / durationMs
        return from + (to - from) * curve.shape(progress)
    }
}

/**
 * One gain factor of the player volume, such as the play/pause fade or the
 * crossfade. The mixer multiplies the channels together, so fades on
 * different channels don't overwrite each other.
 *
 * Starting a ramp or setting a value cancels the running ramp and drops its
 * completion callback, so a pause that the user cancels by pressing play never
 * fires.
 */
class FadeChannel(initial: Float = 1f) {
    var value: Float = initial
        private set

    private var ramp: GainRamp? = null
    private var onDone: (() -> Unit)? = null

    val isRamping: Boolean get() = ramp != null

    /** The value the channel is heading to: the ramp's target, or the current value. */
    val target: Float get() = ramp?.to ?: value

    fun set(newValue: Float) {
        ramp = null
        onDone = null
        value = newValue
    }

    fun rampTo(
        target: Float,
        durationMs: Long,
        nowMs: Long,
        curve: FadeCurve = FadeCurve.LINEAR,
        onDone: (() -> Unit)? = null,
    ) {
        ramp = GainRamp(value, target, durationMs, nowMs, curve)
        this.onDone = onDone
        tick(nowMs)
    }

    /**
     * Moves the value to where the ramp is at [nowMs]. When the ramp ends this
     * runs its callback, which may start a new ramp on this channel.
     */
    fun tick(nowMs: Long) {
        val current = ramp ?: return
        value = current.valueAt(nowMs)
        if (current.isFinished(nowMs)) {
            val callback = onDone
            ramp = null
            onDone = null
            callback?.invoke()
        }
    }
}
