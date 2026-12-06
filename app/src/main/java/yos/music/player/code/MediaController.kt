package yos.music.player.code

import android.app.NotificationChannel
import android.net.Uri
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import cn.lyric.getter.api.API
import cn.lyric.getter.api.data.ExtraData
import cn.lyric.getter.api.tools.Tools
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import com.blankj.utilcode.util.ResourceUtils.getDrawable
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.collections.buildList
import yos.music.player.MainActivity
import yos.music.player.R
import yos.music.player.code.MediaController.mediaControl
import yos.music.player.code.MediaController.mediaSession
import yos.music.player.code.MediaController.musicPlaying
import yos.music.player.code.MediaController.onServiceRunning
import yos.music.player.code.utils.lrc.YosLrcFactory
import yos.music.player.code.utils.lrc.YosParsedLyricData
import yos.music.player.code.utils.lrc.YosTtmlFactory
import yos.music.player.code.utils.player.DipBoundary
import yos.music.player.code.utils.player.FadeExo.fadePlay
import yos.music.player.code.utils.player.PlatformAudioBecomingNoisyMonitor
import yos.music.player.code.utils.player.PlatformAudioFocusControl
import yos.music.player.code.utils.player.PlaybackFadeEngine
import yos.music.player.data.libraries.MusicLibrary
import yos.music.player.data.libraries.MusicLibrary.toMediaItem
import yos.music.player.data.libraries.MusicLibrary.toYosMediaItem
import yos.music.player.data.libraries.PlayListV1
import yos.music.player.data.libraries.PlayStatus
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.thumb
import yos.music.player.data.libraries.uri
import yos.music.player.data.objects.MainViewModelObject
import yos.music.player.data.objects.MediaViewModelObject
import yos.music.player.ui.widgets.effects.ResolvedArtworkCache

@Stable
object MediaController {
    @Volatile
    private var controllerInitializationStarted = false

    @Stable
    val mainMusicList: List<YosMediaItem>
        get() = MusicLibrary.songs

    @Stable
    var playingMusicList = mutableStateOf<List<YosMediaItem>?>(null)

    @Stable
    var nextInQueueMusicList = mutableStateOf<List<YosMediaItem>>(emptyList())

    @Stable
    var historyMusicList = mutableStateOf<List<YosMediaItem>>(emptyList())

    @Stable
    var orderedPlayingMusicList = mutableStateOf<List<YosMediaItem>>(emptyList())

    @Stable
    var queueShuffleEnabled = mutableStateOf(false)

    @Stable
    var mediaControl: MediaController? = null

    @Stable
    var musicPlaying = mutableStateOf<YosMediaItem?>(null)

    @Stable
    var mediaSession: MediaSession? = null

    private var statusBarLyricHandler: Handler? = null
    private var checkHookStatusRunnable: Runnable? = null
    private var updateLyricsRunnable: Runnable? = null

    fun ensureInitialized(context: Context) {
        if (mediaControl != null || controllerInitializationStarted) {
            return
        }

        controllerInitializationStarted = true
        val applicationContext = context.applicationContext
        val sessionToken = SessionToken(applicationContext, ComponentName(applicationContext, YosPlaybackService::class.java))
        val controllerFuture = androidx.media3.session.MediaController.Builder(applicationContext, sessionToken).buildAsync()

        controllerFuture.addListener(
            {
                runCatching {
                    mediaControl = controllerFuture.get()
                    CoroutineScope(Dispatchers.IO).launch {
                        restoreSavedQueueState(play = false)
                    }
                }.onFailure {
                    controllerInitializationStarted = false
                }
            },
            MoreExecutors.directExecutor()
        )
    }

    private suspend fun restoreSavedQueueState(play: Boolean) {
        val playListData = MusicLibrary.loadPlayList()
        val playStatusData = MusicLibrary.loadPlayStatus()
        val songsByUri = MusicLibrary.songs.mapNotNull { song ->
            song.uri?.toString()?.let { uri -> uri to song }
        }.toMap()

        val restoredMusic = playListData.musicPlayingUri
            ?.let { songsByUri[it] }
            ?: playListData.musicPlaying
            ?: playStatusData.music

        if (restoredMusic == null) {
            return
        }

        val restoredPlayingMusicList = playListData.playingMusicUris
            ?.mapNotNull { songsByUri[it] }
            ?: playListData.playingMusicList
            ?: emptyList()

        val restoredNextInQueueMusicList = playListData.nextInQueueMusicUris
            ?.mapNotNull { songsByUri[it] }
            ?: playListData.nextInQueueMusicList
            ?: emptyList()

        val restoredHistoryMusicList = playListData.historyMusicUris
            ?.mapNotNull { songsByUri[it] }
            ?: playListData.historyMusicList
            ?: emptyList()

        restoreQueueState(
            restoredMusic,
            restoredPlayingMusicList,
            restoredNextInQueueMusicList,
            restoredHistoryMusicList,
            playStatusData.position,
            playListData.shuffleModeEnabled || playStatusData.shuffleModeEnabled,
            playStatusData.repeatMode,
            play
        )
    }

    fun onServiceRunning() {
        val handler = Handler(Looper.getMainLooper())
        val lyricAPI by lazy { API() }
        var lastLyric = listOf<Pair<Float, String>>()
        val base64 = Tools.drawableToBase64(getDrawable(R.drawable.flamingo_icon_notification)!!)
        var statusBarLyricEnabled: Boolean
        var hooked = false

        statusBarLyricHandler?.let { existingHandler ->
            checkHookStatusRunnable?.let { existingHandler.removeCallbacks(it) }
            updateLyricsRunnable?.let { existingHandler.removeCallbacks(it) }
        }

        statusBarLyricHandler = handler

        checkHookStatusRunnable = object : Runnable {
            override fun run() {
                hooked = lyricAPI.hasEnable
                // Avoid an MMKV write and snapshot invalidation every 1.5 s when nothing changed.
                if (SettingsLibrary.StatusBarLyricHooked != hooked) {
                    SettingsLibrary.StatusBarLyricHooked = hooked
                }
                handler.postDelayed(this, 1500)
            }
        }

        updateLyricsRunnable = object : Runnable {
            override fun run() {
                var nextDelay = 500L
                runCatching {
                    var currentLyricIndex: Int
                    var isPlaying: Boolean?
                    var liveTime: Long

                    isPlaying = mediaControl?.isPlaying

                    runCatching {
                        currentLyricIndex = MainViewModelObject.syncLyricIndex.intValue

                        if (isPlaying == true) {
                            liveTime = mediaControl?.currentPosition ?: 0

                            val lrcEntries = MediaViewModelObject.lrcEntries.value

                            val nextIndex = lrcEntries.nextLyricIndex(liveTime)

                            val sendLyric = fun() {
                                try {
                                    MainViewModelObject.syncLyricIndex.intValue = currentLyricIndex
                                    statusBarLyricEnabled = SettingsLibrary.StatusBarLyricEnabled


                                    val line = lrcEntries[currentLyricIndex]
                                    if (line == lastLyric) {
                                        return
                                    }

                                    val lyric = StringBuffer("")
                                    line.forEachIndexed { charIndex, char ->
                                        if (charIndex >= line.size - 1) return@forEachIndexed
                                        lyric.append(char.second)
                                    }

                                    val lyricResult = lyric.toString()

                                    if (statusBarLyricEnabled && hooked) {
                                        lyricAPI.sendLyric(
                                            lyricResult,
                                            extra = ExtraData().apply {
                                                customIcon = true
                                                base64Icon = base64
                                            }
                                        )
                                    }

                                    // YosPlaybackService().sendLyricTicker(lyricResult)

                                    lastLyric = line
                                } catch (_: Exception) {
                                }
                            }

                            if (nextIndex != -1) {
                                if (nextIndex - 1 != currentLyricIndex) {
                                    currentLyricIndex = nextIndex - 1
                                }
                                if (currentLyricIndex != -1) {
                                    sendLyric()
                                }
                            } else if (currentLyricIndex != lrcEntries.size - 1) {
                                currentLyricIndex = lrcEntries.size - 1
                                if (currentLyricIndex != -1) {
                                    sendLyric()
                                }
                            }

                            val nextLyricTime = lrcEntries.getOrNull(currentLyricIndex + 1)?.firstOrNull()?.first?.toLong()
                            if (nextLyricTime != null) {
                                nextDelay = (nextLyricTime - liveTime).coerceIn(70L, 500L)
                            }
                        }
                    }
                }

                handler.postDelayed(this, nextDelay)
            }
        }

        checkHookStatusRunnable?.let { handler.post(it) }
        updateLyricsRunnable?.let { handler.post(it) }
    }

