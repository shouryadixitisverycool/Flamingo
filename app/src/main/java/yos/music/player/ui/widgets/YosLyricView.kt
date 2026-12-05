package yos.music.player.ui.widgets

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOutQuad
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import yos.music.player.code.utils.lrc.YosLyricText
import yos.music.player.code.utils.lrc.YosMediaEvent
import yos.music.player.code.utils.lrc.YosUIConfig
import yos.music.player.code.utils.others.Vibrator
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.objects.MainViewModelObject
import yos.music.player.data.objects.MediaViewModelObject
import yos.music.player.ui.theme.LyricFonts
import yos.music.player.ui.widgets.basic.YosWrapper
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.ceil

val yosEasing = CubicBezierEasing(0.75f, 0.0f, 0.25f, 1.0f)

/**
 * YosLyricView 主控件
 * @param lrcEntriesLambda 处理完毕的 Lrc 文本
 * @param liveTimeLambda 当前歌曲进度
 * @param mediaEvent YosLyricView 媒体事件
 * @param translationLambda 是否开启翻译
 * @param blurLambda 是否启用模糊效果
 * @param uiConfig YosLyricView UI 控制，仅管理在日常使用中不经常调节的选项
 */
@Composable
fun YosLyricView(
    //mediaViewModel: MediaViewModel,
    lrcEntriesLambda: () -> List<List<Pair<Float, String>>>,
    lineEndTimesLambda: () -> List<Float> = { emptyList() },
    lineTransliterationsLambda: () -> List<String?> = { emptyList() },
    lineSubtitlesLambda: () -> List<String?> = { emptyList() },
    lineBackgroundsLambda: () -> List<List<Pair<Float, String>>?> = {
        MediaViewModelObject.lyricLineBackgrounds
    },
    isTtmlLyricsLambda: () -> Boolean = { false },
    liveTimeLambda: () -> Int,
    liveTimeActiveLambda: () -> Boolean = { true },
    mediaEvent: YosMediaEvent,
    translationLambda: () -> Boolean = { true },
    blurLambda: () -> Boolean = { false },
    //animationConfig: YosAnimationConfig = YosAnimationConfig(),
    uiConfig: YosUIConfig = YosUIConfig(),
    weightLambda: () -> Boolean,
    modifier: Modifier,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val mainTextBasicColor = Color(uiConfig.mainTextBasicColor)
    val subTextBasicColor = Color(uiConfig.subTextBasicColor)
    //Color(0xFF919191)
    val otherSideForLines = MediaViewModelObject.otherSideForLines

    val lrcEntries = lrcEntriesLambda()
    val lineEndTimes = lineEndTimesLambda()
    val lineTransliterations = lineTransliterationsLambda()
    val lineSubtitles = lineSubtitlesLambda()
    val lineBackgrounds = lineBackgroundsLambda()
    val isTtmlLyrics = isTtmlLyricsLambda()

    //val thisLyricLines = MediaViewModelObject.mainLyricLines
    if (lrcEntries.isEmpty() || otherSideForLines.isEmpty() /*|| thisLyricLines.isEmpty()*/) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxHeight(if (weightLambda()) 0.56f else 1f)
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }) {
                    onBackClick()
                }
        ) {
            Text(
                text = uiConfig.noLrcText,
                fontSize = 18.sp,
                color = Color(uiConfig.mainTextBasicColor)
            )
        }
    } else {
        val scrollState = rememberLazyListState()
        val currentLyricIndex =
            remember("YosLyricView_currentLyricIndex") { MainViewModelObject.syncLyricIndex }
        val ttmlLiveTime = remember("YosLyricView_ttmlLiveTime") {
            mutableIntStateOf(liveTimeLambda())
        }
        val liveTimeActive = rememberUpdatedState(liveTimeActiveLambda)

        YosWrapper {
            LaunchedEffect(isTtmlLyrics, lrcEntries) {
                if (isTtmlLyrics) {
                    pumpLiveTime({ liveTimeActive.value() }) {
                        ttmlLiveTime.intValue = liveTimeLambda()
                    }
                }
            }
        }

        val focusedLyricIndices = remember(
            "YosLyricView_focusedLyricIndices",
            isTtmlLyrics,
            lrcEntries,
            lineEndTimes
        ) {
            derivedStateOf {
                if (!isTtmlLyrics) {
                    return@derivedStateOf listOf(currentLyricIndex.intValue)
                }

                val liveTime = ttmlLiveTime.intValue
                val activeIndices = lrcEntries.mapIndexedNotNull { index, line ->
                    val lineStart = line.firstOrNull()?.first ?: return@mapIndexedNotNull null
                    val lineEnd = lineEndTimes.getOrNull(index)
                        ?: lrcEntries.getOrNull(index + 1)?.firstOrNull()?.first
                        ?: lineStart

                    if (liveTime >= lineStart && liveTime < lineEnd.coerceAtLeast(lineStart + 1f)) {
                        index
                    } else {
                        null
                    }
                }

                activeIndices.ifEmpty {
                    if (currentLyricIndex.intValue >= 0) listOf(currentLyricIndex.intValue) else emptyList()
                }
            }
        }

        val focusedLyricAnchorIndex = remember(
            "YosLyricView_focusedLyricAnchorIndex",
            focusedLyricIndices
        ) {
            derivedStateOf {
                focusedLyricIndices.value.firstOrNull() ?: currentLyricIndex.intValue
            }
        }
        val blankSpacer: (LazyListScope.() -> Unit) = {
            item {
                Box(
                    modifier = Modifier
                        .height(uiConfig.blankHeight.dp)
                ) {
                }
            }
        }
        //val coroutineScope = rememberCoroutineScope()
        val enableLyricScroll = remember("YosLyricView_enableLyricScroll") {
            mutableStateOf(true)
        }

        val height = rememberSaveable(key = "YosLyricView_height") { mutableIntStateOf(0) }

        val targetWeight = 0.0618f
        val targetOffset = rememberSaveable(height.intValue, key = "YosLyricView_targetOffset") {
            //println("计算边距使用：${height.intValue}")
            //println("计算边距为：${height.intValue * targetWeight}")
            height.intValue * targetWeight
        }
        // 顶部边距

        val measurer = rememberTextMeasurer(
            cacheSize = 32
        )

        val visibleItems = remember("YosLyricView_visibleItems") {
            derivedStateOf {
                scrollState.layoutInfo.visibleItemsInfo
            }
        }
        // Keyed on the anchor state, which is a new object when the lyrics change.
        val targetItem = remember("YosLyricView_targetItem", focusedLyricAnchorIndex) {
            derivedStateOf {
                visibleItems.value.find {
                    it.index == focusedLyricAnchorIndex.value + 1
                }
            }
        }
        val currentOffset = remember("YosLyricView_currentOffset", targetItem, targetOffset) {
            derivedStateOf {
                targetItem.value?.offset ?: targetOffset.toInt()
            }
        }
        val scrollDistance = remember("YosLyricView_scrollDistance", currentOffset, targetOffset) {
            derivedStateOf {
                currentOffset.value - targetOffset
            }
        }
        // Shared by every line; previously each item mapped visibleItemsInfo on every frame.
        // Keyed on the anchor state: it is a new state object when the lyrics change.
        val showStateAnimationShared = remember("YosLyricView_showStateAnimation", focusedLyricAnchorIndex) {
            derivedStateOf {
                val anchor = focusedLyricAnchorIndex.value
                (anchor >= 0 && scrollState.layoutInfo.visibleItemsInfo.any { it.index - 1 == anchor }) && enableLyricScroll.value
            }
        }
        val supportBlur = rememberSaveable(key = "supportBlur") {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        }

        val isUserScrolling = remember { mutableStateOf(false) }
        val nestedScrollConnection = remember {
            @Stable
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    isUserScrolling.value = true
                    return Offset.Zero
                }

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity
                ): Velocity {
                    isUserScrolling.value = false
                    return super.onPostFling(consumed, available)
                }
            }
        }

        val wave = remember(lrcEntries) { LyricWave() }
        // Wakes the wave driver below when a new wave starts.
        val waveGeneration = remember(wave) { mutableIntStateOf(0) }

        YosWrapper {
            LaunchedEffect(wave) {
                // collect, not collectLatest: a running loop already picks up new waves, and
                // restarting it could drop a frame's scroll.
                snapshotFlow { waveGeneration.intValue }.collect {
                    while (wave.isRunning) {
                        val now = withFrameNanos { it }
                        val delta = wave.scrollDelta(now)
                        if (delta != 0f) {
                            try {
                                scrollState.scrollBy(delta)
                            } catch (e: CancellationException) {
                                // A drag took over the list (higher scroll priority). Drop the
                                // wave and keep the driver alive for the next one.
                                if (!currentCoroutineContext().isActive) throw e
                                wave.clear()
                            }
                        }
                    }
                }
            }
        }

        YosWrapper {
            LaunchedEffect(isUserScrolling.value) {
                if (isUserScrolling.value) {
                    wave.clear()
                    enableLyricScroll.value = false
                } else {
                    delay(1600)
                    enableLyricScroll.value = true
                }
            }
        }

        YosWrapper {
            LazyColumn(
                state = scrollState,
                contentPadding = PaddingValues(vertical = 16.dp),/*
            verticalArrangement = Arrangement.spacedBy(5.dp),*/
                modifier =
                modifier
                    .fillMaxSize()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }) {
                        onBackClick()
                    }
                    .nestedScroll(nestedScrollConnection)
                    .onSizeChanged {
                        if (height.intValue == 0 && it.height != 0) {
                            height.intValue = it.height
                            //println("计算歌词视图高度：${height.intValue}")
                        }
                    }
            ) {
                //println("重组：歌词列表")
                blankSpacer()
                itemsIndexed(
                    items = lrcEntries,
                    key = { _, lines -> lines }/*,
                contentType = { _, _ -> "YosLyricView_item" }*/
                ) { index, lines ->
                    val isCurrent = remember(lines) {
                        derivedStateOf {
                            focusedLyricIndices.value.contains(index)
                        }
                    }

                    val isTop = remember(lines) {
                        derivedStateOf {
                            index == (focusedLyricAnchorIndex.value - 1)
                        }
                    }

                    val showStateAnimation = showStateAnimationShared

                    val isLyricEmpty = rememberSaveable(lines) {
                        mutableStateOf(
                            lines.all { it.second.isBlank() }
                        )
                    }

                    key(lines) {
                        val translation = remember(
                            index,
                            lines,
                            isTtmlLyrics,
                            translationLambda(),
                            lineTransliterations,
                            lineSubtitles
                        ) {
                            if (isTtmlLyrics) {
                                val secondaryText = if (translationLambda()) {
                                    lineSubtitles.getOrNull(index)
                                } else {
                                    lineTransliterations.getOrNull(index)
                                }
                                secondaryText?.ifBlank { null }
                            } else {
                                val str = lines.last().second
                                str.ifBlank { null }
                            }
                        }

                        val blur = remember(index) {
                            derivedStateOf {
                                if (!showStateAnimation.value || focusedLyricIndices.value.contains(index) || !blurLambda() || !supportBlur) {
                                    0f
                                } else {
                                    (abs(index - focusedLyricAnchorIndex.value) * 2.5f).coerceAtMost(
                                        8f
                                    )
                                }
                            }
                        }

                        val otherSide = remember(index) {
                            otherSideForLines.getOrElse(index) { false }
                        }

                        // Read in composition, not in remember: the list is a state list whose
                        // instance never changes, so a remember key wouldn't see new lyrics.
                        val background = lineBackgrounds.getOrNull(index)
                            ?.takeIf { bg -> bg.any { it.second.isNotBlank() } }

                        YosWrapper {
                            LyricItem(
                                // Placement offset rather than a graphicsLayer translation:
                                // Compose recycles layers, and a recycled layer that kept this
                                // translation left some main lines drawn over their background
                                // line.
                                modifier = Modifier.offset {
                                    IntOffset(
                                        0,
                                        wave.offsetFor(index, wave.frameNanos.longValue).roundToInt()
                                    )
                                },
                                isCurrentLambda = {
                                    isCurrent.value
                                },
                                isTopLambda = {
                                    isTop.value
                                },
                                mainLyric = lines.dropLast(1),
                                background = background,
                                translation = translation,
                                showTranslation = if (isTtmlLyrics) translation != null else translationLambda(),
                                //mainTextSize = uiConfig.mainTextSize,
                                subTextSize = uiConfig.subTextSize,
                                blur = { blur.value },
                                mainTextBasicColor = mainTextBasicColor,
                                subTextBasicColor = subTextBasicColor,
                                otherSide = otherSide,
                                liveTimeLambda = liveTimeLambda,
                                liveTimeActiveLambda = { liveTimeActive.value() },
                                measurer = measurer,
                                isLyricEmpty = { isLyricEmpty.value },
                                nextTime = {
                                    if (index + 1 > lrcEntries.size - 1) {
                                        0f
                                    } else {
                                        lrcEntries[(index + 1)].first().first
                                    }
                                }
                            ) {
                                Vibrator.doubleClick(context)
                                currentLyricIndex.intValue = index
                                mediaEvent.onSeek(lines.first().first.toInt())
                            }
                        }
                    }

                }
                blankSpacer()
                item("extra_blank") {
                    Spacer(modifier = Modifier.height(500.dp))
                }
            }
        }

        YosWrapper {
            //val lifecycleState = LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
            LaunchedEffect(focusedLyricAnchorIndex.value, translationLambda()) {
                try {
                    if (enableLyricScroll.value) {
                        if (
                            try {
                                if (focusedLyricAnchorIndex.value - 1 < 0) false
                                else (
                                        (lrcEntries[(focusedLyricAnchorIndex.value - 1)].all { it.second.isBlank() })
                                        /*&&
                                        (lrcEntries[(currentLyricIndex.intValue).coerceAtLeast(
                                            0
                                        )].first().first - lrcEntries[(currentLyricIndex.intValue - 1)].first().first > 900f)*/)
                                // 这里有一个特殊的更改，因为AppleMusic歌词转过来会有两个连续一样的时间轴，在LrcFactory有更改，下面的那个900不用管
                                // 已经作了规范处理

                            } catch (_: Exception) {
                                false
                            }
                        ) {
                            return@LaunchedEffect
                        }

                        if (targetItem.value != null /*|| lifecycleState.value.isAtLeast(Lifecycle.State.RESUMED)*/) {
                            val now = withFrameNanos { it }
                            // The layout already reflects the scroll applied so far; take out
                            // what earlier waves still owe so they aren't counted twice.
                            val distance = scrollDistance.value - wave.remainingScroll()
                            wave.start(distance, focusedLyricAnchorIndex.value, now)
                            waveGeneration.intValue++
                        } else {
                            wave.clear()
                            scrollState.animateScrollToItem(
                                index = (focusedLyricAnchorIndex.value
                                        /** 2*/
                                        /** 2*/
                                        + 1).coerceAtLeast(0),
                                scrollOffset = -targetOffset.toInt()
                            )
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }

        YosWrapper {
            //val lifecycleState = LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
            LaunchedEffect(Unit) {
                try {
                    if (currentLyricIndex.intValue != -1) {
                        return@LaunchedEffect
                    }
                    val liveTime = liveTimeLambda()
                    val nextIndex = lrcEntries.indexOfFirst { line ->
                        line.first().first > liveTime
                    }

                    if (nextIndex != -1 && nextIndex - 1 != currentLyricIndex.intValue) {
                        scrollState.scrollToItem(
                            index = (nextIndex).coerceAtLeast(0),
                            scrollOffset = -targetOffset.toInt()
                        )
                        currentLyricIndex.intValue = nextIndex - 1
                    } else if (nextIndex == -1 && currentLyricIndex.intValue != lrcEntries.size - 1) {
                        scrollState.scrollToItem(
                            index = (lrcEntries.size).coerceAtLeast(0),
                            scrollOffset = -targetOffset.toInt()
                        )
                        currentLyricIndex.intValue = lrcEntries.size - 1
                    }
                } catch (_: Exception) {
                }

            }
        }
    }
}

@Composable
fun Float.toDp(): Dp {
    val density = LocalDensity.current
    return (this / density.density).dp
}

/**
 * Measures [text] as one paragraph and sizes itself to the text's visual bounds.
 *
 * The paragraph direction comes from the text ([isRtl]) and the alignment is absolute
 * ([alignRight]), so Arabic or Hebrew lines are shaped and measured as RTL and don't depend on
 * the app's locale. [draw] gets the layout and the offset to draw it at so its visible part
 * starts at x = 0.
 */
@Composable
private fun Line(
    text: String,
    style: TextStyle,
    isRtl: Boolean,
    alignRight: Boolean,
    measurer: TextMeasurer,
    modifier: Modifier,
    viewAlign: Alignment.Horizontal,
    draw: CacheDrawScope.(TextLayoutResult, Offset) -> DrawResult
) =
    YosWrapper {
        val lineStyle = remember(style, isRtl, alignRight) {
            style.copy(
                textAlign = if (alignRight) TextAlign.Right else TextAlign.Left,
                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
            )
        }

        // Written during measure, read while drawing, so a new layout rebuilds the draw cache.
        val measured = remember { mutableStateOf<MeasuredLine?>(null) }

        Column(
            horizontalAlignment = viewAlign,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
        ) {
            // The line has no child content, so a plain Layout that measures the text is
            // enough; SubcomposeLayout only added a subcomposition per line.
            Layout(
                modifier = modifier.drawWithCache {
                    val line = measured.value
                    if (line == null) {
                        onDrawWithContent { }
                    } else {
                        draw(line.layout, line.origin)
                    }
                }
            ) { _, constraints ->
                val measureResult = measurer.measure(
                    text = text,
                    style = lineStyle,
                    constraints = Constraints(
                        minWidth = 0,
                        maxWidth = constraints.maxWidth,
                    ),
                    layoutDirection = LayoutDirection.Ltr
                )

                val height = (lineStyle.lineHeight * measureResult.lineCount).roundToPx()

                // Visual extent of the lines. For RTL text the last logical character is the
                // leftmost glyph, so measuring up to it (as before) cut lines short.
                var left = Float.POSITIVE_INFINITY
                var right = Float.NEGATIVE_INFINITY
                for (line in 0 until measureResult.lineCount) {
                    left = minOf(left, measureResult.getLineLeft(line))
                    right = maxOf(right, measureResult.getLineRight(line))
                }
                if (left > right) {
                    left = 0f
                    right = 0f
                }
                val width = ceil(right - left).toInt().coerceIn(0, constraints.maxWidth)

                val line = MeasuredLine(measureResult, Offset(-left, 0f))
                // Not observed: reading the state here would make every write schedule
                // another measure.
                Snapshot.withoutReadObservation {
                    if (measured.value != line) measured.value = line
                }

                layout(
                    constraints.constrainWidth(width),
                    constraints.constrainHeight(height)
                ) {}
            }
        }
    }

val easing: Easing = EaseInOutQuad

/**
 * One lyric line, word-synced or not. [segments] is (begin, "") followed by one (end, text)
 * pair per word. Used for the main line and for the background-vocal line under it.
 */
@Composable
private fun SyllableLine(
    segments: List<Pair<Float, String>>,
    style: TextStyle,
    isRtl: Boolean,
    alignRight: Boolean,
    viewAlign: Alignment.Horizontal,
    measurer: TextMeasurer,
    isCurrentLambda: () -> Boolean,
    liveTime: () -> Int,
    /** Non-current word-synced lines show as sung once the clock passes this time. */
    highlightAfter: Float,
    modifier: Modifier
) {
    val focusedColor = Color(0xFFFFFFFF)
    val unfocusedColor = Color(0x2EFFFFFF)
    val focusedSolidBrush = SolidColor(focusedColor)
    val unfocusedSolidBrush = SolidColor(unfocusedColor)

    val text = remember(segments) { YosLyricText.lineText(segments) }
    val isLineSynced = remember(segments) {
        segments.all { it.first == segments.firstOrNull()?.first }
    }
    val showHighLight = remember(segments, highlightAfter) {
        derivedStateOf { isLineSynced || liveTime() >= highlightAfter }
    }

    Line(
        text = text,
        style = style,
        isRtl = isRtl,
        alignRight = alignRight,
        measurer = measurer,
        modifier = modifier,
        viewAlign = viewAlign
    ) { measureResult, origin ->
        if (isLineSynced) {
            // 当不是逐字时
            // 不论情况全高亮
            return@Line onDrawWithContent {
                drawText(
                    textLayoutResult = measureResult,
                    color = focusedColor,
                    topLeft = origin
                )
            }
        }

        if (!isCurrentLambda()) {
            // 是逐字 但不是当前行
            // 是否已播放完？
            return@Line if (showHighLight.value) {
                onDrawWithContent {
                    drawText(
                        textLayoutResult = measureResult,
                        color = focusedColor,
                        topLeft = origin - Offset(0F, WordLiftPx)
                    )
                }
            } else {
                onDrawWithContent {
                    drawText(
                        textLayoutResult = measureResult,
                        color = unfocusedColor,
                        topLeft = origin
                    )
                }
            }
        }

        // 以下为逐字处理
        // The whole line is laid out once and drawn as shaped text; each word is drawn by
        // clipping that layout to the word's bounds. Drawing characters one by one broke
        // Arabic letter joining and RTL order. Geometry is built here once per layout;
        // anything that depends on the clock is computed while drawing.
        val words = buildWordGeometry(measureResult, segments)
        val fadePx = WordFadeWidth.toPx()

        onDrawBehind {
            val now = liveTime().toFloat()
            words.fastForEach { word ->
                val duration = word.endTime - word.startTime
                val progress = if (duration <= 0f) {
                    if (now >= word.endTime) 1f else 0f
                } else {
                    ((now - word.startTime) / duration).coerceIn(0f, 1f)
                }
                val lift = WordLiftPx * easing.transform(progress)
                val topLeft = origin - Offset(0f, lift)

                word.pieces.fastForEach { piece ->
                    val span = piece.toFraction - piece.fromFraction
                    val local = if (span <= 0f) {
                        if (progress >= piece.toFraction) 1f else 0f
                    } else {
                        ((progress - piece.fromFraction) / span).coerceIn(0f, 1f)
                    }
                    val brush = when {
                        local <= 0f -> unfocusedSolidBrush
                        local >= 1f -> focusedSolidBrush
                        else -> sweepBrush(piece, local, fadePx, focusedColor, unfocusedColor)
                    }
                    // Piece bounds are in layout coordinates; shift them to where the
                    // layout is drawn.
                    clipRect(
                        left = piece.clipLeft + origin.x,
                        // The clip moves up with the lifted text, so a lifted word on a
                        // wrapped line neither loses its top nor catches the line below.
                        top = piece.clipTop - lift,
                        right = piece.clipRight + origin.x,
                        bottom = piece.clipBottom - lift
                    ) {
                        // alpha = 1f is needed: with the default (NaN) a gradient brush keeps
                        // the alpha the shared text paint got from the last solid-color draw,
                        // so a word mid-sweep drew dimmer than the unsung words around it.
                        drawText(
                            textLayoutResult = measureResult,
                            brush = brush,
                            topLeft = topLeft,
                            alpha = 1f
                        )
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun LazyItemScope.LyricItem(
    modifier: Modifier = Modifier,
    isCurrentLambda: () -> Boolean,
    isTopLambda: () -> Boolean,
    mainLyric: List<Pair<Float, String>>,
    background: List<Pair<Float, String>>? = null,
    translation: String?,
    showTranslation: Boolean,
    //mainTextSize: Int,
    subTextSize: Int,
    blur: () -> Float,
    /*showBlur: Boolean,*/
    mainTextBasicColor: Color,
    subTextBasicColor: Color,
    measurer: TextMeasurer,
    isLyricEmpty: () -> Boolean,
    nextTime: () -> Float,
    otherSide: Boolean,
    liveTimeLambda: () -> Int,
    liveTimeActiveLambda: () -> Boolean = { true },
    onClick: () -> Unit
) {
    // Lines follow their text direction: RTL lyrics sit on the right, LTR on the left, and a
    // duet's second voice (otherSide) takes the opposite side.
    val isRtlText = remember(mainLyric) { YosLyricText.isRtl(YosLyricText.lineText(mainLyric)) }
    val alignRight = isRtlText != otherSide
    val viewAlign = if (alignRight) AbsoluteAlignment.Right else AbsoluteAlignment.Left

    val isNotOneByOne = rememberSaveable(mainLyric) {
        mutableStateOf(
            mainLyric.all { it.first == mainLyric.firstOrNull()?.first }
        )

    }

    // The background line follows the main line: it is word-synced only when the main line is.
    // In a line-timed file, a timed background span would otherwise sweep as one word and stay
    // fully lit after its line has passed.
    val backgroundSegments = remember(background, mainLyric) {
        when {
            background == null -> null
            isNotOneByOne.value -> background.map { background.first().first to it.second }
            else -> background
        }
    }
    val backgroundIsWordSynced = backgroundSegments != null &&
        backgroundSegments.any { it.first != backgroundSegments.first().first }

    val liveTime = remember(mainLyric) { mutableIntStateOf(liveTimeLambda()) }

    YosWrapper {
        val launch = remember(mainLyric, backgroundIsWordSynced) {
            derivedStateOf {
                isLyricEmpty() || !isNotOneByOne.value || backgroundIsWordSynced
            }
        }
        if (launch.value) {
            val active = rememberUpdatedState(liveTimeActiveLambda)
            // Keyed on the state it writes, which is replaced when the line changes.
            LaunchedEffect(liveTime) {
                pumpLiveTime({ active.value() }) {
                    liveTime.intValue = liveTimeLambda()
                }
            }
        }
    }

    YosWrapper {
        Column(
            modifier
                .padding(horizontal = 9.dp),
            horizontalAlignment = viewAlign
        ) {
            val otherSideAnimate = if (alignRight) {
                TransformOrigin(1f, 0.25f)
            } else {
                TransformOrigin(0f, 0.25f)
            }
            //println("重组：倒计时 "+ mainLyric.isBlank()+ " "+ isCurrentLambda() + " " + (progress() != 0f))

            val otherSideTransformOrigin =
                if (alignRight) TransformOrigin(
                    1f,
                    0.5f
                ) else TransformOrigin(
                    0f,
                    0.5f
                )

            val tweenSpecWithDelay: AnimationSpec<Float> = remember(mainLyric) {
                TweenSpec(
                    durationMillis = 270,
                    easing = yosEasing,
                    delay = /*45*/ /*115*/ 110
                )
            }

            val tweenSpecWithoutDelay: AnimationSpec<Float> = remember(mainLyric) {
                TweenSpec(durationMillis = /*270*/ 300, easing = yosEasing,delay = 45)
            }

            val scale = animateFloatAsState(
                targetValue = if (isCurrentLambda()) 1.005f else 1f,
                animationSpec = if (isCurrentLambda()) tweenSpecWithDelay else tweenSpecWithoutDelay
            )

            val cardPadding = if (alignRight) {
                Modifier.absolutePadding(left = 28.dp)
            } else {
                Modifier.absolutePadding(right = 28.dp)
            }

            if (isLyricEmpty()) {
                Column(Modifier.animateContentSize()) {
                    val percent = remember(mainLyric) {
                        derivedStateOf {
                            val m = mainLyric.first().first
                            /*(if ((nextTime() - m) < 900f) {
                                0f
                            } else {
                                */((liveTime.intValue - m).coerceAtLeast(0f) / (nextTime() - m))
                            /*})*/.coerceAtMost(1f)
                        }
                    }
                    val show = remember(mainLyric) {
                        derivedStateOf { (isLyricEmpty() && isCurrentLambda() && percent.value != 0f) }
                    }
                    AnimatedVisibility(
                        show.value,
                        enter = fadeIn(animationSpec = TweenSpec(
                            durationMillis = 550,
                            easing = yosEasing,
                            delay = 300
                        )) + scaleIn(
                            initialScale = 0.85f,
                            transformOrigin = otherSideAnimate,
                            animationSpec = TweenSpec(
                                durationMillis = 550,
                                easing = yosEasing,
                                delay = 300
                            )
                        ),
                        exit = fadeOut() + scaleOut(
                            targetScale = 0.85f,
                            transformOrigin = otherSideAnimate,
                            animationSpec = TweenSpec(
                                durationMillis = 340,
                                easing = yosEasing
                            )
                        )
                    ) {
                        YosWrapper {
                            LyricCard(
                                { scale.value },
                                cardPadding,
                                otherSideTransformOrigin,
                                viewAlign,
                                //{ otherSideThisLine },
                                //onClick
                            ) {

                                Column(
                                    Modifier
                                        .padding(start = 20.dp, end = 20.dp)
                                        .padding(top = 8.dp, bottom = 10.dp),
                                    horizontalAlignment = viewAlign
                                ) {
                                    CountdownAnimation(
                                        { percent.value },
                                        colorLambda = { mainTextBasicColor })
                                }

                            }
                        }
                    }
                }
            } else {
                YosWrapper {
                    LyricCard(
                        { scale.value },
                        cardPadding,
                        otherSideTransformOrigin,
                        viewAlign,
                        //{ otherSideThisLine },
                        //onClick
                    ) {

                        val blurValue = animateDpAsState(
                            blur().dp, SnapSpec(delay = if (isTopLambda()) 260 else 0)
                        )

                        val blurModifier = remember(mainLyric) {
                            derivedStateOf {
                                val thisBlur = blur()
                                if (thisBlur == 0f) {
                                    Modifier
                                } else {
                                    Modifier.blur(
                                        blurValue.value,
                                        /*thisBlur.dp*/
                                        edgeTreatment = BlurredEdgeTreatment.Unbounded,
                                    )
                                }
                            }
                        }

                        YosWrapper {
                            Column(
                                Modifier
                                    .then(blurModifier.value)
                                    .fillMaxWidth(),
                                horizontalAlignment = viewAlign
                            ) {
                                val textAlign = if (alignRight) TextAlign.Right else TextAlign.Left

                                val alphaTweenSpecWithDelay: AnimationSpec<Float> =
                                    remember(mainLyric) {
                                        TweenSpec(
                                            durationMillis = 350,
                                            easing = yosEasing,
                                            delay = 145
                                        )
                                    }

                                val alphaTweenSpecWithoutDelay: AnimationSpec<Float> =
                                    remember(mainLyric) {
                                        TweenSpec(
                                            durationMillis = 350,
                                            easing = yosEasing,
                                            delay = 80
                                        )
                                    }

                                val thisAlphaAnimated = animateFloatAsState(
                                    targetValue = if (isCurrentLambda()) /*0.78f*/ 1f else 0.14f,
                                    animationSpec = if (isCurrentLambda()) alphaTweenSpecWithDelay else alphaTweenSpecWithoutDelay
                                )

                                val clickSource = remember { MutableInteractionSource() }

                                YosWrapper {
                                    val thisAlpha = remember(mainLyric) {
                                        derivedStateOf {
                                            if (isNotOneByOne.value) {
                                                thisAlphaAnimated.value
                                            } else {
                                                1f
                                            }
                                        }
                                    }

                                    val otherSidePadding = remember(mainLyric, alignRight) {
                                        if (alignRight) {
                                            Modifier.absolutePadding(
                                                left = 20.dp,
                                                right = if (mainLyric.last().second.endsWith("：")) 3.dp else 20.dp
                                            )
                                        } else {
                                            Modifier.absolutePadding(
                                                left = 20.dp,
                                                right = 20.dp
                                            )
                                        }
                                    }

                                    val highlightAfter = remember(mainLyric, translation) {
                                        val highlightIndex = (mainLyric.size - if (translation != null && mainLyric.size >= 3) 3 else 1)
                                            .coerceIn(0, mainLyric.lastIndex)
                                        mainLyric[highlightIndex].first
                                    }

                                    val hasArabic = remember(mainLyric) {
                                        mainLyric.any { LyricFonts.containsArabic(it.second) }
                                    }
                                    val lineBaseStyle =
                                        if (hasArabic) MainTextStyle else mainTextStyleNoArabicState.value

                                    SyllableLine(
                                        segments = mainLyric,
                                        style = lineBaseStyle,
                                        isRtl = isRtlText,
                                        alignRight = alignRight,
                                        viewAlign = viewAlign,
                                        measurer = measurer,
                                        isCurrentLambda = isCurrentLambda,
                                        liveTime = { liveTime.intValue },
                                        highlightAfter = highlightAfter,
                                        modifier = Modifier
                                            .graphicsLayer {
                                                this.alpha = thisAlpha.value
                                                compositingStrategy =
                                                    CompositingStrategy.ModulateAlpha
                                            }
                                            .padding(vertical = 4.dp)
                                            .then(otherSidePadding)
                                            .clickable(
                                                indication = null,
                                                interactionSource = clickSource
                                            ) {
                                                onClick()
                                            }
                                    )
                                }

                                if (background != null) {
                                    YosWrapper {
                                        // Background vocals: a smaller line under the main one
                                        // with its own word timing, as Apple Music shows them.
                                        val backgroundIsRtl = remember(background) {
                                            YosLyricText.isRtl(YosLyricText.lineText(background))
                                        }
                                        // A word-synced background colors its own words; any
                                        // other background dims with the line, like a
                                        // line-synced main line.
                                        val backgroundAlpha = remember(background, backgroundIsWordSynced) {
                                            derivedStateOf {
                                                if (backgroundIsWordSynced) 1f else thisAlphaAnimated.value
                                            }
                                        }
                                        val backgroundStyle = remember(MainTextStyle) {
                                            MainTextStyle.copy(
                                                fontSize = BackgroundFontSize,
                                                lineHeight = BackgroundLineHeight
                                            )
                                        }

                                        SyllableLine(
                                            segments = backgroundSegments ?: background,
                                            style = backgroundStyle,
                                            isRtl = backgroundIsRtl,
                                            // The block sits on the main line's side; wrapped
                                            // lines of a background in the other direction
                                            // follow its own direction.
                                            alignRight = if (backgroundIsRtl == isRtlText) alignRight else backgroundIsRtl,
                                            viewAlign = viewAlign,
                                            measurer = measurer,
                                            isCurrentLambda = isCurrentLambda,
                                            liveTime = { liveTime.intValue },
                                            highlightAfter = background.last().first,
                                            modifier = Modifier
                                                .graphicsLayer {
                                                    this.alpha = backgroundAlpha.value
                                                    compositingStrategy =
                                                        CompositingStrategy.ModulateAlpha
                                                }
                                                .padding(top = 2.dp, bottom = 4.dp)
                                                .absolutePadding(left = 20.dp, right = 20.dp)
                                                .clickable(
                                                    indication = null,
                                                    interactionSource = clickSource
                                                ) {
                                                    onClick()
                                                }
                                        )
                                    }
                                }

                                YosWrapper {
                                    AnimatedVisibility(showTranslation && translation != null) {
                                        translation?.let {
                                            val translationAlpha = animateFloatAsState(
                                                targetValue = if (isCurrentLambda()) 0.5f else 0.14f,
                                                animationSpec = if (isCurrentLambda()) alphaTweenSpecWithDelay else alphaTweenSpecWithoutDelay
                                            )

                                            Text(
                                                text = it,
                                                fontSize = subTextSize.sp,
                                                color = subTextBasicColor,
                                                fontFamily = LyricFonts.family(
                                                    FontWeight.Normal,
                                                    includeArabicFallback = LyricFonts.containsArabic(it)
                                                ),
                                                fontWeight = FontWeight.Normal,
                                                modifier = Modifier
                                                    .graphicsLayer {
                                                        this.alpha =
                                                            translationAlpha.value
                                                        compositingStrategy =
                                                            CompositingStrategy.ModulateAlpha
                                                    }
                                                    .absolutePadding(left = 20.dp, right = 20.dp)
                                                    .padding(top = 5.dp),
                                                lineHeight = (subTextSize + 5).sp,
                                                letterSpacing = 0.3.sp,
                                                textAlign = textAlign
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricCard(
    scale: () -> Float,
    cardPadding: Modifier,
    otherSideTransformOrigin: TransformOrigin,
    viewAlign: Alignment.Horizontal,
    //otherSideThisLine: () -> Boolean,
    //onClick: () -> Unit,
    content: @Composable () -> Unit,
) =
    YosWrapper {
        Column(
            modifier = Modifier
                .graphicsLayer {
                    //compositingStrategy = CompositingStrategy.ModulateAlpha
                    val scaleValue = scale()
                    scaleX = scaleValue
                    scaleY = scaleValue
                    transformOrigin = otherSideTransformOrigin
                }
                .fillMaxWidth()
                .then(cardPadding)
                .padding(top = 9.dp, bottom = 9.dp),
            horizontalAlignment = viewAlign
        ) {
            content()
        }
    }

@Composable
fun CountdownAnimation(progress: () -> Float, colorLambda: () -> Color) {
    val infiniteTransition = rememberInfiniteTransition()
    val scale = infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = yosEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    Box(
        modifier = Modifier.graphicsLayer {
            //compositingStrategy = CompositingStrategy.Offscreen
            scaleX = scale.value
            scaleY = scale.value
            alpha = 0.8f
        },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 5.dp)
        ) {
            for (i in 1..3) {
                val average = 1f / 3f
                val beforePadding = (i-1) * average

                // Same as background(color, CircleShape), but progress() is read while
                // drawing, so lyric clock ticks don't recompose this composable.
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .drawWithCache {
                            val outline = CircleShape.createOutline(size, layoutDirection, this)
                            onDrawBehind {
                                val thisPercent = (progress() - beforePadding) / ((i * average) - beforePadding)
                                val alpha = 0.2f + (0.8f * thisPercent).coerceIn(0f, 0.8f)
                                drawOutline(outline, colorLambda().copy(alpha = alpha))
                            }
                        }
                )
            }
        }
    }
}


// Rebuilt when the font, weight or line-balance setting changes, so those apply without a restart.
private fun buildMainTextStyle(includeArabicFallback: Boolean): TextStyle {
    val weight = when (SettingsLibrary.LyricFontWeight) {
        "Thin" -> FontWeight.Thin
        "ExtraLight" -> FontWeight.ExtraLight
        "Light" -> FontWeight.Light
        "Regular" -> FontWeight.Normal
        "Medium" -> FontWeight.Medium
        "SemiBold" -> FontWeight.SemiBold
        "Bold" -> FontWeight.Bold
        "ExtraBold" -> FontWeight.ExtraBold
        "Black" -> FontWeight.Black
        else -> FontWeight.ExtraBold
    }
    return TextStyle(
        fontSize = 30.5.sp,
        lineHeight = 40.5.sp,
        fontFamily = LyricFonts.family(weight, includeArabicFallback),
        fontWeight = weight,
        letterSpacing = 0.05.sp,
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None
        ),
        lineBreak = LineBreak(
            strategy = if (SettingsLibrary.LyricLineBalance) LineBreak.Strategy.Balanced else LineBreak.Strategy.Simple,
            LineBreak.Strictness.Default,
            LineBreak.WordBreak.Default
        )
    )
}

private val mainTextStyleState = derivedStateOf { buildMainTextStyle(includeArabicFallback = true) }
private val mainTextStyleNoArabicState = derivedStateOf { buildMainTextStyle(includeArabicFallback = false) }

val MainTextStyle: TextStyle
    get() = mainTextStyleState.value

/** Raise of a word once it has been sung, in px (unchanged from the per-character renderer). */
private const val WordLiftPx = 4f

/** Width of the soft edge between sung and unsung text. */
private val WordFadeWidth = 10.dp

private val BackgroundFontSize = 19.sp
private val BackgroundLineHeight = 27.5.sp

/** A measured lyric line and the offset that puts its leftmost glyph at x = 0. */
private data class MeasuredLine(val layout: TextLayoutResult, val origin: Offset)

/**
 * Part of a word on one visual line. Bounds are in text-layout coordinates; the clip edges are
 * pushed out on the outside of a line so glyph overhangs at line ends aren't cut.
 */
private class WordPiece(
    val left: Float,
    val right: Float,
    val isRtl: Boolean,
    val clipLeft: Float,
    val clipTop: Float,
    val clipRight: Float,
    val clipBottom: Float,
    /** Share of the word's progress this piece covers, in logical order. */
    val fromFraction: Float,
    val toFraction: Float
)

private class WordGeometry(
    val startTime: Float,
    val endTime: Float,
    val pieces: List<WordPiece>
)

private const val ClipOutside = 100_000f

/** How close two character boxes must be, in px, to count as touching. */
private const val PieceTouchSlop = 0.5f

/**
 * Splits each timed word of [segments] into per-line pieces with visual bounds taken from the
 * shaped [layout], so highlighting works for RTL and mixed-direction text.
 */
private fun buildWordGeometry(
    layout: TextLayoutResult,
    segments: List<Pair<Float, String>>
): List<WordGeometry> {
    class RawPiece(val line: Int, val left: Float, val right: Float, val isRtl: Boolean)
    class RawWord(val startTime: Float, val endTime: Float, val pieces: List<RawPiece>)

    val textLength = layout.layoutInput.text.length
    val rawWords = ArrayList<RawWord>()
    var offset = 0
    segments.fastForEachIndexed { index, segment ->
        val length = segment.second.length
        if (length == 0) return@fastForEachIndexed
        val start = offset
        val end = (offset + length).coerceAtMost(textLength)
        offset += length

        // A piece is a run of characters that sit next to each other on one visual line in one
        // direction. In mixed-direction text a word's characters (its leading space, say) can
        // land on the far side of another run; one box around them all would cover that run too.
        val pieces = ArrayList<RawPiece>(1)
        var pieceLine = -1
        var pieceRtl = false
        var left = 0f
        var right = 0f
        for (charIndex in start until end) {
            val box = layout.getBoundingBox(charIndex)
            if (box.width <= 0f) continue
            val line = layout.getLineForOffset(charIndex)
            val isRtl = layout.getBidiRunDirection(charIndex) == ResolvedTextDirection.Rtl
            val joinsPiece = pieceLine == line && pieceRtl == isRtl &&
                box.left <= right + PieceTouchSlop && box.right >= left - PieceTouchSlop
            if (joinsPiece) {
                left = minOf(left, box.left)
                right = maxOf(right, box.right)
            } else {
                if (pieceLine >= 0) pieces += RawPiece(pieceLine, left, right, pieceRtl)
                pieceLine = line
                pieceRtl = isRtl
                left = box.left
                right = box.right
            }
        }
        if (pieceLine >= 0) pieces += RawPiece(pieceLine, left, right, pieceRtl)

        val previousTime = if (index == 0) segment.first else segments[index - 1].first
        rawWords += RawWord(previousTime, segment.first, pieces)
    }

    // Outermost piece edges per visual line, so clips there can extend past the line.
    val lineCount = layout.lineCount
    val lineMinLeft = FloatArray(lineCount) { Float.POSITIVE_INFINITY }
    val lineMaxRight = FloatArray(lineCount) { Float.NEGATIVE_INFINITY }
    rawWords.fastForEach { word ->
        word.pieces.fastForEach { piece ->
            lineMinLeft[piece.line] = minOf(lineMinLeft[piece.line], piece.left)
            lineMaxRight[piece.line] = maxOf(lineMaxRight[piece.line], piece.right)
        }
    }

    return rawWords.map { word ->
        val totalWidth = word.pieces.sumOf { (it.right - it.left).toDouble() }.toFloat()
        var consumed = 0f
        WordGeometry(
            startTime = word.startTime,
            endTime = word.endTime,
            pieces = word.pieces.map { piece ->
                val width = piece.right - piece.left
                val from = if (totalWidth > 0f) consumed / totalWidth else 0f
                consumed += width
                val to = if (totalWidth > 0f) consumed / totalWidth else 1f
                WordPiece(
                    left = piece.left,
                    right = piece.right,
                    isRtl = piece.isRtl,
                    clipLeft = if (piece.left <= lineMinLeft[piece.line]) -ClipOutside else piece.left,
                    clipTop = if (piece.line == 0) -ClipOutside else layout.getLineTop(piece.line),
                    clipRight = if (piece.right >= lineMaxRight[piece.line]) ClipOutside else piece.right,
                    clipBottom = if (piece.line == lineCount - 1) ClipOutside else layout.getLineBottom(piece.line),
                    fromFraction = from,
                    toFraction = to
                )
            }
        )
    }
}

/**
 * Gradient for a word piece that is partly sung: sung color behind the edge and unsung ahead of
 * it, sweeping right to left for RTL runs. Coordinates are in text-layout space, which is what
 * drawText uses for the brush.
 */
private fun sweepBrush(
    piece: WordPiece,
    progress: Float,
    fadePx: Float,
    focusedColor: Color,
    unfocusedColor: Color
): Brush {
    val width = piece.right - piece.left
    val fade = minOf(fadePx, width / 2f).coerceAtLeast(0.5f)
    val travel = width + fade * 2f
    return if (piece.isRtl) {
        val edge = piece.right + fade - travel * progress
        Brush.horizontalGradient(
            colors = listOf(focusedColor, unfocusedColor),
            startX = edge + fade,
            endX = edge - fade
        )
    } else {
        val edge = piece.left - fade + travel * progress
        Brush.horizontalGradient(
            colors = listOf(focusedColor, unfocusedColor),
            startX = edge - fade,
            endX = edge + fade
        )
    }
}

/**
 * Lyric clock pump. While [active] is true, [update] runs once per frame; otherwise every
 * [HiddenLiveTimeIntervalMillis] ms, so state that drives layout (focused line, countdown
 * cards) stays roughly current while hidden. [update] also runs right away on every
 * visibility change, so the position is correct on the first visible frame.
 */
private suspend fun pumpLiveTime(active: () -> Boolean, update: () -> Unit) {
    snapshotFlow { active() }.collectLatest { visible ->
        update()
        if (visible) {
            while (true) {
                withFrameMillis { update() }
            }
        } else {
            while (true) {
                delay(HiddenLiveTimeIntervalMillis)
                update()
            }
        }
    }
}

private const val HiddenLiveTimeIntervalMillis = 250L
