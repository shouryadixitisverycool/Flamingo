package yos.music.player.code.utils.player

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import yos.music.player.code.SleepTimerOption

class PlaybackFadeEngineTest {
    private val eps = 1e-4f

    private class FakeClock(var nowMs: Long = 10_000L) {
        fun advance(deltaMs: Long) {
            nowMs += deltaMs
        }
    }

    private class FakeScheduler(private val clock: FakeClock) : FadeTickScheduler {
        data class Entry(val runnable: Runnable, val runAtMs: Long, val immediate: Boolean)

        val entries = ArrayList<Entry>()

        override fun postImmediate(runnable: Runnable) {
            entries.add(Entry(runnable, clock.nowMs, immediate = true))
        }

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            entries.add(Entry(runnable, clock.nowMs + delayMs, immediate = false))
        }

        override fun remove(runnable: Runnable) {
            entries.removeAll { it.runnable === runnable }
        }

        fun runDue() {
            while (true) {
                val idx = entries.indexOfFirst { it.runAtMs <= clock.nowMs }
                if (idx < 0) return
                val entry = entries.removeAt(idx)
                entry.runnable.run()
            }
        }

        fun advanceAndRun(deltaMs: Long) {
            val target = clock.nowMs + deltaMs
            while (true) {
                val next = entries.minByOrNull { it.runAtMs }
                if (next == null || next.runAtMs > target) break
                clock.nowMs = next.runAtMs.coerceAtLeast(clock.nowMs)
                entries.remove(next)
                next.runnable.run()
            }
            clock.nowMs = target
        }