    private fun List<List<Pair<Float, String>>>.nextLyricIndex(liveTime: Long): Int {
        var low = 0
        var high = lastIndex
        var result = -1

        while (low <= high) {
            val middle = (low + high) ushr 1
            val lineTime = getOrNull(middle)?.firstOrNull()?.first ?: return -1
            if (lineTime >= liveTime) {
                result = middle
                high = middle - 1
            } else {
                low = middle + 1
            }
        }

        return result
    }

    fun stopStatusBarLyricUpdater() {
        statusBarLyricHandler?.let { handler ->
            checkHookStatusRunnable?.let { handler.removeCallbacks(it) }
            updateLyricsRunnable?.let { handler.removeCallbacks(it) }
        }
        statusBarLyricHandler = null
        checkHookStatusRunnable = null
        updateLyricsRunnable = null
    }



    suspend fun prepare(
        music: YosMediaItem,
        thisMusicList: List<YosMediaItem>,
        position: Long = 0L,
        shuffleModeEnabled: Boolean = false,
        repeatMode: Int? = null,
        play: Boolean = true
    ) {
        if (thisMusicList.isEmpty()) {
            return
        }

        val targetIndex = thisMusicList.indexOfFirst { it.uri == music.uri }.let {
            if (it == -1) {
                0
            } else {
                it
            }
        }
        val currentMusic = thisMusicList[targetIndex]
        val orderedQueue = if (shuffleModeEnabled) {
            buildList {
                add(currentMusic)
                addAll(
                    thisMusicList.filterIndexed { index, _ ->
                        index != targetIndex
                    }.shuffled()
                )
            }
        } else {
            thisMusicList
        }
        val currentQueueIndex = if (shuffleModeEnabled) {
            0
        } else {
            targetIndex
        }

        val resolvedRepeatMode = repeatMode ?: withContext(Dispatchers.Main) {
            mediaControl?.repeatMode ?: REPEAT_MODE_OFF
        }

        val orderedMediaItems = orderedQueue.map { it.toMediaItem() }
        withContext(Dispatchers.Main) {
            mediaControl?.setMediaItems(
                orderedMediaItems,
                currentQueueIndex,
                position
            )
            mediaControl?.prepare()
            mediaControl?.repeatMode = resolvedRepeatMode
            mediaControl?.let { YosPlaybackService().setCustomButtons(it) }
        }

        nextInQueueMusicList.value = emptyList()
        orderedPlayingMusicList.value = orderedQueue
        queueShuffleEnabled.value = shuffleModeEnabled
        syncQueueState(orderedQueue, currentQueueIndex, currentMusic, false)

        if (play) {
            withContext(Dispatchers.Main) {
                mediaControl?.fadePlay()
            }
        }

        saveQueueState()
    }

    suspend fun addToQueue(music: YosMediaItem): Boolean {
        return addToQueue(listOf(music))
    }

    suspend fun addToQueue(musicList: List<YosMediaItem>): Boolean {
        if (musicList.isEmpty()) {
            return false
        }

        val controller = mediaControl ?: return false
        val currentQueue = currentQueueSnapshot(controller)

        if (currentQueue.isEmpty()) {
            prepare(
                musicList.first(),
                musicList,
                play = false,
                shuffleModeEnabled = queueShuffleEnabled.value
            )
            return true
        }

        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val currentNextInQueue = nextInQueueMusicList.value
        val insertAt = (currentIndex + 1 + currentNextInQueue.size).coerceAtMost(currentQueue.size)

        val updatedQueue = currentQueue.toMutableList().also {
            it.addAll(insertAt, musicList)
        }

        val insertedMediaItems = musicList.map { it.toMediaItem() }
        withContext(Dispatchers.Main) {
            controller.addMediaItems(insertAt, insertedMediaItems)
        }

        nextInQueueMusicList.value = currentNextInQueue + musicList
        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        saveQueueState()

        return true
    }

    suspend fun playNext(musicList: List<YosMediaItem>): Boolean {
        return addToQueue(musicList)
    }

    suspend fun toggleShuffleMode(): Boolean {
        val controller = mediaControl ?: return false
        val currentQueue = currentQueueSnapshot(controller)

        if (currentQueue.isEmpty()) {
            queueShuffleEnabled.value = !queueShuffleEnabled.value
            withContext(Dispatchers.Main) {
                controller.shuffleModeEnabled = false
                YosPlaybackService().setCustomButtons(controller)
            }
            saveQueueState()
            return true
        }

        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val updatedShuffleEnabled = !queueShuffleEnabled.value
        val history = currentQueue.take(currentIndex)
        val currentMusic = currentQueue.getOrNull(currentIndex) ?: return false
        val currentNextInQueue = nextInQueueMusicList.value
        val upcoming = currentQueue.drop(currentIndex + 1 + currentNextInQueue.size)
        val updatedQueue = if (updatedShuffleEnabled) {
            buildList {
                addAll(history)
                add(currentMusic)
                addAll(currentNextInQueue)
                addAll(upcoming.shuffled())
            }
        } else {
            currentQueue
        }

        val upcomingMediaItems = if (upcoming.isNotEmpty()) {
            updatedQueue.drop(currentIndex + 1 + currentNextInQueue.size).map { it.toMediaItem() }
        } else {
            emptyList()
        }
        withContext(Dispatchers.Main) {
            controller.shuffleModeEnabled = false
            if (upcoming.isNotEmpty()) {
                controller.replaceMediaItems(
                    currentIndex + 1 + currentNextInQueue.size,
                    controller.mediaItemCount,
                    upcomingMediaItems
                )
            }
            YosPlaybackService().setCustomButtons(controller)
        }

        orderedPlayingMusicList.value = updatedQueue
        queueShuffleEnabled.value = updatedShuffleEnabled
        syncQueueState(updatedQueue, history.size, currentMusic, false)
        saveQueueState()

        return true
    }

    suspend fun restoreQueueState(
        music: YosMediaItem,
        upcomingMusicList: List<YosMediaItem>,
        nextInQueue: List<YosMediaItem>,
        historyQueue: List<YosMediaItem>,
        position: Long,
        shuffleModeEnabled: Boolean,
        repeatMode: Int,
        play: Boolean = false,
    ) {
        val restoredQueue = buildList {
            addAll(historyQueue)
            add(music)
            addAll(nextInQueue)
            addAll(upcomingMusicList)
        }

        if (restoredQueue.isEmpty()) {
            return
        }

        val currentQueueIndex = historyQueue.size.coerceAtMost(restoredQueue.lastIndex)

        val restoredMediaItems = restoredQueue.map { it.toMediaItem() }
        withContext(Dispatchers.Main) {
            mediaControl?.setMediaItems(
                restoredMediaItems,
                currentQueueIndex,
                position
            )
            mediaControl?.prepare()
            mediaControl?.repeatMode = repeatMode
            mediaControl?.shuffleModeEnabled = false
            mediaControl?.let { YosPlaybackService().setCustomButtons(it) }
        }

        nextInQueueMusicList.value = nextInQueue
        orderedPlayingMusicList.value = restoredQueue
        queueShuffleEnabled.value = shuffleModeEnabled
        syncQueueState(restoredQueue, currentQueueIndex, music, false)

        if (play) {
            withContext(Dispatchers.Main) {
                mediaControl?.fadePlay()
            }
        }

        saveQueueState()
    }

