package yos.music.player.data.libraries

import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.random.Random

/**
 * Picks the songs for the Home page "Your Mix" from data already on the device: listen
 * stats, the recently played list, favourites and followed artists. No network.
 *
 * A mix is part familiar (songs the user has played or favourited) and part discovery
 * (songs they haven't played yet, tilted toward artists they like and recent additions).
 * With no history at all every song lands in the discovery pool, so a new user gets a
 * random pick that leans slightly toward newly added songs.
 *
 * Songs are matched by [keyOf]. In the app that is the URI string, which is also what
 * [ListenStatsEvent.uri] stores. Tests pass something else because android.net.Uri
 * doesn't work in plain JVM tests.
 */
internal object YourMix
{
    const val DEFAULT_SIZE = 10

    /** A play this many days old counts half as much as one today. */
    const val PLAY_HALF_LIFE_DAYS = 30.0

    /** Share of the mix that goes to familiar songs when both pools have enough. */
    const val FAMILIAR_SHARE = 0.6

    /** Per primary artist. Relaxed only when the library can't fill the mix otherwise. */
    const val MAX_PER_ARTIST = 2

    /** Matches Recently Played's display limit on Home so the two rows overlap less. */
    const val RECENT_PENALTY_COUNT = 10

    /** Songs added within this window get a small discovery boost. */
    const val NEW_SONG_WINDOW_DAYS = 30.0

    private const val DAY_MS = 86_400_000.0

    private fun isKnownArtist(artist: String): Boolean =
        artist.isNotBlank() &&
            artist != defaultArtistsName &&
            !artist.equals("<unknown>", ignoreCase = true)

    fun build(
        library: List<YosMediaItem>,
        playEvents: List<ListenStatsEvent>,
        recentlyPlayed: List<YosMediaItem>,
        favourites: List<YosMediaItem>,
        followedArtists: Collection<String>,
        nowMs: Long,
        random: Random,
        keyOf: (YosMediaItem) -> String?,
        artistsOf: (YosMediaItem) -> List<String>,
        size: Int = DEFAULT_SIZE,
        onScreenRecent: List<YosMediaItem> = recentlyPlayed.take(RECENT_PENALTY_COUNT),
    ): List<YosMediaItem>
    {
        if (size <= 0) {return emptyList()}
        val songs = library.filter { keyOf(it) != null }.distinctBy { keyOf(it) }
        if (songs.isEmpty()) {return emptyList()}

        val playWeights = decayedPlayWeights(playEvents, nowMs)
        val favouriteKeys = favourites.mapNotNullTo(HashSet()) { keyOf(it) }
        val recentKeySet = recentlyPlayed.mapNotNullTo(HashSet()) { keyOf(it) }
        val onScreenRecentKeys = onScreenRecent.mapNotNullTo(HashSet()) { keyOf(it) }
        val artistAffinity = artistAffinity(songs, playWeights, favouriteKeys, followedArtists, keyOf, artistsOf)
        val maxPlayWeight = songs.maxOfOrNull { playWeights[keyOf(it)!!] ?: 0.0 } ?: 0.0
        val newestAddMs = songs.mapNotNull { it.addDate }.maxOrNull()

        val familiar = ArrayList<Candidate>()
        val onScreenFamiliar = ArrayList<Candidate>()
        val discovery = ArrayList<Candidate>()
        for (song in songs)
        {
            val key = keyOf(song)!!
            val playWeight = playWeights[key] ?: 0.0
            val isFavourite = key in favouriteKeys
            val knownArtists = artistsOf(song).filter(::isKnownArtist)
            val affinity = knownArtists.maxOfOrNull { artistAffinity[it] ?: 0.0 } ?: 0.0
            val primaryArtist = knownArtists.firstOrNull()

            if (playWeight > 0.0 || isFavourite || key in recentKeySet)
            {
                var weight = 0.1
                if (maxPlayWeight > 0.0) {weight += ln(1.0 + playWeight) / ln(1.0 + maxPlayWeight)}
                if (isFavourite) {weight += 0.6}
                weight += 0.4 * affinity
                val candidate = Candidate(song, primaryArtist, weight)
                // Songs already visible in Recently Played below only fill in if other pools run short.
                if (key in onScreenRecentKeys) {onScreenFamiliar += candidate} else {familiar += candidate}
            }
            else
            {
                val weight = 0.2 + 2.0 * affinity + 0.5 * newness(song.addDate, newestAddMs)
                discovery += Candidate(song, primaryArtist, weight)
            }
        }

        val familiarTarget = ceil(size * FAMILIAR_SHARE).toInt()
        val familiarOrder = weightedOrder(familiar, random)
        val discoveryOrder = weightedOrder(discovery, random)
        val onScreenOrder = weightedOrder(onScreenFamiliar, random)
        val artistCounts = HashMap<String, Int>()

        val pickedFamiliar = takeWithArtistCap(familiarOrder, familiarTarget, artistCounts)
        val pickedDiscovery = takeWithArtistCap(discoveryOrder, size - pickedFamiliar.size, artistCounts)
        // One pool ran short: let off-screen familiar, then on-screen recent songs fill in.
        val remainingAfterDiscovery = size - pickedFamiliar.size - pickedDiscovery.size
        val topUpFamiliar = if (remainingAfterDiscovery > 0)
        {
            val pickedFamiliarSet = pickedFamiliar.toHashSet()
            takeWithArtistCap(familiarOrder.filterNot { it in pickedFamiliarSet }, remainingAfterDiscovery, artistCounts)
        }
        else
        {
            emptyList()
        }
        val familiarPart = pickedFamiliar + topUpFamiliar
        val remainingAfterFamiliar = size - familiarPart.size - pickedDiscovery.size
        val topUpOnScreen = if (remainingAfterFamiliar > 0)
        {
            takeWithArtistCap(onScreenOrder, remainingAfterFamiliar, artistCounts)
        }
        else
        {
            emptyList()
        }
        var mix = interleave(familiarPart, pickedDiscovery) + topUpOnScreen

        if (mix.size < size)
        {
            // The artist cap left gaps. A small library with few artists beats a short mix.
            val picked = mix.toHashSet()
            mix = mix + (familiarOrder + discoveryOrder + onScreenOrder)
                .filterNot { it in picked }
                .take(size - mix.size)
        }
        return mix.map { it.song }
    }

