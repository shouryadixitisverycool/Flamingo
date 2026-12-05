package yos.music.player.code

import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi

/**
 * Wraps a listener of the session player and drops timeline updates that only concern
 * upcoming queue items.
 *
 * ExoPlayer prepares upcoming items ahead of time, and each one it prepares sends a
 * TIMELINE_CHANGE_REASON_SOURCE_UPDATE with that item's real duration. MediaSession answers
 * every timeline change by sending the whole queue to the platform session (one parcel per
 * queue item), which on a long queue is the largest main-thread cost of a skip. Nothing reads
 * the durations of items that aren't playing: the platform queue has no durations, and the
 * app reads the playing item's duration from the controller's position info.
 *
 * An update is forwarded when the queue's items change, when the playing item's window
 * changes, or for any reason other than SOURCE_UPDATE. Updates for any other item, upcoming
 * or already played, are dropped. When a different item starts playing, its window is
 * forwarded first if it differs from what this listener last received.
 *
 * When an update is dropped, the matching onEvents call has EVENT_TIMELINE_CHANGED removed,
 * so the listener never sees a timeline change it didn't receive.
 *
 * With [dropVolumeChanges], volume changes from the underlying player are dropped along
 * with EVENT_VOLUME_CHANGED, because the playback service updates volume every frame during
 * fades. User-driven volume changes can still be forwarded via [notifyUserVolumeChanged].
 *
 * With [sessionPlayWhenReady] and [sessionIsPlaying], play/pause events reflect the logical
 * session state (which flips immediately on a fade-out pause instead of waiting for the fade
 * to finish), deduplicating duplicate or stale events from the underlying player.
 *
 * Every other callback is forwarded unchanged. They're listed explicitly because Kotlin's
 * `by` delegation doesn't forward Java default methods, and Player.Listener is all defaults.
 */