    suspend fun skipToNextInQueueItem(index: Int): Boolean {
        val controller = mediaControl ?: return false
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }

        return skipToQueueIndex(controller, currentIndex + 1 + index)
    }

    suspend fun skipToUpNextItem(index: Int): Boolean {
        val controller = mediaControl ?: return false
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val targetIndex = currentIndex + 1 + nextInQueueMusicList.value.size + index

        return skipToQueueIndex(controller, targetIndex)
    }

    suspend fun moveUpNextToNextQueue(index: Int): Boolean {
        val controller = mediaControl ?: return false
        val currentQueue = currentQueueSnapshot(controller)
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val currentNextInQueue = nextInQueueMusicList.value
        val fromIndex = currentIndex + 1 + currentNextInQueue.size + index
        val insertAt = currentIndex + 1 + currentNextInQueue.size

        if (fromIndex !in currentQueue.indices) {
            return false
        }

        val movedMusic = currentQueue[fromIndex]
        val updatedQueue = currentQueue.toMutableList().also {
            it.removeAt(fromIndex)
            it.add(insertAt, movedMusic)
        }

        withContext(Dispatchers.Main) {
            controller.moveMediaItem(fromIndex, insertAt)
        }

        nextInQueueMusicList.value = currentNextInQueue + movedMusic
        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        saveQueueState()

        return true
    }

    suspend fun removeNextInQueueItem(index: Int): Boolean {
        val controller = mediaControl ?: return false
        val currentQueue = currentQueueSnapshot(controller)
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val currentNextInQueue = nextInQueueMusicList.value
        val targetIndex = currentIndex + 1 + index

        if (index !in currentNextInQueue.indices || targetIndex !in currentQueue.indices) {
            return false
        }

        val updatedNextInQueue = currentNextInQueue.toMutableList().also {
            it.removeAt(index)
        }
        val updatedQueue = currentQueue.toMutableList().also {
            it.removeAt(targetIndex)
        }

        withContext(Dispatchers.Main) {
            controller.removeMediaItem(targetIndex)
        }

        nextInQueueMusicList.value = updatedNextInQueue
        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        saveQueueState()

        return true
    }

    suspend fun clearNextInQueue(): Boolean {
        val controller = mediaControl ?: return false
        val currentNextInQueue = nextInQueueMusicList.value

        if (currentNextInQueue.isEmpty()) { return false }

        val currentQueue = currentQueueSnapshot(controller)
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val fromIndex = currentIndex + 1
        val toIndex = fromIndex + currentNextInQueue.size

        if (fromIndex !in currentQueue.indices || toIndex > currentQueue.size) { return false }

        val updatedQueue = currentQueue.toMutableList().also {
            it.subList(fromIndex, toIndex).clear()
        }

        withContext(Dispatchers.Main) {
            controller.removeMediaItems(fromIndex, toIndex)
        }

        nextInQueueMusicList.value = emptyList()
        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        saveQueueState()

        return true
    }

    suspend fun removeUpNextItem(index: Int): Boolean {
        val controller = mediaControl ?: return false
        val currentQueue = currentQueueSnapshot(controller)
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val targetIndex = currentIndex + 1 + nextInQueueMusicList.value.size + index

        if (targetIndex !in currentQueue.indices) {
            return false
        }

        val updatedQueue = currentQueue.toMutableList().also {
            it.removeAt(targetIndex)
        }

        withContext(Dispatchers.Main) {
            controller.removeMediaItem(targetIndex)
        }

        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        saveQueueState()

        return true
    }

    suspend fun moveNextInQueueItem(fromIndex: Int, toIndex: Int): Boolean {
        val currentNextInQueue = nextInQueueMusicList.value

        if (fromIndex !in currentNextInQueue.indices || toIndex !in currentNextInQueue.indices) {
            return false
        }

        val controller = mediaControl ?: return false
        val currentQueue = currentQueueSnapshot(controller)
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val fromQueueIndex = currentIndex + 1 + fromIndex
        val toQueueIndex = currentIndex + 1 + toIndex
        val updatedNextInQueue = currentNextInQueue.moved(fromIndex, toIndex)
        val updatedQueue = currentQueue.moved(fromQueueIndex, toQueueIndex)

        withContext(Dispatchers.Main) {
            controller.moveMediaItem(fromQueueIndex, toQueueIndex)
        }

        nextInQueueMusicList.value = updatedNextInQueue
        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        saveQueueState()

        return true
    }

    fun moveNextInQueueItemDuringDrag(fromIndex: Int, toIndex: Int): Boolean {
        val currentNextInQueue = nextInQueueMusicList.value

        if (fromIndex !in currentNextInQueue.indices || toIndex !in currentNextInQueue.indices) {
            return false
        }

        val controller = mediaControl ?: return false
        val currentQueue = orderedPlayingMusicList.value.takeIf { it.isNotEmpty() } ?: return false
        val currentIndex = controller.currentMediaItemIndex.coerceAtLeast(0)
        val fromQueueIndex = currentIndex + 1 + fromIndex
        val toQueueIndex = currentIndex + 1 + toIndex

        if (fromQueueIndex !in currentQueue.indices || toQueueIndex !in currentQueue.indices) {
            return false
        }

        val updatedNextInQueue = currentNextInQueue.moved(fromIndex, toIndex)
        val updatedQueue = currentQueue.moved(fromQueueIndex, toQueueIndex)

        nextInQueueMusicList.value = updatedNextInQueue
        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        controller.moveMediaItem(fromQueueIndex, toQueueIndex)

        return true
    }

    suspend fun moveUpNextItem(fromIndex: Int, toIndex: Int): Boolean {
        val currentUpNext = playingMusicList.value ?: emptyList()

        if (fromIndex !in currentUpNext.indices || toIndex !in currentUpNext.indices) {
            return false
        }

        val controller = mediaControl ?: return false
        val currentQueue = currentQueueSnapshot(controller)
        val currentIndex = withContext(Dispatchers.Main) {
            controller.currentMediaItemIndex.coerceAtLeast(0)
        }
        val upNextStartIndex = currentIndex + 1 + nextInQueueMusicList.value.size
        val fromQueueIndex = upNextStartIndex + fromIndex
        val toQueueIndex = upNextStartIndex + toIndex
        val updatedQueue = currentQueue.moved(fromQueueIndex, toQueueIndex)

        withContext(Dispatchers.Main) {
            controller.moveMediaItem(fromQueueIndex, toQueueIndex)
        }

        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        saveQueueState()

        return true
    }

    fun moveUpNextItemDuringDrag(fromIndex: Int, toIndex: Int): Boolean {
        val currentUpNext = playingMusicList.value ?: emptyList()

        if (fromIndex !in currentUpNext.indices || toIndex !in currentUpNext.indices) {
            return false
        }

        val controller = mediaControl ?: return false
        val currentQueue = orderedPlayingMusicList.value.takeIf { it.isNotEmpty() } ?: return false
        val currentIndex = controller.currentMediaItemIndex.coerceAtLeast(0)
        val upNextStartIndex = currentIndex + 1 + nextInQueueMusicList.value.size
        val fromQueueIndex = upNextStartIndex + fromIndex
        val toQueueIndex = upNextStartIndex + toIndex

        if (fromQueueIndex !in currentQueue.indices || toQueueIndex !in currentQueue.indices) {
            return false
        }

        val updatedQueue = currentQueue.moved(fromQueueIndex, toQueueIndex)

        orderedPlayingMusicList.value = updatedQueue
        syncQueueState(updatedQueue, currentIndex, consumeNextInQueue = false)
        controller.moveMediaItem(fromQueueIndex, toQueueIndex)

        return true
    }

    private suspend fun skipToQueueIndex(
        controller: androidx.media3.session.MediaController,
        targetIndex: Int,
    ): Boolean {
        val currentQueue = currentQueueSnapshot(controller)

        if (targetIndex !in currentQueue.indices) {
            return false
        }

        withContext(Dispatchers.Main) {
            controller.seekTo(targetIndex, 0L)
        }

        syncQueueState(currentQueue, targetIndex, currentQueue[targetIndex])
        saveQueueState()

        return true
    }

    private suspend fun currentQueueSnapshot(controller: androidx.media3.session.MediaController): List<YosMediaItem> {
        orderedPlayingMusicList.value.takeIf { it.isNotEmpty() }?.let {
            return it
        }

        return withContext(Dispatchers.Main) {
            List(controller.mediaItemCount) { index ->
                controller.getMediaItemAt(index).toYosMediaItem()
            }
        }
    }

    private fun syncQueueState(
        orderedQueue: List<YosMediaItem>,
        currentQueueIndex: Int,
        currentMusic: YosMediaItem? = null,
        consumeNextInQueue: Boolean = true,
    ) {
        orderedPlayingMusicList.value = orderedQueue

        if (orderedQueue.isEmpty()) {
            historyMusicList.value = emptyList()
            playingMusicList.value = emptyList()
            nextInQueueMusicList.value = emptyList()
            musicPlaying.value = null
            return
        }

        val boundedIndex = currentQueueIndex.coerceIn(0, orderedQueue.lastIndex)
        val resolvedMusic = currentMusic ?: orderedQueue[boundedIndex]
        val pendingQueue = orderedQueue.drop(boundedIndex + 1)
        val previousQueueIndex = historyMusicList.value.size
        val consumedNextInQueueCount = if (consumeNextInQueue) {
            (boundedIndex - previousQueueIndex).coerceAtLeast(0)
        } else {
            0
        }
        val shiftedNextInQueue = nextInQueueMusicList.value.drop(consumedNextInQueueCount)
        val remainingNextInQueue = pendingQueue.matchingQueuePrefix(shiftedNextInQueue)

        historyMusicList.value = orderedQueue.take(boundedIndex)
        nextInQueueMusicList.value = remainingNextInQueue
        playingMusicList.value = pendingQueue.drop(remainingNextInQueue.size)
        musicPlaying.value = resolvedMusic
        MediaViewModelObject.bitmap.value = resolvedMusic.thumb
        MainViewModelObject.syncLyricIndex.intValue = -1
    }

    fun syncQueueStateFromController(controller: Player, currentMusic: YosMediaItem? = null) {
        val orderedQueue = if (
            orderedPlayingMusicList.value.isNotEmpty() &&
            orderedPlayingMusicList.value.size == controller.mediaItemCount
        ) {
            orderedPlayingMusicList.value
        } else {
            List(controller.mediaItemCount) { index ->
                controller.getMediaItemAt(index).toYosMediaItem()
            }
        }

        syncQueueState(orderedQueue, controller.currentMediaItemIndex.coerceAtLeast(0), currentMusic)
    }

    // One worker so saves land in the order they were requested.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val persistScope = CoroutineScope(SupervisorJob() + persistDispatcher)

    /** Runs a disk write off the main thread, after any earlier [persist] call. */
    fun persist(block: () -> Unit) {
        persistScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e("FlamingoPersist", "Background write failed", t)
            }
        }
    }

    /** Runs a disk read after every earlier [persist] write, so it never sees an older value. */
    suspend fun <T> readPersisted(block: () -> T): T = withContext(persistDispatcher) { block() }

    /**
     * Blocks until queued [persist] writes finish, for at most [timeoutMs]. Only for the
     * service's onDestroy, where the process may be killed right after.
     */
    fun flushPersist(timeoutMs: Long = 1_000) {
        runBlocking {
            withTimeoutOrNull(timeoutMs) {
                persistScope.coroutineContext.job.children.toList().joinAll()
            }
        }
    }

    fun saveQueueState() {
        // Snapshot the immutable lists now; mapping thousands of URIs and the Gson
        // write used to run on the main thread after every play/pause and skip.
        val playing = playingMusicList.value.orEmpty()
        val nextInQueue = nextInQueueMusicList.value
        val history = historyMusicList.value
        val playingUri = musicPlaying.value?.uri?.toString()
        val shuffleEnabled = queueShuffleEnabled.value
        persist {
            MusicLibrary.updatePlayList(
                PlayListV1(
                    playingMusicUris = playing.mapNotNull { it.uri?.toString() },
                    nextInQueueMusicUris = nextInQueue.mapNotNull { it.uri?.toString() },
                    historyMusicUris = history.mapNotNull { it.uri?.toString() },
                    musicPlayingUri = playingUri,
                    shuffleModeEnabled = shuffleEnabled,
                )
            )
        }
    }

    fun onCase(mediaItem: YosMediaItem) {
        CoroutineScope(Dispatchers.IO).launch {
            refresh(mediaItem)
        }
    }

    private var refreshJob: CompletableJob? = null

    private fun refresh(music: YosMediaItem) {
        refreshJob?.cancel()
        refreshJob = Job()

        val scope = CoroutineScope(Dispatchers.IO + refreshJob!!)

        scope.launch {
            musicPlaying.value = music
        }

        scope.launch {
            // val bitmap: MutableState<String?> = MediaViewModelObject.bitmap
            // bitmap.value = music.thumb
            MediaViewModelObject.bitmap.value = music.thumb
        }

        scope.launch {
            MainViewModelObject.syncLyricIndex.intValue = -1
        }
    }

    private fun List<YosMediaItem>.moved(fromIndex: Int, toIndex: Int): List<YosMediaItem> {
        return toMutableList().also {
            val movedMusic = it.removeAt(fromIndex)
            it.add(toIndex, movedMusic)
        }
    }

    private fun List<YosMediaItem>.matchingQueuePrefix(
        candidateQueue: List<YosMediaItem>,
    ): List<YosMediaItem> {
        val maxPrefixSize = candidateQueue.size.coerceAtMost(size)

        for (prefixSize in maxPrefixSize downTo 0) {
            val candidatePrefix = candidateQueue.take(prefixSize)

            if (take(prefixSize).queueMatches(candidatePrefix)) {
                return candidatePrefix
            }
        }

        return emptyList()
    }

    private fun List<YosMediaItem>.queueMatches(candidateQueue: List<YosMediaItem>): Boolean {
        if (size != candidateQueue.size) {
            return false
        }

        return indices.all { index ->
            this[index].queueIdentityMatches(candidateQueue[index])
        }
    }

    private fun YosMediaItem.queueIdentityMatches(other: YosMediaItem): Boolean {
        return uri == other.uri && mediaId == other.mediaId
    }
}

