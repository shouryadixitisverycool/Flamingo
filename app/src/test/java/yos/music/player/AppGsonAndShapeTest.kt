package yos.music.player

import com.google.gson.GsonBuilder
import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import yos.music.player.data.libraries.Folder
import yos.music.player.data.libraries.PlayList
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.YosStringWrapper
import yos.music.player.ui.theme.YosRoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

class AppGsonAndShapeTest {

    @Test
    fun appGson_roundTripsCoreModelsAndSkipsUnknownFields() {
        val gson = AppGson.instance
        val item = YosMediaItem(
            uri = null,
            mediaId = "42",
            mimeType = "audio/mpeg",
            title = "City Moon",
            writer = "Writer",
            compilation = null,
            composer = "Composer",
            artists = "Dream Neon",
            album = "Moon Shadow",
            albumArtists = "Dream Neon",
            thumb = null,
            trackNumber = 3,
            discNumber = 1,
            genre = "Synthwave",
            recordingDay = 12,
            recordingMonth = 5,
            recordingYear = 2024,
            releaseYear = 2024,
            artistId = 7L,
            albumId = 9L,
            genreId = 2L,
            author = "Author",
            addDate = 1700000000L,
            duration = 215000L,
            modifiedDate = 1700000001L,
            cdTrackNumber = 3,
        )
        val json = gson.toJson(item)
        val decoded = gson.fromJson(json, YosMediaItem::class.java)
        assertEquals(item, decoded)

        // Unknown field forward-compatibility
        val withExtra = json.dropLast(1) + ""","futureField":{"nested":[1,2,3]}}"""
        assertEquals(item, gson.fromJson(withExtra, YosMediaItem::class.java))

        val folder = Folder("Bench", "/sdcard/Music/bench", listOf(item))
        assertEquals(folder, gson.fromJson(gson.toJson(folder), Folder::class.java))

        val playlist = PlayList(
            listID = "pl-1",
            name = "Favorites",
            songDataList = emptyList(),
            description = "Late night",
            coverUri = "content://cover/1",
            isPinned = true,
            pinOrder = 0,
        )
        assertEquals(playlist, gson.fromJson(gson.toJson(playlist), PlayList::class.java))

        val wrapper = YosStringWrapper("/sdcard/Music/hidden")
        assertEquals(wrapper, gson.fromJson(gson.toJson(wrapper), YosStringWrapper::class.java))
    }

    @Test
    fun appGson_deserializesLegacyReflectiveFixturesWithMissingOptionalsAndLegacyNullStrings() {
        val parsedUris = mutableListOf<String>()
        val gson = AppGson.create(uriParser = { raw ->
            parsedUris.add(raw)
            null
        })

        // Matches JSON previously written by reflective Gson (non-null media URI, absent optional
        // fields, plus "thumb":"null" written by the old non-null-safe UriTypeAdapter)
        val legacyMediaItemJson = """
            {
              "uri": "content://media/external/audio/media/101",
              "mediaId": "101",
              "title": "Legacy Song",
              "artists": "Artist A, Artist B",
              "album": "Old Album",
              "thumb": "null",
              "duration": 180000,
              "modifiedDate": 1700000500
            }
        """.trimIndent()
        val decodedItem = gson.fromJson(legacyMediaItemJson, YosMediaItem::class.java)
        assertEquals("101", decodedItem.mediaId)
        assertEquals("Legacy Song", decodedItem.title)
        assertEquals("Artist A, Artist B", decodedItem.artists)
        assertEquals("Old Album", decodedItem.album)
        assertEquals(180000L, decodedItem.duration)
        assertEquals(1700000500L, decodedItem.modifiedDate)
        assertNull(decodedItem.writer)
        assertNull(decodedItem.trackNumber)
        assertEquals(
            listOf("content://media/external/audio/media/101", "null"),
            parsedUris,
        )

        // Legacy PlayList JSON written before description/coverUri/isPinned/pinOrder existed,
        // including duplicate song URIs preserved in order
        parsedUris.clear()
        val legacyPlaylistJson = """
            {
              "listID": "legacy-pl",
              "name": "Roadtrip",
              "songDataList": [
                "content://media/external/audio/media/1",
                "content://media/external/audio/media/2",
                "content://media/external/audio/media/1"
              ]
            }
        """.trimIndent()
        val decodedPlaylist = gson.fromJson(legacyPlaylistJson, PlayList::class.java)
        assertEquals("legacy-pl", decodedPlaylist.listID)
        assertEquals("Roadtrip", decodedPlaylist.name)
        assertNull(decodedPlaylist.description)
        assertNull(decodedPlaylist.coverUri)
        assertFalse(decodedPlaylist.isPinned)
        assertNull(decodedPlaylist.pinOrder)
        assertEquals(
            listOf(
                "content://media/external/audio/media/1",
                "content://media/external/audio/media/2",
                "content://media/external/audio/media/1",
            ),
            parsedUris,
        )

        // Compare serialized output structure against legacy reflective Gson on the same model
        val reflectiveGson = GsonBuilder()
            .registerTypeAdapter(Uri::class.java, object : TypeAdapter<Uri>() {
                override fun write(out: JsonWriter, value: Uri?) {
                    out.value(value?.toString())
                }
                override fun read(`in`: JsonReader): Uri? = null
            })
            .create()
        val legacyWrapperJson = reflectiveGson.toJson(YosStringWrapper("Rock"))
        assertEquals(YosStringWrapper("Rock"), gson.fromJson(legacyWrapperJson, YosStringWrapper::class.java))
        val legacyFolderJson = reflectiveGson.toJson(Folder("Music", "/sdcard/Music", listOf(decodedItem)))
        val decodedFolder = gson.fromJson(legacyFolderJson, Folder::class.java)
        assertEquals("Music", decodedFolder.name)
        assertEquals("/sdcard/Music", decodedFolder.path)
        assertEquals(1, decodedFolder.songs.size)
        assertEquals("Legacy Song", decodedFolder.songs[0].title)
    }

    @Test
    fun yosRoundedCornerShape_implementsValueEqualityAndHashCode() {
        val a = YosRoundedCornerShape(10.dp)
        val b = YosRoundedCornerShape(10.dp)
        val c = YosRoundedCornerShape(14.dp)
        val d = YosRoundedCornerShape(10.dp, mSize = Size(100f, 50f))

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
        assertNotEquals(a, d)
    }
}
