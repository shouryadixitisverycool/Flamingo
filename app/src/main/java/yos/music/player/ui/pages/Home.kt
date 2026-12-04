package yos.music.player.ui.pages

import android.graphics.drawable.Drawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.navigation.NavController
import coil.imageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import yos.music.player.R
import yos.music.player.code.ListenHistoryManager
import yos.music.player.code.ListenStatsManager
import yos.music.player.code.MediaController
import yos.music.player.code.utils.others.BitmapResolver
import yos.music.player.data.libraries.FavPlayListLibrary
import yos.music.player.data.libraries.MusicLibrary
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.YourMix
import yos.music.player.data.libraries.artistsList
import yos.music.player.data.libraries.artistsName
import yos.music.player.data.libraries.defaultAlbum
import yos.music.player.data.libraries.defaultArtists
import yos.music.player.data.libraries.defaultArtistsName
import yos.music.player.data.libraries.defaultTitle
import yos.music.player.data.models.ImageViewModel
import yos.music.player.data.models.YourMixState
import yos.music.player.ui.UI
import yos.music.player.ui.theme.YosRoundedCornerShape
import yos.music.player.ui.toUI
import yos.music.player.ui.widgets.basic.ProfileButton
import yos.music.player.ui.widgets.effects.imageResolve
import yos.music.player.ui.widgets.basic.Title
import yos.music.player.ui.widgets.basic.YosWrapper
import java.util.TimeZone
import kotlin.random.Random

@Composable
fun Home(
    navController: NavController,
    imageViewModel: ImageViewModel
) = Title(
    title = stringResource(id = R.string.page_home_title),
        rightIconContent = {
            ProfileButton { navController.toUI(UI.Settings.Main) }
        },
        content = {
            item("YourMixCard") {
                YourMixCard(imageViewModel)
            }
            item("RecentlyPlayedCard") {
                RecentlyPlayedCard()
            }
        })

/** Artwork width of a Home card; the artwork is square. */
private val HomeCardWidth = 268.dp

/** Recently Played sits below Your Mix and uses smaller cards. */
private val RecentlyPlayedCardWidth = 220.dp

/** Title and subtitle band under the artwork. */
private val HomeCardCaptionHeight = 86.dp

/** Gap between cards in a pager. */
private val HomeCardSpacing = 10.dp

/** How long the mix waits for saved listening history before building without it. */
private const val HISTORY_LOAD_WAIT_MS = 3_000L