class YosPlaybackService : MediaSessionService() {
    private val notificationID = 1145
    private val channelID = "YosMediaControllerChannel"

    private val shuffleMode = "shuffle_mode"
    private val repeatMode = "repeat_mode"

    private var audioOutputMode: Int = 1

    @OptIn(UnstableApi::class)
    private fun setCustomButtons(player: ForwardingPlayer) {
        if (SettingsLibrary.NotificationEnableIcon) {
            val useSmallerIcon = SettingsLibrary.NotificationSmallerIcon

            val shuffleButtonIcon =
                if (yos.music.player.code.MediaController.queueShuffleEnabled.value) {
                    if (useSmallerIcon) R.drawable.ic_mini_shuffle else R.drawable.ic_shuffle
                } else {
                    if (useSmallerIcon) R.drawable.ic_mini_shuffle_off else R.drawable.ic_shuffle_off
                }
            val shuffleButton = CommandButton.Builder()
                .setIconResId(shuffleButtonIcon)
                .setDisplayName(shuffleMode)
                .setSessionCommand(SessionCommand(shuffleMode, Bundle()))
                .build()

            val repeatButtonIcon =
                when (player.repeatMode) {
                    REPEAT_MODE_ONE -> if (useSmallerIcon) R.drawable.ic_mini_repeat_one else R.drawable.ic_repeat_one
                    REPEAT_MODE_ALL -> if (useSmallerIcon) R.drawable.ic_mini_repeat else R.drawable.ic_repeat
                    else -> if (useSmallerIcon) R.drawable.ic_mini_repeat_off else R.drawable.ic_repeat_off
                }
            val repeatButton = CommandButton.Builder()
                .setIconResId(repeatButtonIcon)
                .setDisplayName(repeatMode)
                .setSessionCommand(SessionCommand(repeatMode, Bundle()))
                .build()

            mediaSession?.setCustomLayout(ImmutableList.of(shuffleButton, repeatButton))
        } else {
            mediaSession?.setCustomLayout(emptyList())
        }
    }

