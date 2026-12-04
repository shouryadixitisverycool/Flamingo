package yos.music.player.code.utils.player

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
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
import kotlin.math.abs

enum class AudioFocusEvent {
    GAIN,
    LOSS,
    LOSS_TRANSIENT,
    LOSS_TRANSIENT_CAN_DUCK,
}

enum class AudioFocusGrant {
    GRANTED,
    DELAYED,
    FAILED,
}

/**
 * Single audio-focus owner shared between the main player and the crossfade
 * tail player, so transient ducking scales both tracks together instead of
 * ducking only the incoming track.
 */
interface AudioFocusControl {
    fun setListener(listener: ((AudioFocusEvent) -> Unit)?)
    fun requestFocus(): AudioFocusGrant

    /**
     * Marks focus as no longer held after a focus-loss callback without
     * abandoning the registration, so a later [requestFocus] asks the system
     * again while transient loss can still deliver [AudioFocusEvent.GAIN].
     */
    fun markLost()

    fun abandonFocus()
    fun release()
}

class PlatformAudioFocusControl(
    context: Context,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : AudioFocusControl {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var listener: ((AudioFocusEvent) -> Unit)? = null
    private var focusRequest: AudioFocusRequest? = null
    private var held = false
    private var registered = false

    private val platformListener = AudioManager.OnAudioFocusChangeListener { change ->
        val event = when (change) {
            AudioManager.AUDIOFOCUS_GAIN,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE -> AudioFocusEvent.GAIN
            AudioManager.AUDIOFOCUS_LOSS -> AudioFocusEvent.LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> AudioFocusEvent.LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK
            else -> return@OnAudioFocusChangeListener
        }
        val deliver = {
            val currentListener = listener
            if (currentListener != null) {
                when (event) {
                    AudioFocusEvent.GAIN -> {
                        held = true
                        registered = true
                    }
                    AudioFocusEvent.LOSS,
                    AudioFocusEvent.LOSS_TRANSIENT -> {
                        held = false
                    }
                    AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK -> Unit
                }
                currentListener.invoke(event)
            }
        }
        if (Looper.myLooper() == handler.looper) {
            deliver()
        } else {
            handler.post(deliver)
        }
    }

    override fun setListener(listener: ((AudioFocusEvent) -> Unit)?) {
        this.listener = listener
    }

    override fun requestFocus(): AudioFocusGrant {
        val manager = audioManager ?: return AudioFocusGrant.GRANTED
        if (held) return AudioFocusGrant.GRANTED
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    PlatformAudioAttributes.Builder()
                        .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                // Ask Android not to auto-duck so the engine always receives
                // LOSS_TRANSIENT_CAN_DUCK and ducks main and tail together
                // without OEM double-ducking.
                .setWillPauseWhenDucked(true)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(platformListener, handler)
                .build()
                .also { focusRequest = it }
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                platformListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            )
        }
        return when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                held = true
                registered = true
                AudioFocusGrant.GRANTED
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                held = false
                registered = true
                AudioFocusGrant.DELAYED
            }
            else -> {
                held = false
                AudioFocusGrant.FAILED
            }
        }
    }

    override fun markLost() {
        held = false
    }

    override fun abandonFocus() {
        val manager = audioManager ?: return
        if (!held && !registered) return
        held = false
        registered = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(platformListener)
        }
    }

    override fun release() {
        listener = null
        abandonFocus()
        focusRequest = null
    }
}

internal interface FadeTickScheduler {
    fun postImmediate(runnable: Runnable)
    fun postDelayed(runnable: Runnable, delayMs: Long)
    fun remove(runnable: Runnable)
}

internal interface FadeMainPlayerListener {
    fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int)
    fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int)
    fun onIsPlayingChanged(isPlaying: Boolean)
    fun onMediaItemTransition()
    fun onPlaybackStateChanged(playbackState: Int)
}

internal interface FadeMainPlayer {
    val playWhenReady: Boolean
    val isPlaying: Boolean
    val playbackState: Int
    val playbackSuppressionReason: Int
    val repeatMode: Int
    val currentPosition: Long
    val currentMediaItemIndex: Int
    var volume: Float

    fun currentMediaId(): String?
    fun currentTrack(): CrossfadeTrack?
    fun currentTailSource(): Any?
    fun nextTrack(): CrossfadeTrack?
    fun nextHasSuccessor(): Boolean

