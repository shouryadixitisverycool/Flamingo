package yos.music.player.data.libraries

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/**
 * The album/artist index must return exactly what the old per-call filters returned:
 * same keys, same order, same songs per key.
 */
class LibraryIndexTest {
    private fun song(id: Int, album: String?, artists: List<String>?) = YosMediaItem(
        uri = null, mediaId = id.toString(), mimeType = null, title = "t$id", writer = null,
        compilation = null, composer = null, artists = artists?.joinToString("|"), album = album,
        albumArtists = null, thumb = null, trackNumber = null, discNumber = null, genre = null,
        recordingDay = null, recordingMonth = null, recordingYear = null, releaseYear = null,
        artistId = null, albumId = null, genreId = null, author = null, addDate = null,
        duration = 0L, modifiedDate = null, cdTrackNumber = null,
    )

    // Parsing is not under test here; artists are stored pre-split with "|".
    private val artistsOf: (YosMediaItem) -> List<String> =
        { it.artists?.split("|") ?: defaultArtists }

    private fun randomLibrary(seed: Int): List<YosMediaItem> {
        val random = Random(seed)
        val albums = listOf(null, "A", "B", "C", "Unknown Album", "D")
        val artists = listOf("x", "y", "z", "Unknown Artist", "w")
        return List(random.nextInt(0, 300)) { id ->
            val songArtists = if (random.nextInt(6) == 0) {
                null
            } else {
                // Duplicates inside one song are allowed and must not duplicate the song.
                List(random.nextInt(1, 4)) { artists.random(random) }
            }
            song(id, albums.random(random), songArtists)
        }
    }

    @Test
    fun albumIndexMatchesFilter() {
        repeat(50) { seed ->
            val songs = randomLibrary(seed)
            val index = groupSongsByAlbum(songs)

            val oldAlbums = songs.distinctBy { it.album ?: defaultAlbum }.map { it.album ?: defaultAlbum }
            assertEquals(oldAlbums, index.keys.toList())
            for (album in oldAlbums + "missing") {
                val old = songs.filter { (it.album ?: defaultAlbum) == album }
                assertEquals(old, index[album] ?: emptyList<YosMediaItem>())
            }
        }
    }

    @Test
    fun artistIndexMatchesFilter() {
        repeat(50) { seed ->
            val songs = randomLibrary(seed)
            val index = groupSongsByArtist(songs, artistsOf)

            val oldArtists = songs.flatMap(artistsOf).distinct()
            assertEquals(oldArtists, index.keys.toList())
            for (artist in oldArtists + "missing") {
                val old = songs.filter { artistsOf(it).contains(artist) }
                assertEquals(old, index[artist] ?: emptyList<YosMediaItem>())
            }
        }
    }
}