    fun setCustomButtons(player: MediaController) {
        if (SettingsLibrary.NotificationEnableIcon) {
            val useSmallerIcon = SettingsLibrary.NotificationSmallerIcon

            val shuffleButtonIcon =
                if (yos.music.player.code.MediaController.queueShuffleEnabled.value) {
                    if (useSmallerIcon) R.drawable.ic_mini_shuffle else R.drawable.ic_shuffle
                } else {
                    if (useSmallerIcon) R.drawable.ic_mini_shuffle_off else R.drawable.ic_shuffle_off
                }
            val shuffleButton = CommandButton.Builder()
                .setIconResId(shuffleButtonIcon)
                .setDisplayName(shuffleMode)
                .setSessionCommand(SessionCommand(shuffleMode, Bundle()))
                .build()

            val repeatButtonIcon =
                when (player.repeatMode) {
                    REPEAT_MODE_ONE -> if (useSmallerIcon) R.drawable.ic_mini_repeat_one else R.drawable.ic_repeat_one
                    REPEAT_MODE_ALL -> if (useSmallerIcon) R.drawable.ic_mini_repeat else R.drawable.ic_repeat
                    else -> if (useSmallerIcon) R.drawable.ic_mini_repeat_off else R.drawable.ic_repeat_off
                }
            val repeatButton = CommandButton.Builder()
                .setIconResId(repeatButtonIcon)
                .setDisplayName(repeatMode)
                .setSessionCommand(SessionCommand(repeatMode, Bundle()))
                .build()

            mediaSession?.setCustomLayout(ImmutableList.of(shuffleButton, repeatButton))
        } else {
            mediaSession?.setCustomLayout(emptyList())
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var trackInfoJob: Job? = null
    private var trackInfoMediaId: String? = null
    private var staleTrackInfoClearJob: Job? = null
    private val staleTrackInfoClearMs = 300L
    private var saveJob: Job? = null

    fun saveDataWithDelay() {
        saveJob?.cancel()
        saveJob = CoroutineScope(Dispatchers.IO).launch {
            delay(200)
            withContext(Dispatchers.Main) {
                saveData()
            }
        }
    }

    private fun saveData() {
        // Controller state must be read on Main; Gson and MMKV run on the persist dispatcher.
        if (musicPlaying.value != null && mediaControl != null) {
            val playStatus = PlayStatus(
                musicPlaying.value,
                mediaControl?.currentPosition ?: 0,
                yos.music.player.code.MediaController.queueShuffleEnabled.value,
                mediaControl?.repeatMode ?: REPEAT_MODE_ALL
            )
            yos.music.player.code.MediaController.persist {
                MusicLibrary.updatePlayStatus(playStatus)
            }
        }
        yos.music.player.code.MediaController.saveQueueState()
    }

    /**
     * Applies the configured audio output mode.
     *
     * @param mode 1=Normal, 2=Bit-Perfect Native (API 34+), 3=Bit-Perfect Direct USB
     */
    private fun applyAudioOutputMode(mode: Int) {
        val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager == null) {
            return
        }

        when (mode) {
            1 -> break
            2 -> {
                // Try to request BIT PERFECT mixer attribute.
                val currentAttributes = if (audioManager.getSupportedMixerAttributes() != null) {
                    AudioAttributes.Builder()
                        .setMixerBehavior(AudioManager.MIXER_BEHAVIOR_BIT_PERFECT)
                        .build()
                } else {
                    AudioAttributes.Builder().build()
                }
                // On API 34+, getSupportedMixerAttributes returns an array; pick first element.
                // For simplicity, set preferred mixer attributes to BIT PERFECT if supported.
                if (currentAttributes.get(AudioManager.MIXER_BEHAVIOR_BIT_PERFECT) == AudioAttributes.MIXER_BEHAVIOR_BIT_PERFECT) {
                    // Already requested; nothing more needed.
                } else {
                    val defaultAttrs = AudioAttributes.Builder()
                        .setMixerBehavior(AudioManager.MIXER_BEHAVIOR_DEFAULT)
                        .build()
                    currentAttributes = defaultAttrs
                }
                println("Applying audio output mode $mode")
            }
            3 -> {
                // Direct USB path – requires C++ JNI driver; not implemented locally.
                println("Direct USB mode not implemented in local build.")
            }
            else -> {
                // Unknown/legacy – keep default.
            }
        }
    }

    private fun prefetchArtwork(artwork: Any?) {
        if (artwork == null) {
            return
        }

        imageLoader.enqueue(
            ImageRequest.Builder(this)
                .data(artwork)
                .memoryCacheKey(artwork.toString())
                .placeholderMemoryCacheKey(artwork.toString())
                .allowHardware(true)
                .size(128)
                .precision(Precision.INEXACT)
                .build()
        )
        val uri = artwork as? android.net.Uri
        if (uri != null) {
            serviceScope.launch(Dispatchers.Default) {
                val highQuality = SettingsLibrary.NowplayingBackgroundEffect
                runCatching { ResolvedArtworkCache.prewarm(this@YosPlaybackService, uri, highQuality) }
            }
        }
    }

    private fun prefetchAdjacentArtwork(player: Player) {
        if (player.hasNextMediaItem()) {
            prefetchArtwork(player.getMediaItemAt(player.nextMediaItemIndex).thumb)
        }

        if (player.hasPreviousMediaItem()) {
            prefetchArtwork(player.getMediaItemAt(player.previousMediaItemIndex).thumb)
        }
    }

    private fun loadParsedLyrics(localAudioPath: String?): YosParsedLyricData {
        val embeddedLyrics = if (localAudioPath != null) {
            AudioMetadataUtils.loadEmbeddedLyrics(localAudioPath)
        } else {
            null
        }

        if (!embeddedLyrics.isNullOrBlank() && YosTtmlFactory.isTtmlText(embeddedLyrics)) {
            parseTtmlLyrics(embeddedLyrics, "embedded TTML")?.let { return it }
        }

        loadSidecarTtmlLyrics(localAudioPath)?.let { return it }

        val lrcContent = if (!embeddedLyrics.isNullOrBlank() && !YosTtmlFactory.isTtmlText(embeddedLyrics)) {
            embeddedLyrics
        } else {
            loadSidecarLrcLyrics(localAudioPath)
        }

        return if (lrcContent.isNullOrBlank()) {
            emptyParsedLyrics()
        } else {
            parseLrcLyrics(lrcContent)
        }
    }

    private fun loadSidecarTtmlLyrics(localAudioPath: String?): YosParsedLyricData? {
        val sidecarBasePath = localAudioPath?.toSidecarBasePath() ?: return null
        val sidecarPaths = listOf(
            "$sidecarBasePath.ttml",
            "$sidecarBasePath.xml"
        )

        sidecarPaths.forEach { sidecarPath ->
            val sidecarContent = AudioMetadataUtils.loadTtmlFile(this, sidecarPath) ?: return@forEach
            if (!YosTtmlFactory.isTtmlText(sidecarContent)) {
                Log.d("FlamingoLyrics", "Ignoring non-TTML sidecar lyric file: $sidecarPath")
                return@forEach
            }
            parseTtmlLyrics(sidecarContent, sidecarPath)?.let { return it }
        }

        return null
    }

    private fun loadSidecarLrcLyrics(localAudioPath: String?): String? {
        val sidecarBasePath = localAudioPath?.toSidecarBasePath() ?: return null
        val lrcPath = "$sidecarBasePath.lrc"
        Log.d("FlamingoLyrics", "Attempting sidecar LRC path: $lrcPath")
        return AudioMetadataUtils.loadLrcFile(this, lrcPath)
    }

    private fun parseTtmlLyrics(ttmlContent: String, sourceLabel: String): YosParsedLyricData? {
        val startTime = System.nanoTime()
        val parsedLyrics = YosTtmlFactory().formatTtmlEntries(ttmlContent)
        val elapsedMs = (System.nanoTime() - startTime) / 1_000_000f
        if (parsedLyrics == null) {
            Log.d("FlamingoLyrics", "Failed parsing TTML lyrics from $sourceLabel")
        } else {
            Log.d(
                "FlamingoLyrics",
                "Parsed TTML lyrics from $sourceLabel entries=${parsedLyrics.entries.size} elapsedMs=$elapsedMs"
            )
        }
        return parsedLyrics
    }

    private fun parseLrcLyrics(lrcContent: String): YosParsedLyricData {
        val lrcFactory = YosLrcFactory()
        val entries = lrcFactory.formatLrcEntries(lrcContent)
        val endTimes = entries.mapIndexed { index, line ->
            entries.getOrNull(index + 1)?.firstOrNull()?.first
                ?: line.lastOrNull()?.first
                ?: line.firstOrNull()?.first
                ?: 0f
        }
        val emptySecondaryText = List(entries.size) { null as String? }

        return YosParsedLyricData(
            entries = entries,
            endTimes = endTimes,
            otherSideForLines = lrcFactory.otherSideForLines,
            transliterations = emptySecondaryText,
            subtitles = emptySecondaryText,
            isTtml = false
        )
    }

    private fun emptyParsedLyrics(): YosParsedLyricData {
        return YosParsedLyricData(
            entries = emptyList(),
            endTimes = emptyList(),
            otherSideForLines = emptyList(),
            transliterations = emptyList(),
            subtitles = emptyList(),
            isTtml = false
        )
    }

    private val emptyLyrics = YosParsedLyricData(
        entries = emptyList(),
        endTimes = emptyList(),
        otherSideForLines = emptyList(),
        transliterations = emptyList(),
        subtitles = emptyList(),
        isTtml = false,
    )

    private fun applyParsedLyrics(parsedLyrics: YosParsedLyricData) {
        MediaViewModelObject.lrcEntries.value = parsedLyrics.entries
        MediaViewModelObject.otherSideForLines.clear()
        MediaViewModelObject.otherSideForLines.addAll(parsedLyrics.otherSideForLines)
        MediaViewModelObject.updateLyricMetadata(
            endTimes = parsedLyrics.endTimes,
            transliterations = parsedLyrics.transliterations,
            subtitles = parsedLyrics.subtitles,
            ttmlLyrics = parsedLyrics.isTtml,
            backgrounds = parsedLyrics.backgroundEntries
        )
    }

    private fun String.toSidecarBasePath(): String {
        val extensionStartIndex = lastIndexOf('.')
        return if (extensionStartIndex > 0) {
            substring(0, extensionStartIndex)
        } else {
            this
        }
    }

    private var listenHistoryTracker: ListenHistoryTracker? = null
    private var listenStatsTracker: ListenStatsTracker? = null
    private var fadeEngine: PlaybackFadeEngine? = null

    @OptIn(UnstableApi::class)
    private fun buildRenderersFactory() = YosRenderFactory(this)
        .setEnableAudioFloatOutput(
            SettingsLibrary.AudioFloatOutput
        )
        .setEnableDecoderFallback(true)
        .setEnableAudioTrackPlaybackParams(
            SettingsLibrary.HardwareAudioTrackPlayBackParams
        )
        .setExtensionRendererMode(
            when (SettingsLibrary.Codec) {
                "System" -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            }
        )

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val audioAttributes: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val player = ExoPlayer.Builder(this, buildRenderersFactory())
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(false)
            .build()

        // Both players leave focus and noisy-output handling to the engine so
        // transient ducking scales both tracks together and unplugging headphones
        // during a call cancels auto-resume.
        val filteredListeners = HashMap<Player.Listener, UpcomingSourceUpdateFilter>()
        val audioFocusControl = if (SettingsLibrary.AudioAttributes) {
            PlatformAudioFocusControl(this)
        } else {
            null
        }
        val engine = PlaybackFadeEngine(
            player = player,
            createTailPlayer = {
                ExoPlayer.Builder(this, buildRenderersFactory())
                    .setAudioAttributes(audioAttributes, false)
                    .setHandleAudioBecomingNoisy(false)
                    .build()
            },
            focusControl = audioFocusControl,
            noisyMonitor = PlatformAudioBecomingNoisyMonitor(this),
            onSessionPlayStateChanged = { reason, forceIsPlaying ->
                filteredListeners.values.toList().forEach {
                    it.syncSessionPlayState(reason, forceIsPlaying)
                }
            },
        )
        fadeEngine = engine

        val forwardingPlayer = object : ForwardingPlayer(player) {
            override fun play() = engine.play()

            override fun pause() = engine.pause()

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) engine.play() else engine.pause()
            }

