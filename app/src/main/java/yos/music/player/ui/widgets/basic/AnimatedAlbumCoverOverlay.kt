package yos.music.player.ui.widgets.basic

import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch
import yos.music.player.code.AnimatedArtworkLibrary
import yos.music.player.code.AnimatedArtworkSource
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.artistsName
import kotlin.math.roundToInt

/**
 * Shared by the Now Playing cover card and the full-width backdrop. [AnimatedAlbumCoverPlayback]
 * writes it; the surfaces only read it, so they recompose without restarting the player.
 */
@Stable
class AnimatedAlbumCoverState internal constructor()
{
    internal var player by mutableStateOf<ExoPlayer?>(null)
    internal var videoPrepared by mutableStateOf(false)

    /** Video height divided by width, or 0 until the first frame size is known. */
    internal var videoAspectRatio by mutableFloatStateOf(0f)

    /** True while the playing video is the `.tall` variant. */
    var isTall by mutableStateOf(false)
        internal set

    /**
     * Bottom of the cover area measured from the backdrop's top edge, in pixels. It's measured on
     * the padded box around the card rather than the card itself, so the play/pause scale
     * animation doesn't write it every frame.
     */
    internal var coverBottomPx by mutableIntStateOf(0)
    internal var backdropCoordinates: LayoutCoordinates? = null

    /** True once a video frame is on screen. */
    val isShowing: Boolean
        get() = player != null && videoPrepared
}

@Composable
fun rememberAnimatedAlbumCoverState(): AnimatedAlbumCoverState = remember { AnimatedAlbumCoverState() }

/**
 * Finds the animated cover for [music] and runs a muted, looping player for it while [active].
 *
 * [allowTall] picks the `.tall` video when one exists. Pass false where the cover stays in its
 * square card, as in landscape.
 */
