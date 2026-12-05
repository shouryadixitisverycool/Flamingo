package yos.music.player.data.libraries

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class YourMixTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun song(id: Int, artist: String = "artist$id", addDate: Long? = null) = YosMediaItem(
        uri = null, mediaId = id.toString(), mimeType = null, title = "t$id", writer = null,
        compilation = null, composer = null, artists = artist, album = null,
        albumArtists = null, thumb = null, trackNumber = null, discNumber = null, genre = null,
        recordingDay = null, recordingMonth = null, recordingYear = null, releaseYear = null,
        artistId = null, albumId = null, genreId = null, author = null, addDate = addDate,
        duration = 0L, modifiedDate = null, cdTrackNumber = null,
    )

    // android.net.Uri isn't usable in JVM tests, so songs are keyed by mediaId.
    private val keyOf: (YosMediaItem) -> String? = { it.mediaId }
    private val artistsOf: (YosMediaItem) -> List<String> = { it.artists?.split("|") ?: defaultArtists }

    private fun play(song: YosMediaItem, daysAgo: Double = 0.0, counts: Boolean = true) = ListenStatsEvent(
        uri = song.mediaId, timestampMs = now - (daysAgo * day).toLong(), countsAsPlay = counts,
    )

    private fun build(
        library: List<YosMediaItem>,
        events: List<ListenStatsEvent> = emptyList(),
        recent: List<YosMediaItem> = emptyList(),
        favourites: List<YosMediaItem> = emptyList(),
        followed: List<String> = emptyList(),
        seed: Int = 1,
        size: Int = YourMix.DEFAULT_SIZE,
    ) = YourMix.build(library, events, recent, favourites, followed, now, Random(seed), keyOf, artistsOf, size)

    @Test
    fun emptyLibraryGivesEmptyMix() {
        assertEquals(emptyList<YosMediaItem>(), build(emptyList()))
    }

    @Test
    fun songsWithoutKeyAreSkipped() {
        val noKey = song(1).copy(mediaId = null)
        assertEquals(listOf(song(2)), build(listOf(noKey, song(2))))
    }

    @Test
    fun smallLibraryReturnsEverySongOnce() {
        val library = List(4) { song(it, artist = "same") }
        val mix = build(library)
        assertEquals(library.toSet(), mix.toSet())
        assertEquals(4, mix.size)
    }

    @Test
    fun newUserGetsFullMixWithoutDuplicates() {
        val library = List(200) { song(it) }
        repeat(20) { seed ->
            val mix = build(library, seed = seed)
            assertEquals(YourMix.DEFAULT_SIZE, mix.size)
            assertEquals(mix.size, mix.distinct().size)
        }
    }

    @Test
    fun newUserMixLeansTowardRecentlyAddedSongs() {
        // MediaStore DATE_ADDED is in seconds.
        val newestSeconds = now / 1000
        val fresh = List(50) { song(it, addDate = newestSeconds) }
        val old = List(50) { song(100 + it, addDate = newestSeconds - 365L * 86_400) }
        var freshPicks = 0
        repeat(200) { seed -> freshPicks += build(fresh + old, seed = seed).count { it in fresh } }
        // Weights are 0.7 vs 0.2, so fresh songs should take well over half the slots.
        assertTrue("fresh picks: $freshPicks of 2000", freshPicks > 1200)
    }

    @Test
    fun sameSeedGivesSameMix() {
        val library = List(100) { song(it) }
        val events = listOf(play(library[3]), play(library[7], daysAgo = 10.0))
        assertEquals(build(library, events, seed = 42), build(library, events, seed = 42))
    }

    @Test
    fun heavilyPlayedSongsShowUpMoreOftenThanLightlyPlayedOnes() {
        val library = List(200) { song(it) }
        val heavy = library.take(3)
        val light = library.subList(3, 33)
        val events = heavy.flatMap { s -> List(20) { play(s, daysAgo = it.toDouble()) } } +
            light.map { play(it, daysAgo = 10.0) }
        var heavyPicks = 0
        var lightPicks = 0
        repeat(200) { seed ->
            val mix = build(library, events, seed = seed)
            heavyPicks += mix.count { it in heavy }
            lightPicks += mix.count { it in light }
        }
        val heavyPerSong = heavyPicks / heavy.size.toDouble()
        val lightPerSong = lightPicks / light.size.toDouble()
        assertTrue(
            "heavy/song=$heavyPerSong light/song=$lightPerSong",
            heavyPerSong > lightPerSong * 2.0,
        )
    }

    @Test
    fun familiarSongComesFirst() {
        val library = List(300) { song(it) }
        val played = library.take(10)
        val events = played.map { play(it) }
        repeat(20) { seed ->
            assertTrue(build(library, events, seed = seed).first() in played)
        }
    }

    @Test
    fun mixHoldsBothFamiliarAndNewSongs() {
        val library = List(300) { song(it) }
        val played = library.take(50)
        val events = played.map { play(it) }
        val mix = build(library, events)
        val familiarCount = mix.count { it in played }
        assertEquals(6, familiarCount)
        assertEquals(4, mix.size - familiarCount)
    }

    @Test
    fun playsThatDidNotCountAreIgnored() {
        val events = listOf(play(song(1), counts = false), play(song(2), counts = true))
        assertEquals(mapOf("2" to 1.0), YourMix.decayedPlayWeights(events, now))
    }

    @Test
    fun oldPlaysWeighLess() {
        val s = song(1)
        val weights = YourMix.decayedPlayWeights(listOf(play(s, daysAgo = YourMix.PLAY_HALF_LIFE_DAYS)), now)
        assertEquals(0.5, weights.getValue("1"), 1e-9)
    }

    @Test
    fun futureTimestampsCountAsToday() {
        val event = ListenStatsEvent(uri = "1", timestampMs = now + 5 * day, countsAsPlay = true)
        assertEquals(1.0, YourMix.decayedPlayWeights(listOf(event), now).getValue("1"), 1e-9)
    }

    @Test
    fun recentPlayBeatsOldPlay() {
        val library = List(2) { song(it) }
        val events = listOf(play(library[0], daysAgo = 0.0), play(library[1], daysAgo = 180.0))
        var recentFirst = 0
        repeat(200) { seed -> if (build(library, events, seed = seed, size = 1).first() == library[0]) recentFirst++ }
        assertTrue("recent first: $recentFirst of 200", recentFirst > 120)
    }

    @Test
    fun favouritesWithoutPlaysCountAsFamiliar() {
        val library = List(300) { song(it) }
        val favourites = library.takeLast(3)
        repeat(20) { seed ->
            assertTrue(build(library, favourites = favourites, seed = seed).containsAll(favourites))
        }
    }

    @Test
    fun unplayedSongsFromLikedArtistsAreFavouredForDiscovery() {
        // "liked" is a featured artist with a different primary artist on every song,
        // so the per-artist cap doesn't get in the way.
        val liked = List(20) { song(it, artist = "lead$it|liked") }
        val others = List(200) { song(100 + it) }
        val events = liked.take(2).map { play(it) }
        var likedDiscoveries = 0
        repeat(100) { seed ->
            likedDiscoveries += build(liked + others, events, seed = seed).count { it in liked.drop(2) }
        }
        // 8 discovery slots per mix. Without the artist boost, 18 of 218 unplayed songs
        // would get about 0.66 of them, so about 66 in 100 mixes.
        assertTrue("liked discoveries: $likedDiscoveries in 100 mixes", likedDiscoveries > 200)
    }

    @Test
    fun likedArtistStillCappedAtTwo() {
        val liked = List(20) { song(it, artist = "liked") }
        val others = List(200) { song(100 + it) }
        val events = liked.take(2).map { play(it) }
        repeat(20) { seed ->
            assertEquals(2, build(liked + others, events, seed = seed).count { it.artists == "liked" })
        }
    }

    @Test
    fun followedArtistCountsWithoutPlays() {
        val affinity = YourMix.artistAffinity(
            songs = listOf(song(1, "a"), song(2, "b")),
            playWeights = mapOf("1" to 3.0),
            favouriteKeys = emptySet(),
            followedArtists = listOf("b", "b"),
            keyOf = keyOf,
            artistsOf = artistsOf,
        )
        // Following counts as much as the top artist's plays (even if duplicated), so "b" ties "a".
        assertEquals(1.0, affinity.getValue("b"), 1e-9)
        assertEquals(1.0, affinity.getValue("a"), 1e-9)
    }

    @Test
    fun playsSplitAcrossFeaturedArtists() {
        val affinity = YourMix.artistAffinity(
            songs = listOf(song(1, "a|b"), song(2, "a")),
            playWeights = mapOf("1" to 2.0, "2" to 1.0),
            favouriteKeys = emptySet(),
            followedArtists = emptyList(),
            keyOf = keyOf,
            artistsOf = artistsOf,
        )
        assertEquals(1.0, affinity.getValue("a"), 1e-9)
        assertEquals(0.5, affinity.getValue("b"), 1e-9)
    }

    @Test
    fun noArtistTakesMoreThanTwoSlotsWhenOthersExist() {
        val library = List(50) { song(it, artist = "big") } + List(50) { song(100 + it) }
        val events = library.take(50).map { play(it) }
        repeat(20) { seed ->
            val mix = build(library, events, seed = seed)
            assertEquals(YourMix.DEFAULT_SIZE, mix.size)
            assertTrue(mix.count { it.artists == "big" } <= YourMix.MAX_PER_ARTIST)
        }
    }

    @Test
    fun artistCapRelaxesForSmallLibraries() {
        val library = List(8) { song(it, artist = "one") } + List(2) { song(100 + it, artist = "two") }
        assertEquals(10, build(library).size)
    }

    @Test
    fun onScreenRecentlyPlayedSongsYieldToOffScreenAndDiscovery() {
        val library = List(100) { song(it) }
        val onScreenRecent = library.take(8)
        val events = onScreenRecent.map { play(it) }
        repeat(20) { seed ->
            val mix = build(library, events, recent = onScreenRecent, seed = seed)
            assertEquals(YourMix.DEFAULT_SIZE, mix.size)
            assertEquals(0, mix.count { it in onScreenRecent })
        }
    }

    @Test
    fun onScreenRecentlyPlayedSongsStillFillSmallLibraries() {
        val library = List(12) { song(it) }
        val onScreenRecent = library.take(8)
        val events = onScreenRecent.map { play(it) }
        val mix = build(library, events, recent = onScreenRecent)
        assertEquals(YourMix.DEFAULT_SIZE, mix.size)
        // All 4 unplayed songs go first, then 6 of the 8 on-screen recent songs fill the rest.
        assertEquals(4, mix.count { it !in onScreenRecent })
        assertEquals(6, mix.count { it in onScreenRecent })
    }

    @Test
    fun customOnScreenRecentListOverridesRawTenLimit() {
        val library = List(40) { song(it) }
        val recent = library.take(15)
        val events = recent.map { play(it) }
        val mix = YourMix.build(
            library = library,
            playEvents = events,
            recentlyPlayed = recent,
            favourites = emptyList(),
            followedArtists = emptyList(),
            nowMs = now,
            random = Random(1),
            keyOf = keyOf,
            artistsOf = artistsOf,
            onScreenRecent = recent,
        )
        assertEquals(YourMix.DEFAULT_SIZE, mix.size)
        assertEquals(0, mix.count { it in recent })
    }

    @Test
    fun familiarTopsUpWhenDiscoveryRunsShort() {
        val library = List(20) { song(it) }
        val played = library.take(18)
        val events = played.map { play(it) }
        val mix = build(library, events)
        assertEquals(YourMix.DEFAULT_SIZE, mix.size)
        assertEquals(8, mix.count { it in played })
        assertEquals(2, mix.count { it !in played })
    }

    @Test
    fun deletedSongsInHistoryAreIgnoredAndDoNotSquashWeights() {
        val library = List(40) { song(it) }
        val deleted = song(999)
        val heavy = library.take(3)
        val light = library.subList(3, 23)
        val events = List(500) { play(deleted) } +
            heavy.flatMap { s -> List(15) { play(s) } } +
            light.map { play(it, daysAgo = 20.0) }
        var heavyPicks = 0
        var lightPicks = 0
        repeat(200) { seed ->
            val mix = build(library, events, recent = listOf(deleted), favourites = listOf(deleted), seed = seed)
            assertTrue(deleted !in mix)
            heavyPicks += mix.count { it in heavy }
            lightPicks += mix.count { it in light }
        }
        val heavyPerSong = heavyPicks / heavy.size.toDouble()
        val lightPerSong = lightPicks / light.size.toDouble()
        assertTrue(
            "heavy/song=$heavyPerSong light/song=$lightPerSong",
            heavyPerSong > lightPerSong * 2.0,
        )
    }

    @Test
    fun unknownArtistsDoNotShareCapOrAffinity() {
        val untagged = List(6) { song(it, artist = defaultArtistsName) } +
            List(4) { song(10 + it, artist = "<unknown>") }
        val tagged = List(20) { song(100 + it) }
        val playedUntagged = untagged.take(6)
        val events = playedUntagged.map { play(it) }
        val affinity = YourMix.artistAffinity(
            songs = untagged + tagged,
            playWeights = YourMix.decayedPlayWeights(events, now),
            favouriteKeys = emptySet(),
            followedArtists = listOf(defaultArtistsName, "<unknown>", ""),
            keyOf = keyOf,
            artistsOf = artistsOf,
        )
        assertEquals(emptyMap<String, Double>(), affinity)

        val mix = build(untagged + tagged, events)
        // All 6 played untagged songs are the entire familiar pool and should not be capped at 2.
        assertEquals(6, mix.count { it in playedUntagged })
    }

    @Test
    fun duplicateLibraryEntriesAppearOnce() {
        val library = listOf(song(1), song(1), song(2))
        assertEquals(2, build(library).size)
    }
}