            override fun getPlayWhenReady(): Boolean = engine.playWhenReadyForSession

            override fun isPlaying(): Boolean = engine.isPlayingForSession

            override fun getPlaybackSuppressionReason(): Int =
                engine.playbackSuppressionReasonForSession

            // The engine drives the player's volume for fades. Controllers see
            // and set only their own volume.
            override fun getVolume(): Float = engine.userVolume

            override fun setVolume(volume: Float) {
                val previous = engine.userVolume
                engine.userVolume = volume
                if (engine.userVolume != previous) {
                    filteredListeners.values.toList().forEach {
                        it.notifyUserVolumeChanged(engine.userVolume)
                    }
                }
            }

            override fun seekTo(positionMs: Long) {
                val isFirst = !engine.hasPendingTransitions
                val targetIndex = if (isFirst) player.currentMediaItemIndex else C.INDEX_UNSET
                engine.transition { boundary ->
                    if (boundary == DipBoundary.AUTO && targetIndex in 0 until player.mediaItemCount) {
                        player.seekTo(targetIndex, positionMs)
                    } else {
                        player.seekTo(positionMs)
                    }
                }
            }

            override fun seekTo(mediaItemIndex: Int, positionMs: Long) =
                engine.transition { player.seekTo(mediaItemIndex, positionMs) }

            override fun seekToDefaultPosition() {
                val isFirst = !engine.hasPendingTransitions
                val targetIndex = if (isFirst) player.currentMediaItemIndex else C.INDEX_UNSET
                engine.transition { boundary ->
                    if (boundary == DipBoundary.AUTO && targetIndex in 0 until player.mediaItemCount) {
                        player.seekToDefaultPosition(targetIndex)
                    } else {
                        player.seekToDefaultPosition()
                    }
                }
            }

            override fun seekToDefaultPosition(mediaItemIndex: Int) =
                engine.transition { player.seekToDefaultPosition(mediaItemIndex) }

