package yos.music.player.code

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import com.google.gson.reflect.TypeToken
import com.tencent.mmkv.MMKV
import yos.music.player.AppGson
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem

@Stable
object ListenHistoryManager
{
    private const val MMKV_ID = "yos_listen_history"
    private const val HISTORY_KEY = "recently_played_list"
    private const val MAX_HISTORY_SIZE = 50

    val recentlyPlayedSongs = mutableStateOf<List<YosMediaItem>>(emptyList())

    private val gson get() = AppGson.instance

    private val mmkv by lazy { MMKV.mmkvWithID(MMKV_ID) }

    // Every later change updates recentlyPlayedSongs first and then writes it, so after the
    // first load memory is the source of truth; see ListenStatsManager.loadEvents.
    @Volatile
    private var historyLoaded = false

    /** Observable twin of historyLoaded, for UI that should wait for the first load. */
    val isLoaded = mutableStateOf(false)

    suspend fun loadHistory()
    {
        if (historyLoaded) {return}
        // Read through the writer's queue so a play recorded just before lands first.
        val loadedHistory = MediaController.readPersisted {
            val json = mmkv.decodeString(HISTORY_KEY) ?: return@readPersisted null
            val historyType = object : TypeToken<List<YosMediaItem>>() {}.type
            runCatching {
                gson.fromJson<List<YosMediaItem>>(json, historyType)
            }.getOrNull()
        }
        if (loadedHistory != null) {recentlyPlayedSongs.value = loadedHistory}
        historyLoaded = true
        isLoaded.value = true
    }

    fun recordPlay(song: YosMediaItem)
    {
        if (!SettingsLibrary.ListenHistory) {return}

        val currentHistory = recentlyPlayedSongs.value.toMutableList()
        currentHistory.removeAll { it.uri == song.uri }
        currentHistory.add(0, song)
        if (currentHistory.size > MAX_HISTORY_SIZE) {currentHistory.subList(MAX_HISTORY_SIZE, currentHistory.size).clear()}
        recentlyPlayedSongs.value = currentHistory
        // Gson + MMKV off the main thread, in order with other saves.
        val snapshot = currentHistory.toList()
        MediaController.persist { persistHistory(snapshot) }
    }

    private fun persistHistory(historyList: List<YosMediaItem>)
    {
        val json = gson.toJson(historyList)
        mmkv.encode(HISTORY_KEY, json)
    }
}
