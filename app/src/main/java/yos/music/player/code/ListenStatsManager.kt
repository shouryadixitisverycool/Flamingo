package yos.music.player.code

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.tencent.mmkv.MMKV
import java.util.EnumMap
import yos.music.player.data.libraries.ListenStatsEvent
import yos.music.player.data.libraries.ListenStatsLibrary
import yos.music.player.data.libraries.StatsLibraryIndex
import yos.music.player.data.libraries.StatsPeriod
import yos.music.player.data.libraries.StatsPeriodSnapshot

@Stable
object ListenStatsManager
{
    private const val MMKV_ID = "yos_listen_stats"
    private const val EVENTS_KEY = "listen_stats_events"
    private const val PENDING_KEY = "listen_stats_pending_events"

    val statsEvents = mutableStateOf<List<ListenStatsEvent>>(emptyList())
    val liveSessionEvents = mutableStateOf<List<ListenStatsEvent>>(emptyList())
    val statsCacheVersion = mutableIntStateOf(0)
    /** Bumped on explicit bulk changes (clear or import), not normal plays. */
    val statsResetVersion = mutableIntStateOf(0)

    private val gson by lazy { GsonBuilder().create() }

    private val mmkv by lazy { MMKV.mmkvWithID(MMKV_ID) }

    private val eventListType = object : TypeToken<List<ListenStatsEvent>>() {}.type

    private val cacheLock = Any()
    private val cachedPeriodSnapshots = EnumMap<StatsPeriod, StatsPeriodSnapshot>(StatsPeriod::class.java)
    private var cachedStatsEvents: List<ListenStatsEvent>? = null
    private var cachedLibraryIndex: StatsLibraryIndex? = null

    // Every later change updates statsEvents first and then writes it, so after the first
    // load memory is the source of truth. MainActivity calls loadEvents on every create;
    // reloading then could replace a commit made while the read waited with an older list.
    @Volatile
    private var eventsLoaded = false

    /** Observable twin of eventsLoaded, for UI that should wait for the first load. */
    val isLoaded = mutableStateOf(false)

    suspend fun loadEvents()
    {
        if (eventsLoaded) {return}
        // Read through the writer's queue: a commit queued just before must land first,
        // or this would reload the older list and later write it back over the commit.
        val (loadedEvents, pendingEvents) = MediaController.readPersisted {
            decodeEventList(EVENTS_KEY) to decodeEventList(PENDING_KEY)
        }

        if (pendingEvents.isNotEmpty())
        {
            val mergedEvents = loadedEvents + pendingEvents
            statsEvents.value = mergedEvents
            invalidateStatsCache()
            // One block, so the pending events are only dropped once they're in the merged list.
            MediaController.persist {
                persistEvents(mergedEvents)
                mmkv.removeValueForKey(PENDING_KEY)
            }
        }
        else
        {
            statsEvents.value = loadedEvents
            invalidateStatsCache()
        }
        eventsLoaded = true
        isLoaded.value = true
    }

    private fun decodeEventList(storageKey: String): List<ListenStatsEvent>
    {
        val json = mmkv.decodeString(storageKey) ?: return emptyList()
        return runCatching {
            gson.fromJson<List<ListenStatsEvent>>(json, eventListType)
        }.getOrNull() ?: emptyList()
    }

    fun commitEvents(newEvents: List<ListenStatsEvent>)
    {
        if (newEvents.isEmpty()) {return}

        val updatedEvents = statsEvents.value + newEvents
        statsEvents.value = updatedEvents
        liveSessionEvents.value = emptyList()
        invalidateStatsCache()
        MediaController.persist {
            persistEvents(updatedEvents)
            mmkv.removeValueForKey(PENDING_KEY)
        }
    }

    fun persistPendingEvents(pendingEvents: List<ListenStatsEvent>)
    {
        if (pendingEvents.isEmpty())
        {
            clearPendingEvents()
            return
        }
        MediaController.persist { mmkv.encode(PENDING_KEY, gson.toJson(pendingEvents)) }
    }

    fun clearPendingEvents()
    {
        MediaController.persist { mmkv.removeValueForKey(PENDING_KEY) }
    }