            override fun seekBack() {
                val isFirst = !engine.hasPendingTransitions
                val targetIndex = if (isFirst) player.currentMediaItemIndex else C.INDEX_UNSET
                val targetPos = if (isFirst) {
                    (player.currentPosition - player.seekBackIncrement).coerceAtLeast(0L)
                } else {
                    0L
                }
                engine.transition { boundary ->
                    if (boundary != DipBoundary.NONE && targetIndex in 0 until player.mediaItemCount) {
                        player.seekTo(targetIndex, targetPos)
                    } else {
                        player.seekBack()
                    }
                }
            }

            override fun seekForward() {
                val isFirst = !engine.hasPendingTransitions
                val targetIndex = if (isFirst) player.currentMediaItemIndex else C.INDEX_UNSET
                val targetPos = if (isFirst) {
                    val dur = player.duration
                    (player.currentPosition + player.seekForwardIncrement).let { pos ->
                        if (dur != C.TIME_UNSET && dur > 0L) pos.coerceAtMost(dur) else pos
                    }
                } else {
                    0L
                }
                engine.transition { boundary ->
                    if (boundary != DipBoundary.NONE && targetIndex in 0 until player.mediaItemCount) {
                        player.seekTo(targetIndex, targetPos)
                    } else {
                        player.seekForward()
                    }
                }
            }

            override fun seekToPrevious() {
                val isFirst = !engine.hasPendingTransitions
                val targetIndex = if (isFirst) player.currentMediaItemIndex else C.INDEX_UNSET
                val prevIndex = if (isFirst) player.previousMediaItemIndex else C.INDEX_UNSET
                val restartCurrent = if (isFirst) {
                    player.currentPosition > player.maxSeekToPreviousPosition ||
                        prevIndex == C.INDEX_UNSET
                } else {
                    false
                }
                engine.transition { boundary ->
                    if (isFirst) {
                        if (boundary == DipBoundary.AUTO) {
                            if (restartCurrent && targetIndex in 0 until player.mediaItemCount) {
                                player.seekTo(targetIndex, 0L)
                            } else if (prevIndex in 0 until player.mediaItemCount) {
                                player.seekToDefaultPosition(prevIndex)
                            } else {
                                player.seekToPrevious()
                            }
                        } else if (restartCurrent) {
                            player.seekToDefaultPosition()
                        } else {
                            player.seekToPreviousMediaItem()
                        }
                    } else {
                        player.seekToPrevious()
                    }
                }
            }

            override fun seekToPreviousMediaItem() {
                val isFirst = !engine.hasPendingTransitions
                val prevIndex = if (isFirst) player.previousMediaItemIndex else C.INDEX_UNSET
                engine.transition { boundary ->
                    if (boundary == DipBoundary.AUTO && prevIndex in 0 until player.mediaItemCount) {
                        player.seekToDefaultPosition(prevIndex)
                    } else {
                        player.seekToPreviousMediaItem()
                    }
                }
            }

            override fun seekToNext() =
                engine.transition(skipIfAutoAdvanced = true) { player.seekToNext() }

            override fun seekToNextMediaItem() =
                engine.transition(skipIfAutoAdvanced = true) { player.seekToNextMediaItem() }

            // A skip or seek waits for the volume dip. Commands that change the
            // queue, its order or the playback state run the waiting skips first,
            // so they apply in the order the controller sent them.
            private inline fun afterPendingTransitions(block: () -> Unit) {
                engine.runPendingTransitions()
                block()
            }

            override fun setMediaItems(mediaItems: List<MediaItem>) =
                afterPendingTransitions { super.setMediaItems(mediaItems) }

