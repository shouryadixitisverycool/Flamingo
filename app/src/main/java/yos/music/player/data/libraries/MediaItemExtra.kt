package yos.music.player.data.libraries

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import java.util.concurrent.ConcurrentHashMap

const val defaultArtistsName = "Unknown Artist"
val defaultArtists = listOf(defaultArtistsName)
const val defaultTitle = "Unknown Work"
const val defaultAlbum = "Unknown Album"
private val artistSplitExceptions = listOf("Tyler, The Creator")

val MediaItem.uri: Uri?
    get() = this.localConfiguration?.uri

fun YosMediaItem.lazyListKey(index: Int): String
{
    return "$index:${uri ?: mediaId ?: title ?: hashCode()}"
}

val MediaItem.title: String?
    get() = this.mediaMetadata.title?.toString()

val MediaItem.writer: String?
    get() = this.mediaMetadata.writer?.toString()

val MediaItem.compilation: String?
    get() = this.mediaMetadata.compilation?.toString()

val MediaItem.composer: String?
    get() = this.mediaMetadata.composer?.toString()

val MediaItem.artists: List<String>?
    get() = this.mediaMetadata.artist?.toString()?.toMultipleArtists()

val MediaItem.artistsName: String?
    get() = this.mediaMetadata.artist?.toString()?.toMultipleArtists()?.toArtistsString()

val MediaItem.album: String?
    get() = this.mediaMetadata.albumTitle?.toString()

val MediaItem.albumArtists: String?
    get() = this.mediaMetadata.albumArtist?.toString()

val MediaItem.thumb: Uri?
    get() = this.mediaMetadata.artworkUri

val MediaItem.trackNumber: Int?
    get() = this.mediaMetadata.trackNumber

val MediaItem.discNumber: Int?
    get() = this.mediaMetadata.discNumber

val MediaItem.genre: String?
    get() = this.mediaMetadata.genre?.toString()

val MediaItem.recordingDay: Int?
    get() = this.mediaMetadata.recordingDay

val MediaItem.recordingMonth: Int?
    get() = this.mediaMetadata.recordingMonth

val MediaItem.recordingYear: Int?
    get() = this.mediaMetadata.recordingYear

val MediaItem.releaseYear: Int?
    get() = this.mediaMetadata.releaseYear

val MediaItem.extras: Bundle?
    get() = this.mediaMetadata.extras

val MediaItem.artistId: Long?
    get() = SongExtras.long(mediaMetadata.extras, SongExtras.ARTIST_ID, "ArtistId")

val MediaItem.albumId: Long?
    get() = SongExtras.long(mediaMetadata.extras, SongExtras.ALBUM_ID, "AlbumId")

val MediaItem.genreId: Long?
    get() = SongExtras.long(mediaMetadata.extras, SongExtras.GENRE_ID, "GenreId")

val MediaItem.author: String?
    get() = this.mediaMetadata.extras?.getString("Author")

val MediaItem.addDate: Long?
    get() = SongExtras.long(mediaMetadata.extras, SongExtras.ADD_DATE, "AddDate")

val MediaItem.duration: Long
    get() = SongExtras.long(mediaMetadata.extras, SongExtras.DURATION, "Duration") ?: 0

val MediaItem.modifiedDate: Long?
    get() = SongExtras.long(mediaMetadata.extras, SongExtras.MODIFIED_DATE, "ModifiedDate")

val MediaItem.cdTrackNumber: Int?
    get() = SongExtras.long(mediaMetadata.extras, SongExtras.CD_TRACK_NUMBER, "CdTrackNumber")?.toInt()

/**
 * Song fields carried in MediaMetadata.extras. media3 copies these extras into every
 * MediaSession queue item it sends to the system, for the whole queue, on each timeline
 * change. One LongArray parcels far faster than seven separately keyed values.
 *
 * Reads match the old per-key Bundle.getLong/getInt: a missing field reads as 0, and
 * null extras read as null.
 */