@OptIn(UnstableApi::class)
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
internal class UpcomingSourceUpdateFilter(
    private val player: Player,
    private val delegate: Player.Listener,
    private val dropVolumeChanges: Boolean = false,
    private val sessionPlayer: Player = player,
    private val sessionPlayWhenReady: (() -> Boolean)? = null,
    private val sessionIsPlaying: (() -> Boolean)? = null,
    private val sessionPlaybackSuppressionReason: (() -> Int)? = null,
) : Player.Listener {
    private var lastForwarded: Timeline = Timeline.EMPTY
    private var lastPlayWhenReady: Boolean = sessionPlayWhenReady?.invoke() ?: player.playWhenReady
    private var lastIsPlaying: Boolean = sessionIsPlaying?.invoke() ?: player.isPlaying
    private var lastPlaybackSuppressionReason: Int =
        sessionPlaybackSuppressionReason?.invoke() ?: player.playbackSuppressionReason
    // Per ExoPlayer event batch; onEvents ends a batch and resets all of them.
    private var droppedTimelineChange = false
    private var forwardedTimelineChange = false
    private var droppedPlayWhenReady = false
    private var forwardedPlayWhenReady = false
    private var droppedIsPlaying = false
    private var forwardedIsPlaying = false
    private var droppedSuppressionReason = false
    private var forwardedSuppressionReason = false
    private val window = Timeline.Window()
    private val lastWindow = Timeline.Window()

    /**
     * Pushes a logical play/pause or suppression-reason transition (such as
     * starting/cancelling a fade-out or entering transient focus loss) to the
     * wrapped listener right away, before the underlying player changes state.
     */
    fun syncSessionPlayState(reason: Int, forceIsPlaying: Boolean = false) {
        val flags = FlagSet.Builder()
        var changed = false
        val newPlayWhenReady = sessionPlayWhenReady?.invoke()
        if (newPlayWhenReady != null && newPlayWhenReady != lastPlayWhenReady) {
            lastPlayWhenReady = newPlayWhenReady
            delegate.onPlayWhenReadyChanged(newPlayWhenReady, reason)
            flags.add(Player.EVENT_PLAY_WHEN_READY_CHANGED)
            changed = true
        }
        val newSuppressionReason = sessionPlaybackSuppressionReason?.invoke()
        if (newSuppressionReason != null && newSuppressionReason != lastPlaybackSuppressionReason) {
            lastPlaybackSuppressionReason = newSuppressionReason
            delegate.onPlaybackSuppressionReasonChanged(newSuppressionReason)
            flags.add(Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED)
            changed = true
        }
        val newIsPlaying = sessionIsPlaying?.invoke()
        if (newIsPlaying != null && (forceIsPlaying || newIsPlaying != lastIsPlaying)) {
            lastIsPlaying = newIsPlaying
            delegate.onIsPlayingChanged(newIsPlaying)
            flags.add(Player.EVENT_IS_PLAYING_CHANGED)
            changed = true
        }
        if (changed) {
            delegate.onEvents(sessionPlayer, Player.Events(flags.build()))
        }
    }

    /** Forwards a controller-initiated volume change while per-frame fade updates stay dropped. */
    fun notifyUserVolumeChanged(volume: Float) {
        delegate.onVolumeChanged(volume)
        delegate.onEvents(
            sessionPlayer,
            Player.Events(FlagSet.Builder().add(Player.EVENT_VOLUME_CHANGED).build()),
        )
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE &&
            onlyUpcomingItemsChanged(lastForwarded, timeline, player.currentMediaItemIndex)
        ) {
            droppedTimelineChange = true
            return
        }
        lastForwarded = timeline
        forwardedTimelineChange = true
        delegate.onTimelineChanged(timeline, reason)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val timeline = player.currentTimeline
        val index = player.currentMediaItemIndex
        if (timeline !== lastForwarded && !sameWindow(lastForwarded, timeline, index)) {
            lastForwarded = timeline
            forwardedTimelineChange = true
            delegate.onTimelineChanged(timeline, Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE)
        }
        delegate.onMediaItemTransition(mediaItem, reason)
    }

    // ExoPlayer calls onEvents after the individual callbacks of the same batch. Any event
    // that was dropped and not otherwise forwarded in the batch is stripped from onEvents.
    override fun onEvents(player: Player, events: Player.Events) {
        val stripTimeline = droppedTimelineChange && !forwardedTimelineChange &&
            events.contains(Player.EVENT_TIMELINE_CHANGED)
        val stripVolume = dropVolumeChanges && events.contains(Player.EVENT_VOLUME_CHANGED)
        val stripPlayWhenReady = droppedPlayWhenReady && !forwardedPlayWhenReady &&
            events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
        val stripIsPlaying = droppedIsPlaying && !forwardedIsPlaying &&
            events.contains(Player.EVENT_IS_PLAYING_CHANGED)
        val stripSuppressionReason = droppedSuppressionReason && !forwardedSuppressionReason &&
            events.contains(Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED)
        droppedTimelineChange = false
        forwardedTimelineChange = false
        droppedPlayWhenReady = false
        forwardedPlayWhenReady = false
        droppedIsPlaying = false
        forwardedIsPlaying = false
        droppedSuppressionReason = false
        forwardedSuppressionReason = false
        if (stripTimeline || stripVolume || stripPlayWhenReady || stripIsPlaying || stripSuppressionReason) {
            val flags = FlagSet.Builder()
            for (i in 0 until events.size()) {
                val event = events.get(i)
                if (stripTimeline && event == Player.EVENT_TIMELINE_CHANGED) continue
                if (stripVolume && event == Player.EVENT_VOLUME_CHANGED) continue
                if (stripPlayWhenReady && event == Player.EVENT_PLAY_WHEN_READY_CHANGED) continue
                if (stripIsPlaying && event == Player.EVENT_IS_PLAYING_CHANGED) continue
                if (stripSuppressionReason && event == Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED) continue
                flags.add(event)
            }
            val remaining = flags.build()
            if (remaining.size() > 0) delegate.onEvents(player, Player.Events(remaining))
            return
        }
        delegate.onEvents(player, events)
    }
    override fun onTracksChanged(tracks: Tracks) = delegate.onTracksChanged(tracks)
    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) =
        delegate.onMediaMetadataChanged(mediaMetadata)
    override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) =
        delegate.onPlaylistMetadataChanged(mediaMetadata)
    override fun onIsLoadingChanged(isLoading: Boolean) = delegate.onIsLoadingChanged(isLoading)
    override fun onLoadingChanged(isLoading: Boolean) = delegate.onLoadingChanged(isLoading)
    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
        delegate.onAvailableCommandsChanged(availableCommands)
    override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) =
        delegate.onTrackSelectionParametersChanged(parameters)
    override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) =
        delegate.onPlayerStateChanged(sessionPlayWhenReady?.invoke() ?: playWhenReady, playbackState)
    override fun onPlaybackStateChanged(playbackState: Int) =
        delegate.onPlaybackStateChanged(playbackState)
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val effective = sessionPlayWhenReady?.invoke() ?: playWhenReady
        if (sessionPlayWhenReady != null && effective == lastPlayWhenReady) {
            droppedPlayWhenReady = true
            return
        }
        lastPlayWhenReady = effective
        forwardedPlayWhenReady = true
        delegate.onPlayWhenReadyChanged(effective, reason)
    }
    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        val effective = sessionPlaybackSuppressionReason?.invoke() ?: playbackSuppressionReason
        if (sessionPlaybackSuppressionReason != null && effective == lastPlaybackSuppressionReason) {
            droppedSuppressionReason = true
            return
        }
        lastPlaybackSuppressionReason = effective
        forwardedSuppressionReason = true
        delegate.onPlaybackSuppressionReasonChanged(effective)
    }
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val effective = sessionIsPlaying?.invoke() ?: isPlaying
        if (sessionIsPlaying != null && effective == lastIsPlaying) {
            droppedIsPlaying = true
            return
        }
        lastIsPlaying = effective
        forwardedIsPlaying = true
        delegate.onIsPlayingChanged(effective)
    }
    override fun onRepeatModeChanged(repeatMode: Int) = delegate.onRepeatModeChanged(repeatMode)
    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) =
        delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)
    override fun onPlayerError(error: PlaybackException) = delegate.onPlayerError(error)
    override fun onPlayerErrorChanged(error: PlaybackException?) = delegate.onPlayerErrorChanged(error)
    override fun onPositionDiscontinuity(reason: Int) = delegate.onPositionDiscontinuity(reason)
    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) = delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)
    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
        delegate.onPlaybackParametersChanged(playbackParameters)
    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) =
        delegate.onSeekBackIncrementChanged(seekBackIncrementMs)
    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) =
        delegate.onSeekForwardIncrementChanged(seekForwardIncrementMs)
    override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) =
        delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
    override fun onAudioSessionIdChanged(audioSessionId: Int) =
        delegate.onAudioSessionIdChanged(audioSessionId)
    override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) =
        delegate.onAudioAttributesChanged(audioAttributes)
    override fun onVolumeChanged(volume: Float) {
        if (!dropVolumeChanges) delegate.onVolumeChanged(volume)
    }
    override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) =
        delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)
    override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) = delegate.onDeviceInfoChanged(deviceInfo)
    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) =
        delegate.onDeviceVolumeChanged(volume, muted)
    override fun onVideoSizeChanged(videoSize: VideoSize) = delegate.onVideoSizeChanged(videoSize)
    override fun onSurfaceSizeChanged(width: Int, height: Int) =
        delegate.onSurfaceSizeChanged(width, height)
    override fun onRenderedFirstFrame() = delegate.onRenderedFirstFrame()
    override fun onCues(cues: List<Cue>) = delegate.onCues(cues)
    override fun onCues(cueGroup: CueGroup) = delegate.onCues(cueGroup)
    override fun onMetadata(metadata: Metadata) = delegate.onMetadata(metadata)

    private fun onlyUpcomingItemsChanged(old: Timeline, new: Timeline, currentIndex: Int): Boolean {
        if (old.isEmpty || old.windowCount != new.windowCount) return false
        for (i in 0 until new.windowCount) {
            if (old.getWindow(i, lastWindow).mediaItem != new.getWindow(i, window).mediaItem) {
                return false
            }
        }
        return sameWindow(old, new, currentIndex)
    }

    private fun sameWindow(old: Timeline, new: Timeline, index: Int): Boolean {
        if (index !in 0 until old.windowCount || index !in 0 until new.windowCount) return false
        return old.getWindow(index, lastWindow) == new.getWindow(index, window)
    }
}
