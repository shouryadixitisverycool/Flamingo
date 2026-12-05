@file:Suppress("DEPRECATION")

package yos.music.player.ui.pages

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseOutQuart
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.ripple
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.blankj.utilcode.util.TimeUtils
import com.google.accompanist.insets.LocalWindowInsets
import com.google.accompanist.insets.navigationBarsHeight
import com.google.accompanist.insets.navigationBarsPadding
import com.google.accompanist.insets.statusBarsHeight
import com.google.accompanist.insets.statusBarsPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import yos.music.player.R
import yos.music.player.code.MediaController
import yos.music.player.code.MediaController.mediaControl
import yos.music.player.code.MediaController.musicPlaying
import yos.music.player.code.MediaController.playingMusicList
import yos.music.player.code.MediaController.queueShuffleEnabled
import yos.music.player.code.SystemMediaControlResolver
import yos.music.player.code.VolumeChangeReceiver
import yos.music.player.code.YosPlaybackService
import yos.music.player.code.utils.lrc.YosMediaEvent
import yos.music.player.code.utils.lrc.YosUIConfig
import yos.music.player.code.utils.others.Vibrator
import yos.music.player.code.utils.player.FadeExo.fadePause
import yos.music.player.code.utils.player.FadeExo.fadePlay
import yos.music.player.data.libraries.FavPlayListLibrary
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.artistsList
import yos.music.player.data.libraries.artistsName
import yos.music.player.data.libraries.defaultArtistsName
import yos.music.player.data.libraries.defaultTitle
import yos.music.player.data.models.MainViewModel
import yos.music.player.data.models.MediaViewModel
import yos.music.player.data.objects.MediaViewModelObject
import yos.music.player.data.objects.LibraryObject
import yos.music.player.ui.pages.NowPlayingPage.Album
import yos.music.player.ui.pages.NowPlayingPage.Lyric
import yos.music.player.ui.pages.NowPlayingPage.PlayingList
import yos.music.player.ui.theme.YosRoundedCornerShape
import yos.music.player.ui.UI
import yos.music.player.ui.markNextNavigationFromNowPlaying
import yos.music.player.ui.toUI
import yos.music.player.ui.widgets.YosLyricView
import yos.music.player.ui.widgets.effects.YosFloatingLight
import yos.music.player.ui.widgets.audio.MusicQualityIndicator
import coil.compose.AsyncImage
import coil.request.ImageRequest
import yos.music.player.ui.widgets.basic.ActionItem
import yos.music.player.ui.widgets.basic.SheetAnimatedContent
import yos.music.player.ui.widgets.basic.SheetNavigationBackward
import yos.music.player.ui.widgets.basic.SheetNavigationForward
import yos.music.player.ui.widgets.basic.ActionSheetBody
import yos.music.player.ui.widgets.basic.AnimatedAlbumCoverOverlay
import yos.music.player.ui.widgets.basic.ImageQuality
import yos.music.player.ui.widgets.basic.YosBottomSheetDialog
import yos.music.player.ui.widgets.basic.rememberAnimatedAlbumCoverState
import yos.music.player.ui.widgets.playlist.PlayListPickerContent
import yos.music.player.ui.widgets.sleeptimer.SleepTimerContent
import yos.music.player.code.SleepTimer
import yos.music.player.code.SleepTimerState
import yos.music.player.ui.widgets.basic.ShadowImageWithCache
import yos.music.player.ui.widgets.basic.YosWrapper
import yos.music.player.ui.widgets.effects.ShadowType
import yos.music.player.ui.widgets.effects.overlayEffect
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState


@Stable
object NowPlayingPage {
    const val Album = "Album"
    const val PlayingList = "PlayingList"
    const val Lyric = "Lyric"
}

private const val AnimDurationMillis = 300
private const val ShareAlbumKey = "album"
private val QueueRowHeight = 64.dp
private val QueueDraggingItemShape = RoundedCornerShape(0.dp)

private data class QueueReorderTarget(
    val nextInQueue: Boolean,
    val index: Int,
)

private fun resolveQueueReorderTarget(
    lazyListIndex: Int,
    nextInQueueSize: Int,
    upNextSize: Int,
): QueueReorderTarget? {
    var cursor = 1

    if (nextInQueueSize > 0) {
        cursor += 1

        if (lazyListIndex in cursor until cursor + nextInQueueSize) {
            return QueueReorderTarget(true, lazyListIndex - cursor)
        }

        cursor += nextInQueueSize
    }

    if (upNextSize > 0) {
        cursor += 1

        if (lazyListIndex in cursor until cursor + upNextSize) {
            return QueueReorderTarget(false, lazyListIndex - cursor)
        }
    }

    return null
}

/**
 * Keys for every item of a queue section, in order. The key of item i is
 * "$sectionKey:$uri:$mediaId:$n", where n counts the items in 0..i with the same uri and
 * mediaId, so duplicate songs still get unique, stable keys. Computed in one O(n) pass.
 */
private fun queueItemKeys(
    sectionKey: String,
    sectionItems: List<YosMediaItem>,
): List<String> {
    val seen = HashMap<Pair<Uri?, String?>, Int>(sectionItems.size)
    return sectionItems.map { music ->
        val identity = music.uri to music.mediaId
        val duplicateOrdinal = (seen[identity] ?: 0) + 1
        seen[identity] = duplicateOrdinal
        "$sectionKey:${music.uri}:${music.mediaId}:$duplicateOrdinal"
    }
}