@Composable
fun YourMixCard(imageViewModel: ImageViewModel) {
    val musicList = runCatching { MusicLibrary.songs }.getOrDefault(emptyList())
    if (musicList.isEmpty()) {return}

    // Cached on the view model, so the mix stays put while the app is open.
    val mixState = imageViewModel.yourMixState.value
    val visibleMix = remember(mixState.songs, musicList) {
        MusicLibrary.songsForUris(mixState.songs.mapNotNull { it.uri })
    }

    val historyLoaded = ListenStatsManager.isLoaded.value && ListenHistoryManager.isLoaded.value
    val historyEnabled = SettingsLibrary.ListenHistory
    val statsResetVersion = ListenStatsManager.statsResetVersion.intValue
    val recentEmpty = ListenHistoryManager.recentlyPlayedSongs.value.isEmpty()

    val hasCachedMix = visibleMix.isNotEmpty()
    val historyInvalidated = hasCachedMix && (
        mixState.builtWithHistoryEnabled != historyEnabled ||
            (historyEnabled && mixState.builtStatsResetVersion != statsResetVersion) ||
            (mixState.builtUsingRecent && recentEmpty)
        )
    val lateHistoryLoad = hasCachedMix && !mixState.builtWithLoadedHistory && historyLoaded && !mixState.playedFromMix
    val needsBuild = !hasCachedMix || historyInvalidated || lateHistoryLoad

    YosWrapper {
        LaunchedEffect(needsBuild, historyEnabled, historyInvalidated, statsResetVersion) {
            if (!needsBuild) return@LaunchedEffect
            val isLateLoadOnly = hasCachedMix && !historyInvalidated
            // Building before saved history loads would hand a returning user the new-user mix.
            if (SettingsLibrary.ListenHistory &&
                (!ListenStatsManager.isLoaded.value || !ListenHistoryManager.isLoaded.value)
            ) {
                withTimeoutOrNull(HISTORY_LOAD_WAIT_MS) {
                    snapshotFlow {
                        !SettingsLibrary.ListenHistory ||
                            (ListenStatsManager.isLoaded.value && ListenHistoryManager.isLoaded.value)
                    }.first { it }
                }
            }
            val currentLibrary = runCatching { MusicLibrary.songs }.getOrDefault(emptyList())
            if (currentLibrary.isEmpty()) return@LaunchedEffect

            val enabledNow = SettingsLibrary.ListenHistory
            val loadedAfterWait = !enabledNow ||
                (ListenStatsManager.isLoaded.value && ListenHistoryManager.isLoaded.value)
            val resetVersionNow = ListenStatsManager.statsResetVersion.intValue
            val playEvents = if (enabledNow) ListenStatsManager.statsEvents.value else emptyList()
            val recentlyPlayed = if (enabledNow) ListenHistoryManager.recentlyPlayedSongs.value else emptyList()
            val onScreenRecent = if (enabledNow) {
                buildRecentlyPlayedDisplayItems(recentlyPlayed).flatMap { item ->
                    when (item) {
                        is RecentlyPlayedDisplayItem.Song -> listOf(item.song)
                        is RecentlyPlayedDisplayItem.AlbumGroup -> item.songs
                    }
                }
            } else {
                emptyList()
            }
            val favourites = FavPlayListLibrary.favPlayList.toList()
            val followedArtists = SettingsLibrary.FollowedArtists.toList()
            val nowMs = System.currentTimeMillis()
            // One seed per local day: reopening the app doesn't reshuffle today's mix.
            // java.time needs API 26 and minSdk is 23.
            val localDay = (nowMs + TimeZone.getDefault().getOffset(nowMs)) / 86_400_000L
            val built = withContext(Dispatchers.Default) {
                YourMix.build(
                    library = currentLibrary,
                    playEvents = playEvents,
                    recentlyPlayed = recentlyPlayed,
                    favourites = favourites,
                    followedArtists = followedArtists,
                    nowMs = nowMs,
                    random = Random(localDay),
                    keyOf = { it.uri?.toString() },
                    artistsOf = { it.artistsList ?: defaultArtists },
                    onScreenRecent = onScreenRecent,
                )
            }
            val latest = imageViewModel.yourMixState.value
            if (isLateLoadOnly && latest.playedFromMix && latest.songs.isNotEmpty()) {
                return@LaunchedEffect
            }
            imageViewModel.yourMixState.value = YourMixState(
                songs = built,
                builtWithLoadedHistory = loadedAfterWait,
                builtWithHistoryEnabled = enabledNow,
                builtStatsResetVersion = resetVersionNow,
                builtUsingRecent = enabledNow && recentlyPlayed.isNotEmpty(),
                playedFromMix = false,
            )
        }
    }

    if (visibleMix.isEmpty()) {return}

    val pagerState = rememberPagerState(pageCount = { visibleMix.size })

    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = stringResource(id = R.string.home_your_mix_title),
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        val scope = rememberCoroutineScope()

        HorizontalPager(
            state = pagerState,
            pageSize = PageSize.Fixed(HomeCardWidth + HomeCardSpacing),
            contentPadding = PaddingValues(start = 20.dp, end = 136.dp),
            key = { pageIndex -> "$pageIndex:${visibleMix[pageIndex].uri}" },
            beyondViewportPageCount = 1
        ) { page ->
            val music = visibleMix[page]
            RecommendCardItem(music = music,
                onClick = {
                    val current = imageViewModel.yourMixState.value
                    if (!current.playedFromMix) {
                        imageViewModel.yourMixState.value = current.copy(playedFromMix = true)
                    }
                    scope.launch(Dispatchers.IO) {
                        MediaController.prepare(
                            music,
                            visibleMix
                        )
                    }
                })
        }
    }
}

sealed class RecentlyPlayedDisplayItem
{
    data class Song(val song: YosMediaItem) : RecentlyPlayedDisplayItem()
    data class AlbumGroup(
        val albumName: String,
        val artistName: String,
        val artworkUri: android.net.Uri?,
        val songs: List<YosMediaItem>
    ) : RecentlyPlayedDisplayItem()
}