    /** Sum of 0.5^(age / half-life) over counted plays, keyed by URI string. */
    fun decayedPlayWeights(events: List<ListenStatsEvent>, nowMs: Long): Map<String, Double>
    {
        val weights = HashMap<String, Double>()
        for (event in events)
        {
            if (!event.countsAsPlay) {continue}
            val uri = event.uri ?: continue
            val ageDays = max(0L, nowMs - event.timestampMs) / DAY_MS
            weights[uri] = (weights[uri] ?: 0.0) + 0.5.pow(ageDays / PLAY_HALF_LIFE_DAYS)
        }
        return weights
    }

    /**
     * How much the user likes each artist, from 0 to 1. Plays split evenly across a song's
     * artists, a favourite counts as one fresh play, and following an artist counts as much
     * as the top artist's plays.
     */
    fun artistAffinity(
        songs: List<YosMediaItem>,
        playWeights: Map<String, Double>,
        favouriteKeys: Set<String>,
        followedArtists: Collection<String>,
        keyOf: (YosMediaItem) -> String?,
        artistsOf: (YosMediaItem) -> List<String>,
    ): Map<String, Double>
    {
        val raw = HashMap<String, Double>()
        for (song in songs)
        {
            val key = keyOf(song) ?: continue
            var signal = playWeights[key] ?: 0.0
            if (key in favouriteKeys) {signal += 1.0}
            if (signal == 0.0) {continue}
            val artists = artistsOf(song).filter(::isKnownArtist).distinct()
            if (artists.isEmpty()) {continue}
            for (artist in artists) {raw[artist] = (raw[artist] ?: 0.0) + signal / artists.size}
        }
        val top = max(raw.values.maxOrNull() ?: 0.0, 1.0)
        for (artist in followedArtists.distinct())
        {
            if (isKnownArtist(artist)) {raw[artist] = (raw[artist] ?: 0.0) + top}
        }
        val maxRaw = raw.values.maxOrNull() ?: return emptyMap()
        return raw.mapValues { it.value / maxRaw }
    }

    private fun newness(addDate: Long?, newestAddMs: Long?): Double
    {
        if (addDate == null || newestAddMs == null) {return 0.0}
        // MediaStore DATE_ADDED is in seconds; compare within the library so the unit doesn't matter
        // as long as it's consistent, and scale the window to match.
        val windowUnits = if (newestAddMs < 100_000_000_000L) NEW_SONG_WINDOW_DAYS * 86_400.0 else NEW_SONG_WINDOW_DAYS * DAY_MS
        val age = (newestAddMs - addDate).coerceAtLeast(0L)
        return (1.0 - age / windowUnits).coerceAtLeast(0.0)
    }

    private data class Candidate(val song: YosMediaItem, val primaryArtist: String?, val weight: Double)

    /**
     * Weighted random order without replacement (Efraimidis and Spirakis): each item draws
     * -ln(u) / weight and the smallest goes first, so heavier items tend to lead.
     */
    private fun weightedOrder(candidates: List<Candidate>, random: Random): List<Candidate> =
        candidates
            .map { it to -ln(1.0 - random.nextDouble()) / it.weight }
            .sortedBy { it.second }
            .map { it.first }

    private fun takeWithArtistCap(
        ordered: List<Candidate>,
        count: Int,
        artistCounts: MutableMap<String, Int>,
    ): List<Candidate>
    {
        if (count <= 0) {return emptyList()}
        val taken = ArrayList<Candidate>(count)
        for (candidate in ordered)
        {
            if (taken.size >= count) {break}
            val artist = candidate.primaryArtist
            if (artist != null)
            {
                val used = artistCounts[artist] ?: 0
                if (used >= MAX_PER_ARTIST) {continue}
                artistCounts[artist] = used + 1
            }
            taken += candidate
        }
        return taken
    }

    /** Familiar first, so the first card is something the user knows. */
    private fun <T> interleave(first: List<T>, second: List<T>): List<T>
    {
        val result = ArrayList<T>(first.size + second.size)
        var firstIndex = 0
        var secondIndex = 0
        while (firstIndex < first.size || secondIndex < second.size)
        {
            if (firstIndex < first.size) {result += first[firstIndex++]}
            if (secondIndex < second.size) {result += second[secondIndex++]}
        }
        return result
    }
}
