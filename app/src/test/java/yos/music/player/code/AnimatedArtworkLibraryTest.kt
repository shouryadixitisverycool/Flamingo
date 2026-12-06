package yos.music.player.code

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
    fun pickBestStreamUrl_prefersSdrHevcWithinQualityCapAndLowestBandwidth()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1.2.4.L120.90",VIDEO-RANGE=PQ,RESOLUTION=720x720,BANDWIDTH=2000000
            hvc-720-hdr.m3u8
            #EXT-X-STREAM-INF:CODECS="hvc1.1.6.L90.90",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=2400000
            hvc-720-high.m3u8
            #EXT-X-STREAM-INF:CODECS="hvc1.1.6.L90.90",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1500000
            hvc-720-low.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1.64001f",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=3000000
            avc-720.m3u8
            #EXT-X-STREAM-INF:CODECS="hvc1.1.6.L90.90",VIDEO-RANGE=SDR,RESOLUTION=1080x1080,BANDWIDTH=4500000
            hvc-1080.m3u8
        """.trimIndent()

        val streamUrl = AnimatedArtworkLibrary.pickBestStreamUrl(
            masterPlaylistText = masterPlaylist,
            masterPlaylistUrl = "https://example.com/artwork/master.m3u8",
            quality = AnimatedArtworkQuality.MEDIUM,
            preferHevc = true
        )

        assertEquals("https://example.com/artwork/hvc-720-low.m3u8", streamUrl)
    }

    @Test
    fun pickBestStreamUrl_fallsBackToAvcWhenHevcUnsupported()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1.1.6.L90.90",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1500000
            hvc-720.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1.64001f",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=3000000
            avc-720-high.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1.64001f",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=2100000
            avc-720-low.m3u8
        """.trimIndent()

        val streamUrl = AnimatedArtworkLibrary.pickBestStreamUrl(
            masterPlaylistText = masterPlaylist,
            masterPlaylistUrl = "https://example.com/artwork/master.m3u8",
            quality = AnimatedArtworkQuality.MEDIUM,
            preferHevc = false
        )

        assertEquals("https://example.com/artwork/avc-720-low.m3u8", streamUrl)
    }

    @Test
    fun pickBestStreamUrl_respectsQualityCapBeforeCodecPreference()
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

        assertEquals(
            "https://example.com/artwork/avc-486.m3u8",
            AnimatedArtworkLibrary.pickBestStreamUrl(
                masterPlaylist,
                "https://example.com/artwork/master.m3u8",
                quality = AnimatedArtworkQuality.LOW,
                preferHevc = true
            )
        )
        assertEquals(
            "https://example.com/artwork/avc-1080.m3u8",
            AnimatedArtworkLibrary.pickBestStreamUrl(
                masterPlaylist,
                "https://example.com/artwork/master.m3u8",
                quality = AnimatedArtworkQuality.HIGH,
                preferHevc = true
            )
        )
    }

    @Test
    fun pickBestStreamUrl_picksSmallestVariantWhenAllExceedQualityCap()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1",RESOLUTION=2160x2160,BANDWIDTH=18000000
            hvc-2160.m3u8
            #EXT-X-STREAM-INF:CODECS="hvc1",RESOLUTION=1080x1080,BANDWIDTH=4000000
            hvc-1080.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1",RESOLUTION=1080x1080,BANDWIDTH=6000000
            avc-1080.m3u8
        """.trimIndent()

        val streamUrl = AnimatedArtworkLibrary.pickBestStreamUrl(
            masterPlaylist,
            "https://example.com/artwork/master.m3u8",
            quality = AnimatedArtworkQuality.LOW,
            preferHevc = true
        )

        assertEquals("https://example.com/artwork/hvc-1080.m3u8", streamUrl)
    }

    @Test
    fun pickBestStreamUrl_skipsDolbyVisionWhenSdrExists()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="dvh1.05.03",RESOLUTION=720x720,BANDWIDTH=1200000
            dv-720.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1.64001f",RESOLUTION=720x720,BANDWIDTH=2500000
            avc-720.m3u8
        """.trimIndent()

        val streamUrl = AnimatedArtworkLibrary.pickBestStreamUrl(
            masterPlaylist,
            "https://example.com/artwork/master.m3u8",
            quality = AnimatedArtworkQuality.MEDIUM,
            preferHevc = true
        )

        assertEquals("https://example.com/artwork/avc-720.m3u8", streamUrl)
    }

    @Test
    fun pickBestStreamUrl_returnsNullWhenOnlyHdrVariantsExist()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="dvh1.05.03",RESOLUTION=720x720,BANDWIDTH=1200000
            dv-720.m3u8
            #EXT-X-STREAM-INF:CODECS="hvc1.2.4.L120.90",VIDEO-RANGE=PQ,RESOLUTION=1080x1080,BANDWIDTH=4000000
            pq-1080.m3u8
        """.trimIndent()

        val streamUrl = AnimatedArtworkLibrary.pickBestStreamUrl(
            masterPlaylist,
            "https://example.com/artwork/master.m3u8",
            quality = AnimatedArtworkQuality.MEDIUM,
            preferHevc = true
        )

        assertNull(streamUrl)
    }

    @Test
    fun pickBestStreamUrl_excludesHevcBeforeResolutionWhenHevcUnsupported()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1.1.6.L90.90",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1500000
            hvc-720.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1.64001f",VIDEO-RANGE=SDR,RESOLUTION=540x540,BANDWIDTH=1800000
            avc-540.m3u8
        """.trimIndent()

        val streamUrl = AnimatedArtworkLibrary.pickBestStreamUrl(
            masterPlaylist,
            "https://example.com/artwork/master.m3u8",
            quality = AnimatedArtworkQuality.MEDIUM,
            preferHevc = false
        )

        assertEquals("https://example.com/artwork/avc-540.m3u8", streamUrl)
    }

    @Test
    fun pickBestStreamUrl_excludesHevc10BitWhenOnlyMain8BitSupported()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1.2.20000000.L123.B0",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1500000
            hvc10-720.m3u8
            #EXT-X-STREAM-INF:CODECS="hev1.2.4.L120.90",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1400000
            hev10-720.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1.64001f",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=2100000
            avc-720.m3u8
        """.trimIndent()

        assertEquals(
            "https://example.com/artwork/avc-720.m3u8",
            AnimatedArtworkLibrary.pickBestStreamUrl(
                masterPlaylist,
                "https://example.com/artwork/master.m3u8",
                quality = AnimatedArtworkQuality.MEDIUM,
                preferHevc = true,
                preferHevc10Bit = false
            )
        )
        assertEquals(
            "https://example.com/artwork/hev10-720.m3u8",
            AnimatedArtworkLibrary.pickBestStreamUrl(
                masterPlaylist,
                "https://example.com/artwork/master.m3u8",
                quality = AnimatedArtworkQuality.MEDIUM,
                preferHevc = true,
                preferHevc10Bit = true
            )
        )
    }

    @Test
    fun pickBestStreamUrl_keepsHevcMain8BitAndRejectsUnsupportedHevcProfiles()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1.4.10.L120.90",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1200000
            hvc-rext-720.m3u8
            #EXT-X-STREAM-INF:CODECS="hvc1.2.20000000.L123.B0",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1500000
            hvc10-720.m3u8
            #EXT-X-STREAM-INF:CODECS="hvc1.1.6.L93.B0",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1800000
            hvc8-720.m3u8
            #EXT-X-STREAM-INF:CODECS="avc1.64001f",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=2100000
            avc-720.m3u8
        """.trimIndent()

        assertEquals(
            "https://example.com/artwork/hvc8-720.m3u8",
            AnimatedArtworkLibrary.pickBestStreamUrl(
                masterPlaylist,
                "https://example.com/artwork/master.m3u8",
                quality = AnimatedArtworkQuality.MEDIUM,
                preferHevc = true,
                preferHevc10Bit = false
            )
        )
        assertEquals(
            "https://example.com/artwork/hvc10-720.m3u8",
            AnimatedArtworkLibrary.pickBestStreamUrl(
                masterPlaylist,
                "https://example.com/artwork/master.m3u8",
                quality = AnimatedArtworkQuality.MEDIUM,
                preferHevc = true,
                preferHevc10Bit = true
            )
        )
    }

    @Test
    fun pickBestStreamUrl_returnsNullWhenOnlyUnsupported10BitHevcAndHdrExist()
    {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:CODECS="hvc1.2.20000000.L123.B0",VIDEO-RANGE=SDR,RESOLUTION=720x720,BANDWIDTH=1500000
            hvc10-720.m3u8
            #EXT-X-STREAM-INF:CODECS="dvh1.05.03",RESOLUTION=720x720,BANDWIDTH=1200000
            dv-720.m3u8
        """.trimIndent()

        assertNull(
            AnimatedArtworkLibrary.pickBestStreamUrl(
                masterPlaylist,
                "https://example.com/artwork/master.m3u8",
                quality = AnimatedArtworkQuality.MEDIUM,
                preferHevc = true,
                preferHevc10Bit = false
            )
        )
    }

    @Test
    fun evictCacheToLimit_keepsNewestFilesWhenMultipleFit()
    {
        val cacheDir = temporaryFolder.newFolder("animated_artwork_lru")
        val oldest = File(cacheDir, "c_oldest.mp4").apply {
            writeBytes(ByteArray(100))
            setLastModified(1_000L)
        }
        val middle = File(cacheDir, "b_middle.mp4").apply {
            writeBytes(ByteArray(100))
            setLastModified(2_000L)
        }
        val newest = File(cacheDir, "a_newest.mp4").apply {
            writeBytes(ByteArray(100))
            setLastModified(3_000L)
        }

        val deleted = AnimatedArtworkLibrary.evictCacheToLimit(
            cacheDirectory = cacheDir,
            maxBytes = 200L
        )

        assertEquals(1, deleted)
        assertFalse(oldest.exists())
        assertTrue(middle.exists())
        assertTrue(newest.exists())
    }

    @Test
    fun evictCacheToLimit_evictsOldestFilesFirstAndPreservesProtectedFile()
    {
        val cacheDir = temporaryFolder.newFolder("animated_artwork")
        val oldest = File(cacheDir, "a_oldest.mp4").apply {
            writeBytes(ByteArray(100))
            setLastModified(1_000L)
        }
        val middle = File(cacheDir, "b_middle.mp4").apply {
            writeBytes(ByteArray(100))
            setLastModified(2_000L)
        }
        val newest = File(cacheDir, "c_newest.mp4").apply {
            writeBytes(ByteArray(100))
            setLastModified(3_000L)
        }

        val deleted = AnimatedArtworkLibrary.evictCacheToLimit(
            cacheDirectory = cacheDir,
            maxBytes = 150L,
            protectedFile = oldest
        )

        assertEquals(2, deleted)
        assertTrue(oldest.exists())
        assertFalse(middle.exists())
        assertFalse(newest.exists())
    }

    @Test
    fun evictCacheToLimit_zeroDeletesAllCachedVideos()
    {
        val cacheDir = temporaryFolder.newFolder("animated_artwork_zero")
        val first = File(cacheDir, "first.mp4").apply { writeBytes(ByteArray(50)) }
        val second = File(cacheDir, "second.mp4").apply { writeBytes(ByteArray(50)) }
        val hiddenTemp = File(cacheDir, ".hidden.mp4.tmp").apply { writeBytes(ByteArray(50)) }

        val deleted = AnimatedArtworkLibrary.evictCacheToLimit(cacheDir, 0L)

        assertEquals(2, deleted)
        assertFalse(first.exists())
        assertFalse(second.exists())
        assertTrue(hiddenTemp.exists())
    }

    @Test
    fun urlCache_pruneRemovesOldestEntries()
    {
        val entries = linkedMapOf(
            "k1" to AnimatedArtworkLibrary.CachedStreamEntry("https://example.com/1.m3u8", true, 100L),
            "k2" to AnimatedArtworkLibrary.CachedStreamEntry("https://example.com/2.m3u8", true, 300L),
            "k3" to AnimatedArtworkLibrary.CachedStreamEntry("https://example.com/3.m3u8", true, 200L)
        )

        AnimatedArtworkLibrary.pruneUrlCache(entries, maxEntries = 2)

        assertEquals(setOf("k2", "k3"), entries.keys)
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
        assertFalse(AnimatedArtworkLibrary.isInFartherAnimFolder(albumSquare, libraryTall))
        assertFalse(AnimatedArtworkLibrary.isInFartherAnimFolder(libraryTall, library.touch("anim/Album.mp4")))
    }

    @Test
    fun animatedArtworkCacheFile_separatesArtistsAndQualities()
    {
        val cacheDirectory = File("/app/cache/animated_artwork")

        val firstArtwork = AnimatedArtworkLibrary.animatedArtworkCacheFile(
            cacheDirectory, "First Artist", "Greatest Hits", AnimatedArtworkQuality.MEDIUM
        )
        val secondArtwork = AnimatedArtworkLibrary.animatedArtworkCacheFile(
            cacheDirectory, "Second Artist", "Greatest Hits", AnimatedArtworkQuality.MEDIUM
        )
        val highQualityArtwork = AnimatedArtworkLibrary.animatedArtworkCacheFile(
            cacheDirectory, "First Artist", "Greatest Hits", AnimatedArtworkQuality.HIGH
        )

        assertEquals(cacheDirectory, firstArtwork.parentFile)
        assertNotEquals(firstArtwork, secondArtwork)
        assertNotEquals(firstArtwork, highQualityArtwork)
    }

    @Test
    fun combineArtworkSources_skipsRemoteLookupWhenPreferTallAndLocalTallExists() = runBlocking {
        val library = temporaryFolder.newFolder("music_prefer_tall")
        val tall = library.touch("anim/Album.tall.mp4")
        var remoteCalled = false

        val result = AnimatedArtworkLibrary.combineArtworkSources(
            localSquareFile = null,
            localTallFile = tall,
            preferTall = true
        ) {
            remoteCalled = true
            AnimatedArtworkSource.Stream("https://example.com/stream.m3u8", isHls = true, cacheKey = "k")
        }

        assertFalse(remoteCalled)
        assertEquals(AnimatedArtworkLibrary.AnimatedArtwork(square = null, tall = tall), result)
    }

    @Test
    fun combineArtworkSources_usesRemoteStreamWhenNotPreferTallAndOnlyLocalTallExists() = runBlocking {
        val library = temporaryFolder.newFolder("music_landscape_stream")
        val tall = library.touch("anim/Album.tall.mp4")
        val stream = AnimatedArtworkSource.Stream("https://example.com/stream.m3u8", isHls = true, cacheKey = "k")

        val result = AnimatedArtworkLibrary.combineArtworkSources(
            localSquareFile = null,
            localTallFile = tall,
            preferTall = false
        ) { stream }

        assertEquals(AnimatedArtworkLibrary.AnimatedArtwork(square = stream, tall = tall), result)
    }

    @Test
    fun combineArtworkSources_dropsFartherLibraryTallWhenNearerLocalSquareExists() = runBlocking {
        val library = temporaryFolder.newFolder("music_nearer_square")
        val libraryTall = library.touch("anim/Album.tall.mp4")
        val albumSquare = library.touch("Artist/Album/anim/Album.mp4")
        var remoteCalled = false

        val result = AnimatedArtworkLibrary.combineArtworkSources(
            localSquareFile = albumSquare,
            localTallFile = libraryTall,
            preferTall = true
        ) {
            remoteCalled = true
            null
        }

        assertFalse(remoteCalled)
        assertEquals(
            AnimatedArtworkLibrary.AnimatedArtwork(
                square = AnimatedArtworkSource.LocalFile(albumSquare),
                tall = null
            ),
            result
        )
    }

    @Test
    fun combineArtworkSources_keepsBothSquareAndTallInSameFolderAndSkipsRemote() = runBlocking {
        val library = temporaryFolder.newFolder("music_same_folder")
        val square = library.touch("anim/Album.mp4")
        val tall = library.touch("anim/Album.tall.mp4")
        var remoteCalled = false

        val result = AnimatedArtworkLibrary.combineArtworkSources(
            localSquareFile = square,
            localTallFile = tall,
            preferTall = true
        ) {
            remoteCalled = true
            null
        }

        assertFalse(remoteCalled)
        assertEquals(
            AnimatedArtworkLibrary.AnimatedArtwork(
                square = AnimatedArtworkSource.LocalFile(square),
                tall = tall
            ),
            result
        )
    }

    @Test
    fun combineArtworkSources_callsRemoteWhenPreferTallAndNoLocalFilesExist() = runBlocking {
        val stream = AnimatedArtworkSource.Stream("https://example.com/stream.m3u8", isHls = true, cacheKey = "k")

        assertEquals(
            AnimatedArtworkLibrary.AnimatedArtwork(square = stream, tall = null),
            AnimatedArtworkLibrary.combineArtworkSources(null, null, preferTall = true) { stream }
        )
        assertNull(
            AnimatedArtworkLibrary.combineArtworkSources(null, null, preferTall = true) { null }
        )
    }

    @Test
    fun matchingArtworkFiles_acceptsUppercaseMovRejectsMkvAndMatchesLooseTall()
    {
        val directory = temporaryFolder.newFolder("anim_extensions")
        val movSquare = directory.touch("Sunset Drive Vol. 1.MOV")
        val looseTall = directory.touch("Sunset Drive_ Vol. 1.tall.m4v")
        directory.touch("Sunset Drive Vol. 1.mkv")
        val files = directory.listFiles()!!.toList()

        assertEquals(
            listOf(movSquare),
            AnimatedArtworkLibrary.matchingArtworkFiles(files, "Sunset Drive: Vol. 1", tall = false)
        )
        assertEquals(
            listOf(looseTall),
            AnimatedArtworkLibrary.matchingArtworkFiles(files, "Sunset Drive: Vol. 1", tall = true)
        )
    }

    @Test
    fun findLocalArtworkCandidates_prefersNearerLooseMatchOverFartherExactMatch()
    {
        val library = temporaryFolder.newFolder("music_nearer_loose")
        val songDirectory = File(library, "Artist/Album").apply { mkdirs() }
        val libraryExact = library.touch("anim/Sunset Drive_ Vol. 1.mp4")
        val albumLoose = songDirectory.touch("anim/Sunset Drive Vol 1.mp4")

        val candidates = AnimatedArtworkLibrary.findLocalArtworkCandidates(songDirectory, "Sunset Drive: Vol. 1")

        assertEquals(listOf(albumLoose, libraryExact), candidates.square)
    }

    @Test
    fun isFileInDirectory_distinguishesCacheFilesFromLocalMusicFiles()
    {
        val cacheDir = temporaryFolder.newFolder("cache", "animated_artwork")
        val musicAnimDir = temporaryFolder.newFolder("music", "anim")
        val cachedFile = cacheDir.touch("abc_medium.mp4")
        val localFile = musicAnimDir.touch("Album.mp4")
        val traversal = File(cacheDir, "../anim/Album.mp4")

        assertTrue(AnimatedArtworkLibrary.isFileInDirectory(cachedFile, cacheDir))
        assertFalse(AnimatedArtworkLibrary.isFileInDirectory(localFile, cacheDir))
        assertFalse(AnimatedArtworkLibrary.isFileInDirectory(traversal, cacheDir))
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
