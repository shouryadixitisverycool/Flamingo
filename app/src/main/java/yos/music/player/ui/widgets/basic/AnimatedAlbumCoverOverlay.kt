package yos.music.player.ui.widgets.basic

import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch
import yos.music.player.code.AnimatedArtworkLibrary
import yos.music.player.code.AnimatedArtworkSource
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem

@Stable
class AnimatedAlbumCoverState internal constructor(
    internal val player: ExoPlayer?,
    internal val isPlaying: Boolean,
    internal val videoPrepared: Boolean
)

@Composable
fun rememberAnimatedAlbumCoverState(
    music: YosMediaItem?,
    isPlaying: Boolean,
    active: Boolean
): AnimatedAlbumCoverState
{
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val animatedAlbumCovers = SettingsLibrary.AnimatedAlbumCovers
    val animatedAlbumCoversUseApi = SettingsLibrary.AnimatedAlbumCoversUseApi
    val animatedAlbumCoverBlacklist = SettingsLibrary.AnimatedAlbumCoverBlacklist
    val animatedAlbumCoverQuality = SettingsLibrary.AnimatedAlbumCoverQuality
    val streamOnly = SettingsLibrary.AnimatedAlbumCoverCacheLimitMb <= 0
    var streamRetryCount by remember(
        music?.uri,
        music?.album,
        active,
        animatedAlbumCovers,
        animatedAlbumCoversUseApi,
        animatedAlbumCoverBlacklist,
        animatedAlbumCoverQuality,
        streamOnly
    ) {
        mutableIntStateOf(0)
    }
    var animatedArtworkSource by remember(
        music?.uri,
        music?.album,
        active,
        animatedAlbumCovers,
        animatedAlbumCoversUseApi,
        animatedAlbumCoverBlacklist,
        animatedAlbumCoverQuality,
        streamOnly
    ) {
        mutableStateOf<AnimatedArtworkSource?>(null)
    }

    LaunchedEffect(
        music?.uri,
        music?.album,
        active,
        animatedAlbumCovers,
        animatedAlbumCoversUseApi,
        animatedAlbumCoverBlacklist,
        animatedAlbumCoverQuality,
        streamOnly,
        streamRetryCount
    ) {
        animatedArtworkSource = if (!active || music == null)
        {
            null
        }
        else
        {
            AnimatedArtworkLibrary.resolveArtwork(context.applicationContext, music)
        }
    }

    val artworkSource = animatedArtworkSource
    if (artworkSource == null) {return AnimatedAlbumCoverState(null, isPlaying, false)}

    val mediaItem = remember(artworkSource, streamRetryCount) {
        when (artworkSource)
        {
            is AnimatedArtworkSource.LocalFile -> MediaItem.fromUri(Uri.fromFile(artworkSource.file))
            is AnimatedArtworkSource.Stream -> {
                val builder = MediaItem.Builder().setUri(artworkSource.url)
                if (artworkSource.isHls)
                {
                    builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                }
                builder.build()
            }
        }
    }
    val latestIsPlaying = rememberUpdatedState(isPlaying)
    var videoPrepared by remember(artworkSource, streamRetryCount) { mutableStateOf(false) }
    val player = remember(artworkSource, streamRetryCount) {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(mediaItem)
            prepare()
        }
    }

    DisposableEffect(player)
    {
        val listener = object : Player.Listener
        {
            override fun onRenderedFirstFrame()
            {
                videoPrepared = true
            }

            override fun onPlayerError(error: PlaybackException)
            {
                videoPrepared = false
                if (artworkSource is AnimatedArtworkSource.Stream)
                {
                    val invalidateJob = AnimatedArtworkLibrary.invalidateCachedStreamUrlAsync(
                        context.applicationContext,
                        artworkSource.cacheKey
                    )
                    if (streamRetryCount < 1)
                    {
                        scope.launch {
                            invalidateJob.join()
                            if (streamRetryCount < 1)
                            {
                                animatedArtworkSource = null
                                streamRetryCount++
                            }
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int)
            {
                if (playbackState == Player.STATE_ENDED && latestIsPlaying.value)
                {
                    player.seekTo(0L)
                    player.play()
                }
            }
        }

        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, isPlaying)
    {
        player.playWhenReady = isPlaying
        if (isPlaying) {player.play()} else {player.pause()}
    }

    return AnimatedAlbumCoverState(player, isPlaying, videoPrepared)
}

@Composable
fun BoxScope.AnimatedAlbumCoverOverlay(state: AnimatedAlbumCoverState)
{
    val player = state.player ?: return
    var textureView by remember(player) { mutableStateOf<TextureView?>(null) }
    val videoAlpha by animateFloatAsState(
        targetValue = if (state.videoPrepared) {1f} else {0f},
        animationSpec = tween(durationMillis = 200),
        label = "AnimatedAlbumCoverAlpha"
    )

    DisposableEffect(player)
    {
        onDispose {
            textureView?.let { player.clearVideoTextureView(it) }
        }
    }

    AndroidView(
        factory = { viewContext ->
            TextureView(viewContext).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { view ->
            if (view.tag != player)
            {
                view.tag = player
                textureView = view
                player.setVideoTextureView(view)
            }

            player.playWhenReady = state.isPlaying
            if (state.isPlaying) {player.play()} else {player.pause()}
        },
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = videoAlpha
            }
    )
}