    fun clearAllEvents()
    {
        statsEvents.value = emptyList()
        liveSessionEvents.value = emptyList()
        statsResetVersion.intValue++
        invalidateStatsCache()
        // Through the same writer as every other events write, so a write queued
        // before the clear can't restore the old list.
        MediaController.persist {
            mmkv.removeValueForKey(EVENTS_KEY)
            mmkv.removeValueForKey(PENDING_KEY)
        }
    }

    fun exportEventsAsJson(): String
    {
        return gson.toJson(statsEvents.value)
    }

    fun importEventsFromJson(json: String, replaceExisting: Boolean): Int
    {
        val importedEvents: List<ListenStatsEvent> = runCatching {
            gson.fromJson<List<ListenStatsEvent>>(json, eventListType)
        }.getOrNull() ?: return -1

        val resultingEvents: List<ListenStatsEvent>
        if (replaceExisting)
        {
            resultingEvents = importedEvents
        }
        else
        {
            val existingEventKeys = statsEvents.value.map { "${it.uri}|${it.timestampMs}|${it.dayStartMs}" }.toHashSet()
            val deduplicatedImports = importedEvents.filter { "${it.uri}|${it.timestampMs}|${it.dayStartMs}" !in existingEventKeys }
            resultingEvents = statsEvents.value + deduplicatedImports
        }

        val sortedEvents = resultingEvents.sortedBy { it.timestampMs }
        statsEvents.value = sortedEvents
        statsResetVersion.intValue++
        invalidateStatsCache()
        persistEventsAsync(sortedEvents)
        return importedEvents.size
    }

    fun snapshotForPeriod(period: StatsPeriod, liveEvents: List<ListenStatsEvent>): StatsPeriodSnapshot
    {
        val cachedSnapshot = cachedSnapshotForPeriod(period)
        if (liveEvents.isEmpty()) {return cachedSnapshot}

        val livePeriodEvents = ListenStatsLibrary.filterEventsForPeriod(liveEvents, period)
        if (livePeriodEvents.isEmpty()) {return cachedSnapshot}

        val liveSnapshot = synchronized(cacheLock)
        {
            ListenStatsLibrary.buildSnapshot(livePeriodEvents, cachedLibraryIndex())
        }
        return ListenStatsLibrary.mergeSnapshots(cachedSnapshot, liveSnapshot)
    }

    private fun cachedSnapshotForPeriod(period: StatsPeriod): StatsPeriodSnapshot
    {
        synchronized(cacheLock)
        {
            ensureStatsCacheSourceIsFresh()
            cachedPeriodSnapshots[period]?.let { return it }

            val periodEvents = ListenStatsLibrary.filterEventsForPeriod(statsEvents.value, period)
            val snapshot = ListenStatsLibrary.buildSnapshot(periodEvents, cachedLibraryIndex())
            cachedPeriodSnapshots[period] = snapshot
            return snapshot
        }
    }

    private fun cachedLibraryIndex(): StatsLibraryIndex
    {
        cachedLibraryIndex?.let { return it }
        val libraryIndex = ListenStatsLibrary.buildLibraryIndex()
        cachedLibraryIndex = libraryIndex
        return libraryIndex
    }

    private fun ensureStatsCacheSourceIsFresh()
    {
        if (cachedStatsEvents === statsEvents.value) {return}
        cachedStatsEvents = statsEvents.value
        cachedPeriodSnapshots.clear()
    }

    private fun invalidateStatsCache()
    {
        synchronized(cacheLock)
        {
            cachedStatsEvents = null
            cachedLibraryIndex = null
            cachedPeriodSnapshots.clear()
            statsCacheVersion.intValue++
        }
    }

    private fun persistEvents(allEvents: List<ListenStatsEvent>)
    {
        mmkv.encode(EVENTS_KEY, gson.toJson(allEvents))
    }

    private fun persistEventsAsync(allEvents: List<ListenStatsEvent>)
    {
        // Every write to the events and pending keys goes through this one ordered writer,
        // so an older list can't overwrite a newer one or undo a clear.
        MediaController.persist { persistEvents(allEvents) }
    }
}