fun buildRecentlyPlayedDisplayItems(
    rawHistory: List<YosMediaItem>,
    maximumDisplayCount: Int = 10
): List<RecentlyPlayedDisplayItem>
{
    if (rawHistory.isEmpty()) {return emptyList()}

    val groupedItems = mutableListOf<RecentlyPlayedDisplayItem>()
    var currentIndex = 0
    while (currentIndex < rawHistory.size)
    {
        val currentSong = rawHistory[currentIndex]
        val currentAlbum = currentSong.album ?: defaultAlbum
        var consecutiveCount = 1
        while (currentIndex + consecutiveCount < rawHistory.size &&
            (rawHistory[currentIndex + consecutiveCount].album ?: defaultAlbum) == currentAlbum)
        {consecutiveCount++}

        if (consecutiveCount >= 4)
        {
            val albumSongs = rawHistory.subList(currentIndex, currentIndex + consecutiveCount)
            groupedItems.add(
                RecentlyPlayedDisplayItem.AlbumGroup(
                    albumName = currentAlbum,
                    artistName = currentSong.albumArtists ?: currentSong.artistsName ?: defaultArtistsName,
                    artworkUri = currentSong.thumb,
                    songs = albumSongs
                )
            )
        }
        else
        {
            for (songOffset in 0 until consecutiveCount) {groupedItems.add(RecentlyPlayedDisplayItem.Song(rawHistory[currentIndex + songOffset]))}
        }
        currentIndex += consecutiveCount
        if (groupedItems.size >= maximumDisplayCount) {break}
    }

    return groupedItems.take(maximumDisplayCount)
}

@Composable
fun RecentlyPlayedCard()
{
    val recentlyPlayedHistory = ListenHistoryManager.recentlyPlayedSongs.value
    val listenHistoryEnabled = SettingsLibrary.ListenHistory

    if (!listenHistoryEnabled || recentlyPlayedHistory.isEmpty()) {return}

    val displayItems = remember(recentlyPlayedHistory) {
        buildRecentlyPlayedDisplayItems(recentlyPlayedHistory)
    }

    if (displayItems.isEmpty()) {return}

    val pagerState = rememberPagerState(pageCount = { displayItems.size })
    val scope = rememberCoroutineScope()

    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = stringResource(id = R.string.home_recently_played_title),
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        HorizontalPager(
            state = pagerState,
            pageSize = PageSize.Fixed(RecentlyPlayedCardWidth + HomeCardSpacing),
            contentPadding = PaddingValues(start = 20.dp, end = 136.dp),
            key = { pageIndex ->
                when (val displayItem = displayItems[pageIndex])
                {
                    is RecentlyPlayedDisplayItem.Song -> "$pageIndex:song:${displayItem.song.uri}"
                    is RecentlyPlayedDisplayItem.AlbumGroup -> "$pageIndex:album:${displayItem.albumName}"
                }
            },
            beyondViewportPageCount = 1
        ) { page ->
            when (val displayItem = displayItems[page])
            {
                is RecentlyPlayedDisplayItem.Song ->
                {
                    val songsOnlyFromDisplayItems = displayItems.filterIsInstance<RecentlyPlayedDisplayItem.Song>().map { it.song }
                    RecommendCardItem(
                        music = displayItem.song,
                        cardWidth = RecentlyPlayedCardWidth,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                MediaController.prepare(
                                    displayItem.song,
                                    songsOnlyFromDisplayItems
                                )
                            }
                        }
                    )
                }
                is RecentlyPlayedDisplayItem.AlbumGroup ->
                {
                    RecentlyPlayedAlbumCardItem(
                        albumGroup = displayItem,
                        cardWidth = RecentlyPlayedCardWidth,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                val fullAlbumSongs = runCatching { MusicLibrary.Album[displayItem.albumName] }.getOrDefault(emptyList())
                                    .sortedWith(compareBy({ it.discNumber ?: 0 }, { it.trackNumber ?: 0 }))
                                if (fullAlbumSongs.isNotEmpty())
                                {
                                    MediaController.prepare(
                                        fullAlbumSongs.first(),
                                        fullAlbumSongs
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun RecentlyPlayedAlbumCardItem(
    albumGroup: RecentlyPlayedDisplayItem.AlbumGroup,
    cardWidth: Dp = HomeCardWidth,
    onClick: () -> Unit
) = Column(Modifier.width(cardWidth)) {

    val drawable = remember(albumGroup.artworkUri) {
        mutableStateOf<Drawable?>(null)
    }

    val context = LocalContext.current
    val imageLoader = context.imageLoader
    YosWrapper {
        LaunchedEffect(albumGroup.artworkUri) {
            if (albumGroup.artworkUri == null) return@LaunchedEffect

            delay(200)
            drawable.value = withContext(Dispatchers.Default) {
                val request = ImageRequest.Builder(context)
                    .data(albumGroup.artworkUri)
                    .build()
                val thisBitmap = imageLoader.execute(request).drawable?.toBitmap()?.run {
                    BitmapResolver.bitmapCompress(this, lowQuality = true)
                }

                if (thisBitmap == null) {return@withContext null}

                val resolvedDrawable = imageResolve(thisBitmap).toDrawable(context.resources)
                thisBitmap.recycle()
                resolvedDrawable
            }
        }
    }

    val shape = YosRoundedCornerShape(14.dp)

        val density = LocalDensity.current
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 14.dp)
                .height(cardWidth + HomeCardCaptionHeight)
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    clip = true
                    this.shape = shape
                }
                .drawWithCache {
                    onDrawWithContent {
                        drawContent()
                        val outline = shape.createOutline(
                            Size(size.width, size.height),
                            LayoutDirection.Ltr,
                            density
                        )
                        drawOutline(
                            outline = outline,
                            color = Color.DarkGray.copy(alpha = 0.08f),
                            style = Stroke(width = 8f)
                        )
                        drawOutline(
                            outline = outline,
                            color = Color.DarkGray.copy(alpha = 0.4f),
                            style = Stroke(width = 8f),
                            blendMode = BlendMode.Overlay
                        )
                    }
                }
                .clickable(onClick = onClick)) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(data = albumGroup.artworkUri)
                    .crossfade(true).error(R.drawable.placeholder_music_default_artwork)
                    .placeholder(R.drawable.placeholder_music_default_artwork)
                    .fallback(R.drawable.placeholder_music_default_artwork).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardWidth)
            )

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black,
                contentColor = Color.White
            ) {
                YosWrapper {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(data = drawable.value).crossfade(true).build(),
                        contentDescription = null,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxSize(),
                        colorFilter = ColorFilter.tint(Color(0x33000000), BlendMode.Overlay)
                    )
                }

                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = albumGroup.albumName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = albumGroup.artistName,
                        fontSize = 13.sp,
                        lineHeight = 13.sp,
                        modifier = Modifier
                            .alpha(0.6f)
                            .padding(top = 2.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
}