    fun play()
    fun pause()
    fun seekToNextMediaItem()

    fun addListener(listener: FadeMainPlayerListener)
    fun removeListener(listener: FadeMainPlayerListener)
}

internal interface FadeTailPlayerListener {
    fun onPlaybackStateChanged(playbackState: Int)
    fun onPlayerError(error: Throwable)
}

internal interface FadeTailPlayer {
    val playbackState: Int
    val currentPosition: Long
    val isCurrentMediaItemSeekable: Boolean
    var volume: Float
    var playWhenReady: Boolean

    fun prepare(source: Any, startPositionMs: Long)
    fun seekTo(positionMs: Long)
    fun play()
    fun stopAndClear()
    fun release()

    fun addListener(listener: FadeTailPlayerListener)
    fun removeListener(listener: FadeTailPlayerListener)
}

internal interface FadeSettings {
    val fadePlay: Boolean
    val crossfadeDurationMs: Long
    val crossfadeKeepAlbumsGapless: Boolean
    val sleepTimerOption: SleepTimerOption?
}

/**
 * Owns the volume of the playback service's player: the fade on play and
 * pause, the dip around skips and seeks, and crossfades between tracks.
 *
 * The volume the player gets is the product of several [FadeChannel]s plus the
 * user volume and audio-focus duck multiplier, so a pause or duck during a
 * crossfade scales both tracks together without ending either fade early.
 *
 * Crossfade uses a second ExoPlayer for the outgoing track. Near the end of a
 * track, that player loads the same file, paused at the crossfade start. When
 * the main player reaches that position, the second player plays the tail and
 * fades out while the main player moves to the next track and fades in. The
 * main player stays the one the media session, notification and queue see, so
 * they show the next track as soon as the crossfade starts.
 *
 * When [focusControl] is provided, the engine owns audio focus once for both
 * players (neither ExoPlayer requests focus on its own), so ducking applies to
 * both tracks and transient focus loss drops the tail cleanly.
 *
 * Everything runs on the main looper.
 */
