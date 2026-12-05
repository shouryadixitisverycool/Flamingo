package yos.music.player.code

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioMetadataUtilsTest {
    @Test
    fun knownQualityValue_treatsZeroAndNegativeAsUnknown() {
        // TagLib reports an unparseable stream as 0; ExoPlayer's Format.NO_VALUE is -1.
        assertEquals(0, AudioMetadataUtils.knownQualityValue(null))
        assertEquals(0, AudioMetadataUtils.knownQualityValue(0))
        assertEquals(0, AudioMetadataUtils.knownQualityValue(-1))
        assertEquals(0, AudioMetadataUtils.knownQualityValue(Int.MIN_VALUE))
    }

    @Test
    fun knownQualityValue_keepsPositiveValues() {
        assertEquals(128, AudioMetadataUtils.knownQualityValue(128))
        assertEquals(44100, AudioMetadataUtils.knownQualityValue(44100))
    }

    @Test
    fun bitrateKbps_convertsBitsPerSecondAndRejectsUnknown() {
        assertEquals(320, AudioMetadataUtils.bitrateKbps(320_000))
        assertEquals(0, AudioMetadataUtils.bitrateKbps(999))
        assertEquals(0, AudioMetadataUtils.bitrateKbps(-1))
        assertEquals(0, AudioMetadataUtils.bitrateKbps(Int.MIN_VALUE))
    }
}
