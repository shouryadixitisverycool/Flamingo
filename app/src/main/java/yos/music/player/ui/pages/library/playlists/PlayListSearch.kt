package yos.music.player.ui.pages.library.playlists

import androidx.compose.runtime.Stable
import kotlinx.coroutines.ensureActive
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.artistsName
import kotlin.coroutines.coroutineContext

/**
 * Fuzzy search for the in-playlist search bar (PRD §5.1).
 *
 * **Scope (FR-S-05):** every human-readable text metadata field
 * present on [YosMediaItem] is matched against the query — title,
 * artists, album, album artist, genre, composer, writer, author,
 * year. Non-text metadata (bitrate, sample rate, IDs, dates) is
 * intentionally excluded.
 *
 * **Ranking (FR-S-06/07):** matches are ranked by a hand-rolled
 * scoring function that prefers, in order:
 *   1. exact title match,
 *   2. title prefix match,
 *   3. title substring,
 *   4. substring in artist/album,
 *   5. substring in any other field,
 *   6. fuzzy (edit-distance-bounded) match within any field.
 *
 * The fuzzy threshold is proportional to query length so short
 * queries don't accept absurd typo counts:
 *   - 1–4 char query → ≤1 typo
 *   - 5–8 char query → ≤2 typos
 *   - 9+ char query  → ≤3 typos
 *
 * The implementation is in-memory. Callers should debounce keystrokes
 * by 150ms and run it on Dispatchers.Default (FR-S-08); it checks for
 * cancellation per item so a newer query stops a stale one. Lowercased
 * fields are cached for the most recent list.
 */
@Stable
object PlayListSearch {

    /** Lowercased searchable fields of one item, computed once per list. */
    private class Fields(
        val title: String?,
        val artists: String?,
        val album: String?,
        val albumArtists: String?,
        val genre: String?,
        val composer: String?,
        val writer: String?,
        val author: String?,
        val year: String?,
    ) {
        // Fuzzy tier order: title, artists, album, then the rest.
        val fuzzyFields: List<String> =
            listOfNotNull(title, artists, album, albumArtists, genre, composer, writer, author)
    }

    private class FieldsCache(
        val items: List<YosMediaItem>,
        val separators: String,
        val fields: List<Fields>,
    )

    @Volatile
    private var fieldsCache: FieldsCache? = null

    private suspend fun fieldsFor(items: List<YosMediaItem>): List<Fields> {
        // artistsName depends on the artist separator setting.
        val separators = SettingsLibrary.ArtistSplitSeparators
        fieldsCache?.let {
            if (it.items === items && it.separators == separators) return it.fields
        }
        val fields = ArrayList<Fields>(items.size)
        for (item in items) {
            coroutineContext.ensureActive()
            fields.add(
                Fields(
                    title = item.title?.lowercase(),
                    artists = item.artistsName?.lowercase(),
                    album = item.album?.lowercase(),
                    albumArtists = item.albumArtists?.lowercase(),
                    genre = item.genre?.lowercase(),
                    composer = item.composer?.lowercase(),
                    writer = item.writer?.lowercase(),
                    author = item.author?.lowercase(),
                    year = (item.recordingYear ?: item.releaseYear)?.toString(),
                )
            )
        }
        fieldsCache = FieldsCache(items, separators, fields)
        return fields
    }

    suspend fun matchAndRank(items: List<YosMediaItem>, query: String): List<YosMediaItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return items
        val threshold = fuzzyThreshold(q.length)
        val fields = fieldsFor(items)
        // Score each item; drop non-matches; sort by score asc
        // (lower score = better, like rank position).
        val scored = ArrayList<Pair<YosMediaItem, Int>>()
        items.forEachIndexed { index, item ->
            coroutineContext.ensureActive()
            val score = score(fields[index], q, threshold) ?: return@forEachIndexed
            scored.add(item to score)
        }
        return scored
            .sortedBy { it.second }
            .map { it.first }
    }

    /** Public for tests / sort comparators. */
    fun fuzzyThreshold(queryLength: Int): Int = when {
        queryLength <= 4 -> 1
        queryLength <= 8 -> 2
        else -> 3
    }

    /**
     * Lower is better. Null means "no match within the threshold".
     */
    private fun score(f: Fields, q: String, threshold: Int): Int? {
        val title = f.title
        val artists = f.artists
        val album = f.album
        val albumArtists = f.albumArtists
        val year = f.year

        // Tier 1: exact title.
        if (title == q) return 0
        // Tier 2: title prefix.
        if (title != null && title.startsWith(q)) return 10
        // Tier 3: title substring.
        if (title != null && title.contains(q)) return 20 + title.indexOf(q)
        // Tier 4: substring in artist / album.
        if (artists?.contains(q) == true) return 100 + artists.indexOf(q)
        if (album?.contains(q) == true) return 110 + album.indexOf(q)
        if (albumArtists?.contains(q) == true) return 120
        // Tier 5: substring in other fields.
        if (f.genre?.contains(q) == true) return 200
        if (f.composer?.contains(q) == true) return 210
        if (f.writer?.contains(q) == true) return 220
        if (f.author?.contains(q) == true) return 230
        if (year != null && year.contains(q)) return 240
        // Tier 6: fuzzy match. Try title first, then artists, then
        // album — these are by far the most common search targets.
        f.fuzzyFields.forEachIndexed { idx, field ->
            val d = bestEditDistance(field, q, threshold)
            if (d != null) return 1000 + idx * 100 + d * 10
        }
        return null
    }

    /**
     * Minimum Levenshtein distance between [query] and any non-empty
     * substring of [haystack], or null if it exceeds [threshold].
     *
     * Uses Sellers' approximate-substring DP: row 0 is all zeros so a
     * match may start anywhere, and the answer is the minimum of the
     * last row. This returns the same value as the old sliding-window
     * search (substrings of length max(1, q - t)..q + t, each scored
     * with a bounded Levenshtein):
     *  - any substring within distance t has length in q - t..q + t,
     *    so limiting lengths never dropped a match;
     *  - the DP also allows the empty substring (distance q), which
     *    only matters when q <= t, i.e. a 1-char query with t = 1. A
     *    non-empty haystack then has a 1-char substring within
     *    distance 1, so the minimum is the same. An empty haystack is
     *    rejected up front, as before.
     * Row minima never decrease, so a row whose minimum exceeds t
     * ends the search early.
     */
    private fun bestEditDistance(haystack: String, query: String, threshold: Int): Int? {
        val m = haystack.length
        val n = query.length
        if (m == 0) return null
        if (m + threshold < n) return null

        var previous = IntArray(m + 1) // row 0: all zeros
        var current = IntArray(m + 1)
        for (i in 1..n) {
            val qc = query[i - 1]
            current[0] = i
            var rowMin = i
            for (j in 1..m) {
                val cost = if (qc == haystack[j - 1]) 0 else 1
                val v = minOf(
                    previous[j] + 1,        // deletion
                    current[j - 1] + 1,     // insertion
                    previous[j - 1] + cost, // substitution
                )
                current[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > threshold) return null
            val tmp = previous
            previous = current
            current = tmp
        }
        var best = Int.MAX_VALUE
        for (j in 1..m) {
            if (previous[j] < best) best = previous[j]
        }
        return if (best <= threshold) best else null
    }
}
