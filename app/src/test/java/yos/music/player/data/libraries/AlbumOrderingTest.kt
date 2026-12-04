package yos.music.player.data.libraries

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AlbumOrderingTest {
    private fun song(id: Int, album: String?, addDate: Long?) = YosMediaItem(
        uri = null, mediaId = id.toString(), mimeType = null, title = "t$id", writer = null,
        compilation = null, composer = null, artists = null, album = album,
        albumArtists = null, thumb = null, trackNumber = null, discNumber = null, genre = null,
        recordingDay = null, recordingMonth = null, recordingYear = null, releaseYear = null,
        artistId = null, albumId = null, genreId = null, author = null, addDate = addDate,
        duration = 0L, modifiedDate = null, cdTrackNumber = null,
    )

    @Test
    fun albumsRankedByNewestSong() {
        val songs = listOf(
            song(1, "Old", 100),
            song(2, "Mixed", 50),
            song(3, "New", 300),
            // One fresh song makes the whole album recent.
            song(4, "Mixed", 400),
            song(5, "Old", 120),
        )
        assertEquals(
            listOf("Mixed", "New", "Old"),
            rankAlbumsByDateAdded(groupSongsByAlbum(songs)),
        )
    }

    @Test
    fun albumsWithoutDatesAreLeftOut() {
        val songs = listOf(
            song(1, "Dated", 10),
            song(2, "Undated", null),
            song(3, "ZeroDate", 0L),
            song(4, null, null),
            song(5, "Partly", 0L),
            song(6, "Partly", 5),
        )
        assertEquals(
            listOf("Dated", "Partly"),
            rankAlbumsByDateAdded(groupSongsByAlbum(songs)),
        )
    }

    @Test
    fun tiesKeepLibraryOrder() {
        val songs = listOf(song(1, "B", 7), song(2, "A", 7), song(3, "C", 7))
        assertEquals(listOf("B", "A", "C"), rankAlbumsByDateAdded(groupSongsByAlbum(songs)))
    }

    @Test
    fun pinnedAlbumsComeFirstInPinOrder() {
        val albums = listOf("A", "B", "C", "D")
        assertEquals(listOf("C", "A", "B", "D"), pinnedFirst(albums, listOf("C", "A")))
    }

    @Test
    fun pinsForMissingAlbumsAreSkipped() {
        val albums = listOf("A", "B", "C")
        assertEquals(listOf("B", "A", "C"), pinnedFirst(albums, listOf("Gone", "B", "B")))
    }

    @Test
    fun noPinsReturnsSameList() {
        val albums = listOf("A", "B")
        assertSame(albums, pinnedFirst(albums, emptyList()))
        assertSame(albums, pinnedFirst(albums, listOf("Gone")))
    }

    @Test
    fun emptyAndNegativeDateEdgeCases() {
        assertEquals(emptyList<String>(), rankAlbumsByDateAdded(emptyMap()))
        assertEquals(
            emptyList<String>(),
            rankAlbumsByDateAdded(
                mapOf(
                    "Empty" to emptyList(),
                    "Negative" to listOf(song(1, "Negative", -1L)),
                ),
            ),
        )
        assertEquals(emptyList<String>(), pinnedFirst(emptyList(), listOf("A")))
    }

    @Test
    fun presentPinnedAlbumsDeduplicatesAndFilters() {
        assertEquals(
            listOf("B", "A"),
            presentPinnedAlbums(setOf("A", "B", "C"), listOf("Gone", "B", "B", "A", "B")),
        )
        assertEquals(emptyList<String>(), presentPinnedAlbums(emptySet(), listOf("A")))
    }
}
