package yos.music.player.code.utils.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import yos.music.player.code.SleepTimer
import yos.music.player.code.SleepTimerOption
import yos.music.player.code.SleepTimerState
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.album
import yos.music.player.data.libraries.albumArtists
import yos.music.player.data.libraries.albumId
import yos.music.player.data.libraries.discNumber
import yos.music.player.data.libraries.duration
import yos.music.player.data.libraries.trackNumber

/**
 * Owns the volume of the playback service's player: the fade on play and
 * pause, the dip around skips and seeks, and crossfades between tracks.
 *
 * The volume the player gets is the product of several [FadeChannel]s, so a
 * pause during a crossfade fades both tracks and finishes neither fade early.
 *
 * Crossfade uses a second ExoPlayer for the outgoing track. Near the end of a
 * track, that player loads the same file, paused at the crossfade start. When
 * the main player reaches that position, the second player plays the tail and
 * fades out while the main player moves to the next track and fades in. The
 * main player stays the one the media session, notification and queue see, so
 * they show the next track as soon as the crossfade starts.
 *
 * The main player holds audio focus. The second player requests none, and
 * stops whenever the main player pauses or loses focus.
 *
 * Everything runs on the main looper.
 */
class PlaybackFadeEngine(
    private val player: ExoPlayer,
    private val createTailPlayer: () -> ExoPlayer,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val now: Long get() = SystemClock.uptimeMillis()

    /** Volume set through the media session. Kept apart so fades don't overwrite it. */
    var userVolume: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            applyVolumes()
        }

    private val pauseFade = FadeChannel()
    private val transitionFade = FadeChannel()
    private val crossfadeIn = FadeChannel()
    private val tailFade = FadeChannel(0f)

    /** False from the moment a pause is requested, before its fade finishes. */
    var targetPlaying: Boolean = player.playWhenReady
        private set

    private val pendingTransitions = ArrayList<() -> Unit>()

    private var tail: ExoPlayer? = null
    private var tailPlan: PreparedTail? = null
    private var tailPlaying = false
    private var startingCrossfade = false

    private var lastMainVolume = -1f
    private var lastTailVolume = -1f
    private var ticking = false
    private var released = false

    private val fadesEnabled: Boolean get() = SettingsLibrary.FadePlay

    private val tickRunnable = Runnable { tick() }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                targetPlaying = true
                // Started by something other than play(), such as the session
                // resuming after a queue change. Don't stay silent.
                if (pauseFade.target < 1f) {
                    if (fadesEnabled) pauseFade.rampTo(1f, PLAY_FADE_MS, now) else pauseFade.set(1f)
                }
            } else {
                // Covers our own pause as well as noisy-audio and permanent focus loss.
                targetPlaying = false
                finishTransitionsNow()
                stopTail()
                crossfadeIn.set(1f)
                pauseFade.set(if (fadesEnabled) 0f else 1f)
            }
            applyVolumes()
            ensureTicking()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            // Transient focus loss. The main player resumes on its own; the tail
            // would be out of step by then, so drop it.
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                stopTail()
                crossfadeIn.set(1f)
                applyVolumes()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ensureTicking()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (startingCrossfade) return
            // The track changed some other way while a crossfade ran (the
            // queue was replaced, the next track was very short). The tail
            // belongs to a track that is no longer next to anything.
            if (tailPlaying) {
                stopTail()
                crossfadeIn.set(1f)
                applyVolumes()
            } else {
                releaseTail()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                // End of the queue, or stop(): nothing left to fade into.
                finishTransitionsNow()
                releaseTail()
                crossfadeIn.set(1f)
                applyVolumes()
            }
        }
    }

    private val tailListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && tailPlaying) stopTail()
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Crossfade tail failed", error)
            if (tailPlaying) crossfadeIn.set(1f)
            stopTail()
            applyVolumes()
        }
    }

    init {
        player.addListener(listener)
        pauseFade.set(if (player.playWhenReady || !fadesEnabled) 1f else 0f)
        applyVolumes()
        active = this
        ensureTicking()
    }

    /**
     * What the media session reports as playing. False as soon as a pause is
     * requested, so the notification doesn't wait for the fade, and false at the
     * end of the queue. Stays true while a skip buffers, so the play button
     * doesn't flicker.
     */
    val isPlayingForSession: Boolean
        get() = targetPlaying && player.playWhenReady &&
            player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE

    fun play() {
        targetPlaying = true
        if (fadesEnabled) {
            if (!player.playWhenReady) pauseFade.set(0f)
            player.play()
            pauseFade.rampTo(1f, PLAY_FADE_MS, now)
        } else {
            pauseFade.set(1f)
            player.play()
        }
        applyVolumes()
        ensureTicking()
    }

    /**
     * Fades out over [durationMs] (the play/pause default when null), then
     * pauses. A play() before the fade ends cancels the pause.
     */
    fun pause(durationMs: Long? = null) {
        targetPlaying = false
        val fadeMs = durationMs ?: if (fadesEnabled) PAUSE_FADE_MS else 0L
        if (fadeMs <= 0L || !player.isPlaying) {
            player.pause()
            if (fadeMs <= 0L) pauseFade.set(if (fadesEnabled) 0f else 1f)
            applyVolumes()
            return
        }
        // The listener resets pauseFade once the player has paused.
        pauseFade.rampTo(0f, fadeMs, now) { player.pause() }
        ensureTicking()
    }

    /**
     * Runs [action], a skip, seek or queue change, inside a short dip in volume
     * so it doesn't click. Any running crossfade ends. When fades are off or
     * nothing is playing, the action runs at once.
     */
    fun transition(action: () -> Unit) {
        if (!fadesEnabled || !targetPlaying || !player.isPlaying) {
            finishTransitionsNow()
            stopTail()
            crossfadeIn.set(1f)
            applyVolumes()
            action()
            return
        }
        pendingTransitions += action
        // Already heading down: the action joins the ones that run at the bottom.
        if (transitionFade.isRamping && transitionFade.target == 0f) return
        transitionFade.rampTo(0f, TRANSITION_OUT_MS, now) {
            runPendingTransitions()
            transitionFade.rampTo(1f, TRANSITION_IN_MS, now)
        }
        ensureTicking()
    }

    /** Call after a crossfade setting changes, so a playing track picks it up. */
    fun onSettingsChanged() {
        if (SettingsLibrary.CrossfadeDurationMs <= 0L && !tailPlaying) releaseTail()
        ensureTicking()
    }

    fun release() {
        released = true
        handler.removeCallbacks(tickRunnable)
        player.removeListener(listener)
        tail?.removeListener(tailListener)
        tail?.release()
        tail = null
        if (active === this) active = null
    }

    /**
     * Runs skips and seeks still waiting for the volume dip, right away. The
     * dip then rises as it would have.
     */
    fun runPendingTransitions() {
        if (pendingTransitions.isEmpty()) return
        val actions = pendingTransitions.toList()
        pendingTransitions.clear()
        stopTail()
        crossfadeIn.set(1f)
        actions.forEach { it() }
        if (transitionFade.isRamping && transitionFade.target == 0f) {
            transitionFade.rampTo(1f, TRANSITION_IN_MS, now)
        }
        applyVolumes()
    }

    private fun finishTransitionsNow() {
        runPendingTransitions()
        transitionFade.set(1f)
    }

    private fun ensureTicking() {
        if (ticking || released) return
        ticking = true
        handler.post(tickRunnable)
    }

    private val ramping: Boolean
        get() = pauseFade.isRamping || transitionFade.isRamping || crossfadeIn.isRamping || tailFade.isRamping

    private fun tick() {
        if (released) return
        val t = now
        pauseFade.tick(t)
        transitionFade.tick(t)
        crossfadeIn.tick(t)
        tailFade.tick(t)
        val scheduleDelay = runCatching { scheduleCrossfade() }
            .onFailure { Log.w(TAG, "Crossfade scheduling failed", it) }
            .getOrNull()
        applyVolumes()

        val delay = when {
            ramping || tailPlaying -> RAMP_TICK_MS
            scheduleDelay != null && player.playWhenReady -> scheduleDelay
            else -> null
        }
        if (delay != null) {
            handler.postDelayed(tickRunnable, delay)
        } else {
            ticking = false
        }
    }

    private fun applyVolumes() {
        val shared = userVolume * pauseFade.value * transitionFade.value
        val mainVolume = (shared * crossfadeIn.value).coerceIn(0f, 1f)
        if (mainVolume != lastMainVolume) {
            lastMainVolume = mainVolume
            player.volume = mainVolume
        }
        val tailPlayer = tail ?: return
        val tailVolume = if (tailPlaying) (shared * tailFade.value).coerceIn(0f, 1f) else 0f
        if (tailVolume != lastTailVolume) {
            lastTailVolume = tailVolume
            tailPlayer.volume = tailVolume
        }
    }

    // Crossfade scheduling

    /**
     * Prepares or starts a crossfade when the current track is near its end.
     * Returns how long to wait before checking again, or null when there is
     * nothing to schedule (crossfade off).
     */
    private fun scheduleCrossfade(): Long? {
        if (SettingsLibrary.CrossfadeDurationMs <= 0L) {
            if (!tailPlaying) releaseTail()
            return null
        }
        // The tail player is busy fading out the previous track.
        if (tailPlaying) return SCHEDULE_NEAR_TICK_MS
        // Buffering, pausing or mid-skip: check again soon.
        if (!targetPlaying || !player.isPlaying || pendingTransitions.isNotEmpty()) {
            return SCHEDULE_FAR_TICK_MS
        }

        val currentItem = player.currentMediaItem ?: run {
            releaseTail()
            return SCHEDULE_FAR_TICK_MS
        }
        val plan = currentPlan(currentItem)
        val currentIndex = player.currentMediaItemIndex
        val prepared = tailPlan?.let {
            plan != null && it.mediaIndex == currentIndex && it.mediaId == currentItem.mediaId &&
                it.startPositionMs == plan.startPositionMs
        } ?: false
        // A tail loaded for a plan that changed since (setting, next track, a
        // queue edit) is no use; free it so step() starts from a clean slate.
        if (tailPlan != null && !prepared) releaseTail()
        val ready = prepared && tail?.playbackState == Player.STATE_READY

        val position = player.currentPosition
        when (CrossfadePolicy.step(plan, position, prepared, ready)) {
            CrossfadeStep.NONE -> Unit
            CrossfadeStep.PREPARE_TAIL -> prepareTail(currentItem, currentIndex, plan!!)
            CrossfadeStep.START -> startCrossfade(plan!!)
            CrossfadeStep.RELEASE_TAIL -> releaseTail()
        }
        return CrossfadePolicy.nextCheckDelayMs(plan, position, SCHEDULE_NEAR_TICK_MS, SCHEDULE_FAR_TICK_MS)
    }

    private fun currentPlan(currentItem: MediaItem): CrossfadePlan? {
        val settingMs = SettingsLibrary.CrossfadeDurationMs
        if (settingMs <= 0L) return null
        val nextIndex = player.nextMediaItemIndex
        val nextItem = if (nextIndex == C.INDEX_UNSET) null else player.getMediaItemAt(nextIndex)
        val playerDuration = player.duration
        val currentDuration = if (playerDuration != C.TIME_UNSET && playerDuration > 0L) {
            playerDuration
        } else {
            currentItem.duration
        }
        val sleepTimer = SleepTimer.state.value
        val stopAfterCurrent = sleepTimer is SleepTimerState.Active &&
            sleepTimer.option == SleepTimerOption.EndOfTrack

        return CrossfadePolicy.plan(
            current = currentItem.toCrossfadeTrack(currentDuration),
            next = nextItem?.toCrossfadeTrack(nextItem.duration),
            settingMs = settingMs,
            keepAlbumsGapless = SettingsLibrary.CrossfadeKeepAlbumsGapless,
            repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE,
            stopAfterCurrent = stopAfterCurrent,
        )
    }

    private fun prepareTail(item: MediaItem, index: Int, plan: CrossfadePlan) {
        val tailPlayer = tail ?: createTailPlayer().also {
            it.addListener(tailListener)
            tail = it
        }
        lastTailVolume = 0f
        tailPlayer.volume = 0f
        tailPlayer.playWhenReady = false
        tailPlayer.setMediaItem(item, plan.startPositionMs)
        tailPlayer.prepare()
        tailPlan = PreparedTail(item.mediaId, index, plan.startPositionMs)
    }

    private fun startCrossfade(plan: CrossfadePlan) {
        val tailPlayer = tail ?: return
        // The tick runs every few dozen ms, so the main player may be a little
        // past the start. Line the tail up if the gap is audible.
        val drift = player.currentPosition - tailPlayer.currentPosition
        if (drift > RESYNC_THRESHOLD_MS) tailPlayer.seekTo(player.currentPosition)

        tailPlaying = true
        tailPlan = null
        tailFade.set(1f)
        lastTailVolume = -1f
        tailPlayer.play()

        crossfadeIn.set(0f)
        applyVolumes()
        startingCrossfade = true
        try {
            player.seekToNextMediaItem()
        } finally {
            startingCrossfade = false
        }
        crossfadeIn.rampTo(1f, plan.durationMs, now, FadeCurve.EQUAL_POWER_IN)
        tailFade.rampTo(0f, plan.durationMs, now, FadeCurve.EQUAL_POWER_OUT) { stopTail() }
        applyVolumes()
    }

    /** Stops the tail at once, whether it was prepared or playing. */
    private fun stopTail() {
        tailFade.set(0f)
        releaseTail()
    }

    private fun releaseTail() {
        tailPlan = null
        val wasPlaying = tailPlaying
        tailPlaying = false
        val tailPlayer = tail ?: return
        if (wasPlaying || tailPlayer.playbackState != Player.STATE_IDLE) {
            tailPlayer.volume = 0f
            lastTailVolume = 0f
            tailPlayer.stop()
            tailPlayer.clearMediaItems()
        }
    }

    private data class PreparedTail(val mediaId: String, val mediaIndex: Int, val startPositionMs: Long)

    companion object {
        private const val TAG = "PlaybackFadeEngine"

        const val PLAY_FADE_MS = 200L
        const val PAUSE_FADE_MS = 200L
        const val TRANSITION_OUT_MS = 120L
        const val TRANSITION_IN_MS = 250L

        private const val RAMP_TICK_MS = 16L
        private const val SCHEDULE_NEAR_TICK_MS = 40L
        private const val SCHEDULE_FAR_TICK_MS = 1_000L
        private const val RESYNC_THRESHOLD_MS = 120L

        /**
         * The engine of the running playback service. The UI's MediaController
         * lives in the same process and uses it for fades with a custom length.
         */
        var active: PlaybackFadeEngine? = null
            private set
    }
}

private fun MediaItem.toCrossfadeTrack(durationMs: Long) = CrossfadeTrack(
    durationMs = durationMs,
    albumId = albumId,
    album = album,
    albumArtist = albumArtists,
    discNumber = discNumber,
    trackNumber = trackNumber,
)