@Composable
fun RecommendCardItem(music: YosMediaItem, cardWidth: Dp = HomeCardWidth, onClick: () -> Unit) =
    Column(Modifier.width(cardWidth)) {

        val drawable = remember(music.thumb) {
            mutableStateOf<Drawable?>(null)
        }

        val context = LocalContext.current
        val imageLoader = context.imageLoader
        YosWrapper {
            LaunchedEffect(music.thumb) {
                if (music.thumb == null) return@LaunchedEffect

                delay(200)
                drawable.value = withContext(Dispatchers.Default) {
                    val request = ImageRequest.Builder(context)
                        .data(music.thumb)
                        .build()
                    val thisBitmap = imageLoader.execute(request).drawable?.toBitmap()?.run {
                        BitmapResolver.bitmapCompress(this, lowQuality = true)
                    }

                    if (thisBitmap == null) {return@withContext null}

                    val resolvedDrawable = imageResolve(thisBitmap).toDrawable(context.resources)
                    thisBitmap.recycle()
                    resolvedDrawable
                }
            }
        }

        val shape = YosRoundedCornerShape(14.dp)
        // val cornerRadiusPx = 12.dp.toPx()

            val density = LocalDensity.current
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .height(cardWidth + HomeCardCaptionHeight)
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        clip = true
                        this.shape = shape
                    }
                    .drawWithCache {
                        onDrawWithContent {
                            drawContent()
                            val outline = shape.createOutline(
                                Size(size.width, size.height),
                                LayoutDirection.Ltr,
                                density
                            )
                            drawOutline(
                                outline = outline,
                                color = Color.DarkGray.copy(alpha = 0.08f),
                                style = Stroke(width = 8f)
                            )
                            drawOutline(
                                outline = outline,
                                color = Color.DarkGray.copy(alpha = 0.4f),
                                style = Stroke(width = 8f),
                                blendMode = BlendMode.Overlay
                            )
                        }
                    }
                    .clickable(onClick = onClick)) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(data = music.thumb)
                        .crossfade(true).error(R.drawable.placeholder_music_default_artwork)
                        .placeholder(R.drawable.placeholder_music_default_artwork)
                        .fallback(R.drawable.placeholder_music_default_artwork).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(cardWidth)
                )

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black,
                    contentColor = Color.White
                ) {
                    YosWrapper {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(data = drawable.value).crossfade(true).build(),
                            contentDescription = null,
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxSize(),
                            colorFilter = ColorFilter.tint(Color(0x33000000), BlendMode.Overlay)
                        )
                    }

                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = music.title ?: defaultTitle,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = music.artistsName ?: defaultArtistsName,
                            fontSize = 13.sp,
                            lineHeight = 13.sp,
                            modifier = Modifier
                                .alpha(0.6f)
                                .padding(top = 2.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = music.album ?: defaultAlbum,
                            fontSize = 13.sp,
                            lineHeight = 13.sp,
                            modifier = Modifier
                                .alpha(0.6f)
                                .padding(top = 2.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
    }
