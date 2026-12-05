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
    val tempFolder = TemporaryFolder()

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
    fun evictCacheToLimit_keepsNewestFilesWhenMultipleFit()
    {
        val cacheDir = tempFolder.newFolder("animated_artwork_lru")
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
        val cacheDir = tempFolder.newFolder("animated_artwork")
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
        val cacheDir = tempFolder.newFolder("animated_artwork_zero")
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
    fun animatedArtworkFile_usesAnimDirectory()
    {
        assertEquals(
            File("/music/album/anim/A_B Test.mp4"),
            AnimatedArtworkLibrary.animatedArtworkFile(File("/music/album"), "A/B Test")
        )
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