internal object SongExtras {
    private const val PACKED_KEY = "SongFields"
    // Marks a field that was null. Reads back as 0, like a missing key did; no real id,
    // date or duration is Long.MIN_VALUE, so don't store it on purpose.
    private const val ABSENT = Long.MIN_VALUE

    const val ARTIST_ID = 0
    const val ALBUM_ID = 1
    const val GENRE_ID = 2
    const val ADD_DATE = 3
    const val DURATION = 4
    const val MODIFIED_DATE = 5
    const val CD_TRACK_NUMBER = 6
    private const val FIELD_COUNT = 7

    fun bundle(
        artistId: Long?,
        albumId: Long?,
        genreId: Long?,
        author: String?,
        addDate: Long?,
        duration: Long?,
        modifiedDate: Long?,
        cdTrackNumber: Int?,
    ): Bundle = Bundle(2).apply {
        val fields = LongArray(FIELD_COUNT) { ABSENT }
        artistId?.let { fields[ARTIST_ID] = it }
        albumId?.let { fields[ALBUM_ID] = it }
        genreId?.let { fields[GENRE_ID] = it }
        addDate?.let { fields[ADD_DATE] = it }
        duration?.let { fields[DURATION] = it }
        modifiedDate?.let { fields[MODIFIED_DATE] = it }
        cdTrackNumber?.let { fields[CD_TRACK_NUMBER] = it.toLong() }
        putLongArray(PACKED_KEY, fields)
        putString("Author", author)
    }

    /** [legacyKey] covers extras written in the old one-key-per-field format. */
    fun long(extras: Bundle?, index: Int, legacyKey: String): Long? {
        if (extras == null) return null
        val fields = extras.getLongArray(PACKED_KEY)
            ?: return if (legacyKey == "CdTrackNumber") {
                extras.getInt(legacyKey).toLong()
            } else {
                extras.getLong(legacyKey)
            }
        val value = fields.getOrNull(index) ?: return 0
        return if (value == ABSENT) 0 else value
    }
}

// Splitting runs once per song for every artist lookup, so results are memoized per
// separator setting. Reading ArtistSplitSeparators on each call keeps Compose observing it.
private class ArtistSplitCache(val separators: String) {
    val delimiters: List<String> = buildList {
        add("、")
        separators
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { add(it) }
    }.distinct()

    val results = ConcurrentHashMap<String, List<String>>()
}

@Volatile
private var artistSplitCache: ArtistSplitCache? = null

private const val ARTIST_SPLIT_CACHE_LIMIT = 50_000

fun String.toMultipleArtists(): List<String> {
    val separators = SettingsLibrary.ArtistSplitSeparators
    val cache = artistSplitCache?.takeIf { it.separators == separators }
        ?: ArtistSplitCache(separators).also { artistSplitCache = it }

    cache.results[this]?.let { return it }
    val result = splitArtists(cache.delimiters)
    if (cache.results.size >= ARTIST_SPLIT_CACHE_LIMIT) cache.results.clear()
    cache.results[this] = result
    return result
}

private fun String.splitArtists(delimiters: List<String>): List<String> {
    var protectedArtistsText = this
    val protectedArtistMap = mutableMapOf<String, String>()

    artistSplitExceptions.forEachIndexed { index, artistException ->
        if (delimiters.any { artistException.contains(it) } && protectedArtistsText.contains(artistException)) {
            val placeholder = "__ARTIST_EXCEPTION_${index}__"
            protectedArtistsText = protectedArtistsText.replace(artistException, placeholder)
            protectedArtistMap[placeholder] = artistException
        }
    }

    val splitArtists = delimiters.fold(listOf(protectedArtistsText)) { currentArtists, delimiter ->
        currentArtists.flatMap { artist ->
            artist.split(delimiter).map { it.trim() }
        }
    }.map { protectedArtistMap[it] ?: it }
        .filter { it.isNotEmpty() }

    return splitArtists.ifEmpty { listOf(this.trim()) }
}

fun List<String>.toArtistsString(): String {
    return this.joinToString("、")
}
