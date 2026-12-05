package yos.music.player.code.utils.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadePolicyTest {
    private val minute = 60_000L

    private fun track(
        durationMs: Long = 4 * minute,
        albumId: Long? = null,
        album: String? = null,
        albumArtist: String? = null,
        disc: Int? = null,
        number: Int? = null,
    ) = CrossfadeTrack(durationMs, albumId, album, albumArtist, disc, number)

    private fun plan(
        current: CrossfadeTrack = track(),
        next: CrossfadeTrack? = track(),
        settingMs: Long = 6_000L,
        keepAlbumsGapless: Boolean = true,
        repeatOne: Boolean = false,
        stopAfterCurrent: Boolean = false,
    ) = CrossfadePolicy.plan(current, next, settingMs, keepAlbumsGapless, repeatOne, stopAfterCurrent)

    // plan()

    @Test
    fun plansCrossfadeAtTheEndOfTheTrack() {
        val result = plan(current = track(durationMs = 200_000L), settingMs = 6_000L)!!
        assertEquals(6_000L, result.durationMs)
        assertEquals(194_000L, result.startPositionMs)
        assertEquals(194_000L - CrossfadePolicy.PREPARE_LEAD_MS, result.preparePositionMs)
    }

    @Test
    fun offWhenSettingIsZero() {
        assertNull(plan(settingMs = 0L))
    }

    @Test
    fun noCrossfadeAtTheEndOfTheQueue() {
        assertNull(plan(next = null))
    }

    @Test
    fun noCrossfadeWhenRepeatingOneTrack() {
        assertNull(plan(repeatOne = true))
    }

    @Test
    fun noCrossfadeWhenPlaybackStopsAfterThisTrack() {
        assertNull(plan(stopAfterCurrent = true))
    }

    @Test
    fun noCrossfadeWhenCurrentDurationIsUnknown() {
        assertNull(plan(current = track(durationMs = 0L)))
        assertNull(plan(current = track(durationMs = -1L)))
    }

    @Test
    fun fadeNeverCoversMoreThanHalfOfEitherTrack() {
        val shortCurrent = plan(current = track(durationMs = 8_000L), settingMs = 12_000L)!!
        assertEquals(4_000L, shortCurrent.durationMs)
        assertEquals(4_000L, shortCurrent.startPositionMs)

        val shortNext = plan(next = track(durationMs = 5_000L), settingMs = 12_000L)!!
        assertEquals(2_500L, shortNext.durationMs)
    }

    @Test
    fun unknownNextDurationDoesNotLimitTheFade() {
        assertEquals(12_000L, plan(next = track(durationMs = 0L), settingMs = 12_000L)!!.durationMs)
    }

    @Test
    fun veryShortTracksGetNoCrossfade() {
        assertNull(plan(current = track(durationMs = 900L), settingMs = 12_000L))
        assertNull(plan(next = track(durationMs = 900L), settingMs = 12_000L))
    }

    @Test
    fun preparePositionDoesNotGoNegative() {
        val result = plan(current = track(durationMs = 4_000L), settingMs = 2_000L)!!
        assertEquals(2_000L, result.startPositionMs)
        assertEquals(0L, result.preparePositionMs)
    }

    @Test
    fun consecutiveAlbumTracksStayGapless() {
        val current = track(albumId = 7L, number = 3)
        val next = track(albumId = 7L, number = 4)
        assertNull(plan(current = current, next = next))
        assertNotNull(plan(current = current, next = next, keepAlbumsGapless = false))
    }

    @Test
    fun albumTracksOutOfOrderOrSkippedStillCrossfade() {
        assertNotNull(plan(current = track(albumId = 7L, number = 4), next = track(albumId = 7L, number = 2)))
        assertNotNull(plan(current = track(albumId = 7L, number = 3), next = track(albumId = 7L, number = 8)))
    }

    @Test
    fun differentAlbumsCrossfade() {
        assertNotNull(plan(current = track(albumId = 7L, number = 3), next = track(albumId = 8L, number = 4)))
    }

    // isGaplessAlbumTransition()

    @Test
    fun nextDiscFirstTrackCountsAsAlbumOrder() {
        assertTrue(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 1L, disc = 1, number = 12),
                track(albumId = 1L, disc = 2, number = 1),
            )
        )
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 1L, disc = 1, number = 12),
                track(albumId = 1L, disc = 2, number = 5),
            )
        )
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 1L, disc = 1, number = 12),
                track(albumId = 1L, disc = 3, number = 1),
            )
        )
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 1L, disc = 2, number = 1),
                track(albumId = 1L, disc = 1, number = 2),
            )
        )
    }

    @Test
    fun missingOrZeroTrackNumbersOnSameAlbumCrossfade() {
        assertFalse(CrossfadePolicy.isGaplessAlbumTransition(track(albumId = 1L), track(albumId = 1L)))
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 1L, number = 0),
                track(albumId = 1L, number = 1),
            )
        )
    }

    @Test
    fun albumIdWinsOverTitle() {
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 1L, album = "Live", number = 1),
                track(albumId = 2L, album = "Live", number = 2),
            )
        )
    }

    @Test
    fun albumTitleAndArtistMatchWithoutIds() {
        assertTrue(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(album = "Night Drive ", albumArtist = "The Testers", number = 1),
                track(album = "night drive", albumArtist = "the testers", number = 2),
            )
        )
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(album = "Greatest Hits", albumArtist = "Band A", number = 1),
                track(album = "Greatest Hits", albumArtist = "Band B", number = 2),
            )
        )
    }

    @Test
    fun zeroAlbumIdFallsBackToTitleAndArtist() {
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 0L, album = "Album A", number = 1),
                track(albumId = 0L, album = "Album B", number = 2),
            )
        )
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 0L, album = null, number = 1),
                track(albumId = 0L, album = null, number = 2),
            )
        )
        assertTrue(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(albumId = 0L, album = "Same Album", albumArtist = "Artist", number = 1),
                track(albumId = 0L, album = "Same Album", albumArtist = "Artist", number = 2),
            )
        )
        assertNotNull(
            plan(
                current = track(albumId = 0L, album = "Album A", number = 1),
                next = track(albumId = 0L, album = "Album B", number = 2),
            )
        )
    }

    @Test
    fun blankAlbumTitlesAreNotTheSameAlbum() {
        assertFalse(
            CrossfadePolicy.isGaplessAlbumTransition(
                track(album = "", number = 1),
                track(album = " ", number = 2),
            )
        )
    }

    // step()

    private val testPlan = CrossfadePlan(durationMs = 6_000L, startPositionMs = 100_000L, preparePositionMs = 97_000L)

    private fun step(position: Long, prepared: Boolean = false, ready: Boolean = false, plan: CrossfadePlan? = testPlan) =
        CrossfadePolicy.step(plan, position, prepared, ready)

    @Test
    fun waitsUntilThePreparePosition() {
        assertEquals(CrossfadeStep.NONE, step(96_999L))
    }

    @Test
    fun preparesTheTailInsideTheLeadWindow() {
        assertEquals(CrossfadeStep.PREPARE_TAIL, step(97_000L))
        assertEquals(CrossfadeStep.PREPARE_TAIL, step(99_999L))
        assertEquals(CrossfadeStep.NONE, step(98_000L, prepared = true))
    }

    @Test
    fun startsOnceTheTailIsReady() {
        assertEquals(CrossfadeStep.NONE, step(100_000L, prepared = true, ready = false))
        assertEquals(CrossfadeStep.START, step(100_000L, prepared = true, ready = true))
        assertEquals(
            CrossfadeStep.START,
            step(100_000L + CrossfadePolicy.START_TOLERANCE_MS, prepared = true, ready = true),
        )
    }

    @Test
    fun doesNotPrepareLateWhenAlreadyAtTheStart() {
        assertEquals(CrossfadeStep.NONE, step(100_000L))
    }

    @Test
    fun givesUpAfterSeekingPastTheStart() {
        val late = 100_000L + CrossfadePolicy.START_TOLERANCE_MS + 1
        assertEquals(CrossfadeStep.RELEASE_TAIL, step(late, prepared = true, ready = true))
        assertEquals(CrossfadeStep.NONE, step(late))
    }

    @Test
    fun releasesTheTailWhenThePlanGoesAway() {
        assertEquals(CrossfadeStep.RELEASE_TAIL, step(98_000L, prepared = true, plan = null))
        assertEquals(CrossfadeStep.NONE, step(98_000L, prepared = false, plan = null))
    }

    @Test
    fun keepsAPreparedTailAfterSeekingBack() {
        assertEquals(CrossfadeStep.NONE, step(10_000L, prepared = true))
    }

    // nextCheckDelayMs()

    @Test
    fun checksOftenOnlyNearTheCrossfade() {
        val near = 40L
        val far = 1_000L
        assertEquals(far, CrossfadePolicy.nextCheckDelayMs(null, 0L, near, far))
        assertEquals(far, CrossfadePolicy.nextCheckDelayMs(testPlan, 10_000L, near, far))
        assertEquals(near, CrossfadePolicy.nextCheckDelayMs(testPlan, 96_500L, near, far))
        assertEquals(15L, CrossfadePolicy.nextCheckDelayMs(testPlan, 99_985L, near, far))
        assertEquals(near, CrossfadePolicy.nextCheckDelayMs(testPlan, 100_200L, near, far))
        assertEquals(far, CrossfadePolicy.nextCheckDelayMs(testPlan, 110_000L, near, far))
    }

    @Test
    fun durationOptionsAreOffThenOneToTwelveSeconds() {
        assertEquals(listOf(0L) + (1L..12L).map { it * 1_000L }, CrossfadePolicy.DURATION_OPTIONS_MS)
    }
}
