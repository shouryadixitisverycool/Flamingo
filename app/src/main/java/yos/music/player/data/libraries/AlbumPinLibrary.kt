package yos.music.player.data.libraries

import androidx.compose.runtime.Stable
import com.funny.data_saver.core.mutableDataSaverListStateOf
import yos.music.player.data.NormalSaver

/**
 * Albums the user pinned to the top of the Library, saved in MMKV so they survive restarts.
 *
 * Albums are keyed by name, the same key [MusicLibrary.Album] uses. A pin on an album that
 * is no longer in the library is kept, so it comes back if the album is rescanned, but it is
 * not shown: callers pass the stored list through [pinnedFirst] or filter it themselves.
 */
@Stable
object AlbumPinLibrary {
    private var pinnedSaver by mutableDataSaverListStateOf(
        dataSaverInterface = NormalSaver,
        key = "pinned_albums",
        initialValue = listOf<YosStringWrapper>()
    )

    /** Pinned album names, oldest pin first, deduplicated. */
    val pinnedAlbums: List<String>
        get() = pinnedSaver.map { it.value }.distinct()

    fun isPinned(album: String): Boolean = pinnedSaver.any { it.value == album }

    /** New pins go to the end of the pinned block, like playlist pins. */
    fun pin(album: String) {
        if (album.isBlank() || isPinned(album)) return
        pinnedSaver = pinnedSaver + YosStringWrapper(album)
    }

    fun unpin(album: String) {
        if (!isPinned(album)) return
        pinnedSaver = pinnedSaver.filterNot { it.value == album }
    }

    /** Returns true if the album is pinned after the call. */
    fun toggle(album: String): Boolean {
        if (album.isBlank()) return false
        return if (isPinned(album)) {
            unpin(album)
            false
        } else {
            pin(album)
            true
        }
    }
}

/**
 * Pinned albums that are currently present in [presentAlbums], deduplicated and in pin order.
 */
internal fun presentPinnedAlbums(
    presentAlbums: Set<String>,
    pinned: List<String>,
): List<String> {
    if (pinned.isEmpty() || presentAlbums.isEmpty()) return emptyList()
    return pinned.distinct().filter { it in presentAlbums }
}

/**
 * [albums] reordered so the pinned ones come first, in pin order. Pins for albums that are
 * not in [albums] are skipped; the unpinned rest keeps its original order.
 */
internal fun pinnedFirst(albums: List<String>, pinned: List<String>): List<String> {
    if (pinned.isEmpty()) return albums
    val pinnedPresent = presentPinnedAlbums(albums.toHashSet(), pinned)
    if (pinnedPresent.isEmpty()) return albums
    val pinnedSet = pinnedPresent.toHashSet()
    return pinnedPresent + albums.filterNot { it in pinnedSet }
}

/**
 * Album names, newest first, ranked by the latest MediaStore date added among each album's
 * songs. Albums where no song has a positive date added are left out (SongExtras reads
 * missing dates as 0). Ties keep library order.
 */
internal fun rankAlbumsByDateAdded(albumSongs: Map<String, List<YosMediaItem>>): List<String> {
    return albumSongs.entries
        .mapNotNull { (album, songs) ->
            songs.maxOfOrNull { it.addDate?.takeIf { date -> date > 0L } ?: Long.MIN_VALUE }
                ?.takeIf { it != Long.MIN_VALUE }
                ?.let { album to it }
        }
        .sortedByDescending { it.second }
        .map { it.first }
}