        val nextDelayMs: Long?
            get() = entries.minOfOrNull { (it.runAtMs - clock.nowMs).coerceAtLeast(0L) }
    }

    private class FakeSettings(
        override var fadePlay: Boolean = true,
        override var crossfadeDurationMs: Long = 6_000L,
        override var crossfadeKeepAlbumsGapless: Boolean = true,
        override var sleepTimerOption: SleepTimerOption? = null,
    ) : FadeSettings

    private class FakeFocusControl(var nextGrant: AudioFocusGrant = AudioFocusGrant.GRANTED) : AudioFocusControl {
        private var listener: ((AudioFocusEvent) -> Unit)? = null
        var requests = 0
        var abandons = 0
        var held = false
        var registered = false

        override fun setListener(listener: ((AudioFocusEvent) -> Unit)?) {
            this.listener = listener
        }

        override fun requestFocus(): AudioFocusGrant {
            if (held) return AudioFocusGrant.GRANTED
            requests++
            return when (nextGrant) {
                AudioFocusGrant.GRANTED -> {
                    held = true
                    registered = true
                    AudioFocusGrant.GRANTED
                }
                AudioFocusGrant.DELAYED -> {
                    held = false
                    registered = true
                    AudioFocusGrant.DELAYED
                }
                AudioFocusGrant.FAILED -> {
                    held = false
                    AudioFocusGrant.FAILED
                }
            }
        }

        override fun markLost() {
            held = false
        }

        override fun abandonFocus() {
            if (!held && !registered) return
            abandons++
            held = false
            registered = false
        }

        override fun release() {
            listener = null
            abandonFocus()
        }

        fun dispatch(event: AudioFocusEvent) {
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
            listener?.invoke(event)
        }
    }

    private data class FakeTrack(
        val id: String,
        val track: CrossfadeTrack,
    )

    private class FakeMainPlayer(
        val queue: MutableList<FakeTrack> = mutableListOf(
            FakeTrack("t1", CrossfadeTrack(durationMs = 100_000L, albumId = 1L, album = "A", trackNumber = 1)),
            FakeTrack("t2", CrossfadeTrack(durationMs = 100_000L, albumId = 2L, album = "B", trackNumber = 1)),
            FakeTrack("t3", CrossfadeTrack(durationMs = 100_000L, albumId = 3L, album = "C", trackNumber = 1)),
        ),
    ) : FadeMainPlayer {
        private val listeners = ArrayList<FadeMainPlayerListener>()

        override var playWhenReady: Boolean = true
        override var isPlaying: Boolean = true
        override var playbackState: Int = Player.STATE_READY
        override var playbackSuppressionReason: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE
        override var repeatMode: Int = Player.REPEAT_MODE_OFF
        override var currentPosition: Long = 20_000L
        override var currentMediaItemIndex: Int = 0
        override var volume: Float = 1f

        var bufferOnNext = false
        var playCalls = 0
        var volumeAtLastPlay = -1f
        var pauseCalls = 0
        var seekNextCalls = 0

        override fun currentMediaId(): String? = queue.getOrNull(currentMediaItemIndex)?.id
        override fun currentTrack(): CrossfadeTrack? = queue.getOrNull(currentMediaItemIndex)?.track
        override fun currentTailSource(): Any? = queue.getOrNull(currentMediaItemIndex)

        private fun nextIndexFrom(index: Int): Int? {
            if (queue.isEmpty()) return null
            return when (repeatMode) {
                Player.REPEAT_MODE_ONE -> index
                Player.REPEAT_MODE_ALL -> (index + 1) % queue.size
                else -> if (index + 1 < queue.size) index + 1 else null
            }
        }

        override fun nextTrack(): CrossfadeTrack? = nextIndexFrom(currentMediaItemIndex)?.let { queue[it].track }

        override fun nextHasSuccessor(): Boolean {
            val nextIdx = nextIndexFrom(currentMediaItemIndex) ?: return false
            return nextIndexFrom(nextIdx) != null
        }

        override fun play() {
            playCalls++
            volumeAtLastPlay = volume
            if (!playWhenReady) {
                playWhenReady = true
                isPlaying = playbackState == Player.STATE_READY
                listeners.toList().forEach {
                    it.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                }
                if (isPlaying) listeners.toList().forEach { it.onIsPlayingChanged(true) }
            }
        }

        override fun pause() {
            pauseCalls++
            if (playWhenReady) {
                playWhenReady = false
                val wasPlaying = isPlaying
                isPlaying = false
                listeners.toList().forEach {
                    it.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                }
                if (wasPlaying) listeners.toList().forEach { it.onIsPlayingChanged(false) }
            }
        }

        override fun seekToNextMediaItem() {
            seekNextCalls++
            val next = nextIndexFrom(currentMediaItemIndex) ?: return
            currentMediaItemIndex = next
            currentPosition = 0L
            if (bufferOnNext) {
                playbackState = Player.STATE_BUFFERING
                isPlaying = false
            }
            listeners.toList().forEach {
                it.onMediaItemTransition(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            }
            if (bufferOnNext) {
                listeners.toList().forEach { it.onIsPlayingChanged(false) }
            }
        }

        fun emitIsPlaying(playing: Boolean) {
            isPlaying = playing
            listeners.toList().forEach { it.onIsPlayingChanged(playing) }
        }

        fun emitExternalTrackChange(
            newIndex: Int,
            reason: Int = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
        ) {
            currentMediaItemIndex = newIndex
            currentPosition = 0L
            listeners.toList().forEach { it.onMediaItemTransition(reason) }
        }

        fun emitPlaybackState(state: Int) {
            playbackState = state
            if (state == Player.STATE_ENDED || state == Player.STATE_IDLE) {
                isPlaying = false
            }
            listeners.toList().forEach { it.onPlaybackStateChanged(state) }
        }

        override fun addListener(listener: FadeMainPlayerListener) {
            listeners += listener
        }

        override fun removeListener(listener: FadeMainPlayerListener) {
            listeners -= listener
        }
    }

    private class FakeTailPlayer : FadeTailPlayer {
        private val listeners = ArrayList<FadeTailPlayerListener>()

        override var playbackState: Int = Player.STATE_IDLE
        override var currentPosition: Long = 0L
        override var isCurrentMediaItemSeekable: Boolean = true
        override var volume: Float = 0f
        override var playWhenReady: Boolean = false

        var prepareCalls = 0
        var seekCalls = 0
        var lastSeekPos: Long? = null
        var playCalls = 0
        var stopCalls = 0
        var releaseCalls = 0

        /** Override to simulate an unseekable source landing at the wrong position. */
        var simulatedLandingPosition: Long? = null

        fun emitPlaybackState(state: Int) {
            playbackState = state
            listeners.toList().forEach { it.onPlaybackStateChanged(state) }
        }

        fun emitError(error: Throwable = RuntimeException("decoder failed")) {
            playbackState = Player.STATE_IDLE
            listeners.toList().forEach { it.onPlayerError(error) }
        }

        override fun prepare(source: Any, startPositionMs: Long) {
            prepareCalls++
            currentPosition = simulatedLandingPosition ?: startPositionMs
            playbackState = Player.STATE_READY
        }

        override fun seekTo(positionMs: Long) {
            seekCalls++
            lastSeekPos = positionMs
            if (isCurrentMediaItemSeekable) currentPosition = positionMs
        }

        override fun play() {
            playCalls++
            playWhenReady = true
        }

        override fun stopAndClear() {
            stopCalls++
            playWhenReady = false
            playbackState = Player.STATE_IDLE
        }

        override fun release() {
            releaseCalls++
            playWhenReady = false
            playbackState = Player.STATE_IDLE
        }

        override fun addListener(listener: FadeTailPlayerListener) {
            listeners += listener
        }

        override fun removeListener(listener: FadeTailPlayerListener) {
            listeners -= listener
        }
    }

    private class FakeNoisyMonitor : AudioBecomingNoisyMonitor {
        private var listener: (() -> Unit)? = null
        var isMonitoring = false
        var released = false

        override fun setListener(listener: (() -> Unit)?) {
            this.listener = listener
        }

        override fun setEnabled(enabled: Boolean) {
            isMonitoring = enabled
        }

        override fun release() {
            released = true
            isMonitoring = false
            listener = null
        }

        fun fireNoisy() {
            if (isMonitoring) listener?.invoke()
        }
    }

    private data class Harness(
        val clock: FakeClock,
        val scheduler: FakeScheduler,
        val settings: FakeSettings,
        val main: FakeMainPlayer,
        val focus: FakeFocusControl,
        val noisy: FakeNoisyMonitor,
        val tails: MutableList<FakeTailPlayer>,
        val sessionEvents: MutableList<Pair<Boolean, Boolean>>,
        val forcedIsPlayingEvents: MutableList<Boolean>,
        val engine: PlaybackFadeEngine,
    )

    private fun createHarness(
        settings: FakeSettings = FakeSettings(),
        main: FakeMainPlayer = FakeMainPlayer(),
        focus: FakeFocusControl = FakeFocusControl(),
        tailSetup: (FakeTailPlayer) -> Unit = {},
    ): Harness {
        val clock = FakeClock()
        val scheduler = FakeScheduler(clock)
        val noisy = FakeNoisyMonitor()
        val tails = mutableListOf<FakeTailPlayer>()
        val sessionEvents = mutableListOf<Pair<Boolean, Boolean>>()
        val forcedIsPlayingEvents = mutableListOf<Boolean>()
        lateinit var engine: PlaybackFadeEngine
        engine = PlaybackFadeEngine(
            player = main,
            createTailPlayer = { FakeTailPlayer().also { tailSetup(it); tails += it } },
            scheduler = scheduler,
            clock = { clock.nowMs },
            settings = settings,
            focusControl = focus,
            noisyMonitor = noisy,
            onSessionPlayStateChanged = { _, forceIsPlaying ->
                sessionEvents += (engine.playWhenReadyForSession to engine.isPlayingForSession)
                if (forceIsPlaying) forcedIsPlayingEvents += engine.isPlayingForSession
            },
        )
        scheduler.runDue()
        return Harness(
            clock, scheduler, settings, main, focus, noisy, tails,
            sessionEvents, forcedIsPlayingEvents, engine,
        )
    }

    // 1. Far-tick preemption (skip/pause/play must not wait behind 1s crossfade tick)

    @Test
    fun skipPreemptsQueuedFarCrossfadeTickAndFadesSmoothly() {
        val h = createHarness()
        // In the middle of a track with crossfade enabled, a 1s far tick is queued.
        assertEquals(PlaybackFadeEngine.SCHEDULE_FAR_TICK_MS, h.scheduler.nextDelayMs)

        h.clock.advance(100L)
        var skippedAt: Long? = null
        h.engine.transition { skippedAt = h.clock.nowMs }

        // Immediate tick must preempt the remaining 900ms far tick.
        assertEquals(0L, h.scheduler.nextDelayMs)
        h.scheduler.runDue()
        assertEquals(PlaybackFadeEngine.RAMP_TICK_MS, h.scheduler.nextDelayMs)

        // Halfway through the 120ms dip, volume is near 0.5 and skip hasn't run yet.
        h.scheduler.advanceAndRun(60L)
        assertEquals(null, skippedAt)
        assertTrue("Expected volume dipped mid-transition, got ${h.main.volume}", h.main.volume in 0.35f..0.65f)

        // At the next 16ms tick after 120ms, skip runs right at the bottom of the dip, then fades back up.
        h.scheduler.advanceAndRun(70L)
        assertNotNull(skippedAt)
        assertTrue("Expected skip right after 120ms dip, got $skippedAt", skippedAt!! in 10_220L..10_236L)
        h.scheduler.advanceAndRun(270L)
        assertEquals(1f, h.main.volume, eps)
    }

    @Test
    fun pausePreemptsQueuedFarCrossfadeTickAndFadesOut() {
        val h = createHarness()
        assertEquals(PlaybackFadeEngine.SCHEDULE_FAR_TICK_MS, h.scheduler.nextDelayMs)

        h.clock.advance(200L)
        h.engine.pause()
        assertEquals(0L, h.scheduler.nextDelayMs)

        h.scheduler.advanceAndRun(100L)
        assertEquals(0, h.main.pauseCalls)
        assertTrue("Expected half-faded volume, got ${h.main.volume}", h.main.volume in 0.4f..0.6f)

        h.scheduler.advanceAndRun(116L)
        assertEquals(1, h.main.pauseCalls)
        assertFalse(h.main.playWhenReady)
    }

    // 2. Session playWhenReady & isPlaying during fade-out

    @Test
    fun sessionPlayStateFlipsImmediatelyOnFadePauseAndIgnoresUnderrun() {
        val h = createHarness()
        h.engine.pause(durationMs = 5_000L)

        assertFalse(h.engine.playWhenReadyForSession)
        assertFalse(h.engine.isPlayingForSession)
        assertEquals(listOf(false to false), h.sessionEvents)
        // Underlying ExoPlayer is still playing while fading out.
        assertTrue(h.main.playWhenReady)

        // An underrun and recovery during the 5s fade must not flip session state back to true.
        h.main.emitIsPlaying(false)
        h.main.emitIsPlaying(true)
        assertFalse(h.engine.isPlayingForSession)
        assertFalse(h.engine.playWhenReadyForSession)

        // Pressing play mid-fade cancels the pause and flips session state back immediately.
        h.scheduler.advanceAndRun(1_000L)
        h.engine.play()
        assertTrue(h.engine.playWhenReadyForSession)
        assertTrue(h.engine.isPlayingForSession)
        assertEquals(0, h.main.pauseCalls)

        h.scheduler.advanceAndRun(5_000L)
        assertEquals(0, h.main.pauseCalls)
        assertEquals(1f, h.main.volume, eps)
    }

    // 3. Missing albumId == 0L still crossfades different albums

    @Test
    fun tracksWithZeroAlbumIdAndDifferentAlbumsCrossfade() {
        val main = FakeMainPlayer(
            queue = mutableListOf(
                FakeTrack("a", CrossfadeTrack(100_000L, albumId = 0L, album = "Alpha", trackNumber = 1)),
                FakeTrack("b", CrossfadeTrack(100_000L, albumId = 0L, album = "Beta", trackNumber = 2)),
            )
        )
        val h = createHarness(main = main)
        main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails.size)
        assertEquals(1, h.tails[0].prepareCalls)

        main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, main.seekNextCalls)
        assertEquals(1, h.tails[0].playCalls)
    }

    // 4. Unified audio focus ducking and transient loss

    @Test
    fun transientDuckScalesBothMainAndTailDuringCrossfade() {
        val h = createHarness()
        // Prepare and start a 6s crossfade at 94_000ms.
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)

        // Halfway through the crossfade, equal-power gain for both is ~0.707.
        h.scheduler.advanceAndRun(3_000L)
        val preDuckMain = h.main.volume
        val preDuckTail = h.tails[0].volume
        assertTrue(preDuckMain > 0.65f)
        assertTrue(preDuckTail > 0.65f)

        // Transient may-duck scales both tracks by DUCK_VOLUME_MULTIPLIER (0.2).
        h.focus.dispatch(AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(preDuckMain * PlaybackFadeEngine.DUCK_VOLUME_MULTIPLIER, h.main.volume, 0.02f)
        assertEquals(preDuckTail * PlaybackFadeEngine.DUCK_VOLUME_MULTIPLIER, h.tails[0].volume, 0.02f)

        // Focus regain restores both volumes.
        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertEquals(preDuckMain, h.main.volume, 0.02f)
        assertEquals(preDuckTail, h.tails[0].volume, 0.02f)
    }

    @Test
    fun transientFocusLossKeepsSessionForegroundStateAndResumesOnGain() {
        val h = createHarness()
        h.engine.play()
        assertTrue(h.focus.held)
        assertTrue(h.focus.registered)

        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, h.tails[0].playCalls)

        h.focus.dispatch(AudioFocusEvent.LOSS_TRANSIENT)
        assertFalse(h.main.playWhenReady)
        assertEquals(1, h.tails[0].stopCalls)
        // Session stays playWhenReady=true with transient suppression so foreground service stays alive.
        assertTrue(h.engine.playWhenReadyForSession)
        assertFalse(h.engine.isPlayingForSession)
        assertEquals(
            Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
            h.engine.playbackSuppressionReasonForSession,
        )
        // Focus is no longer held, but remains registered so GAIN will arrive.
        assertFalse(h.focus.held)
        assertTrue(h.focus.registered)

        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertTrue(h.main.playWhenReady)
        assertTrue(h.engine.playWhenReadyForSession)
        assertTrue(h.engine.isPlayingForSession)
        assertEquals(
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            h.engine.playbackSuppressionReasonForSession,
        )
    }

    @Test
    fun playDuringTransientFocusLossAsksSystemAgainAndDoesNotPlayOverCall() {
        val h = createHarness()
        h.engine.play()
        val initialRequests = h.focus.requests

        h.focus.dispatch(AudioFocusEvent.LOSS_TRANSIENT)
        assertFalse(h.main.playWhenReady)

        // System refuses focus during an active call.
        h.focus.nextGrant = AudioFocusGrant.FAILED
        h.engine.play()
        assertEquals(initialRequests + 1, h.focus.requests)
        assertFalse(h.main.playWhenReady)
        assertFalse(h.engine.playWhenReadyForSession)
        assertEquals(
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            h.engine.playbackSuppressionReasonForSession,
        )
        assertFalse(h.focus.registered)
    }

    @Test
    fun delayedFocusGrantWaitsForGainAndAbandonsIfPaused() {
        val main = FakeMainPlayer().apply {
            playWhenReady = false
            isPlaying = false
        }
        val focus = FakeFocusControl(nextGrant = AudioFocusGrant.DELAYED)
        val h = createHarness(main = main, focus = focus)

        h.engine.play()
        assertFalse(h.main.playWhenReady)
        assertTrue(h.engine.playWhenReadyForSession)
        assertFalse(h.engine.isPlayingForSession)
        assertEquals(
            Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
            h.engine.playbackSuppressionReasonForSession,
        )
        assertTrue(h.focus.registered)

        // Pausing before GAIN must abandon the delayed focus request.
        h.engine.pause()
        assertFalse(h.focus.registered)
        assertFalse(h.engine.playWhenReadyForSession)
        assertEquals(
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            h.engine.playbackSuppressionReasonForSession,
        )

        // Even if a late GAIN arrives, playback must not resume and focus is released.
        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertFalse(h.main.playWhenReady)
        assertFalse(h.focus.held)

        // Starting again with DELAYED and receiving GAIN starts playback.
        h.engine.play()
        assertFalse(h.main.playWhenReady)
        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertTrue(h.main.playWhenReady)
        assertEquals(
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            h.engine.playbackSuppressionReasonForSession,
        )
    }

    @Test
    fun manualPauseDuringTransientFocusLossAbandonsFocusAndDoesNotAutoResume() {
        val h = createHarness()
        h.engine.play()
        h.focus.dispatch(AudioFocusEvent.LOSS_TRANSIENT)
        assertFalse(h.main.playWhenReady)
        assertTrue(h.focus.registered)

        h.engine.pause()
        assertFalse(h.focus.registered)
        assertFalse(h.engine.playWhenReadyForSession)

        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertFalse(h.main.playWhenReady)
        assertFalse(h.focus.held)
    }

    @Test
    fun playbackReacquiresFocusAfterStateEndedWhenSeekingBack() {
        val h = createHarness()
        h.engine.play()
        assertTrue(h.focus.held)
        val requestsAfterPlay = h.focus.requests

        // Queue reaches STATE_ENDED -> focus is released while playWhenReady stays true.
        h.main.emitPlaybackState(Player.STATE_ENDED)
        assertFalse(h.focus.held)
        assertTrue(h.main.playWhenReady)

        // User seeks back without calling play(): transitioning to STATE_READY re-requests focus.
        h.main.emitPlaybackState(Player.STATE_READY)
        assertEquals(requestsAfterPlay + 1, h.focus.requests)
        assertTrue(h.focus.held)
        assertTrue(h.main.playWhenReady)

        // If focus is denied on re-acquisition, playback pauses.
        h.main.emitPlaybackState(Player.STATE_ENDED)
        h.focus.nextGrant = AudioFocusGrant.FAILED
        h.main.emitPlaybackState(Player.STATE_BUFFERING)
        assertFalse(h.main.playWhenReady)
        assertFalse(h.engine.playWhenReadyForSession)
    }

    // 5. End-of-queue sleep timer skips crossfade into the last track

    @Test
    fun endOfQueueSleepTimerCrossfadesEarlierTracksButSkipsIntoLastTrack() {
        val settings = FakeSettings(sleepTimerOption = SleepTimerOption.EndOfQueue)
        val h = createHarness(settings = settings)

        // Track 0 -> Track 1 (Track 1 still has Track 2 after it): crossfade runs.
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails.size)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, h.main.currentMediaItemIndex)
        h.scheduler.advanceAndRun(6_100L) // let tail finish

        // Track 1 -> Track 2 (Track 2 has no successor): skip crossfade so EndOfQueue fires on real end.
        val prevPrepareCalls = h.tails[0].prepareCalls
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(100L)
        assertEquals(prevPrepareCalls, h.tails[0].prepareCalls)
        assertEquals(1, h.main.currentMediaItemIndex)
    }

    // 6. Unseekable / off-target tail skips crossfade without looping

    @Test
    fun unseekableTailSkipsCrossfadeAndDoesNotRetryLoop() {
        val h = createHarness { tail ->
            tail.isCurrentMediaItemSeekable = false
            tail.simulatedLandingPosition = 0L
        }
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails[0].prepareCalls)

        // Next tick sees tail is not seekable, releases it, and marks track unseekable.
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(0, h.main.seekNextCalls)
        assertEquals(0, h.tails[0].playCalls)
        assertEquals(1, h.tails[0].stopCalls)

        // Subsequent ticks on the same track must not re-prepare the tail.
        h.main.currentPosition = 94_100L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails[0].prepareCalls)
    }

    @Test
    fun inaccurateVbrTailSeekSkipsCrossfade() {
        val h = createHarness { tail ->
            tail.isCurrentMediaItemSeekable = true
            // Landed 2 seconds away from requested 94_000ms.
            tail.simulatedLandingPosition = 92_000L
        }
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(1_000L)

        assertEquals(0, h.main.seekNextCalls)
        assertEquals(0, h.tails[0].playCalls)
        assertEquals(1, h.tails[0].stopCalls)
    }

    // 7. Resync threshold & duration drift tolerance

    @Test
    fun largeStartDriftSkipsCrossfadeInsteadOfRebufferingTail() {
        val h = createHarness()
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(94_000L, h.tails[0].currentPosition)

        // Small jitter (45ms <= 250ms): crossfade starts cleanly without re-seeking the tail.
        h.main.currentPosition = 94_045L
        h.scheduler.advanceAndRun(40L)
        assertEquals(0, h.tails[0].seekCalls)
        assertEquals(1, h.main.seekNextCalls)

        // Finish first crossfade, then simulate a 300ms stall (> 250ms): skips crossfade cleanly.
        h.scheduler.advanceAndRun(6_100L)
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_300L
        h.scheduler.advanceAndRun(40L)
        assertEquals(0, h.tails[0].seekCalls)
        assertEquals(1, h.main.seekNextCalls)
    }

    @Test
    fun crossfadeHoldsTailUntilBufferingIncomingTrackStartsPlaying() {
        val main = FakeMainPlayer().apply { bufferOnNext = true }
        val h = createHarness(main = main)
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)

        // Main is buffering the next track: tail stays at 1.0, main at 0.0, and session stays playing.
        assertEquals(1, h.tails[0].playCalls)
        assertEquals(1f, h.tails[0].volume, eps)
        assertEquals(0f, h.main.volume, eps)
        assertTrue(h.engine.isPlayingForSession)

        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1f, h.tails[0].volume, eps)
        assertEquals(0f, h.main.volume, eps)
        assertTrue(h.engine.isPlayingForSession)

        // Incoming track starts playing after 1s of buffering: equal-power ramps run over remaining 5s.
        h.main.playbackState = Player.STATE_READY
        h.main.emitIsPlaying(true)
        h.scheduler.advanceAndRun(2_500L)
        assertEquals(0.707f, h.main.volume, 0.03f)
        assertEquals(0.707f, h.tails[0].volume, 0.03f)

        h.scheduler.advanceAndRun(2_600L)
        assertEquals(1f, h.main.volume, eps)
        assertEquals(1, h.tails[0].stopCalls)
    }

    @Test
    fun pauseAndSkipDuringCrossfadeBufferingHoldFadeOutTailSmoothly() {
        val main = FakeMainPlayer().apply { bufferOnNext = true }
        val h = createHarness(main = main)
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertTrue(h.engine.isPlayingForSession)

        // Skip during buffering hold dips the audible tail over 120ms before running.
        var skipped = false
        h.engine.transition { skipped = true }
        h.scheduler.advanceAndRun(60L)
        assertFalse(skipped)
        assertTrue("Expected tail volume dipped, got ${h.tails[0].volume}", h.tails[0].volume in 0.35f..0.65f)
        h.scheduler.advanceAndRun(80L)
        assertTrue(skipped)

        // Start a second buffering hold and verify pause() fades out the tail instead of hard-cutting.
        h.main.playbackState = Player.STATE_READY
        h.main.emitIsPlaying(true)
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1f, h.tails[0].volume, eps)

        h.engine.pause()
        h.scheduler.advanceAndRun(100L)
        assertEquals(0, h.main.pauseCalls)
        assertTrue("Expected tail half-faded on pause, got ${h.tails[0].volume}", h.tails[0].volume in 0.4f..0.6f)
        h.scheduler.advanceAndRun(120L)
        assertEquals(1, h.main.pauseCalls)
    }

    @Test
    fun tailEndingWhileIncomingTrackStillBuffersRestoresIncomingVolume() {
        val main = FakeMainPlayer().apply { bufferOnNext = true }
        val h = createHarness(main = main)
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(0f, h.main.volume, eps)
        assertTrue(h.engine.isPlayingForSession)

        // Tail finishes before incoming track ever becomes ready: volume restores and session reflects buffering.
        h.tails[0].emitPlaybackState(Player.STATE_ENDED)
        assertEquals(1f, h.main.volume, eps)
        assertFalse(h.engine.isPlayingForSession)
        // stopAndClear() is deferred until next tick so tail isn't mutated inside its own callback.
        assertEquals(0, h.tails[0].stopCalls)
        h.scheduler.runDue()
        assertEquals(1, h.tails[0].stopCalls)
    }

    @Test
    fun tailEndedWithCrossfadeOffDefersStopAndReleaseUntilNextTick() {
        val h = createHarness()
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, h.tails[0].playCalls)

        // User turns crossfade off while a crossfade is active.
        h.settings.crossfadeDurationMs = 0L
        h.engine.onSettingsChanged()
        assertEquals(0, h.tails[0].releaseCalls)

        // Tail reaches STATE_ENDED: must not call stop/release synchronously inside its own listener.
        h.tails[0].emitPlaybackState(Player.STATE_ENDED)
        assertEquals(0, h.tails[0].stopCalls)
        assertEquals(0, h.tails[0].releaseCalls)

        // Next looper tick destroys the tail cleanly.
        h.scheduler.runDue()
        assertEquals(1, h.tails[0].releaseCalls)
    }

    @Test
    fun tailPrepareErrorSuppressesRetriesForSameTrack() {
        val h = createHarness()
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails[0].prepareCalls)

        // Tail fails to decode: defers cleanup and must not re-prepare the same track in a loop.
        h.tails[0].emitError()
        assertEquals(0, h.tails[0].stopCalls)
        h.scheduler.runDue()
        assertEquals(1, h.tails[0].stopCalls)

        h.main.currentPosition = 93_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails[0].prepareCalls)
    }

    @Test
    fun noisyAudioDuringTransientFocusLossOrDelayedWaitCancelsAutoResume() {
        val h = createHarness()
        h.engine.play()
        assertTrue(h.noisy.isMonitoring)

        // Call arrives -> transient focus loss; noisy monitor stays enabled.
        h.focus.dispatch(AudioFocusEvent.LOSS_TRANSIENT)
        assertTrue(h.noisy.isMonitoring)
        assertTrue(h.engine.playWhenReadyForSession)

        // Headphones unplug during the call -> cancels resume and abandons focus.
        h.noisy.fireNoisy()
        assertFalse(h.noisy.isMonitoring)
        assertFalse(h.engine.playWhenReadyForSession)
        assertFalse(h.focus.registered)

        // Call ends -> must not start playing on speaker.
        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertFalse(h.main.playWhenReady)

        // Same when waiting for a DELAYED focus grant.
        h.focus.nextGrant = AudioFocusGrant.DELAYED
        h.engine.play()
        assertTrue(h.noisy.isMonitoring)
        assertTrue(h.focus.registered)
        h.noisy.fireNoisy()
        assertFalse(h.focus.registered)
        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertFalse(h.main.playWhenReady)
    }

    @Test
    fun stopAndStateIdleDuringTransientFocusLossCancelResumeAndAbandonFocus() {
        val h = createHarness()
        h.engine.play()
        h.focus.dispatch(AudioFocusEvent.LOSS_TRANSIENT)
        assertTrue(h.engine.playWhenReadyForSession)
        assertTrue(h.focus.registered)

        // Controller sends stop() while suppressed during a call.
        h.engine.onStopOrClear()
        assertFalse(h.engine.playWhenReadyForSession)
        assertEquals(
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            h.engine.playbackSuppressionReasonForSession,
        )
        assertFalse(h.focus.registered)

        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertFalse(h.main.playWhenReady)

        // Same if player reaches STATE_IDLE directly while suppressed.
        h.focus.nextGrant = AudioFocusGrant.GRANTED
        h.engine.play()
        h.focus.dispatch(AudioFocusEvent.LOSS_TRANSIENT)
        h.main.emitPlaybackState(Player.STATE_IDLE)
        assertFalse(h.engine.playWhenReadyForSession)
        assertFalse(h.focus.registered)
        h.focus.dispatch(AudioFocusEvent.GAIN)
        assertFalse(h.main.playWhenReady)
    }

    @Test
    fun transitionNextDoesNotDoubleSkipOnNaturalTrackBoundaryAndAppliesZeroVolumeFirst() {
        val h = createHarness()
        var volumeAtAction = -1f
        h.engine.transition(skipIfAutoAdvanced = true) {
            volumeAtAction = h.main.volume
            h.main.seekToNextMediaItem()
        }
        // Track A naturally finishes during the 120ms dip -> player is now on index 1.
        h.scheduler.advanceAndRun(60L)
        h.main.emitExternalTrackChange(1)
        h.scheduler.advanceAndRun(80L)
        // The queued relative Next was satisfied by the natural advance: stays on index 1.
        assertEquals(1, h.main.currentMediaItemIndex)
        assertEquals(0, h.main.seekNextCalls)

        // Normal skip mid-track applies volume=0f BEFORE running the seek action.
        h.scheduler.advanceAndRun(300L)
        h.engine.transition(skipIfAutoAdvanced = true) {
            volumeAtAction = h.main.volume
            h.main.seekToNextMediaItem()
        }
        h.scheduler.advanceAndRun(140L)
        assertEquals(0f, volumeAtAction, eps)
        assertEquals(2, h.main.currentMediaItemIndex)
    }

    @Test
    fun repeatTransitionDoesNotSwallowQueuedNextAndEarlyFlushMutesFirst() {
        val h = createHarness()
        h.engine.transition(skipIfAutoAdvanced = true) {
            h.main.seekToNextMediaItem()
        }
        // Repeat-one loop during the 120ms dip must NOT consume a user Next press.
        h.scheduler.advanceAndRun(60L)
        h.main.emitExternalTrackChange(0, reason = Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        h.scheduler.advanceAndRun(80L)
        assertEquals(1, h.main.currentMediaItemIndex)
        assertEquals(1, h.main.seekNextCalls)

        // Early flush mid-dip must mute volume to 0f before executing queued seek.
        h.scheduler.advanceAndRun(300L)
        var volumeAtFlush = -1f
        h.engine.transition { volumeAtFlush = h.main.volume }
        h.scheduler.advanceAndRun(50L)
        assertTrue(h.main.volume > 0.3f)
        h.engine.runPendingTransitions()
        assertEquals(0f, volumeAtFlush, eps)
    }

    @Test
    fun noisyAudioDuringLongPauseFadeHardPausesImmediately() {
        val h = createHarness()
        h.engine.play()
        // Sleep-timer 5s fade-out starts: noisy monitor must stay registered until playWhenReady is false.
        h.engine.pause(durationMs = 5_000L)
        assertTrue(h.main.playWhenReady)
        assertTrue(h.noisy.isMonitoring)

        h.scheduler.advanceAndRun(1_000L)
        assertEquals(0, h.main.pauseCalls)
        h.noisy.fireNoisy()
        assertEquals(1, h.main.pauseCalls)
        assertFalse(h.main.playWhenReady)
        assertFalse(h.noisy.isMonitoring)
    }

    @Test
    fun earlyTailLandingWithinToleranceCombinedWithNormalMainLatenessStillCrossfades() {
        val h = createHarness { tail ->
            // Tail landed 200ms early (within 250ms TAIL_POSITION_TOLERANCE_MS).
            tail.simulatedLandingPosition = 93_800L
        }
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        // Main wakes 60ms past 94_000ms (total gap to tail is 260ms, but main lateness is only 60ms).
        h.main.currentPosition = 94_060L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, h.main.seekNextCalls)
        assertEquals(1, h.tails[0].playCalls)
    }

    @Test
    fun tailErrorDuringActiveCrossfadeDoesNotBlacklistIncomingTrackAndStillClearsIdleTail() {
        val h = createHarness()
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, h.main.currentMediaItemIndex)
        assertEquals(1, h.tails[0].playCalls)

        // Tail hits decode error mid-crossfade (ExoPlayer moves tail to STATE_IDLE).
        h.tails[0].emitError()
        assertEquals(1f, h.main.volume, eps)
        h.scheduler.runDue()
        // Even though tail moved to STATE_IDLE on error, deferred cleanup still calls stopAndClear().
        assertEquals(1, h.tails[0].stopCalls)

        // Incoming track (index 1) was NOT blacklisted and still crossfades into index 2.
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(2, h.tails[0].prepareCalls)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(2, h.main.currentMediaItemIndex)
    }

    @Test
    fun stopDuringNormalPlaybackKeepsTargetPlayingAlignedWithPlayerAndReacquiresFocusOnPrepare() {
        val h = createHarness()
        h.engine.play()
        assertTrue(h.focus.held)
        val requestsAfterPlay = h.focus.requests

        // Normal stop() (not suppressed): releases focus while idle, targetPlaying stays aligned with playWhenReady.
        h.main.emitPlaybackState(Player.STATE_IDLE)
        h.engine.onStopOrClear()
        assertFalse(h.focus.held)
        assertFalse(h.noisy.isMonitoring)
        assertTrue(h.engine.targetPlaying)

        // Later setMediaItems + prepare() without play() re-acquires audio focus cleanly.
        h.main.emitPlaybackState(Player.STATE_BUFFERING)
        assertEquals(requestsAfterPlay + 1, h.focus.requests)
        assertTrue(h.focus.held)
        assertTrue(h.noisy.isMonitoring)
    }

    @Test
    fun stopOrClearMidPauseFadeCancelsRampAndDoesNotResumeOnPrepare() {
        val h = createHarness()
        h.engine.play()
        val requestsAfterPlay = h.focus.requests

        // Start a 5s sleep-timer fade-out: targetPlaying is false while raw playWhenReady is still true.
        h.engine.pause(durationMs = 5_000L)
        assertFalse(h.engine.playWhenReadyForSession)
        assertTrue(h.main.playWhenReady)

        // User clears queue or stops mid-fade.
        h.scheduler.advanceAndRun(1_000L)
        h.main.emitPlaybackState(Player.STATE_IDLE)
        h.engine.onStopOrClear()

        assertFalse(h.engine.playWhenReadyForSession)
        assertFalse(h.main.playWhenReady)
        assertFalse(h.focus.held)
        assertFalse(h.noisy.isMonitoring)

        // A later prepare() without play() must not request focus or start playback.
        h.main.emitPlaybackState(Player.STATE_BUFFERING)
        assertEquals(requestsAfterPlay, h.focus.requests)
        assertFalse(h.main.playWhenReady)
        assertFalse(h.engine.playWhenReadyForSession)
    }

    @Test
    fun deniedOrDelayedPlayForcesIsPlayingFalseCallbackForOptimisticUiButtons() {
        val main = FakeMainPlayer().apply {
            playWhenReady = false
            isPlaying = false
        }
        val focus = FakeFocusControl(nextGrant = AudioFocusGrant.FAILED)
        val h = createHarness(main = main, focus = focus)

        h.engine.play()
        assertEquals(listOf(false), h.forcedIsPlayingEvents)

        focus.nextGrant = AudioFocusGrant.DELAYED
        h.engine.play()
        assertEquals(listOf(false, false), h.forcedIsPlayingEvents)
    }

    @Test
    fun minorDurationRefinementDoesNotReloadPreparedTail() {
        val h = createHarness()
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails[0].prepareCalls)

        // Simulate ExoPlayer refining VBR duration by +100ms (within 150ms tolerance).
        h.main.queue[0] = FakeTrack("t1", h.main.queue[0].track.copy(durationMs = 100_100L))
        h.main.currentPosition = 93_000L
        h.scheduler.advanceAndRun(40L)

        assertEquals(1, h.tails[0].prepareCalls)
        assertEquals(0, h.tails[0].stopCalls)
    }

    // 8. Disabling crossfade destroys the tail player

    @Test
    fun turningCrossfadeOffReleasesTailPlayer() {
        val h = createHarness()
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails.size)
        assertEquals(0, h.tails[0].releaseCalls)

        h.settings.crossfadeDurationMs = 0L
        h.engine.onSettingsChanged()
        assertEquals(1, h.tails[0].releaseCalls)
    }

    // 9. Lifecycle, ordering, repeat modes

    @Test
    fun pendingTransitionFlushesBeforeQueueEditAndRestoresVolume() {
        val h = createHarness()
        val log = mutableListOf<String>()
        h.engine.transition { log += "seek" }
        h.scheduler.advanceAndRun(50L)
        assertTrue(log.isEmpty())

        // Queue edit flushes pending transitions before running.
        h.engine.runPendingTransitions()
        log += "setMediaItems"
        assertEquals(listOf("seek", "setMediaItems"), log)

        h.scheduler.advanceAndRun(300L)
        assertEquals(1f, h.main.volume, eps)
    }

    @Test
    fun externalTrackChangeAndStateEndedCleanUpActiveCrossfade() {
        val h = createHarness()
        h.main.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        h.main.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, h.tails[0].playCalls)

        // Queue replaced mid-crossfade.
        h.main.emitExternalTrackChange(2)
        assertEquals(1, h.tails[0].stopCalls)
        assertEquals(1f, h.main.volume, eps)

        // Pending transition flushes on STATE_ENDED.
        var flushed = false
        h.engine.transition { flushed = true }
        h.main.emitPlaybackState(Player.STATE_ENDED)
        assertTrue(flushed)
    }

    @Test
    fun repeatOneSkipsCrossfadeAndRepeatAllWrapsSingleTrack() {
        val single = FakeMainPlayer(
            queue = mutableListOf(
                FakeTrack("only", CrossfadeTrack(100_000L, albumId = 1L, album = "Solo", trackNumber = 1)),
            )
        )
        single.repeatMode = Player.REPEAT_MODE_ONE
        val h = createHarness(main = single)

        single.currentPosition = 92_000L
        h.scheduler.advanceAndRun(1_000L)
        assertTrue(h.tails.isEmpty())

        // Switch to REPEAT_MODE_ALL: same track (number 1 -> number 1) is NOT a later track, so it crossfades.
        single.repeatMode = Player.REPEAT_MODE_ALL
        h.scheduler.advanceAndRun(1_000L)
        assertEquals(1, h.tails.size)
        single.currentPosition = 94_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, single.seekNextCalls)
    }

    @Test
    fun chainedTransitionsWithinDipResolveSequentiallyAndOnlyFirstSeesBoundary() {
        val h = createHarness()
        val seenBoundaries = mutableListOf<DipBoundary>()
        val isFirstFlags = mutableListOf<Boolean>()

        // Queue two commands within the same 120ms dip while a natural track end happens.
        isFirstFlags += !h.engine.hasPendingTransitions
        h.engine.transition { boundary -> seenBoundaries += boundary }
        isFirstFlags += !h.engine.hasPendingTransitions
        h.engine.transition { boundary -> seenBoundaries += boundary }

        assertEquals(listOf(true, false), isFirstFlags)

        h.scheduler.advanceAndRun(50L)
        h.main.emitExternalTrackChange(1) // MEDIA_ITEM_TRANSITION_REASON_AUTO
        h.scheduler.advanceAndRun(100L)

        // Only the first queued command sees DipBoundary.AUTO; chained commands see NONE.
        assertEquals(listOf(DipBoundary.AUTO, DipBoundary.NONE), seenBoundaries)

        // Repeat-one loop during the dip delivers DipBoundary.REPEAT to the first action only.
        h.scheduler.advanceAndRun(300L)
        seenBoundaries.clear()
        h.engine.transition { boundary -> seenBoundaries += boundary }
        h.engine.transition { boundary -> seenBoundaries += boundary }
        h.scheduler.advanceAndRun(50L)
        h.main.emitExternalTrackChange(1, reason = Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        h.scheduler.advanceAndRun(100L)
        assertEquals(listOf(DipBoundary.REPEAT, DipBoundary.NONE), seenBoundaries)
    }

    @Test
    fun playAppliesZeroVolumeBeforeStartingPlayerWhenFadePlayEnabledWhilePaused() {
        val settings = FakeSettings(fadePlay = false)
        val main = FakeMainPlayer().apply {
            playWhenReady = false
            isPlaying = false
            volume = 1f
        }
        val h = createHarness(settings = settings, main = main)
        assertEquals(1f, main.volume, eps)

        // Enable FadePlay while paused and press Play: volume must hit 0f BEFORE player.play().
        settings.fadePlay = true
        h.engine.play()
        assertEquals(0f, main.volumeAtLastPlay, eps)

        // Ramps smoothly up to 1f over PLAY_FADE_MS.
        h.scheduler.advanceAndRun(PlaybackFadeEngine.PLAY_FADE_MS + 32L)
        assertEquals(1f, main.volume, eps)
    }

    @Test
    fun crossfadeWithShortRemainingTailAfterBufferingRampsTailDownInsteadOfHardCut() {
        val settings = FakeSettings(crossfadeDurationMs = 2_000L)
        val main = FakeMainPlayer().apply { bufferOnNext = true }
        val h = createHarness(settings = settings, main = main)

        main.currentPosition = 96_000L
        h.scheduler.advanceAndRun(1_000L)
        main.currentPosition = 98_000L
        h.scheduler.advanceAndRun(40L)
        assertEquals(1, h.tails[0].playCalls)
        assertEquals(1f, h.tails[0].volume, eps)

        // Next track finishes buffering after 1900ms -> 100ms (< TRANSITION_IN_MS) remains.
        h.scheduler.advanceAndRun(1_900L)
        main.playbackState = Player.STATE_READY
        main.emitIsPlaying(true)

        // Both crossfadeIn and tailFade share the 100ms equal-power ramp so power stays ~1.
        assertEquals(0, h.tails[0].stopCalls)
        h.scheduler.advanceAndRun(48L)
        val power = main.volume * main.volume + h.tails[0].volume * h.tails[0].volume
        assertEquals(1f, power, 0.05f)
        assertTrue("Expected tail mid-ramp, got ${h.tails[0].volume}", h.tails[0].volume in 0.1f..0.95f)

        // After 100ms, both ramps complete together and the tail stops cleanly.
        h.scheduler.advanceAndRun(70L)
        assertEquals(1, h.tails[0].stopCalls)
        assertEquals(1f, main.volume, eps)
    }
}