            override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) =
                afterPendingTransitions { super.setMediaItems(mediaItems, resetPosition) }

            override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) =
                afterPendingTransitions { super.setMediaItems(mediaItems, startIndex, startPositionMs) }

            override fun setMediaItem(mediaItem: MediaItem) =
                afterPendingTransitions { super.setMediaItem(mediaItem) }

            override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) =
                afterPendingTransitions { super.setMediaItem(mediaItem, startPositionMs) }

            override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) =
                afterPendingTransitions { super.setMediaItem(mediaItem, resetPosition) }

            override fun addMediaItem(mediaItem: MediaItem) =
                afterPendingTransitions { super.addMediaItem(mediaItem) }

            override fun addMediaItem(index: Int, mediaItem: MediaItem) =
                afterPendingTransitions { super.addMediaItem(index, mediaItem) }

            override fun addMediaItems(mediaItems: List<MediaItem>) =
                afterPendingTransitions { super.addMediaItems(mediaItems) }

            override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) =
                afterPendingTransitions { super.addMediaItems(index, mediaItems) }

            override fun moveMediaItem(currentIndex: Int, newIndex: Int) =
                afterPendingTransitions { super.moveMediaItem(currentIndex, newIndex) }

            override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) =
                afterPendingTransitions { super.moveMediaItems(fromIndex, toIndex, newIndex) }

            override fun replaceMediaItem(index: Int, mediaItem: MediaItem) =
                afterPendingTransitions { super.replaceMediaItem(index, mediaItem) }

            override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>) =
                afterPendingTransitions { super.replaceMediaItems(fromIndex, toIndex, mediaItems) }

            override fun removeMediaItem(index: Int) =
                afterPendingTransitions { super.removeMediaItem(index) }

            override fun removeMediaItems(fromIndex: Int, toIndex: Int) =
                afterPendingTransitions { super.removeMediaItems(fromIndex, toIndex) }

            override fun clearMediaItems() = afterPendingTransitions {
                super.clearMediaItems()
                engine.onStopOrClear()
            }

            override fun setRepeatMode(repeatMode: Int) =
                afterPendingTransitions { super.setRepeatMode(repeatMode) }

            override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) =
                afterPendingTransitions { super.setShuffleModeEnabled(shuffleModeEnabled) }

            override fun prepare() = afterPendingTransitions { super.prepare() }

            override fun stop() = afterPendingTransitions {
                super.stop()
                engine.onStopOrClear()
            }

            override fun addListener(listener: Player.Listener) {
                if (listener in filteredListeners) return
                val filtered = UpcomingSourceUpdateFilter(
                    player = player,
                    delegate = listener,
                    dropVolumeChanges = true,
                    sessionPlayer = this,
                    sessionPlayWhenReady = { engine.playWhenReadyForSession },
                    sessionIsPlaying = { engine.isPlayingForSession },
                    sessionPlaybackSuppressionReason = { engine.playbackSuppressionReasonForSession },
                )
                filteredListeners[listener] = filtered
                super.addListener(filtered)
            }

            override fun removeListener(listener: Player.Listener) {
                super.removeListener(filteredListeners.remove(listener) ?: listener)
            }
        }

        listenHistoryTracker = ListenHistoryTracker(player)
        listenHistoryTracker?.start()

        listenStatsTracker = ListenStatsTracker(player)
        listenStatsTracker?.start()

        forwardingPlayer.addListener(
            object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    // A skip reports empty tracks while the next item prepares, so the song
                    // change is handled before the empty check: stop the previous song's
                    // load, and clear its lyrics and quality badge unless the new song's
                    // info arrives within a short delay (a normal skip swaps them directly).
                    val currentMediaId = player.currentMediaItem?.mediaId
                    if (currentMediaId != trackInfoMediaId) {
                        trackInfoMediaId = currentMediaId
                        trackInfoJob?.cancel()
                        staleTrackInfoClearJob?.cancel()
                        staleTrackInfoClearJob = serviceScope.launch {
                            delay(staleTrackInfoClearMs)
                            applyParsedLyrics(emptyLyrics)
                            MediaViewModelObject.isDolby.value = false
                            MediaViewModelObject.samplingRate.intValue = 0
                            MediaViewModelObject.bitrate.intValue = 0
                        }
                    }
                    if (tracks.isEmpty) return

                    // Player state is read here on the main looper. The MediaStore query,
                    // tag reads, sidecar file reads and lyric parsing run on IO so a skip
                    // doesn't block the UI; results are published back on Main.
                    val path: Uri?
                    val mediaId: String?
                    var samplingRate = 0
                    var bitrate = 0
                    var haveJOC = false

                    try {
                        path = player.currentMediaItem?.uri
                        mediaId = player.currentMediaItem?.mediaId

                        outer@ for (i in tracks.groups) {
                            if (i.type != C.TRACK_TYPE_AUDIO) continue
                            for (j in 0 until i.length) {
                                if (!i.isTrackSelected(j)) continue
                                val trackFormat = i.getTrackFormat(j)
                                // Format.NO_VALUE (-1) when the container doesn't say; 0
                                // sends the lookup below to the file itself.
                                samplingRate = AudioMetadataUtils.knownQualityValue(trackFormat.sampleRate)
                                bitrate = AudioMetadataUtils.bitrateKbps(trackFormat.bitrate)
                                haveJOC =
                                    trackFormat.sampleMimeType?.contains("-joc", ignoreCase = true)
                                        ?: false
                                break@outer
                            }
                        }
                    } catch (throwable: Throwable) {
                        Log.e("FlamingoLyrics", "onTracksChanged lyric processing failed", throwable)
                        return
                    }

                    trackInfoJob?.cancel()
                    trackInfoJob = serviceScope.launch {
                        runCatching {
                            val loaded = withContext(Dispatchers.IO) {
                                val thisPath = AudioMetadataUtils.resolveLocalAudioFilePath(
                                    this@YosPlaybackService,
                                    path
                                ) ?: path?.path
                                Log.d(
                                    "FlamingoLyrics",
                                    "Track changed uri=$path resolvedPath=$thisPath mediaId=$mediaId"
                                )

                                val parsedLyrics = loadParsedLyrics(thisPath)

                                var resolvedSamplingRate = samplingRate
                                var resolvedBitrate = bitrate
                                if (thisPath != null) {
                                    // MediaViewModelObject.isDolby.value = thisPath.endsWith(".m4a")
                                    // 改为 JOC 判断

                                    if (resolvedSamplingRate == 0 || resolvedBitrate == 0) {
                                        val audioInfo = AudioMetadataUtils.getQualityInfos(thisPath)
                                        if (resolvedSamplingRate == 0) {
                                            resolvedSamplingRate = audioInfo.second
                                        }
                                        if (resolvedBitrate == 0) {
                                            resolvedBitrate = audioInfo.first
                                        }
                                    }
                                }
                                Triple(parsedLyrics, resolvedSamplingRate, resolvedBitrate)
                            }

                            val (parsedLyrics, resolvedSamplingRate, resolvedBitrate) = loaded
                            staleTrackInfoClearJob?.cancel()
                            applyParsedLyrics(parsedLyrics)
                            Log.d(
                                "FlamingoLyrics",
                                "Loaded lyrics parsedEntries=${parsedLyrics.entries.size} isTtml=${parsedLyrics.isTtml} otherSideCount=${MediaViewModelObject.otherSideForLines.size}"
                            )

                            MediaViewModelObject.isDolby.value = haveJOC
                            MediaViewModelObject.samplingRate.intValue = resolvedSamplingRate
                            MediaViewModelObject.bitrate.intValue = resolvedBitrate
                        }.onFailure { throwable ->
                            if (throwable is CancellationException) throw throwable
                            Log.e("FlamingoLyrics", "onTracksChanged lyric processing failed", throwable)
                        }
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    listenHistoryTracker?.onTrackChanged()
                    listenStatsTracker?.onTrackChanged()

                    mediaItem?.let {
                        yos.music.player.code.MediaController.syncQueueStateFromController(
                            player,
                            it.toYosMediaItem()
                        )
                        yos.music.player.code.MediaController.onCase(
                            it.toYosMediaItem()
                        )
                    }

                    runCatching {
                        prefetchAdjacentArtwork(player)
                    }

                    // Sleep timer hook (PRD §5.6.2 FR-ST-6).
                    // Fires EndOfTrack on every transition; fires EndOfQueue
                    // only when the player has no successor.
                    runCatching {
                        val hasNext = player.hasNextMediaItem()
                        SleepTimer.onMediaItemTransition(hasNext = hasNext)
                    }

                    super.onMediaItemTransition(mediaItem, reason)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    super.onIsPlayingChanged(isPlaying)
                    MediaViewModelObject.isPlaying.value = isPlaying
                }

                override fun onEvents(player: Player, events: Player.Events) {
                    super.onEvents(player, events)

                    if (events.containsAny(
                            Player.EVENT_PLAY_WHEN_READY_CHANGED,
                            Player.EVENT_PLAYBACK_STATE_CHANGED,
                            Player.EVENT_MEDIA_ITEM_TRANSITION,
                            Player.EVENT_REPEAT_MODE_CHANGED,
                            Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED
                        )
                    ) {
                        saveDataWithDelay()
                    }
                }

            }
        )

        @Suppress("DEPRECATION")
        class YosMediaSessionCallback : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val sessionCommands =
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SessionCommand(shuffleMode, Bundle.EMPTY))
                        .add(SessionCommand(repeatMode, Bundle.EMPTY))
                        .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == shuffleMode) {
                    CoroutineScope(Dispatchers.IO).launch {
                        yos.music.player.code.MediaController.toggleShuffleMode()
                    }
                } else if (customCommand.customAction == repeatMode) {
                    when (player.repeatMode) {
                        REPEAT_MODE_OFF -> {
                            player.repeatMode = REPEAT_MODE_ALL
                        }

                        REPEAT_MODE_ALL -> {
                            player.repeatMode = REPEAT_MODE_ONE
                        }

                        else -> {
                            player.repeatMode = REPEAT_MODE_OFF
                        }
                    }
                    setCustomButtons(forwardingPlayer)
                }
                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS)
                )
            }
        }

        mediaSession =
            MediaSession
                .Builder(this, forwardingPlayer)
                .setSessionActivity(
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                )
                .setShowPlayButtonIfPlaybackIsSuppressed(true)
                .setCallback(YosMediaSessionCallback())
                .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Flamingo Media Control"
            val descriptionText = "Flamingo Media Control Notification Channel"
            val importance = NotificationManager.IMPORTANCE_NONE
            val channel = NotificationChannel(channelID, name, importance).apply {
                description = descriptionText
                enableVibration(false)
                vibrationPattern = longArrayOf(0)
                setSound(null, null)
            }
            val notificationManager: NotificationManager =
                ContextCompat.getSystemService(
                    this,
                    NotificationManager::class.java
                ) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }

        val notificationProvider =
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(notificationID)
                .setChannelId(channelID)
                .build()

        notificationProvider.setSmallIcon(R.drawable.flamingo_icon_notification)

        this.setMediaNotificationProvider(notificationProvider)

        setCustomButtons(forwardingPlayer)

        onServiceRunning()
    }

    override fun onDestroy() {
        // A save requested in the last 200 ms hasn't reached the writer yet. Run it now,
        // while the controller is still connected; later it would read position 0.
        // Checked first, so it doesn't depend on which scope saveJob runs in.
        val savePending = saveJob?.isActive == true
        saveJob?.cancel()
        if (savePending) saveData()
        serviceScope.cancel()
        yos.music.player.code.MediaController.stopStatusBarLyricUpdater()
        listenHistoryTracker?.stop()
        listenHistoryTracker = null
        listenStatsTracker?.stop()
        listenStatsTracker = null
        // Queue, history and stats writes were synchronous before they moved to the
        // background writer; finish the queued ones before the process can go away.
        yos.music.player.code.MediaController.flushPersist()
        fadeEngine?.release()
        fadeEngine = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo
    ): MediaSession? = mediaSession
}