@ExperimentalSharedTransitionApi
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NowPlaying(
    mainViewModel: MainViewModel,
    mediaViewModel: MediaViewModel,
    navController: NavController,
    onMinimizeNowPlaying: suspend () -> Unit,
    isPlayingStatusLambda: () -> Boolean,
    isPlayingOnChanged: (Boolean) -> Unit,
    nowPageLambda: () -> String,
    showNowPlaying: () -> Boolean,
    showMiniPlayer: () -> Boolean,
    // True while any part of the sheet is on screen, including mid-drag. showNowPlaying
    // only turns true past 70% open, which is too late for the lyric clock.
    isSheetVisible: () -> Boolean = showNowPlaying,
    nowPageOnChanged: (String) -> Unit
) =
    Surface(
        modifier = Modifier.fillMaxSize(),
        contentColor = Color.White,
        color = Color.Transparent
    ) {
        val context = LocalContext.current

        val lrcEntries: MutableState<List<List<Pair<Float, String>>>> =
            MediaViewModelObject.lrcEntries
        val bitmap: MutableState<Uri?> = MediaViewModelObject.bitmap
        val lyricLineEndTimes = MediaViewModelObject.lyricLineEndTimes
        val lyricLineTransliterations = MediaViewModelObject.lyricLineTransliterations
        val lyricLineSubtitles = MediaViewModelObject.lyricLineSubtitles
        val isTtmlLyrics = MediaViewModelObject.isTtmlLyrics

        val thisMusicPlaying = remember("NowPlaying_thisMusicPlaying") {
            musicPlaying
        }
        // Only read inside lambdas below. Reading playback/page state here would recompose the
        // whole Now Playing tree on every play/pause, track change and page switch.
        val lifecycleState = LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        val animatedAlbumCoverActive = {
            nowPageLambda() == Album &&
                showNowPlaying() &&
                lifecycleState.value.isAtLeast(Lifecycle.State.STARTED)
        }

        val lastClickTime = rememberSaveable(key = "NowPlaying_lastClickTime") {
            mutableLongStateOf(0L)
        }

        val showControl = rememberSaveable(key = "NowPlaying_showControl") {
            mutableStateOf(true)
        }

        val translation = rememberSaveable(key = "NowPlaying_translation") {
            mutableStateOf(SettingsLibrary.NowPlayingTranslation)
        }

        val shuffleModeEnabled = rememberSaveable(key = "NowPlaying_shuffleModeEnabled") {
            mutableStateOf(queueShuffleEnabled.value)
        }
        val repeatMode = rememberSaveable(key = "NowPlaying_repeatMode") {
            mutableIntStateOf(mediaControl?.repeatMode ?: REPEAT_MODE_OFF)
        }

        // 触摸超时
        YosWrapper {
            // lastClickTime is deliberately not a key: it is written on every slider drag event,
            // and relaunching per event is wasteful. Instead the timer re-arms itself until
            // 2500 ms have passed since both the launch and the latest click.
            LaunchedEffect(showControl.value, nowPageLambda()) {
                if (nowPageLambda() != Lyric && !showControl.value) {
                    showControl.value = true
                }
                if (showControl.value) {
                    val time = 2500L
                    val launchTime = TimeUtils.getNowMills()
                    while (true) {
                        val base = maxOf(launchTime, lastClickTime.longValue)
                        val remaining = base + time - TimeUtils.getNowMills()
                        if (remaining <= 0L) break
                        delay(remaining)
                    }
                    withContext(Dispatchers.Main) {
                        if (TimeUtils.getNowMills() - lastClickTime.longValue >= time && nowPageLambda() == Lyric) {
                            showControl.value = false
                        }
                    }
                }
            }
        }


        // 背景流光
        YosWrapper {
            YosFloatingLight(
                album = { bitmap.value },
                isPlaying = isPlayingStatusLambda,
                modifier = Modifier.fillMaxSize(),
                nowPage = { nowPageLambda() },
                showMiniPlayer = showMiniPlayer
            )
        }


        // 实际显示区
        YosWrapper {
            val scope = rememberCoroutineScope()

            val alphaAnim = remember { Animatable(0f) }

            YosWrapper {
                LaunchedEffect(nowPageLambda()) {
                    val targetAlpha = if (nowPageLambda() == Lyric) 1f else 0f
                    scope.launch {
                        alphaAnim.animateTo(targetAlpha)
                    }
                }
            }

            val lyricSecondaryTextAvailable = remember("NowPlaying_lyricSecondaryTextAvailable") {
                derivedStateOf {
                    if (isTtmlLyrics.value) {
                        lyricLineTransliterations.any { !it.isNullOrBlank() } ||
                                lyricLineSubtitles.any { !it.isNullOrBlank() }
                    } else {
                        lrcEntries.value.any { it.lastOrNull()?.second?.isNotBlank() == true }
                    }
                }
            }

            val translationButtonEnabled = remember("NowPlaying_translationButtonEnabled") {
                derivedStateOf {
                    showControl.value && alphaAnim.value != 0f && lyricSecondaryTextAvailable.value
                }
            }

            val onTranslationClick = {
                Vibrator.click(context)
                translation.value = !translation.value
                showControl.value = true
                lastClickTime.longValue = TimeUtils.getNowMills()
                SettingsLibrary.NowPlayingTranslation = translation.value
            }

            // Shared by the phone and large-landscape layouts.
            val playerControl: @Composable (Modifier) -> Unit = { modifier ->
                PlayerControl(
                    isPlayingLambda = isPlayingStatusLambda,
                    isPlayingOnChanged = isPlayingOnChanged,
                    onPrevious = {
                        mediaControl?.seekToPreviousMediaItem()
                        showControl.value = true
                        lastClickTime.longValue = TimeUtils.getNowMills()
                    },
                    onStatus = { status ->
                        if (status) {
                            mediaControl?.fadePlay()
                        } else {
                            mediaControl?.fadePause()
                        }
                        showControl.value = true
                        lastClickTime.longValue = TimeUtils.getNowMills()
                    },
                    onNext = {
                        mediaControl?.seekToNextMediaItem()
                        showControl.value = true
                        lastClickTime.longValue = TimeUtils.getNowMills()
                    },
                    onSeek = { position ->
                        mediaControl?.seekTo(position.toLong())
                    },
                    onLyrics = {
                        if (nowPageLambda() == Lyric) {
                            nowPageOnChanged(Album)
                        } else {
                            nowPageOnChanged(Lyric)
                        }
                    },
                    onPlaylist = {
                        if (nowPageLambda() == PlayingList) {
                            nowPageOnChanged(Album)
                        } else {
                            nowPageOnChanged(PlayingList)
                        }
                    },
                    nowPage = {
                        nowPageLambda()
                    },
                    onSlider = {
                        showControl.value = true
                        lastClickTime.longValue = TimeUtils.getNowMills()
                    },
                    modifier = modifier,
                    onWhile = {
                        shuffleModeEnabled.value =
                            queueShuffleEnabled.value
                        repeatMode.intValue =
                            mediaControl?.repeatMode ?: REPEAT_MODE_OFF
                    })
            }

            if (isLargeLandscape()) {
                YosWrapper {
                    NowPlayingHandle()
                }
                LargeLandscapeNowPlaying(
                    nowPage = nowPageLambda,
                    artwork = {
                        Album(
                            modifier = Modifier,
                            music = { thisMusicPlaying.value },
                            // The cover stays on screen on every page here.
                            animatedAlbumCoverActive = {
                                showNowPlaying() &&
                                    lifecycleState.value.isAtLeast(Lifecycle.State.STARTED)
                            },
                            isPlaying = isPlayingStatusLambda
                        )
                    },
                    titleRow = {
                        NowPlayingTitleRow(
                            music = { thisMusicPlaying.value },
                            navController = navController,
                            onMinimizeNowPlaying = onMinimizeNowPlaying
                        )
                    },
                    controls = playerControl,
                    lyrics = {
                        Lyric(
                            lrcEntries = { lrcEntries.value },
                            lineEndTimes = { lyricLineEndTimes },
                            lineTransliterations = { lyricLineTransliterations },
                            lineSubtitles = { lyricLineSubtitles },
                            isTtmlLyrics = { isTtmlLyrics.value },
                            // Nothing overlays this pane, so YosLyricView takes its full
                            // height. fadeBottomEdge picks the mask.
                            weightLambda = { false },
                            translationLambda = { translation.value },
                            // The pane is only composed while lyrics are shown or fading
                            // out, so there's no page check here: the clock keeps running
                            // through the fade-out.
                            liveTimeActiveLambda = {
                                isSheetVisible() &&
                                    lifecycleState.value.isAtLeast(Lifecycle.State.STARTED)
                            },
                            onBackClick = {},
                            mainViewModel = mainViewModel,
                            mediaViewModel = mediaViewModel,
                            topSpacing = 20.dp,
                            topSpacingIncludesStatusBar = false,
                            fadeBottomEdge = true
                        )
                    },
                    translationButton = {
                        TranslationButton(
                            translationLambda = { translation.value },
                            enabled = lyricSecondaryTextAvailable.value,
                            onClick = onTranslationClick
                        )
                    },
                    queue = {
                        PlayingList(
                            shuffleModeEnabledLambda = { shuffleModeEnabled.value },
                            shuffleModeOnChanged = { shuffleModeSet ->
                                shuffleModeEnabled.value = shuffleModeSet
                            },
                            repeatModeLambda = { repeatMode.intValue },
                            repeatModeOnChanged = { repeatModeSet ->
                                repeatMode.intValue = repeatModeSet
                            },
                            thisMusicPlayingLambda = { thisMusicPlaying.value },
                            listHeightFraction = 1f
                        )
                    }
                )
                return@YosWrapper
            }

            // 歌词
            YosWrapper {

                Column(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            compositingStrategy =
                                CompositingStrategy.ModulateAlpha
                            this.alpha = alphaAnim.value
                        }
                ) {
                    Lyric(
                        lrcEntries = { lrcEntries.value },
                        lineEndTimes = { lyricLineEndTimes },
                        lineTransliterations = { lyricLineTransliterations },
                        lineSubtitles = { lyricLineSubtitles },
                        isTtmlLyrics = { isTtmlLyrics.value },
                        weightLambda = { showControl.value },
                        translationLambda = { translation.value },
                        // Lyric is always composed (faded by alpha); only tick the lyric clock
                        // at frame rate while it can actually be seen, including its fade-out
                        // and while the sheet is being dragged. STARTED, not RESUMED, so it
                        // keeps full rate behind transient dialogs.
                        liveTimeActiveLambda = {
                            (nowPageLambda() == Lyric || alphaAnim.value != 0f) &&
                                isSheetVisible() &&
                                lifecycleState.value.isAtLeast(Lifecycle.State.STARTED)
                        },
                        onBackClick = {
                            showControl.value = true
                            lastClickTime.longValue =
                                TimeUtils.getNowMills()
                        },
                        mainViewModel = mainViewModel,
                        mediaViewModel = mediaViewModel
                    )
                }
            }

            // 这是小把手
            YosWrapper {
                NowPlayingHandle()
            }

            // 主 View
            YosWrapper {
                SharedTransitionLayout {
                    Crossfade(
                        targetState = nowPageLambda(),
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(top = 22.dp)
                    ) {
                        //println("nowPage: ${nowPageLambda()}")
                        //println("nowPageIt: $it")
                        when (it) {
                            Album ->
                                Column(
                                    Modifier
                                        .fillMaxSize()
                                        .clickable(enabled = false, onClick = {})
                                ) {
                                    YosWrapper {
                                        Column(Modifier.fillMaxHeight(0.595f)) {
                                            val isVisible = nowPageLambda() == Album

                                            Album(
                                                modifier = Modifier.sharedElementWithCallerManagedVisibility(
                                                    sharedContentState = rememberSharedContentState(
                                                        key = ShareAlbumKey
                                                    ),
                                                    visible = isVisible
                                                ),
                                                music = { thisMusicPlaying.value },
                                                animatedAlbumCoverActive = animatedAlbumCoverActive,
                                                isPlaying = isPlayingStatusLambda
                                            )
                                            NowPlayingTitleRow(
                                                music = { thisMusicPlaying.value },
                                                navController = navController,
                                                onMinimizeNowPlaying = onMinimizeNowPlaying
                                            )
                                        }
                                    }
                                }

                            Lyric ->
                                Column(Modifier.fillMaxSize()) {
                                    YosWrapper {
                                        val isVisible = nowPageLambda() == Lyric
                                        PlayingBar(
                                            modifier = Modifier.sharedElementWithCallerManagedVisibility(
                                                sharedContentState = rememberSharedContentState(
                                                    key = ShareAlbumKey
                                                ),
                                                visible = isVisible
                                            ),
                                            navController = navController,
                                            onMinimizeNowPlaying = onMinimizeNowPlaying,
                                            albumUrlLambda = {
                                                thisMusicPlaying.value?.thumb
                                            },
                                            musicPlayingLambda = { thisMusicPlaying.value }) {
                                            nowPageOnChanged(Album)
                                        }
                                    }
                                }

                            PlayingList ->
                                YosWrapper {
                                    Column(
                                        Modifier
                                            .fillMaxSize()
                                            .clickable(enabled = false, onClick = {})
                                    ) {
                                        val isVisible = nowPageLambda() == PlayingList
                                        PlayingBar(
                                            modifier = Modifier.sharedElementWithCallerManagedVisibility(
                                                sharedContentState = rememberSharedContentState(
                                                    key = ShareAlbumKey
                                                ),
                                                visible = isVisible
                                            ),
                                            navController = navController,
                                            onMinimizeNowPlaying = onMinimizeNowPlaying,
                                            albumUrlLambda = {
                                                thisMusicPlaying.value?.thumb
                                            },
                                            musicPlayingLambda = { thisMusicPlaying.value }) {
                                            nowPageOnChanged(Album)
                                        }
                                    }
                                }
                        }
                    }
                }
            }

            YosWrapper {
                AnimatedVisibility(
                    visible = nowPageLambda() == PlayingList,
                    enter = fadeIn(tween(AnimDurationMillis)),
                    exit = fadeOut(tween(AnimDurationMillis)),
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(top = 114.dp)
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .clickable(enabled = false, onClick = {})
                    ) {
                        PlayingList(
                            shuffleModeEnabledLambda = { shuffleModeEnabled.value },
                            shuffleModeOnChanged = { shuffleModeSet ->
                                shuffleModeEnabled.value = shuffleModeSet
                            },
                            repeatModeLambda = { repeatMode.intValue },
                            repeatModeOnChanged = { repeatModeSet ->
                                repeatMode.intValue = repeatModeSet
                            },
                            thisMusicPlayingLambda = { thisMusicPlaying.value }
                        )
                    }
                }
            }

            // 音乐控制
            YosWrapper {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding(), verticalArrangement = Arrangement.Bottom
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight(0.437f)
                            .fillMaxWidth()
                    ) {
                        YosWrapper {
                            if (showControl.value) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = 40.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {
                                                //showControl.value = true
                                            })
                                )
                            }
                        }

                        YosWrapper {
                            Column(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                AnimatedVisibility(
                                    visible = showControl.value,
                                    enter = fadeIn() + expandVertically(
                                        expandFrom = Alignment.Top,
                                        initialHeight = { (it / 1.4).toInt() }),
                                    exit = fadeOut() + shrinkVertically(
                                        shrinkTowards = Alignment.Top,
                                        targetHeight = { (it / 1.4).toInt() })
                                ) {
                                    YosWrapper {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 32.dp)
                                                .graphicsLayer {
                                                    compositingStrategy =
                                                        CompositingStrategy.ModulateAlpha
                                                    this.alpha = alphaAnim.value
                                                },
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            YosWrapper {
                                                TranslationButton(
                                                    translationLambda = { translation.value },
                                                    enabled = translationButtonEnabled.value,
                                                    onClick = onTranslationClick
                                                )
                                            }
                                        }
                                    }

                                    playerControl(Modifier.padding(top = 52.dp))
                                }
                            }
                        }
                    }
                }
            }

        }
    }