class PlaybackFadeEngine internal constructor(
    private val player: FadeMainPlayer,
    private val createTailPlayer: () -> FadeTailPlayer,
    private val scheduler: FadeTickScheduler,
    private val clock: () -> Long,
    private val settings: FadeSettings,
    private val focusControl: AudioFocusControl? = null,
    private val onSessionPlayStateChanged: ((reason: Int) -> Unit)? = null,
    registerAsActive: Boolean = false,
) {
    constructor(
        player: ExoPlayer,
        createTailPlayer: () -> ExoPlayer,
        focusControl: AudioFocusControl? = null,
        onSessionPlayStateChanged: ((reason: Int) -> Unit)? = null,
    ) : this(
        player = ExoMainPlayerAdapter(player),
        createTailPlayer = { ExoTailPlayerAdapter(createTailPlayer()) },
        scheduler = HandlerTickScheduler(Handler(Looper.getMainLooper())),
        clock = { SystemClock.uptimeMillis() },
        settings = LiveFadeSettings,
        focusControl = focusControl,
        onSessionPlayStateChanged = onSessionPlayStateChanged,
        registerAsActive = true,
    )

    private val now: Long get() = clock()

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

    private var duckMultiplier: Float = 1f
    private var resumeOnFocusGain: Boolean = false
    private var hasAudioFocus: Boolean = false

    private val pendingTransitions = ArrayList<() -> Unit>()

    private var tail: FadeTailPlayer? = null
    private var tailPlan: PreparedTail? = null
    private var tailPlaying = false
    private var startingCrossfade = false
    private var pendingCrossfadeDurationMs: Long = 0L
    private var pendingCrossfadeStartedAtMs: Long = 0L
    private var unseekableTrackKey: Pair<Int, String>? = null

    private var lastMainVolume = -1f
    private var lastTailVolume = -1f
    private var inTick = false
    private var immediateTickQueued = false
    private var delayedTickQueued = false
    private var released = false

    private val fadesEnabled: Boolean get() = settings.fadePlay

    private val tickRunnable = Runnable { tick() }

    private val listener = object : FadeMainPlayerListener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                resumeOnFocusGain = false
                when (ensureAudioFocus()) {
                    AudioFocusGrant.GRANTED -> {
                        targetPlaying = true
                        // Started by something other than play(), such as the session
                        // resuming after a queue change. Don't stay silent.
                        if (pauseFade.target < 1f) {
                            if (fadesEnabled) pauseFade.rampTo(1f, PLAY_FADE_MS, now) else pauseFade.set(1f)
                        }
                    }
                    AudioFocusGrant.DELAYED -> {
                        resumeOnFocusGain = true
                        targetPlaying = true
                        notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                        player.pause()
                        return
                    }
                    AudioFocusGrant.FAILED -> {
                        targetPlaying = false
                        notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                        player.pause()
                        releaseAudioFocus()
                        return
                    }
                }
            } else {
                // Covers our own pause, transient focus pause, noisy-audio and permanent focus loss.
                if (!resumeOnFocusGain) {
                    targetPlaying = false
                    releaseAudioFocus()
                }
                finishTransitionsNow()
                stopTail()
                crossfadeIn.set(1f)
                pauseFade.set(if (fadesEnabled) 0f else 1f)
            }
            applyVolumes()
            scheduleTickNow()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            // Transient focus loss or output change when ExoPlayer manages focus.
            // The main player resumes on its own; the tail would be out of step,
            // so drop it.
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                stopTail()
                crossfadeIn.set(1f)
                applyVolumes()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) maybeStartPendingCrossfadeRamps()
            scheduleTickNow()
        }

        override fun onMediaItemTransition() {
            if (startingCrossfade) return
            unseekableTrackKey = null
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
            scheduleTickNow()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_ENDED,
                Player.STATE_IDLE -> {
                    // End of the queue, or stop(): nothing left to fade into.
                    unseekableTrackKey = null
                    finishTransitionsNow()
                    releaseTail()
                    crossfadeIn.set(1f)
                    if (!resumeOnFocusGain) releaseAudioFocus()
                    applyVolumes()
                }

                Player.STATE_BUFFERING,
                Player.STATE_READY -> {
                    // Re-acquire focus if playback resumed via seek or prepare()
                    // after STATE_ENDED or an error while playWhenReady stayed true.
                    if (player.playWhenReady && targetPlaying && !resumeOnFocusGain && !hasAudioFocus) {
                        when (ensureAudioFocus()) {
                            AudioFocusGrant.GRANTED -> Unit
                            AudioFocusGrant.DELAYED -> {
                                resumeOnFocusGain = true
                                notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                                player.pause()
                            }
                            AudioFocusGrant.FAILED -> {
                                targetPlaying = false
                                notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                                player.pause()
                                releaseAudioFocus()
                            }
                        }
                    }
                    scheduleTickNow()
                }
            }
        }
    }

    private val tailListener = object : FadeTailPlayerListener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && tailPlaying) {
                val wasAwaitingNext = pendingCrossfadeDurationMs > 0L
                tailFade.set(0f)
                releaseTail()
                if (wasAwaitingNext) {
                    // Tail ended while the next track was still buffering; don't leave it muted.
                    crossfadeIn.set(1f)
                }
                applyVolumes()
                // Defer tail.release() until the next looper turn so we never
                // release the tail inside its own listener callback.
                scheduleTickNow()
            }
        }

        override fun onPlayerError(error: Throwable) {
            Log.w(TAG, "Crossfade tail failed", error)
            if (tailPlaying) crossfadeIn.set(1f)
            tailFade.set(0f)
            releaseTail()
            applyVolumes()
            scheduleTickNow()
        }
    }

    init {
        focusControl?.setListener { event -> onAudioFocusChange(event) }
        player.addListener(listener)
        pauseFade.set(if (player.playWhenReady || !fadesEnabled) 1f else 0f)
        applyVolumes()
        if (registerAsActive) active = this
        scheduleTickNow()
    }

    /**
     * What the media session reports for `playWhenReady`. Goes false as soon as
     * a pause is requested (before its fade finishes), and stays true during a
     * transient focus loss so MediaSessionService keeps the foreground service
     * alive until focus returns.
     */
    val playWhenReadyForSession: Boolean
        get() = targetPlaying && (player.playWhenReady || resumeOnFocusGain)

    /**
     * What the media session reports for `isPlaying`. Goes false as soon as a
     * pause is requested or playback is suppressed for transient focus loss, and
     * stays false even if ExoPlayer buffers or recovers while fading out.
     */
    val isPlayingForSession: Boolean
        get() = targetPlaying && !resumeOnFocusGain && player.isPlaying

    /**
     * What the media session reports for `playbackSuppressionReason`. Reports
     * transient focus loss while waiting for focus to return, matching
     * ExoPlayer's built-in focus manager.
     */
    val playbackSuppressionReasonForSession: Int
        get() = if (resumeOnFocusGain) {
            Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        } else {
            player.playbackSuppressionReason
        }

    fun play() {
        when (ensureAudioFocus()) {
            AudioFocusGrant.GRANTED -> {
                resumeOnFocusGain = false
                targetPlaying = true
                if (fadesEnabled) {
                    if (!player.playWhenReady) pauseFade.set(0f)
                    player.play()
                    pauseFade.rampTo(1f, PLAY_FADE_MS, now)
                } else {
                    pauseFade.set(1f)
                    player.play()
                }
                notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                applyVolumes()
                scheduleTickNow()
            }

            AudioFocusGrant.DELAYED -> {
                resumeOnFocusGain = true
                targetPlaying = true
                if (player.playWhenReady) player.pause()
                notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                applyVolumes()
            }

            AudioFocusGrant.FAILED -> {
                resumeOnFocusGain = false
                targetPlaying = false
                notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                if (player.playWhenReady) player.pause()
                releaseAudioFocus()
                applyVolumes()
            }
        }
    }

    /**
     * Fades out over [durationMs] (the play/pause default when null), then
     * pauses. A play() before the fade ends cancels the pause.
     */
    fun pause(durationMs: Long? = null) {
        val wasSuppressed = resumeOnFocusGain
        resumeOnFocusGain = false
        targetPlaying = false
        val fadeMs = durationMs ?: if (fadesEnabled) PAUSE_FADE_MS else 0L
        if (fadeMs <= 0L || !player.isPlaying) {
            if (fadeMs <= 0L) pauseFade.set(if (fadesEnabled) 0f else 1f)
            notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            if (player.playWhenReady) {
                player.pause()
            } else {
                releaseAudioFocus()
            }
            if (wasSuppressed) releaseAudioFocus()
            applyVolumes()
            return
        }
        notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        // The listener resets pauseFade and releases focus once the player has paused.
        pauseFade.rampTo(0f, fadeMs, now) { player.pause() }
        scheduleTickNow()
    }

    /**
     * Runs [action], a skip, seek or queue change, inside a short dip in volume
     * so it doesn't click. Any running crossfade ends. When fades are off or
     * nothing is playing, the action runs at once (ending any active crossfade
     * immediately and jumping the main track back to full volume).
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
        scheduleTickNow()
    }

    /** Call after a crossfade setting changes, so a playing track picks it up. */
    fun onSettingsChanged() {
        unseekableTrackKey = null
        if (settings.crossfadeDurationMs <= 0L && !tailPlaying) destroyTail()
        scheduleTickNow()
    }

    fun release() {
        released = true
        scheduler.remove(tickRunnable)
        immediateTickQueued = false
        delayedTickQueued = false
        player.removeListener(listener)
        destroyTail()
        focusControl?.release()
        hasAudioFocus = false
        resumeOnFocusGain = false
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

    private fun onAudioFocusChange(event: AudioFocusEvent) {
        if (released) return
        when (event) {
            AudioFocusEvent.LOSS -> {
                resumeOnFocusGain = false
                hasAudioFocus = false
                focusControl?.markLost()
                duckMultiplier = 1f
                targetPlaying = false
                stopTail()
                crossfadeIn.set(1f)
                // Notify before player.pause() so controllers see AUDIO_FOCUS_LOSS
                // instead of ExoPlayer's synchronous USER_REQUEST callback.
                notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                if (player.playWhenReady) player.pause()
                releaseAudioFocus()
                applyVolumes()
            }

            AudioFocusEvent.LOSS_TRANSIENT -> {
                hasAudioFocus = false
                focusControl?.markLost()
                duckMultiplier = 1f
                val shouldResume = targetPlaying
                resumeOnFocusGain = shouldResume
                stopTail()
                crossfadeIn.set(1f)
                // Keep targetPlaying = true when resuming on gain so the session
                // keeps playWhenReady = true with TRANSIENT_AUDIO_FOCUS_LOSS
                // suppression, preserving foreground-service status across calls.
                notifySessionPlayState(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                if (player.playWhenReady) player.pause()
                if (!shouldResume) releaseAudioFocus()
                applyVolumes()
            }

            AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK -> {
                duckMultiplier = DUCK_VOLUME_MULTIPLIER
                applyVolumes()
            }

            AudioFocusEvent.GAIN -> {
                duckMultiplier = 1f
                if (resumeOnFocusGain) {
                    hasAudioFocus = true
                    resumeOnFocusGain = false
                    play()
                } else if (targetPlaying) {
                    hasAudioFocus = true
                    applyVolumes()
                } else {
                    // Late GAIN after the user already paused: don't hold focus idle.
                    releaseAudioFocus()
                    applyVolumes()
                }
            }
        }
    }

    private fun ensureAudioFocus(): AudioFocusGrant {
        val control = focusControl ?: return AudioFocusGrant.GRANTED
        if (hasAudioFocus) return AudioFocusGrant.GRANTED
        val grant = control.requestFocus()
        hasAudioFocus = grant == AudioFocusGrant.GRANTED
        if (hasAudioFocus) duckMultiplier = 1f
        return grant
    }

    private fun releaseAudioFocus() {
        duckMultiplier = 1f
        hasAudioFocus = false
        focusControl?.abandonFocus()
    }

    private fun notifySessionPlayState(reason: Int) {
        onSessionPlayStateChanged?.invoke(reason)
    }

    private fun finishTransitionsNow() {
        runPendingTransitions()
        transitionFade.set(1f)
    }

    /**
     * Schedules an immediate tick, cancelling any pending delayed tick so a new
     * ramp never waits behind a far crossfade scheduler check.
     */
    private fun scheduleTickNow() {
        if (released || inTick || immediateTickQueued) return
        if (delayedTickQueued) {
            scheduler.remove(tickRunnable)
            delayedTickQueued = false
        }
        immediateTickQueued = true
        scheduler.postImmediate(tickRunnable)
    }

    private val ramping: Boolean
        get() = pauseFade.isRamping || transitionFade.isRamping || crossfadeIn.isRamping || tailFade.isRamping

    private fun tick() {
        if (released) return
        immediateTickQueued = false
        delayedTickQueued = false
        inTick = true
        val scheduleDelay: Long?
        try {
            maybeStartPendingCrossfadeRamps()
            val t = now
            pauseFade.tick(t)
            transitionFade.tick(t)
            crossfadeIn.tick(t)
            tailFade.tick(t)
            scheduleDelay = runCatching { scheduleCrossfade() }
                .onFailure { Log.w(TAG, "Crossfade scheduling failed", it) }
                .getOrNull()
            applyVolumes()
        } finally {
            inTick = false
        }
        if (released) return

        val delay = when {
            ramping || tailPlaying -> RAMP_TICK_MS
            scheduleDelay != null && player.playWhenReady -> scheduleDelay
            else -> null
        }
        if (delay != null) {
            delayedTickQueued = true
            scheduler.postDelayed(tickRunnable, delay)
        }
    }

    private fun applyVolumes() {
        val shared = userVolume * duckMultiplier * pauseFade.value * transitionFade.value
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
        if (settings.crossfadeDurationMs <= 0L) {
            if (!tailPlaying) destroyTail()
            return null
        }
        // The tail player is busy fading out the previous track.
        if (tailPlaying) return SCHEDULE_NEAR_TICK_MS
        // Buffering, pausing or mid-skip: check again soon.
        if (!targetPlaying || !player.isPlaying || pendingTransitions.isNotEmpty()) {
            return SCHEDULE_FAR_TICK_MS
        }

        val currentMediaId = player.currentMediaId() ?: run {
            releaseTail()
            return SCHEDULE_FAR_TICK_MS
        }
        val currentIndex = player.currentMediaItemIndex
        val trackKey = currentIndex to currentMediaId
        if (unseekableTrackKey == trackKey) {
            releaseTail()
            return SCHEDULE_FAR_TICK_MS
        }

        val plan = currentPlan()
        val prepared = tailPlan?.let {
            plan != null &&
                it.mediaIndex == currentIndex &&
                it.mediaId == currentMediaId &&
                abs(it.plan.startPositionMs - plan.startPositionMs) <= PLAN_DRIFT_TOLERANCE_MS
        } ?: false
        // A tail loaded for a plan that changed since (setting, next track, a
        // queue edit) is no use; free it so step() starts from a clean slate.
        if (tailPlan != null && !prepared) releaseTail()
        // Keep the prepared plan's start position stable across minor VBR duration refinements.
        val effectivePlan = if (prepared) tailPlan!!.plan else plan

        var ready = false
        if (prepared && tail?.playbackState == Player.STATE_READY) {
            val tailPlayer = tail!!
            val landedClose = abs(tailPlayer.currentPosition - effectivePlan!!.startPositionMs) <=
                TAIL_POSITION_TOLERANCE_MS
            if (!tailPlayer.isCurrentMediaItemSeekable || !landedClose) {
                // Unseekable stream or source that ignored the start position
                // (e.g. restarted at 0): skip crossfade so the tail doesn't
                // replay from the wrong part of the track.
                unseekableTrackKey = trackKey
                releaseTail()
                return SCHEDULE_FAR_TICK_MS
            }
            ready = true
        }

        val position = player.currentPosition
        when (CrossfadePolicy.step(effectivePlan, position, prepared, ready)) {
            CrossfadeStep.NONE -> Unit
            CrossfadeStep.PREPARE_TAIL -> {
                val source = player.currentTailSource()
                if (source != null) prepareTail(source, currentMediaId, currentIndex, effectivePlan!!)
            }
            CrossfadeStep.START -> startCrossfade(effectivePlan!!)
            CrossfadeStep.RELEASE_TAIL -> releaseTail()
        }
        return CrossfadePolicy.nextCheckDelayMs(
            effectivePlan,
            position,
            SCHEDULE_NEAR_TICK_MS,
            SCHEDULE_FAR_TICK_MS,
        )
    }

    private fun currentPlan(): CrossfadePlan? {
        val settingMs = settings.crossfadeDurationMs
        if (settingMs <= 0L) return null
        val currentTrack = player.currentTrack() ?: return null
        val nextTrack = player.nextTrack()
        val stopAfterCurrent = when (settings.sleepTimerOption) {
            SleepTimerOption.EndOfTrack -> true
            SleepTimerOption.EndOfQueue -> !player.nextHasSuccessor()
            is SleepTimerOption.Duration, null -> false
        }

        return CrossfadePolicy.plan(
            current = currentTrack,
            next = nextTrack,
            settingMs = settingMs,
            keepAlbumsGapless = settings.crossfadeKeepAlbumsGapless,
            repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE,
            stopAfterCurrent = stopAfterCurrent,
        )
    }

    private fun prepareTail(source: Any, mediaId: String, index: Int, plan: CrossfadePlan) {
        val tailPlayer = tail ?: createTailPlayer().also {
            it.addListener(tailListener)
            tail = it
        }
        lastTailVolume = 0f
        tailPlayer.volume = 0f
        tailPlayer.playWhenReady = false
        tailPlayer.prepare(source, plan.startPositionMs)
        tailPlan = PreparedTail(mediaId, index, plan)
    }

    private fun startCrossfade(plan: CrossfadePlan) {
        val tailPlayer = tail ?: return
        // Only re-align the tail if the main looper woke well off the prepared
        // position; small tick jitter isn't worth triggering an async rebuffer.
        val drift = player.currentPosition - tailPlayer.currentPosition
        if (abs(drift) > RESYNC_THRESHOLD_MS) tailPlayer.seekTo(player.currentPosition)

        tailPlaying = true
        tailPlan = null
        unseekableTrackKey = null
        pendingCrossfadeDurationMs = 0L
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
        if (player.isPlaying) {
            beginCrossfadeRamps(plan.durationMs)
        } else {
            // Hold the outgoing tail at full volume until the next track
            // actually begins rendering audio instead of fading into silence.
            pendingCrossfadeDurationMs = plan.durationMs
            pendingCrossfadeStartedAtMs = now
        }
        applyVolumes()
    }

    private fun beginCrossfadeRamps(durationMs: Long) {
        pendingCrossfadeDurationMs = 0L
        crossfadeIn.rampTo(1f, durationMs, now, FadeCurve.EQUAL_POWER_IN)
        tailFade.rampTo(0f, durationMs, now, FadeCurve.EQUAL_POWER_OUT) { stopTail() }
    }

    private fun maybeStartPendingCrossfadeRamps() {
        if (pendingCrossfadeDurationMs <= 0L || !tailPlaying || !player.isPlaying) return
        val elapsed = (now - pendingCrossfadeStartedAtMs).coerceAtLeast(0L)
        val remaining = pendingCrossfadeDurationMs - elapsed
        pendingCrossfadeDurationMs = 0L
        if (remaining >= CrossfadePolicy.MIN_DURATION_MS) {
            beginCrossfadeRamps(remaining)
        } else {
            // Most of the tail already played while buffering; fade smoothly into the new track.
            stopTail()
            crossfadeIn.rampTo(1f, TRANSITION_IN_MS, now)
        }
        applyVolumes()
    }

    /** Stops the tail at once, whether it was prepared or playing. */
    private fun stopTail() {
        pendingCrossfadeDurationMs = 0L
        tailFade.set(0f)
        if (settings.crossfadeDurationMs <= 0L) {
            destroyTail()
        } else {
            releaseTail()
        }
    }

    private fun releaseTail() {
        tailPlan = null
        pendingCrossfadeDurationMs = 0L
        val wasPlaying = tailPlaying
        tailPlaying = false
        val tailPlayer = tail ?: return
        if (wasPlaying || tailPlayer.playbackState != Player.STATE_IDLE) {
            tailPlayer.volume = 0f
            lastTailVolume = 0f
            tailPlayer.stopAndClear()
        }
    }

    private fun destroyTail() {
        tailPlan = null
        pendingCrossfadeDurationMs = 0L
        tailPlaying = false
        lastTailVolume = -1f
        tail?.removeListener(tailListener)
        tail?.release()
        tail = null
    }

    private data class PreparedTail(val mediaId: String, val mediaIndex: Int, val plan: CrossfadePlan)

    companion object {
        private const val TAG = "PlaybackFadeEngine"

        const val PLAY_FADE_MS = 200L
        const val PAUSE_FADE_MS = 200L
        const val TRANSITION_OUT_MS = 120L
        const val TRANSITION_IN_MS = 250L
        const val DUCK_VOLUME_MULTIPLIER = 0.2f

        internal const val RAMP_TICK_MS = 16L
        internal const val SCHEDULE_NEAR_TICK_MS = 40L
        internal const val SCHEDULE_FAR_TICK_MS = 1_000L
        internal const val RESYNC_THRESHOLD_MS = 120L
        internal const val TAIL_POSITION_TOLERANCE_MS = 250L
        internal const val PLAN_DRIFT_TOLERANCE_MS = 150L

        /**
         * The engine of the running playback service. The UI's MediaController
         * lives in the same process and uses it for fades with a custom length.
         */
        var active: PlaybackFadeEngine? = null
            private set
    }
}

private class HandlerTickScheduler(private val handler: Handler) : FadeTickScheduler {
    override fun postImmediate(runnable: Runnable) {
        handler.post(runnable)
    }

    override fun postDelayed(runnable: Runnable, delayMs: Long) {
        handler.postDelayed(runnable, delayMs)
    }

    override fun remove(runnable: Runnable) {
        handler.removeCallbacks(runnable)
    }
}

private object LiveFadeSettings : FadeSettings {
    override val fadePlay: Boolean get() = SettingsLibrary.FadePlay
    override val crossfadeDurationMs: Long get() = SettingsLibrary.CrossfadeDurationMs
    override val crossfadeKeepAlbumsGapless: Boolean get() = SettingsLibrary.CrossfadeKeepAlbumsGapless
    override val sleepTimerOption: SleepTimerOption?
        get() = (SleepTimer.state.value as? SleepTimerState.Active)?.option
}

private class ExoMainPlayerAdapter(private val player: ExoPlayer) : FadeMainPlayer {
    private val listeners = HashMap<FadeMainPlayerListener, Player.Listener>()
    private val window = Timeline.Window()

    override val playWhenReady: Boolean get() = player.playWhenReady
    override val isPlaying: Boolean get() = player.isPlaying
    override val playbackState: Int get() = player.playbackState
    override val playbackSuppressionReason: Int get() = player.playbackSuppressionReason
    override val repeatMode: Int get() = player.repeatMode
    override val currentPosition: Long get() = player.currentPosition
    override val currentMediaItemIndex: Int get() = player.currentMediaItemIndex
    override var volume: Float
        get() = player.volume
        set(value) {
            player.volume = value
        }

    override fun currentMediaId(): String? = player.currentMediaItem?.mediaId

    override fun currentTrack(): CrossfadeTrack? {
        val currentItem = player.currentMediaItem ?: return null
        val playerDuration = player.duration
        val durationMs = if (playerDuration != C.TIME_UNSET && playerDuration > 0L) {
            playerDuration
        } else {
            currentItem.duration
        }
        return currentItem.toCrossfadeTrack(durationMs)
    }

    override fun currentTailSource(): Any? = player.currentMediaItem

    override fun nextTrack(): CrossfadeTrack? {
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET) return null
        val nextItem = player.getMediaItemAt(nextIndex)
        val timeline = player.currentTimeline
        val windowDuration = if (nextIndex in 0 until timeline.windowCount) {
            timeline.getWindow(nextIndex, window).durationMs
        } else {
            C.TIME_UNSET
        }
        val durationMs = if (windowDuration != C.TIME_UNSET && windowDuration > 0L) {
            windowDuration
        } else {
            nextItem.duration
        }
        return nextItem.toCrossfadeTrack(durationMs)
    }

    override fun nextHasSuccessor(): Boolean {
        val nextIndex = player.nextMediaItemIndex
        val timeline = player.currentTimeline
        if (nextIndex == C.INDEX_UNSET || timeline.isEmpty) return false
        return timeline.getNextWindowIndex(
            nextIndex,
            player.repeatMode,
            player.shuffleModeEnabled,
        ) != C.INDEX_UNSET
    }

    override fun play() = player.play()

    override fun pause() = player.pause()

    override fun seekToNextMediaItem() = player.seekToNextMediaItem()

    override fun addListener(listener: FadeMainPlayerListener) {
        val wrapped = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                listener.onPlayWhenReadyChanged(playWhenReady, reason)
            }

            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                listener.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                listener.onIsPlayingChanged(isPlaying)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                listener.onMediaItemTransition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                listener.onPlaybackStateChanged(playbackState)
            }
        }
        listeners[listener] = wrapped
        player.addListener(wrapped)
    }

    override fun removeListener(listener: FadeMainPlayerListener) {
        listeners.remove(listener)?.let { player.removeListener(it) }
    }
}