@Composable
fun AnimatedAlbumCoverPlayback(
    state: AnimatedAlbumCoverState,
    music: () -> YosMediaItem?,
    isPlaying: () -> Boolean,
    active: () -> Boolean,
    allowTall: Boolean
)
{
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentMusic = music()
    val isActive = active()
    val animatedAlbumCovers = SettingsLibrary.AnimatedAlbumCovers
    val animatedAlbumCoversUseApi = SettingsLibrary.AnimatedAlbumCoversUseApi
    val animatedAlbumCoverBlacklist = SettingsLibrary.AnimatedAlbumCoverBlacklist
    val animatedAlbumCoverQuality = SettingsLibrary.AnimatedAlbumCoverQuality
    val streamOnly = SettingsLibrary.AnimatedAlbumCoverCacheLimitMb <= 0
    val artistKey = currentMusic?.albumArtists?.trim()?.takeIf { it.isNotEmpty() }
        ?: currentMusic?.artistsName?.trim()
    // A change to any of these makes the running video wrong, so it stops at once.
    val resetKeys = arrayOf(
        currentMusic?.album, artistKey, isActive, allowTall,
        animatedAlbumCovers, animatedAlbumCoversUseApi, animatedAlbumCoverBlacklist,
        animatedAlbumCoverQuality, streamOnly
    )
    var playbackRetryCount by remember(*resetKeys) { mutableIntStateOf(0) }
    var animatedArtwork by remember(*resetKeys) {
        mutableStateOf<AnimatedArtworkLibrary.AnimatedArtwork?>(null)
    }

    // The next track on the same album keeps the running video while the lookup reruns. The
    // lookup almost always finds the same source, so the video plays on instead of restarting.
    LaunchedEffect(currentMusic?.uri, *resetKeys, playbackRetryCount)
    {
        animatedArtwork = if (!isActive || currentMusic == null)
        {
            null
        }
        else
        {
            AnimatedArtworkLibrary.resolveArtwork(context.applicationContext, currentMusic, preferTall = allowTall)
        }
    }

    val artwork = animatedArtwork
    val tallArtworkFile = artwork?.tall?.takeIf { allowTall }
    val artworkSource: AnimatedArtworkSource? = tallArtworkFile?.let { AnimatedArtworkSource.LocalFile(it) } ?: artwork?.square
    val artworkIsTall = tallArtworkFile != null

    // Read play state in a flow and callbacks, not in composition, so play/pause doesn't recompose callers.
    val currentIsPlaying by rememberUpdatedState(isPlaying)

    DisposableEffect(artworkSource, artworkIsTall, playbackRetryCount)
    {
        if (artworkSource == null)
        {
            state.player = null
            state.videoPrepared = false
            state.videoAspectRatio = 0f
            state.isTall = false
            return@DisposableEffect onDispose {}
        }

        val mediaItem = when (artworkSource)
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

        val player = ExoPlayer.Builder(context.applicationContext).build().apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(mediaItem)
        }

        var disposed = false
        val listener = object : Player.Listener
        {
            override fun onRenderedFirstFrame()
            {
                if (!disposed && state.player === player)
                {
                    state.videoPrepared = true
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize)
            {
                if (!disposed && state.player === player && videoSize.width > 0 && videoSize.height > 0)
                {
                    state.videoAspectRatio = videoSize.height / (videoSize.width * videoSize.pixelWidthHeightRatio)
                }
            }

            override fun onPlayerError(error: PlaybackException)
            {
                if (disposed || state.player !== player) {return}
                state.videoPrepared = false
                val appContext = context.applicationContext
                val invalidateJob = when (artworkSource)
                {
                    is AnimatedArtworkSource.Stream ->
                        AnimatedArtworkLibrary.invalidateCachedStreamUrlAsync(appContext, artworkSource.cacheKey)
                    is AnimatedArtworkSource.LocalFile ->
                        if (AnimatedArtworkLibrary.isCachedArtworkFile(appContext, artworkSource.file))
                        {
                            AnimatedArtworkLibrary.invalidateCachedArtworkFileAsync(appContext, artworkSource.file)
                        }
                        else
                        {
                            null
                        }
                }
                if (invalidateJob != null && playbackRetryCount < 1)
                {
                    scope.launch {
                        invalidateJob.join()
                        if (!disposed && playbackRetryCount < 1)
                        {
                            animatedArtwork = null
                            playbackRetryCount++
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int)
            {
                if (!disposed && state.player === player && playbackState == Player.STATE_ENDED && currentIsPlaying())
                {
                    player.seekTo(0L)
                    player.play()
                }
            }
        }

        player.addListener(listener)
        state.videoPrepared = false
        state.videoAspectRatio = 0f
        state.isTall = artworkIsTall
        state.player = player
        player.prepare()

        onDispose {
            disposed = true
            if (state.player === player)
            {
                state.player = null
                state.videoPrepared = false
                state.isTall = false
            }
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(state.player)
    {
        val player = state.player ?: return@LaunchedEffect
        snapshotFlow { currentIsPlaying() }.collect { playing ->
            player.playWhenReady = playing
        }
    }
}

/**
 * Draws the animated cover inside the square cover card. Use it where the card is the only
 * surface, as in landscape.
 */
@Composable
fun BoxScope.AnimatedAlbumCoverOverlay(state: AnimatedAlbumCoverState)
{
    AnimatedAlbumCoverVideo(state, Modifier.matchParentSize())
}

/**
 * Full-width animated cover pinned to the top of Now Playing in portrait, with the bottom edge
 * faded into the background the way Apple Music shows motion art.
 *
 * A square video reaches down to the bottom of the cover card. A `.tall` video fills the
 * screen and fades out above the controls.
 */
@Composable
fun AnimatedAlbumCoverBackdrop(
    state: AnimatedAlbumCoverState,
    visible: () -> Boolean,
    modifier: Modifier = Modifier
)
{
    // Keyed on the page only. The video view inside must exist before the first frame can
    // render, and AnimatedAlbumCoverVideo fades itself in once it does. Leaving the Album page
    // releases the player in the same frame, so the video cuts out rather than fading, the way
    // the in-card video always did. The card snaps back underneath, so nothing goes blank.
    val backdropAlpha = animateFloatAsState(
        targetValue = if (visible()) {1f} else {0f},
        animationSpec = tween(durationMillis = 300),
        label = "AnimatedAlbumCoverBackdropAlpha"
    )

    Box(
        modifier
            .onPlaced { state.backdropCoordinates = it }
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = when
                {
                    state.isTall -> constraints.maxHeight
                    state.coverBottomPx > 0 -> state.coverBottomPx.coerceAtMost(constraints.maxHeight)
                    else -> width.coerceAtMost(constraints.maxHeight)
                }
                val placeable = measurable.measure(Constraints.fixed(width, height))
                // Report the full incoming size. Now Playing's Surface passes min == max, and a
                // smaller size would be centered vertically instead of pinned to the top.
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(0, 0)
                }
            }
            .graphicsLayer {
                alpha = backdropAlpha.value
                // Most songs have no animated cover. Skip the offscreen layer and the fade mask
                // then, since they'd cost a full-width buffer for transparent pixels.
                compositingStrategy = if (state.player != null) {CompositingStrategy.Offscreen} else {CompositingStrategy.Auto}
            }
            .drawWithContent {
                drawContent()
                if (state.player == null) {return@drawWithContent}
                val fadeStart = if (state.isTall) {TallFadeStart} else {SquareFadeStart}
                val fadeEnd = if (state.isTall) {TallFadeEnd} else {1f}
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black,
                        fadeStart to Color.Black,
                        fadeEnd to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        AnimatedAlbumCoverVideo(state, Modifier.fillMaxSize())
    }
}

/**
 * Reports where the cover card ends so [AnimatedAlbumCoverBackdrop] can stretch a square video
 * down to it. Writes state only when the distance changes, not on every sheet drag frame.
 */
fun Modifier.animatedAlbumCoverBounds(state: AnimatedAlbumCoverState): Modifier =
    onGloballyPositioned { coordinates ->
        val backdropCoordinates = state.backdropCoordinates?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        if (!coordinates.isAttached) {return@onGloballyPositioned}

        val coverBottomPx = backdropCoordinates.localBoundingBoxOf(coordinates, clipBounds = false).bottom.roundToInt()
        if (coverBottomPx != state.coverBottomPx) {state.coverBottomPx = coverBottomPx}
    }

private const val SquareFadeStart = 0.55f
private const val TallFadeStart = 0.45f
private const val TallFadeEnd = 0.8f

/** Plays the video center-cropped to fill [modifier]'s bounds, fading in on the first frame. */
@Composable
private fun AnimatedAlbumCoverVideo(state: AnimatedAlbumCoverState, modifier: Modifier)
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

    Box(modifier.clipToBounds()) {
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
            },
            modifier = Modifier
                .layout { measurable, constraints ->
                    // A TextureView stretches the frame to its own size, so size it to the
                    // video's aspect ratio and let the parent clip the overflow.
                    val containerWidth = constraints.maxWidth
                    val containerHeight = constraints.maxHeight
                    val aspectRatio = state.videoAspectRatio
                    val (videoWidth, videoHeight) = when
                    {
                        aspectRatio <= 0f -> containerWidth to containerHeight
                        containerHeight > containerWidth * aspectRatio ->
                            (containerHeight / aspectRatio).roundToInt() to containerHeight
                        else -> containerWidth to (containerWidth * aspectRatio).roundToInt()
                    }
                    val placeable = measurable.measure(Constraints.fixed(videoWidth, videoHeight))
                    layout(containerWidth, containerHeight) {
                        placeable.place((containerWidth - videoWidth) / 2, (containerHeight - videoHeight) / 2)
                    }
                }
                .graphicsLayer {
                    // When the player goes away, the backdrop drops its fade mask in the same
                    // frame, but this view only leaves on the next recomposition. Hide it here,
                    // in the draw phase too, so its last frame never shows without the mask.
                    alpha = if (state.player === player) {videoAlpha} else {0f}
                }
        )
    }
}