/**
 * True for landscape windows at least 840dp wide and tall enough for [LargeLandscapeNowPlaying]
 * to fit its smallest cover above the controls: tablets and unfolded foldables. Phones turned
 * sideways are far shorter and keep the phone layout.
 */
@Composable
@ReadOnlyComposable
private fun isLargeLandscape(): Boolean {
    val configuration = LocalConfiguration.current
    // With targetSdk 34, screenHeightDp excludes the status and navigation bars. From
    // targetSdk 35 it includes them, so raising targetSdk needs this gate revisited.
    val minHeight = LargeLandscapeTopPadding + LargeLandscapeControlsHeight +
        AlbumExtraHeight + LargeLandscapeMinArtworkWidth
    return configuration.screenWidthDp > configuration.screenHeightDp &&
        configuration.screenWidthDp >= 840 &&
        configuration.screenHeightDp >= minHeight.value
}

private val LargeLandscapeTopPadding = 22.dp

// Height the large-landscape column needs below the cover for the title row and controls,
// not counting the navigation bar.
private val LargeLandscapeControlsHeight = 336.dp

// PlayerControl's transport row is 266.5dp wide inside 25dp of padding on each side.
private val LargeLandscapeMinColumnWidth = 320.dp
private val LargeLandscapeMinArtworkWidth = 160.dp

// Album() pads its cover 20dp above, 33dp + 7dp below and 22dp on each side, so a cover as
// wide as the column needs a box this much taller than the column is wide.
private val AlbumExtraHeight = 16.dp

/**
 * Now Playing for large landscape windows. The phone layout stacks full-width layers; on a
 * 1280dp-wide window that grows the cover far past the screen and draws the title and
 * controls on top of it, and the lyrics run under the controls.
 *
 * Here the cover, title and controls share one column sized to fit the height. On the cover
 * page the column is centred. On the lyrics and queue pages it slides into the left half and
 * the lyrics or queue fill the right side.
 */
@Composable
private fun LargeLandscapeNowPlaying(
    nowPage: () -> String,
    artwork: @Composable ColumnScope.() -> Unit,
    titleRow: @Composable () -> Unit,
    controls: @Composable (Modifier) -> Unit,
    lyrics: @Composable () -> Unit,
    translationButton: @Composable () -> Unit,
    queue: @Composable () -> Unit,
) = BoxWithConstraints(
    Modifier
        .fillMaxSize()
        .statusBarsPadding()
        // Displays whose shorter side is under 600dp put the navigation bar on the side in
        // landscape.
        .navigationBarsPadding(bottom = false)
        .padding(top = LargeLandscapeTopPadding)
) {
    val navigationBarHeight = with(LocalDensity.current) {
        LocalWindowInsets.current.navigationBars.bottom.toDp()
    }
    // Widest cover that leaves room for the title row and controls below it.
    val artworkBudget =
        maxHeight - navigationBarHeight - LargeLandscapeControlsHeight - AlbumExtraHeight
    val columnWidth = min(maxWidth * 0.4f, artworkBudget)
        .coerceAtLeast(LargeLandscapeMinColumnWidth)
    // On shorter windows the cover shrinks inside the column so the controls keep their width.
    val artworkWidth = min(columnWidth, artworkBudget)
        .coerceAtLeast(LargeLandscapeMinArtworkWidth)
    val centredStart = (maxWidth - columnWidth) / 2
    val sideStart = ((maxWidth / 2 - columnWidth) / 2).coerceAtLeast(32.dp)
    val paneStart = sideStart + columnWidth + 48.dp
    val paneWidth = (maxWidth - paneStart - 32.dp).coerceAtLeast(0.dp)

    val sidePaneOpen = nowPage() != Album
    val sideProgress = animateFloatAsState(
        targetValue = if (sidePaneOpen) 1f else 0f,
        animationSpec = tween(durationMillis = 450, easing = EaseOutQuart),
        label = "LargeLandscapeSideProgress"
    )

    Column(
        Modifier
            // Read in placement so the slide doesn't recompose the column every frame.
            .offset {
                IntOffset(lerp(centredStart, sideStart, sideProgress.value).roundToPx(), 0)
            }
            .width(columnWidth)
            .fillMaxHeight()
    ) {
        Column(
            Modifier
                .align(Alignment.CenterHorizontally)
                .width(artworkWidth)
                .height(artworkWidth + AlbumExtraHeight)
        ) {
            artwork()
        }
        titleRow()
        controls(
            Modifier
                .weight(1f)
                .padding(top = 20.dp)
        )
    }

    Box(
        Modifier
            .offset(x = paneStart)
            .width(paneWidth)
            .fillMaxHeight()
            // The side insets are already applied around the whole layout.
            .navigationBarsPadding(start = false, end = false)
    ) {
        // Unlike the phone layout, the lyrics leave composition when hidden: an invisible
        // lyric view here would sit over the centred column and take its taps.
        AnimatedVisibility(
            visible = nowPage() == Lyric,
            enter = fadeIn(tween(AnimDurationMillis)),
            exit = fadeOut(tween(AnimDurationMillis))
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    lyrics()
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, end = 8.dp, bottom = 16.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    translationButton()
                }
            }
        }
        AnimatedVisibility(
            visible = nowPage() == PlayingList,
            enter = fadeIn(tween(AnimDurationMillis)),
            exit = fadeOut(tween(AnimDurationMillis))
        ) {
            Column(Modifier.fillMaxSize()) {
                queue()
            }
        }
    }
}

@Composable
private fun NowPlayingHandle() {
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 20.dp), contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .overlayEffect()
                    .size(
                        width = 32.dp,
                        height = 4.5.dp
                    )
                    .background(Color(0x4DFFFFFF), RoundedCornerShape(2.25.dp))
                    .clip(RoundedCornerShape(2.25.dp))
            )
        }
    }
}

@Composable
private fun NowPlayingTitleRow(
    music: () -> YosMediaItem?,
    navController: NavController,
    onMinimizeNowPlaying: suspend () -> Unit
) {
    AnimatedContent(
        targetState = music(),
        transitionSpec = {
            fadeIn() togetherWith fadeOut()
        }, modifier = Modifier.padding(horizontal = 32.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(end = 15.dp)
            ) {
                Text(
                    text = it?.title
                        ?: defaultTitle,/*
                fontWeight = FontWeight.Bold,*/
                    fontSize = 19.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = it?.artistsName
                        ?: defaultArtistsName,
                    fontSize = 18.5.sp,
                    modifier = Modifier.overlayEffect(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Color.White.copy(alpha = 0.35f)
                )
            }

            YosWrapper {
                ActionButtonsRow(navController, onMinimizeNowPlaying) {
                    it
                }
            }
        }
    }
}