private class ExoTailPlayerAdapter(private val player: ExoPlayer) : FadeTailPlayer {
    private val listeners = HashMap<FadeTailPlayerListener, Player.Listener>()

    override val playbackState: Int get() = player.playbackState
    override val currentPosition: Long get() = player.currentPosition
    override val isCurrentMediaItemSeekable: Boolean get() = player.isCurrentMediaItemSeekable
    override var volume: Float
        get() = player.volume
        set(value) {
            player.volume = value
        }
    override var playWhenReady: Boolean
        get() = player.playWhenReady
        set(value) {
            player.playWhenReady = value
        }

    override fun prepare(source: Any, startPositionMs: Long) {
        player.setMediaItem(source as MediaItem, startPositionMs)
        player.prepare()
    }

    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    override fun play() = player.play()

    override fun stopAndClear() {
        player.stop()
        player.clearMediaItems()
    }

    override fun release() = player.release()

    override fun addListener(listener: FadeTailPlayerListener) {
        val wrapped = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                listener.onPlaybackStateChanged(playbackState)
            }

            override fun onPlayerError(error: PlaybackException) {
                listener.onPlayerError(error)
            }
        }
        listeners[listener] = wrapped
        player.addListener(wrapped)
    }

    override fun removeListener(listener: FadeTailPlayerListener) {
        listeners.remove(listener)?.let { player.removeListener(it) }
    }
}

private fun MediaItem.toCrossfadeTrack(durationMs: Long) = CrossfadeTrack(
    durationMs = durationMs,
    albumId = albumId?.takeIf { it > 0L },
    album = album,
    albumArtist = albumArtists,
    discNumber = discNumber,
    trackNumber = trackNumber,
)
