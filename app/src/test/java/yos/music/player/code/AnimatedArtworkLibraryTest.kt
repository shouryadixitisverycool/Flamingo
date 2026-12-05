package yos.music.player.code

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

class AnimatedArtworkLibraryTest
{
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun File.touch(relativePath: String): File =
        File(this, relativePath).also {
            it.parentFile?.mkdirs()
            it.writeBytes(ByteArray(1))
        }

    @Test
    fun pickBestStreamUrl_prefersHighestResolutionAvcStream()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1",RESOLUTION=2160x2160,BANDWIDTH=20000000
            hvc-2160.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1",RESOLUTION=486x486,BANDWIDTH=1000000
            avc-486.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1",RESOLUTION=1080x1080,BANDWIDTH=6000000
            avc-1080.m3u8
        """.trimIndent()

        val streamUrl = AnimatedArtworkLibrary.pickBestStreamUrl(
            masterPlaylist,
            "https://example.com/artwork/master.m3u8"
        )

        assertEquals("https://example.com/artwork/avc-1080.m3u8", streamUrl)
    }

    @Test
    fun extractMappedMp4Url_resolvesRelativeMapUri()
    {
        val mediaPlaylist = """
            #EXTM3U
            #EXT-X-MAP:URI="cover-.mp4",BYTERANGE="897@0"
            #EXTINF:3.5,
            cover-.mp4
        """.trimIndent()

        val mp4Url = AnimatedArtworkLibrary.extractMappedMp4Url(
            mediaPlaylist,
            "https://example.com/artwork/video.m3u8"
        )

        assertEquals("https://example.com/artwork/cover-.mp4", mp4Url)
    }

    @Test
    fun animatedArtworkFileName_keepsAlbumNameAndMp4Extension()
    {
        assertEquals("A_B Test.mp4", AnimatedArtworkLibrary.animatedArtworkFileName("A/B Test"))
    }

    @Test
    fun animatedArtworkDirectories_walksUpToTheStorageRoot()
    {
        assertEquals(
            listOf(
                File("/storage/emulated/0/Music/Artist/Album/anim"),
                File("/storage/emulated/0/Music/Artist/anim"),
                File("/storage/emulated/0/Music/anim"),
                File("/storage/emulated/0/anim")
            ),
            AnimatedArtworkLibrary.animatedArtworkDirectories(File("/storage/emulated/0/Music/Artist/Album"))
        )
        assertEquals(
            listOf(File("/storage/1234-ABCD/Songs/anim"), File("/storage/1234-ABCD/anim")),
            AnimatedArtworkLibrary.animatedArtworkDirectories(File("/storage/1234-ABCD/Songs"))
        )
    }

    @Test
    fun findLocalArtworkCandidates_findsAnimFolderInLibraryRoot()
    {
        // The v2.1.0 notes example: library in Download/music, cover in Download/music/anim.
        val library = temporaryFolder.newFolder("Download", "music")
        val songDirectory = File(library, "Travis Scott/UTOPIA").apply { mkdirs() }
        val artwork = library.touch("anim/UTOPIA.mp4")

        val candidates = AnimatedArtworkLibrary.findLocalArtworkCandidates(songDirectory, "UTOPIA")

        assertEquals(listOf(artwork), candidates.square)
        assertTrue(candidates.tall.isEmpty())
    }

    @Test
    fun findLocalArtworkCandidates_prefersTheNearestAnimFolder()
    {
        val library = temporaryFolder.newFolder("music")
        val songDirectory = File(library, "Album").apply { mkdirs() }
        val libraryArtwork = library.touch("anim/Album.mp4")
        val albumArtwork = songDirectory.touch("anim/Album.mp4")

        val candidates = AnimatedArtworkLibrary.findLocalArtworkCandidates(songDirectory, "Album")

        assertEquals(listOf(albumArtwork, libraryArtwork), candidates.square)
    }

    @Test
    fun findLocalArtworkCandidates_separatesTallVariant()
    {
        val songDirectory = temporaryFolder.newFolder("music")
        val square = songDirectory.touch("anim/I Brought You My Bullets.mp4")
        val tall = songDirectory.touch("anim/I Brought You My Bullets.tall.mp4")

        val candidates = AnimatedArtworkLibrary.findLocalArtworkCandidates(songDirectory, "I Brought You My Bullets")

        assertEquals(listOf(square), candidates.square)
        assertEquals(listOf(tall), candidates.tall)
    }

    @Test
    fun matchingArtworkFiles_ignoresCaseNormalizationAndIllegalCharacters()
    {
        val directory = temporaryFolder.newFolder("anim")
        val albumName = "Sunset Drive: Vol. 1"
        val accepted = listOf(
            "sunset drive_ vol. 1.MP4",
            "Sunset Drive Vol. 1.mp4",
            "Sunset Drive - Vol 1.mp4",
            "SUNSET DRIVE VOL 1.m4v"
        ).map { directory.touch(it) }
        directory.touch("Sunset Drive Vol. 2.mp4")
        directory.touch("Sunset Drive Vol. 1.jpg")

        val matches = AnimatedArtworkLibrary.matchingArtworkFiles(directory.listFiles()!!.toList(), albumName, tall = false)

        assertEquals(accepted.toSet(), matches.toSet())
        assertEquals("sunset drive_ vol. 1.MP4", matches.first().name)
    }

    @Test
    fun matchingArtworkFiles_matchesDecomposedUnicodeNames()
    {
        val directory = temporaryFolder.newFolder("anim")
        // A file copied from macOS often has a decomposed (NFD) name.
        val decomposed = directory.touch("Cafe\u0301 Tacvba.mp4")

        val matches = AnimatedArtworkLibrary.matchingArtworkFiles(listOf(decomposed), "Caf\u00e9 Tacvba", tall = false)

        assertEquals(listOf(decomposed), matches)
    }

    @Test
    fun matchingArtworkFiles_keepsSymbolOnlyAlbumNamesApart()
    {
        val directory = temporaryFolder.newFolder("anim")
        val divide = directory.touch("\u00f7.mp4")
        directory.touch("+.mp4")

        val matches = AnimatedArtworkLibrary.matchingArtworkFiles(directory.listFiles()!!.toList(), "\u00f7", tall = false)

        assertEquals(listOf(divide), matches)
    }

    @Test
    fun matchingArtworkFiles_keepsCombiningVowelSignsApart()
    {
        val directory = temporaryFolder.newFolder("anim")
        // "काल" and "कल" differ only by the vowel sign "ा", a combining mark.
        val kaal = directory.touch("काल.mp4")

        assertEquals(listOf(kaal), AnimatedArtworkLibrary.matchingArtworkFiles(listOf(kaal), "काल", tall = false))
        assertTrue(AnimatedArtworkLibrary.matchingArtworkFiles(listOf(kaal), "कल", tall = false).isEmpty())
    }

    @Test
    fun matchingArtworkFiles_treatsTallSuffixAsPartOfAnAlbumName()
    {
        val directory = temporaryFolder.newFolder("anim")
        val standTall = directory.touch("Stand.Tall.mp4")
        val files = directory.listFiles()!!.toList()

        // Square cover for the album "Stand.Tall", and tall cover for the album "Stand".
        assertEquals(listOf(standTall), AnimatedArtworkLibrary.matchingArtworkFiles(files, "Stand.Tall", tall = false))
        assertEquals(listOf(standTall), AnimatedArtworkLibrary.matchingArtworkFiles(files, "Stand", tall = true))
        // It is never a square cover for "Stand", even loosely, or for "Stand Tall" loosely.
        assertTrue(AnimatedArtworkLibrary.matchingArtworkFiles(files, "Stand", tall = false).isEmpty())
        assertTrue(AnimatedArtworkLibrary.matchingArtworkFiles(files, "Stand Tall", tall = false).isEmpty())
    }

    @Test
    fun isInFartherAnimFolder_comparesFolderDepth()
    {
        val library = temporaryFolder.newFolder("music")
        val libraryTall = library.touch("anim/Album.tall.mp4")
        val albumSquare = library.touch("Artist/Album/anim/Album.mp4")

        assertTrue(AnimatedArtworkLibrary.isInFartherAnimFolder(libraryTall, albumSquare))
        assertTrue(!AnimatedArtworkLibrary.isInFartherAnimFolder(albumSquare, libraryTall))
        assertTrue(!AnimatedArtworkLibrary.isInFartherAnimFolder(libraryTall, library.touch("anim/Album.mp4")))
    }

    @Test
    fun animatedArtworkCacheFile_separatesArtistsWithMatchingAlbumNames()
    {
        val cacheDirectory = File("/app/cache/animated_artwork")

        val firstArtwork = AnimatedArtworkLibrary.animatedArtworkCacheFile(cacheDirectory, "First Artist", "Greatest Hits")
        val secondArtwork = AnimatedArtworkLibrary.animatedArtworkCacheFile(cacheDirectory, "Second Artist", "Greatest Hits")

        assertEquals(cacheDirectory, firstArtwork.parentFile)
        assertNotEquals(firstArtwork, secondArtwork)
    }

    @Test
    fun readUrlBytes_rejectsOversizedResponses() = runBlocking {
        try
        {
            AnimatedArtworkLibrary.readUrlBytes(ByteArrayInputStream(ByteArray(5)), 4)
            fail("Expected an oversized response to be rejected")
        }
        catch (_: IOException)
        {
        }
    }
}