@Composable
private fun TranslationButton(
    translationLambda: () -> Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .overlayEffect()
            .alpha(0.4f)
            .clickable(
                enabled = enabled,
                onClick = onClick,
                indication = null,
                interactionSource = remember { MutableInteractionSource() }),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = translationLambda(),
            transitionSpec = {
                fadeIn() togetherWith fadeOut()
            }) {
            if (it) {
                Icon(
                    painterResource(id = R.drawable.ic_nowplaying_translateon),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier
                        .size(30.dp)
                )
            } else {
                Icon(
                    painterResource(id = R.drawable.ic_nowplaying_translate),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier
                        .size(30.dp)
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.Album(
    modifier: Modifier,
    music: () -> YosMediaItem?,
    animatedAlbumCoverActive: () -> Boolean,
    isPlaying: () -> Boolean
) = Box(
    Modifier
        .weight(1f)
        .padding(top = 20.dp)
        .padding(horizontal = 15.dp)
        .padding(bottom = 33.dp),
    contentAlignment = Alignment.BottomCenter
) {
    val springSpec: AnimationSpec<Float> = remember("Album_springSpec") {
        SpringSpec(stiffness = 300f, dampingRatio = 1f, visibilityThreshold = 0.001f)
    }

    val tweenSpec: AnimationSpec<Float> = remember("Album_tweenSpec") {
        TweenSpec(durationMillis = 350, easing = EaseOutQuart)
    }

    val scale = animateFloatAsState(
        targetValue = if (isPlaying()) 0f else 1f,
        animationSpec = if (isPlaying()) springSpec else tweenSpec,
        visibilityThreshold = 0.001f
    )

    val animatedAlbumCoverState = rememberAnimatedAlbumCoverState(
        music = music(),
        isPlaying = isPlaying(),
        active = animatedAlbumCoverActive()
    )

    YosWrapper {
        ShadowImageWithCache(
            dataLambda = { music()?.thumb }, contentDescription = null, modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    // scaleX = scale.value
                    // scaleY = scale.value
                }
                // Same as padding(start = dp, end = dp, bottom = dp) with
                // dp = 7 + 27 * scale, but reads the animation during layout instead of
                // recomposing every frame.
                .layout { measurable, constraints ->
                    val dp = (7 + (27 * scale.value)).dp
                    val startPx = dp.roundToPx()
                    val endPx = dp.roundToPx()
                    val bottomPx = dp.roundToPx()
                    val horizontal = startPx + endPx
                    val placeable = measurable.measure(constraints.offset(-horizontal, -bottomPx))
                    val width = constraints.constrainWidth(placeable.width + horizontal)
                    val height = constraints.constrainHeight(placeable.height + bottomPx)
                    layout(width, height) {
                        placeable.placeRelative(startPx, 0)
                    }
                }
                .then(modifier),
            imageQuality = ImageQuality.RAW,
            shadowOverlay = true,
            overlayContent = {
                AnimatedAlbumCoverOverlay(animatedAlbumCoverState)
            }
        )
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayingList(
    shuffleModeEnabledLambda: () -> Boolean,
    shuffleModeOnChanged: (Boolean) -> Unit,
    repeatModeLambda: () -> Int,
    repeatModeOnChanged: (Int) -> Unit,
    thisMusicPlayingLambda: () -> YosMediaItem?,
    // Share of the remaining height the queue takes. The phone layout leaves the rest for the
    // controls below it; the large-landscape side pane has nothing below it.
    listHeightFraction: Float = 0.545f
) {
    val context = LocalContext.current

    Spacer(modifier = Modifier.height(12.dp))

    val musicList = remember("PlayingList_musicList") {
        playingMusicList
    }
    val nextInQueueList = remember("PlayingList_nextInQueueList") {
        MediaController.nextInQueueMusicList
    }
    val scope = rememberCoroutineScope()

    YosWrapper {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(listHeightFraction),
        ) {
            val hide = remember("PlayingList_hide") {
                derivedStateOf {
                    nextInQueueList.value.isEmpty() && musicList.value.isNullOrEmpty()
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 30.dp)
                    .padding(top = 10.dp)
                    .height(65.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Text(
                        text = stringResource(id = R.string.page_library_playlists),
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier/*.padding(top = 10.dp)*/
                    )
                    Text(
                        text = stringResource(
                            id = R.string.page_library_playlists_music_total,
                            nextInQueueList.value.size + (musicList.value?.size ?: 0)
                        ),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .overlayEffect()
                            .alpha(0.35f)
                    )
                }

                Row(
                    modifier = Modifier
                        .overlayEffect()
                        .alpha(0.6f)
                ) {
                    val dp = 36.dp
                    YosWrapper {
                        val shuffleBackgroundAlpha =
                            animateFloatAsState(targetValue = if (shuffleModeEnabledLambda()) 0.9f else 0f)
                        Box(
                            modifier = Modifier
                                .clickable(
                                    onClick = {
                                        Vibrator.click(context)
                                        shuffleModeOnChanged(!shuffleModeEnabledLambda())
                                        scope.launch(Dispatchers.IO) {
                                            MediaController.toggleShuffleMode()
                                        }
                                    },
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() })
                                .size(36.dp)
                                .background(
                                    Color.White.copy(alpha = shuffleBackgroundAlpha.value),
                                    shape = YosRoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            YosWrapper {
                                val shuffleIconTint =
                                    animateColorAsState(targetValue = if (shuffleModeEnabledLambda()) Color.Black else Color.White)
                                Icon(
                                    painterResource(id = R.drawable.ic_nowplaying_shuffle),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(dp),
                                    tint = shuffleIconTint.value
                                )
                            }
                        }
                    }
                    YosWrapper {
                        val repeatHighlight =
                            repeatModeLambda() == REPEAT_MODE_ALL || repeatModeLambda() == REPEAT_MODE_ONE
                        val repeatBackgroundAlpha =
                            animateFloatAsState(targetValue = if (repeatHighlight) 0.9f else 0f)
                        Box(
                            modifier = Modifier
                                .clickable(
                                    onClick = {
                                        Vibrator.click(context)
                                        val targetMode = when (repeatModeLambda()) {
                                            REPEAT_MODE_OFF -> {
                                                REPEAT_MODE_ALL
                                            }

                                            REPEAT_MODE_ALL -> {
                                                REPEAT_MODE_ONE
                                            }

                                            else -> {
                                                REPEAT_MODE_OFF
                                            }
                                        }
                                        mediaControl?.repeatMode = targetMode
                                        mediaControl?.let { YosPlaybackService().setCustomButtons(it) }
                                        repeatModeOnChanged(targetMode)
                                    },
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() })
                                .padding(start = 10.dp)
                                .size(36.dp)
                                .background(
                                    Color.White.copy(alpha = repeatBackgroundAlpha.value),
                                    shape = YosRoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            YosWrapper {
                                AnimatedContent(targetState = repeatModeLambda(), transitionSpec = {
                                    fadeIn() togetherWith fadeOut()
                                }) {
                                    when (it) {
                                        REPEAT_MODE_ONE -> Icon(
                                            painterResource(id = R.drawable.ic_nowplaying_repeatone),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(dp),
                                            tint = animateColorAsState(targetValue = if (repeatHighlight) Color.Black else Color.White).value
                                        )

                                        else -> Icon(
                                            painterResource(id = R.drawable.ic_nowplaying_repeat),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(dp),
                                            tint = animateColorAsState(targetValue = if (repeatHighlight) Color.Black else Color.White).value
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }


            if (hide.value) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_uitabbar_library),
                        contentDescription = null,
                        modifier = Modifier
                            .overlayEffect()
                            .size(70.dp)
                            .alpha(0.6f)
                    )
                    Text(
                        text = stringResource(id = R.string.playlist_unavailable_title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(top = 18.dp, bottom = 12.dp)
                    )
                    YosWrapper {
                        Text(
                            text = stringResource(id = R.string.playlist_unavailable_desc),
                            fontSize = 16.sp,
                            color = Color.White,
                            modifier = Modifier
                                .overlayEffect()
                                .alpha(0.4f)
                        )
                    }
                }
            } else {
                val state = rememberLazyListState(
                    initialFirstVisibleItemIndex = 0,
                    initialFirstVisibleItemScrollOffset = -15
                )
                val nextInQueue = nextInQueueList.value
                val upNext = musicList.value ?: emptyList()
                val nextInQueueKeys = remember(nextInQueue) { queueItemKeys("next", nextInQueue) }
                val upNextKeys = remember(upNext) { queueItemKeys("up", upNext) }
                var draggingQueueItemKey by remember {
                    mutableStateOf<String?>(null)
                }
                val reorderableState = rememberReorderableLazyListState(state) { from, to ->
                    val source = resolveQueueReorderTarget(
                        from.index,
                        nextInQueue.size,
                        upNext.size,
                    ) ?: return@rememberReorderableLazyListState
                    val destination = resolveQueueReorderTarget(
                        to.index,
                        nextInQueue.size,
                        upNext.size,
                    ) ?: return@rememberReorderableLazyListState

                    if (source.nextInQueue != destination.nextInQueue || source.index == destination.index) {
                        return@rememberReorderableLazyListState
                    }

                    Vibrator.click(context)
                    if (source.nextInQueue) {
                        MediaController.moveNextInQueueItemDuringDrag(source.index, destination.index)
                    } else {
                        MediaController.moveUpNextItemDuringDrag(source.index, destination.index)
                    }
                }

                YosWrapper {
                    CompositionLocalProvider(LocalOverscrollConfiguration provides null) {

                        LazyColumn(state = state, modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithCache {
                                val colors = listOf(
                                    Color.Transparent,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Black,
                                    Color.Transparent
                                )
                                val fadeBrush = Brush.verticalGradient(colors)

                                onDrawWithContent {
                                    drawContent()

                                    drawRect(
                                        brush = fadeBrush,
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                            }/*, contentPadding = PaddingValues(vertical = 12.dp)*/
                        ) {
                            item("blank_before") {
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            if (nextInQueue.isNotEmpty()) {
                                item("next_in_queue_header") {
                                    QueueSectionHeader(
                                        title = stringResource(id = R.string.queue_next_in_queue),
                                        onClear = {
                                            scope.launch(Dispatchers.IO) {
                                                MediaController.clearNextInQueue()
                                            }
                                        },
                                    )
                                }

                                itemsIndexed(
                                    nextInQueue,
                                    key = { indexOfMusic, _ -> nextInQueueKeys[indexOfMusic] }
                                ) { indexOfMusic, music ->
                                    val itemKey = nextInQueueKeys[indexOfMusic]

                                    ReorderableItem(reorderableState, key = itemKey) { isDragging ->
                                        QueueMusicListItem(
                                            music = music,
                                            reorderEnabled = nextInQueue.size > 1,
                                            isDragging = isDragging || draggingQueueItemKey == itemKey,
                                            reorderHandleModifier = Modifier.draggableHandle(
                                                onDragStarted = {
                                                    draggingQueueItemKey = itemKey
                                                    Vibrator.longClick(context)
                                                },
                                                onDragStopped = {
                                                    draggingQueueItemKey = null
                                                    Vibrator.click(context)
                                                    scope.launch(Dispatchers.IO) {
                                                        MediaController.saveQueueState()
                                                    }
                                                },
                                            ),
                                            onMoveToNextQueue = null,
                                            onRemove = {
                                                MediaController.removeNextInQueueItem(indexOfMusic)
                                            },
                                        ) {
                                            scope.launch(Dispatchers.IO) {
                                                MediaController.skipToNextInQueueItem(indexOfMusic)
                                            }
                                        }
                                    }
                                }
                            }

                            if (upNext.isNotEmpty()) {
                                item("up_next_header") {
                                    QueueSectionHeader(title = stringResource(id = R.string.queue_up_next))
                                }

                                itemsIndexed(
                                    upNext,
                                    key = { indexOfMusic, _ -> upNextKeys[indexOfMusic] }
                                ) { indexOfMusic, music ->
                                    val itemKey = upNextKeys[indexOfMusic]

                                    ReorderableItem(reorderableState, key = itemKey) { isDragging ->
                                        QueueMusicListItem(
                                            music = music,
                                            reorderEnabled = upNext.size > 1,
                                            isDragging = isDragging || draggingQueueItemKey == itemKey,
                                            reorderHandleModifier = Modifier.draggableHandle(
                                                onDragStarted = {
                                                    draggingQueueItemKey = itemKey
                                                    Vibrator.longClick(context)
                                                },
                                                onDragStopped = {
                                                    draggingQueueItemKey = null
                                                    Vibrator.click(context)
                                                    scope.launch(Dispatchers.IO) {
                                                        MediaController.saveQueueState()
                                                    }
                                                },
                                            ),
                                            onMoveToNextQueue = {
                                                MediaController.moveUpNextToNextQueue(indexOfMusic)
                                            },
                                            onRemove = {
                                                MediaController.removeUpNextItem(indexOfMusic)
                                            },
                                        ) {
                                            scope.launch(Dispatchers.IO) {
                                                MediaController.skipToUpNextItem(indexOfMusic)
                                            }
                                        }
                                    }
                                }
                            }

                            item("blank_after") {
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSectionHeader(
    title: String,
    onClear: (() -> Unit)? = null,
) {
    val context = LocalContext.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 30.dp)
            .padding(top = 12.dp, bottom = 6.dp)
            .overlayEffect(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            modifier = Modifier.weight(1f),
        )

        if (onClear != null) {
            Text(
                text = stringResource(id = R.string.queue_clear),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.64f),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    Vibrator.click(context)
                    onClear()
                },
            )
        }
    }
}

@Composable
private fun QueueMusicListItem(
    music: YosMediaItem,
    reorderEnabled: Boolean,
    isDragging: Boolean,
    reorderHandleModifier: Modifier,
    onMoveToNextQueue: (suspend () -> Boolean)?,
    onRemove: (suspend () -> Boolean)?,
    itemClick: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val addedToQueueToast = stringResource(id = R.string.queue_added_toast)
    var rowWidthPx by remember(music.uri, music.mediaId) {
        mutableFloatStateOf(0f)
    }
    var rowHeightPx by remember(music.uri, music.mediaId) {
        mutableFloatStateOf(0f)
    }
    var swipeOffsetPx by remember(music.uri, music.mediaId) {
        mutableFloatStateOf(0f)
    }
    var deleteHeightPx by remember(music.uri, music.mediaId) {
        mutableFloatStateOf(0f)
    }
    var resetAnimationJob by remember(music.uri, music.mediaId) {
        mutableStateOf<Job?>(null)
    }
    var deleteAnimating by remember(music.uri, music.mediaId) {
        mutableStateOf(false)
    }
    var deleteCollapsing by remember(music.uri, music.mediaId) {
        mutableStateOf(false)
    }

    val swipeRightEnabled = onMoveToNextQueue != null
    val swipeLeftEnabled = onRemove != null
    val triggerOffsetPx = rowWidthPx * 0.20f
    val minSwipeOffsetPx = if (swipeLeftEnabled) -rowWidthPx else 0f
    val maxSwipeOffsetPx = if (swipeRightEnabled) rowWidthPx else 0f
    val absoluteSwipeOffsetPx = if (swipeOffsetPx < 0f) -swipeOffsetPx else swipeOffsetPx
    val swipeProgress = if (rowWidthPx > 0f) {
        (absoluteSwipeOffsetPx / rowWidthPx).coerceIn(0f, 1f)
    } else {
        0f
    }
    val rowHeight = with(density) {
        rowHeightPx.toDp()
    }
    val swipeRevealWidth = with(density) {
        absoluteSwipeOffsetPx.toDp()
    }
    val deleteHeight = with(density) {
        deleteHeightPx.coerceAtLeast(0f).toDp()
    }

    val swipeModifier = if ((swipeRightEnabled || swipeLeftEnabled) && !deleteAnimating) {
        Modifier.draggable(
            orientation = Orientation.Horizontal,
            state = rememberDraggableState { delta ->
                if (rowWidthPx <= 0f || deleteAnimating) {
                    return@rememberDraggableState
                }

                resetAnimationJob?.cancel()

                val wasPastAddThreshold = swipeOffsetPx >= triggerOffsetPx
                val wasPastDeleteThreshold = swipeOffsetPx <= -triggerOffsetPx
                swipeOffsetPx = (swipeOffsetPx + delta).coerceIn(minSwipeOffsetPx, maxSwipeOffsetPx)
                val isPastAddThreshold = swipeOffsetPx >= triggerOffsetPx
                val isPastDeleteThreshold = swipeOffsetPx <= -triggerOffsetPx

                if (wasPastAddThreshold != isPastAddThreshold || wasPastDeleteThreshold != isPastDeleteThreshold) {
                    if (isPastAddThreshold || isPastDeleteThreshold) {
                        Vibrator.longClick(context)
                    } else {
                        Vibrator.click(context)
                    }
                }
            },
            onDragStopped = {
                val shouldMoveToNextQueue = triggerOffsetPx > 0f && swipeOffsetPx >= triggerOffsetPx
                val shouldRemove = triggerOffsetPx > 0f && swipeOffsetPx <= -triggerOffsetPx

                resetAnimationJob?.cancel()
                resetAnimationJob = coroutineScope.launch {
                    if (shouldRemove && onRemove != null) {
                        deleteAnimating = true
                        deleteHeightPx = if (rowHeightPx > 0f) {
                            rowHeightPx
                        } else {
                            with(density) { QueueRowHeight.toPx() }
                        }

                        animate(
                            initialValue = swipeOffsetPx,
                            targetValue = -rowWidthPx,
                            animationSpec = tween(
                                durationMillis = 110,
                                easing = EaseOutQuart,
                            ),
                        ) { value, _ ->
                            swipeOffsetPx = value
                        }

                        swipeOffsetPx = 0f
                        deleteCollapsing = true

                        animate(
                            initialValue = deleteHeightPx,
                            targetValue = 0f,
                            animationSpec = tween(
                                durationMillis = 170,
                                easing = EaseOutQuart,
                            ),
                        ) { value, _ ->
                            deleteHeightPx = value
                        }

                        onRemove.invoke()
                        return@launch
                    }

                    if (shouldMoveToNextQueue && onMoveToNextQueue?.invoke() == true) {
                        Toast.makeText(context, addedToQueueToast, Toast.LENGTH_SHORT).show()
                    }

                    val animationStart = swipeOffsetPx

                    animate(
                        initialValue = animationStart,
                        targetValue = 0f,
                        animationSpec = SpringSpec(
                            dampingRatio = 0.72f,
                            stiffness = 420f,
                            visibilityThreshold = 0.5f,
                        ),
                    ) { value, _ ->
                        swipeOffsetPx = value
                    }

                }
            },
        )
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging || deleteAnimating) 1f else 0f)
            .then(if (deleteCollapsing) Modifier.height(deleteHeight) else Modifier)
            .onSizeChanged {
                rowWidthPx = it.width.toFloat()
                if (!deleteCollapsing) {
                    rowHeightPx = it.height.toFloat()
                }
            }
    ) {
        if (deleteCollapsing) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(deleteHeight)
                    .background(Color(0xFFD32F2F)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_swipe_delete),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
        } else if (swipeRightEnabled && swipeOffsetPx > 0f) {
            Box(
                modifier = Modifier
                    .width(swipeRevealWidth)
                    .height(rowHeight)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_swipe_queue),
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer {
                            val iconScale = 0.82f + (swipeProgress * 0.18f)
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                )
            }
        }

        if (!deleteCollapsing && swipeLeftEnabled && swipeOffsetPx < 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(swipeRevealWidth)
                    .height(rowHeight)
                    .background(Color(0xFFD32F2F)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_swipe_delete),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer {
                            val iconScale = 0.82f + (swipeProgress * 0.18f)
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                )
            }
        }

        if (!deleteCollapsing) {
            SmallMusicListItem(
                music = music,
                reorderEnabled = reorderEnabled,
                isDragging = isDragging,
                modifier = Modifier
                    .graphicsLayer {
                        translationX = swipeOffsetPx
                    }
                    .then(swipeModifier),
                reorderHandleModifier = reorderHandleModifier,
                itemClick = itemClick,
            )
        }
    }
}

@Composable
private fun SmallMusicListItem(
    music: YosMediaItem,
    reorderEnabled: Boolean,
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    reorderHandleModifier: Modifier,
    itemClick: () -> Unit,
) {
    val draggedItemBackground by animateColorAsState(
        targetValue = if (isDragging) { Color.White.copy(alpha = 0.08f) } else { Color.Transparent },
        label = "QueueDraggedItemBackground",
    )
    Surface(
        modifier = modifier
            .height(QueueRowHeight)
            .fillMaxWidth(),
        color = draggedItemBackground,
        contentColor = Color.White,
        shape = QueueDraggingItemShape,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clickable {
                    itemClick()
                }
                .padding(horizontal = 30.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShadowImageWithCache(
                dataLambda = { music.thumb },
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                cornerRadius = 4.dp,
                shadowAlpha = 0f,
                imageQuality = ImageQuality.LOW
            )

            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 14.dp, end = 12.dp)
            ) {
                Text(
                    text = music.title ?: defaultTitle,
                    modifier = Modifier.padding(bottom = 1.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 16.sp,
                    lineHeight = 16.sp,
                )

                Text(
                    text = music.artistsName ?: defaultArtistsName,
                    modifier = Modifier.alpha(0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.5.sp,
                    lineHeight = 11.5.sp,
                )
            }

            if (reorderEnabled) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .then(reorderHandleModifier),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_queue_reorder),
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.34f),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Lyric(
    lrcEntries: () -> List<List<Pair<Float, String>>>,
    lineEndTimes: () -> List<Float>,
    lineTransliterations: () -> List<String?>,
    lineSubtitles: () -> List<String?>,
    isTtmlLyrics: () -> Boolean,
    weightLambda: () -> Boolean,
    translationLambda: () -> Boolean,
    liveTimeActiveLambda: () -> Boolean,
    mainViewModel: MainViewModel,
    mediaViewModel: MediaViewModel,
    onBackClick: () -> Unit,
    // Space above the lyrics. The phone layout adds the status bar height to it; the
    // large-landscape pane already sits below the status bar.
    topSpacing: Dp = 110.dp,
    topSpacingIncludesStatusBar: Boolean = true,
    // Fade the last lines out instead of cutting them off. Used where nothing sits on top of
    // the bottom of the lyrics.
    fadeBottomEdge: Boolean = false
) = YosWrapper {

    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
    ) {
        YosWrapper {
            Spacer(
                modifier = if (topSpacingIncludesStatusBar) {
                    Modifier.statusBarsHeight(topSpacing)
                } else {
                    Modifier.height(topSpacing)
                }
            )

            YosLyricView(
                //mediaViewModel = mediaViewModel,
                lrcEntriesLambda = lrcEntries,
                lineEndTimesLambda = lineEndTimes,
                lineTransliterationsLambda = lineTransliterations,
                lineSubtitlesLambda = lineSubtitles,
                isTtmlLyricsLambda = isTtmlLyrics,
                liveTimeLambda = {
                    (mediaControl?.currentPosition ?: 0).toInt()
                },
                liveTimeActiveLambda = liveTimeActiveLambda,
                mediaEvent = object : YosMediaEvent {
                    override fun onSeek(position: Int) {
                        mediaControl?.seekTo(position.toLong())
                    }
                },
                translationLambda = translationLambda,
                blurLambda = {
                    SettingsLibrary.LyricBlurEffect
                },
                uiConfig = YosUIConfig(
                    noLrcText = stringResource(id = R.string.tip_no_lyrics)
                ),
                weightLambda = weightLambda,
                modifier = Modifier.drawWithCache {
                    // Built once per size / weight change instead of on every frame.
                    // weightLambda() is read here so the cache rebuilds when it flips.
                    val overlayPaint = Paint().apply {
                        blendMode = BlendMode.Plus
                    }
                    val rect = Rect(0f, 0f, size.width, size.height)

                    val colors = if (fadeBottomEdge) {
                        listOf(
                            Color.Transparent,
                            Color(0x59000000),
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color(0x59000000),
                            Color.Transparent
                        )
                    } else if (weightLambda()) {
                        listOf(
                            Color.Transparent,
                            Color(0x59000000),
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color(0x59000000),
                            Color(0x21000000),
                            Color.Transparent,
                            Color.Transparent,
                            Color.Transparent,
                            Color.Transparent,
                            Color.Transparent,
                            Color.Transparent,
                            Color.Transparent,
                            Color.Transparent
                        )
                    } else {
                        listOf(
                            Color.Transparent,
                            Color(0x59000000),
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            /*Color(0xD9000000),
                            Color(0xA6000000),
                            Color(0x73000000),
                            Color(0x59000000),
                            Color(0x3F000000),
                            Color(0x21000000),
                            Color(0x0C000000),*/
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black,
                            Color.Black
                        )
                    }

                    val fadeBrush = Brush.verticalGradient(colors)

                    onDrawWithContent {
                        val canvas = this.drawContext.canvas

                        canvas.saveLayer(rect, overlayPaint)

                        drawContent()

                        drawRect(
                            brush = fadeBrush,
                            blendMode = BlendMode.DstIn
                        )

                        canvas.restore()
                    }
                },
                onBackClick = onBackClick
            )
        }
    }
}

@Composable
private fun ActionButtonsRow(
    navController: NavController,
    onMinimizeNowPlaying: suspend () -> Unit,
    musicPlayingLambda: () -> YosMediaItem?,
) {
    Row(
        modifier = Modifier
            .overlayEffect(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val dp = 28.dp

        val context = LocalContext.current

        // Overflow menu state. The sheet renders only when this is true; the icon
        // swaps to its filled variant while open (PRD §5.1 FR-OM-2).
        val overflowSheetOpen = remember { mutableStateOf(false) }
        // Snapshot of the song that was playing when the sheet was opened
        // (PRD §5.3 FR-OM-8). All actions in the sheet refer to this item.
        val snapshotSong = remember { mutableStateOf<YosMediaItem?>(null) }
        val actionButtonScope = rememberCoroutineScope()

        NowPlayingOverflowSheet(
            isOpen = overflowSheetOpen,
            song = snapshotSong.value,
            navController = navController,
            onOpenLibraryTarget = {
                actionButtonScope.launch {
                    onMinimizeNowPlaying()
                }
                navController.toUI(it.route)
            },
        )

        Box(
            modifier = Modifier
                .clickable(
                    onClick = {
                        //println("收藏 开始")
                        val musicPlaying = musicPlayingLambda()
                        //println("收藏 $musicPlaying")
                        if (musicPlaying != null) {
                            Vibrator.click(context)
                            //println("收藏 切换状态
                            if (musicPlaying.let { FavPlayListLibrary.isFavorite(it) }) {
                                FavPlayListLibrary.removeMusic(musicPlaying)
                            } else {
                                FavPlayListLibrary.addMusic(musicPlaying)
                            }
                            //println("收藏 完毕")
                        }
                    },
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                )
                .size(dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = musicPlayingLambda()?.let { FavPlayListLibrary.isFavorite(it) }
                    ?: false,
                transitionSpec = {
                    fadeIn() togetherWith fadeOut()
                }) {
                if (it) {
                    Icon(
                        painterResource(id = R.drawable.ic_nowplaying_favorited),
                        contentDescription = null,
                        modifier = Modifier
                            .size(dp)
                    )
                } else {
                    Icon(
                        painterResource(id = R.drawable.ic_nowplaying_favorite),
                        contentDescription = null,
                        modifier = Modifier
                            .overlayEffect()
                            .size(dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        // No graphicsLayer rotation here: the underlying drawable
        // (ic_nowplaying_more / _fill) is drawn natively as a horizontal
        // three-dot ellipsis. A previous version applied a 90deg
        // graphicsLayer rotation to a vertical drawable; the rotation
        // changed the visible orientation but not the layout hitbox,
        // shifting the tap target to the right of the icon. Both the
        // drawable and hitbox are now horizontal and aligned.
        Box(
            modifier = Modifier
                .clickable(
                    onClick = {
                        // Snapshot the currently-playing song at open time
                        // (PRD FR-OM-8) and surface the sheet. The sheet wrapper
                        // handles its own haptic on open.
                        snapshotSong.value = musicPlayingLambda()
                        overflowSheetOpen.value = true
                    },
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() })
                .size(dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = overflowSheetOpen.value,
                // Match the Material3 ModalBottomSheet close animation
                // (~300ms) so the icon de-highlights exactly as the sheet
                // finishes sliding away. The default fadeIn/fadeOut uses a
                // spring spec that's noticeably slower than the sheet,
                // which leaves the icon visibly highlighted after the
                // sheet has already closed.
                transitionSpec = {
                    fadeIn(animationSpec = tween(durationMillis = 300)) togetherWith
                        fadeOut(animationSpec = tween(durationMillis = 300))
                }) {
                if (it) {
                    Icon(
                        painterResource(id = R.drawable.ic_nowplaying_more_fill),
                        contentDescription = null,
                        modifier = Modifier
                            .size(dp)
                    )
                } else {
                    Icon(
                        painterResource(id = R.drawable.ic_nowplaying_more),
                        contentDescription = null,
                        modifier = Modifier
                            .overlayEffect()
                            .size(dp)
                    )
                }
            }
        }
    }
}

/**
 * Now Playing overflow menu. Opened from the three-dots icon in [ActionButtonsRow].
 *
 * Per PRD §5.3 FR-OM-8 this composable receives a *snapshot* of the song that
 * was playing when the sheet was opened — it does not re-subscribe to
 * [MediaController.musicPlaying] for the header, so subsequent track changes
 * while the sheet is open do not mutate the displayed song.
 *
 * Layout uses a single bottom sheet that swaps its body between three
 * internal screens (Menu / Playlist picker / Sleep timer). Selecting a row
 * doesn't dismiss + re-open a sub-sheet — the same sheet stays mounted and
 * its content changes in place, avoiding the visible close + reopen
 * animation that two separate sheets would cause.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingOverflowSheet(
    isOpen: MutableState<Boolean>,
    song: YosMediaItem?,
    navController: NavController,
    onOpenLibraryTarget: (OverflowLibraryTarget) -> Unit,
) {
    if (!isOpen.value) return

    var screen by remember { mutableStateOf(OverflowScreen.Menu) }
    val navigationDirection = remember {
        mutableIntStateOf(SheetNavigationForward)
    }

    // Skip the partially-expanded state so the sheet always settles at the
    // height of its current content. The body swaps between screens of
    // very different heights (Menu ~3 rows, SleepTimer ~9 rows); with the
    // default partial state the sheet stays at the previously-settled
    // height and clips the taller content's bottom corners off-screen.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val onDismiss: () -> Unit = {
        isOpen.value = false
        screen = OverflowScreen.Menu
        navigationDirection.intValue = SheetNavigationForward
    }

    YosBottomSheetDialog(
        bottomSheetState = sheetState,
        blurred = true,
        onDismissRequest = onDismiss,
    ) {
        SheetAnimatedContent(
            targetState = screen,
            navigationDirection = navigationDirection.intValue,
            modifier = Modifier.fillMaxWidth(),
            label = "NowPlayingOverflowSheet",
        ) { currentScreen ->
            when (currentScreen) {
                OverflowScreen.Menu -> OverflowMenuBody(
                    song = song,
                    navController = navController,
                    onOpenLibraryTarget = onOpenLibraryTarget,
                    onDismiss = onDismiss,
                    onPickPlaylist = {
                        navigationDirection.intValue = SheetNavigationForward
                        screen = OverflowScreen.Playlist
                    },
                    onPickSleepTimer = {
                        navigationDirection.intValue = SheetNavigationForward
                        screen = OverflowScreen.SleepTimer
                    },
                )

                OverflowScreen.Playlist -> PlayListPickerContent(
                    songToAdd = song,
                    onDone = onDismiss,
                    onBack = {
                        navigationDirection.intValue = SheetNavigationBackward
                        screen = OverflowScreen.Menu
                    },
                )

                OverflowScreen.SleepTimer -> SleepTimerContent(
                    onDone = {},
                    onBack = {
                        navigationDirection.intValue = SheetNavigationBackward
                        screen = OverflowScreen.Menu
                    },
                )
            }
        }
    }
}

private enum class OverflowScreen { Menu, Playlist, SleepTimer }

private enum class OverflowLibraryTarget(val route: String)
{
    Artist(UI.ArtistInfo),
    Album(UI.AlbumInfo),
}

@Composable
private fun OverflowMenuBody(
    song: YosMediaItem?,
    navController: NavController,
    onOpenLibraryTarget: (OverflowLibraryTarget) -> Unit,
    onDismiss: () -> Unit,
    onPickPlaylist: () -> Unit,
    onPickSleepTimer: () -> Unit,
) {
    val addToPlaylistLabel = stringResource(R.string.now_playing_overflow_add_to_playlist)
    val sleepTimerLabel = stringResource(R.string.now_playing_overflow_sleep_timer)

    // PRD FR-OM-13: highlight the Sleep Timer row when a timer is running.
    // No subtitle is shown — only the tint changes.
    val sleepTimerActive = SleepTimer.state.value is SleepTimerState.Active
    val accent = MaterialTheme.colorScheme.primary

    val items = remember(
        addToPlaylistLabel, sleepTimerLabel, sleepTimerActive, accent,
        onPickPlaylist, onPickSleepTimer,
    ) {
        listOf(
            ActionItem(
                iconRes = R.drawable.ic_action_add,
                label = addToPlaylistLabel,
                onClick = onPickPlaylist,
            ),
            ActionItem(
                iconRes = R.drawable.ic_setting_moon,
                label = sleepTimerLabel,
                tint = if (sleepTimerActive) accent else null,
                onClick = onPickSleepTimer,
            ),
        )
    }

    ActionSheetBody(
        header = if (song != null) {
            {
                NowPlayingOverflowHeader(
                    song = song,
                    navController = navController,
                    onOpenLibraryTarget = onOpenLibraryTarget,
                    onDismiss = onDismiss,
                )
            }
        } else null,
        items = items,
    )
}

/**
 * Header row for the Now Playing overflow sheet.
 *
 * 64dp rounded album thumbnail + three lines (title bold, artist, album).
 * Receives a snapshot [song] — content does NOT update if the playing track
 * changes while the sheet is open (PRD §5.3 FR-OM-8).
 */
@Composable
private fun NowPlayingOverflowHeader(
    song: YosMediaItem,
    navController: NavController,
    onOpenLibraryTarget: (OverflowLibraryTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val shape = YosRoundedCornerShape(8.dp)
    val targetArtistNames = remember(song) {
        song.artistsList.orEmpty().filter { it.isNotBlank() }
    }
    val targetAlbumName = remember(song) {
        song.album?.takeIf { it.isNotBlank() }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(song.thumb)
                .crossfade(true)
                .build(),
            contentDescription = null,
            modifier = Modifier
                .size(64.dp)
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    clip = true
                    this.shape = shape
                },
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title.orEmpty(),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (targetArtistNames.isNotEmpty()) {
                val artistAnnotatedText = remember(targetArtistNames) {
                    buildAnnotatedString {
                        targetArtistNames.forEachIndexed { index, artistName ->
                            pushStringAnnotation(tag = "artist", annotation = artistName)
                            append(artistName)
                            pop()
                            if (index < targetArtistNames.lastIndex) {
                                append("、")
                            }
                        }
                    }
                }

                ClickableText(
                    text = artistAnnotatedText,
                    style = androidx.compose.ui.text.TextStyle(
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    modifier = Modifier.padding(top = 3.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    onClick = { offset ->
                        val artistName = artistAnnotatedText
                            .getStringAnnotations(tag = "artist", start = offset, end = offset)
                            .firstOrNull()
                            ?.item
                            ?: return@ClickableText

                        LibraryObject.setTargetArtistName(artistName)
                        LibraryObject.setArtistSongsSearchOnOpen(false)
                        navController.markNextNavigationFromNowPlaying()
                        onDismiss()
                        onOpenLibraryTarget(OverflowLibraryTarget.Artist)
                    },
                )
            } else if (!song.artists.isNullOrBlank()) {
                Text(
                    text = song.artists,
                    fontSize = 13.5.sp,
                    modifier = Modifier
                        .padding(top = 3.dp)
                        .alpha(0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!song.album.isNullOrBlank()) {
                Text(
                    text = song.album,
                    fontSize = 12.5.sp,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .alpha(0.5f)
                        .clickable(
                            enabled = targetAlbumName != null,
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) {
                            val albumName = targetAlbumName ?: return@clickable
                            LibraryObject.setTargetAlbumName(albumName)
                            navController.markNextNavigationFromNowPlaying()
                            onDismiss()
                            onOpenLibraryTarget(OverflowLibraryTarget.Album)
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PlayingBar(
    modifier: Modifier,
    navController: NavController,
    onMinimizeNowPlaying: suspend () -> Unit,
    albumUrlLambda: () -> Uri?,
    musicPlayingLambda: () -> YosMediaItem?,
    onAlbumClick: () -> Unit
) = YosWrapper {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.5.dp)
            .padding(top = 22.dp)
            .height(70.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        ShadowImageWithCache(
            dataLambda = albumUrlLambda, contentDescription = null, modifier = modifier
                .size(69.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {
                        onAlbumClick()
                    }), cornerRadius = 5.dp,
            imageQuality = ImageQuality.LOW,
            shadowType = ShadowType.Small,
            shadowOverlay = true
        )
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 12.dp, end = 15.dp)
        ) {
            Text(
                text = musicPlayingLambda()?.title ?: defaultTitle,/*
                fontWeight = FontWeight.Bold,*/
                fontSize = 16.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                lineHeight = 16.5.sp
            )
            Text(
                text = musicPlayingLambda()?.artistsName
                    ?: defaultArtistsName,
                fontSize = 15.sp,
                modifier = Modifier.overlayEffect(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Color.White.copy(alpha = 0.35f)
            )
        }

        YosWrapper {
            ActionButtonsRow(navController, onMinimizeNowPlaying, musicPlayingLambda)
        }
    }

}

@Composable
fun RowScope.AirPlay() {
    val contextCompose = LocalContext.current
    val bluetoothAdapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
    val connectedDevices =
        remember("AirPlay_connectedDevices") { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    val audioDeviceName = remember("AirPlay_audioDeviceName") { mutableStateOf("") }
    val showName = remember("AirPlay_showName") { mutableStateOf(false) }

    YosWrapper {
        DisposableEffect(Unit) {
            val filter = IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED).apply {
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction("yos.music.player.BLUETOOTH_STATUS_REFRESH")
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val action = intent?.action
                    if (action == BluetoothDevice.ACTION_ACL_CONNECTED || action == BluetoothDevice.ACTION_ACL_DISCONNECTED || action == "yos.music.player.BLUETOOTH_STATUS_REFRESH") {
                        if (ActivityCompat.checkSelfPermission(
                                contextCompose,
                                Manifest.permission.BLUETOOTH_CONNECT
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            return
                        }
                        connectedDevices.value =
                            bluetoothAdapter?.bondedDevices?.toList() ?: emptyList()

                        val thisName =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                connectedDevices.value.firstOrNull { it.bluetoothClass.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO && it.isConnected() }?.alias
                            } else {
                                connectedDevices.value.firstOrNull { it.bluetoothClass.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO && it.isConnected() }?.name
                            }
                        showName.value = thisName != null
                        if (thisName != null) {
                            audioDeviceName.value = thisName.trim()
                        }
                    }
                }
            }
            // Use ContextCompat to handle the Android-14+ requirement that
            // registerReceiver carry an explicit export flag, transparently
            // on older API levels. Mirrors the existing TIRAMISU branch's
            // RECEIVER_EXPORTED choice to preserve behavior.
            ContextCompat.registerReceiver(
                contextCompose,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )

            if (ActivityCompat.checkSelfPermission(
                    contextCompose,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                connectedDevices.value = bluetoothAdapter?.bondedDevices?.toList() ?: emptyList()
                val thisName =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        connectedDevices.value.firstOrNull { it.bluetoothClass.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO && it.isConnected() }?.alias
                    } else {
                        connectedDevices.value.firstOrNull { it.bluetoothClass.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO && it.isConnected() }?.name
                    }
                showName.value = thisName != null
                if (thisName != null) {
                    audioDeviceName.value = thisName.trim()
                }
            }

            onDispose {
                runCatching {
                    contextCompose.unregisterReceiver(receiver)
                }
            }
        }
    }

    YosWrapper {
        val context = LocalContext.current

        val systemMediaControlResolver = SystemMediaControlResolver(context)

        Column(
            modifier = Modifier
                .heightIn(min = 53.dp)
                .navigationBarsHeight(48.dp)
                .weight(1f)
                .clickable(
                    onClick = {
                        systemMediaControlResolver.intentSystemMediaDialog()
                    },
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(targetState = showName.value, transitionSpec = {
                    (scaleIn(initialScale = 0.3f) + fadeIn()).togetherWith(
                        scaleOut(
                            targetScale = 0.3f
                        ) + fadeOut()
                    )
                }, contentAlignment = Alignment.Center) {
                    if (it) {
                        Icon(
                            painterResource(id = R.drawable.ic_earphone),
                            contentDescription = null,
                            modifier = Modifier
                                .size(27.dp)
                        )
                    } else {
                        Icon(
                            painterResource(id = R.drawable.ic_nowplaying_airplay),
                            contentDescription = null,
                            modifier = Modifier
                                .size(21.5.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(showName.value, enter = scaleIn(initialScale = 0.3f) + fadeIn(), exit = scaleOut(
                targetScale = 0.3f
            ) + fadeOut()) {
                Text(
                    text = audioDeviceName.value,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    lineHeight = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun BluetoothDevice.isConnected(): Boolean {
    return runCatching {
        val isConnectedMethod =
            BluetoothDevice::class.java.getMethod("isConnected")
        isConnectedMethod.isAccessible = true
        isConnectedMethod.invoke(this) as Boolean
    }.getOrDefault(false)
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerControl(
    isPlayingLambda: () -> Boolean,
    isPlayingOnChanged: (Boolean) -> Unit,
    onPrevious: () -> Unit,
    onStatus: (Boolean) -> Unit,
    onNext: () -> Unit,
    onSeek: (Float) -> Unit,
    onLyrics: () -> Unit,
    onPlaylist: () -> Unit,
    nowPage: () -> String,
    onSlider: () -> Unit,
    onWhile: suspend () -> Unit,
    modifier: Modifier
) {
    val playingDuration = rememberSaveable(key = "PlayerControl_playingDuration") {
        mutableLongStateOf(0L)
    }
    val playingPosition = rememberSaveable(key = "PlayerControl_playingPosition") {
        mutableLongStateOf(0L)
    }
    val context = LocalContext.current
    val playedTime = rememberSaveable(key = "PlayerControl_playedTime") { mutableStateOf("0:00") }
    val remainingTime =
        rememberSaveable(key = "PlayerControl_remainingTime") { mutableStateOf("-0:00") }
    val sliderPosition = remember("PlayerControl_sliderPosition") { mutableFloatStateOf(0f) }
    val isSliding = remember("PlayerControl_isSliding") {
        mutableStateOf(false)
    }

    YosWrapper {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 25.dp)
                .padding(bottom = 15.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            YosWrapper {
                // 启动作用
                YosWrapper {
                    val lifecycleState =
                        LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()

                    LaunchedEffect(Unit) {
                        var lastPosition = 0L
                        while (true) {
                            //isPlaying.value = /*mediaControl?.isPlaying ?: false*/ FadeExo.targetStatus != 0
                            if (lifecycleState.value.isAtLeast(Lifecycle.State.RESUMED)) {
                                playingDuration.longValue = mediaControl?.duration ?: 0
                                playingPosition.longValue = mediaControl?.currentPosition ?: 0

                                if (!isSliding.value && playingDuration.longValue > 0L) {
                                    val totalSeconds =
                                        playingPosition.longValue.coerceAtLeast(0) / 1000
                                    if (totalSeconds != lastPosition) {
                                        playedTime.value = formatTime(totalSeconds)

                                        sliderPosition.floatValue =
                                            playingPosition.longValue.coerceAtLeast(0).toFloat()

                                        val remainingSeconds =
                                            playingDuration.longValue.coerceAtLeast(0) / 1000 - totalSeconds
                                        remainingTime.value = "-${formatTime(remainingSeconds)}"
                                        lastPosition = totalSeconds
                                    }
                                }

                                onWhile()
                            }

                            delay(1000)
                        }
                    }
                }

                // 进度条
                YosWrapper {
                    //println("重组：控制区域内部 - 进度条")
                    Slider(
                        value = sliderPosition.floatValue,
                        onValueChange = { newValue ->
                            isSliding.value = true

                            sliderPosition.floatValue = newValue
                            val newTotalSeconds = newValue.toLong() / 1000
                            playedTime.value = formatTime(newTotalSeconds)

                            val newRemainingSeconds =
                                playingDuration.longValue / 1000 - newTotalSeconds
                            remainingTime.value = "-${formatTime(newRemainingSeconds)}"

                            onSlider()
                        },
                        onValueChangeFinished = {
                            Vibrator.longClick(context)
                            onSeek(sliderPosition.floatValue)
                            isSliding.value = false
                        },
                        valueRange = 0f..playingDuration.longValue.toFloat().coerceAtLeast(0f),
                        colors = SliderDefaults.colors(
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color(0x0DFFFFFF)
                        ),
                        modifier = Modifier
                            .overlayEffect()
                            .alpha(0.45f)
                            .height(14.dp),
                        thumb = {
                        },
                        track = {
                            Track(
                                activeFraction = {
                                    sliderPosition.floatValue / playingDuration.longValue
                                }, height = 7.dp
                            )
                        }
                    )
                }

                // 控制按钮&进度文本
                YosWrapper {
                    //println("重组：控制区域内部 - 控制按钮&进度文本")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp, horizontal = 7.dp)
                            .height(22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = playedTime.value,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.3.sp,
                                color = Color.White.copy(alpha = 0.3f),
                                modifier = Modifier.overlayEffect()
                            )
                            Text(
                                text = remainingTime.value,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.3.sp,
                                color = Color.White.copy(alpha = 0.3f),
                                modifier = Modifier.overlayEffect()
                            )
                        }

                        MusicQualityIndicator()
                    }


                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(61.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = ripple(bounded = false),
                                        onClick = {
                                            Vibrator.click(context)
                                            onPrevious()
                                        }),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painterResource(id = R.drawable.ic_nowplaying_rewind),
                                    contentDescription = "Previous",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(43.dp))

                            Box(
                                modifier = Modifier
                                    .size(58.5.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = ripple(bounded = false),
                                        onClick = {
                                            Vibrator.click(context)
                                            isPlayingOnChanged(!isPlayingLambda())
                                            onStatus(isPlayingLambda())
                                        }),
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(targetState = isPlayingLambda(), transitionSpec = {
                                    (scaleIn(initialScale = 0.3f) + fadeIn()).togetherWith(
                                        scaleOut(
                                            targetScale = 0.3f
                                        ) + fadeOut()
                                    )
                                }) {
                                    if (it) {
                                        Icon(
                                            painterResource(id = R.drawable.ic_nowplaying_pause),
                                            contentDescription = "Pause",
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(10.dp)
                                        )
                                    } else {
                                        Icon(
                                            painterResource(id = R.drawable.ic_nowplaying_play),
                                            contentDescription = "Play",
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(9.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(43.dp))
                            Box(
                                modifier = Modifier
                                    .size(61.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = ripple(bounded = false),
                                        onClick = {
                                            Vibrator.click(context)
                                            onNext()
                                        }),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painterResource(id = R.drawable.ic_nowplaying_fforward),
                                    contentDescription = "Next",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 音量调节
            YosWrapper {
                if (SettingsLibrary.NowPlayingShowVolumeBar) {
                    VolumeSlider(context = context, onSlider)
                }
            }

            // 底部 歌词&播放列表
            YosWrapper {
                //println("重组：控制区域内部 - 底部栏")
                Row(
                    modifier = Modifier
                        .overlayEffect()
                        .fillMaxWidth()
                        .alpha(0.4f),
                    horizontalArrangement = Arrangement.Center
                ) {
                    val dp = 32.dp
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .weight(1f)
                            .clickable(
                                onClick = { onLyrics() },
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() }),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = nowPage() == Lyric,
                            transitionSpec = {
                                fadeIn() togetherWith fadeOut()
                            }) {
                            if (it) {
                                Icon(
                                    painterResource(id = R.drawable.ic_nowplaying_lyricson),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(dp)
                                )
                            } else {
                                Icon(
                                    painterResource(id = R.drawable.ic_nowplaying_lyrics),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(0.1f))

                    AirPlay()

                    Spacer(modifier = Modifier.weight(0.1f))

                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .weight(1f)
                            .clickable(
                                onClick = { onPlaylist() },
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() }),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = nowPage() == PlayingList,
                            transitionSpec = {
                                fadeIn() togetherWith fadeOut()
                            }) {
                            if (it) {
                                Icon(
                                    painterResource(id = R.drawable.ic_nowplaying_queueon),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(dp)
                                )
                            } else {
                                Icon(
                                    painterResource(id = R.drawable.ic_nowplaying_queue),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(dp)
                                )
                            }
                        }
                    }
                }
            }

            // 边距填充
            // 为显示设备名称，迁移到 AirPlay 底部处理
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VolumeSlider(context: Context, onSlider: () -> Unit) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    val sliderPosition =
        remember("VolumeSlider_sliderPosition") { mutableFloatStateOf(currentVolume / maxVolume.toFloat()) }
    val sliding = remember("VolumeSlider_sliding") {
        mutableStateOf(false)
    }

    val volumeChangeReceiver = remember("VolumeSlider_volumeChangeReceiver") {
        VolumeChangeReceiver { newVolume ->
            sliderPosition.floatValue = newVolume / maxVolume.toFloat()
        }
    }
    val intentFilter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")

    DisposableEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(
                volumeChangeReceiver,
                intentFilter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            context.registerReceiver(volumeChangeReceiver, intentFilter)
        }

        onDispose {
            context.unregisterReceiver(volumeChangeReceiver)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(end = 1.5.dp)
            .padding(horizontal = 8.dp)
            .padding(top = 4.dp, bottom = 2.5.dp)
            .overlayEffect()
            .alpha(0.45f)
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_nowplaying_volume),
            contentDescription = "Mute",
            modifier = Modifier.size(20.dp)
        )

        YosWrapper {
            val animatedProgress = if (sliding.value) {
                sliderPosition
            } else {
                animateFloatAsState(
                    targetValue = sliderPosition.floatValue,
                    animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
                    visibilityThreshold = 0.0001f
                )
            }

            Slider(
                value = (animatedProgress.value * maxVolume),
                onValueChange = { newValue ->
                    sliding.value = true
                    sliderPosition.floatValue = newValue / maxVolume
                    val volume = newValue.toInt()
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                    onSlider()
                },
                valueRange = 0f..maxVolume.toFloat(),
                colors = SliderDefaults.colors(
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color(0x0DFFFFFF)
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 1.5.dp, end = 5.dp),
                thumb = {
                },
                track = {
                    Track(
                        activeFraction = { animatedProgress.value }, height = 7.dp
                    )
                },
                onValueChangeFinished = {
                    Vibrator.longClick(context)
                    sliding.value = false
                }
            )
        }
        Icon(
            painter = painterResource(id = R.drawable.ic_nowplaying_volume_full),
            contentDescription = "Max Volume",
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Slider track. [activeFraction] is read only while drawing, so progress updates redraw the
 * Canvas instead of recomposing it. The active range always starts at 0 and there are no ticks.
 */
@Composable
private fun Track(
    activeFraction: () -> Float,
    modifier: Modifier = Modifier,
    height: Dp
) = YosWrapper {
    val inactiveTrackColor = Color.White.copy(alpha = 0.5f)
    val activeTrackColor = Color.White
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val sliderLeft = Offset(0f, center.y)
        val sliderRight = Offset(size.width, center.y)
        val sliderStart = if (isRtl) sliderRight else sliderLeft
        val sliderEnd = if (isRtl) sliderLeft else sliderRight
        val trackStrokeWidth = height.toPx()
        drawLine(
            inactiveTrackColor,
            sliderStart,
            sliderEnd,
            trackStrokeWidth,
            StrokeCap.Round
        )
        val sliderValueEnd = Offset(
            sliderStart.x +
                    (sliderEnd.x - sliderStart.x) * activeFraction(),
            center.y
        )

        val sliderValueStart = sliderStart

        drawLine(
            activeTrackColor,
            sliderValueStart,
            sliderValueEnd,
            trackStrokeWidth,
            StrokeCap.Round
        )
    }
}

fun formatTime(seconds: Long): String {
    val minutes = seconds / 60
    val secs = seconds % 60
    return "$minutes:${if (secs < 10) "0$secs" else "$secs"}"
}
