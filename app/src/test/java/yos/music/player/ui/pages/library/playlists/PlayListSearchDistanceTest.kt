package yos.music.player.ui.pages.library.playlists

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * The fuzzy matcher was rewritten from a substring x Levenshtein window search to a
 * single approximate-substring DP. Ranking depends on the exact distance, so the new
 * version must return the same value as the old one for every input.
 */
class PlayListSearchDistanceTest {
    private val bestEditDistance = PlayListSearch::class.java.getDeclaredMethod(
        "bestEditDistance",
        String::class.java,
        String::class.java,
        Int::class.javaPrimitiveType,
    ).apply { isAccessible = true }

    private fun newDistance(haystack: String, query: String, threshold: Int): Int? =
        bestEditDistance.invoke(PlayListSearch, haystack, query, threshold) as Int?

    // Previous implementation, copied verbatim as the oracle.
    private fun oldBestEditDistance(haystack: String?, query: String, threshold: Int): Int? {
        if (haystack == null) return null
        if (haystack.length + threshold < query.length) return null
        val minLen = max(1, query.length - threshold)
        val maxLen = query.length + threshold

        var best: Int? = null
        for (start in 0..haystack.length) {
            for (len in minLen..maxLen) {
                val end = start + len
                if (end > haystack.length) break
                val sub = haystack.substring(start, end)
                val d = oldBoundedLevenshtein(query, sub, threshold)
                if (d != null && (best == null || d < best)) {
                    best = d
                    if (best == 0) return 0
                }
            }
        }
        return best
    }

    private fun oldBoundedLevenshtein(a: String, b: String, threshold: Int): Int? {
        if (kotlin.math.abs(a.length - b.length) > threshold) return null
        val n = a.length
        val m = b.length
        if (n == 0) return if (m <= threshold) m else null
        if (m == 0) return if (n <= threshold) n else null

        var previous = IntArray(m + 1) { it }
        var current = IntArray(m + 1)

        for (i in 1..n) {
            current[0] = i
            var rowMin = current[0]
            val jStart = max(1, i - threshold)
            val jEnd = min(m, i + threshold)
            for (j in 1..m) {
                current[j] = if (j in jStart..jEnd) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                } else {
                    threshold + 1
                }
                if (current[j] < rowMin) rowMin = current[j]
            }
            if (rowMin > threshold) return null
            val tmp = previous; previous = current; current = tmp
        }
        val result = previous[m]
        return if (result <= threshold) result else null
    }

    private fun randomString(random: Random, length: Int, alphabet: String) =
        String(CharArray(length) { alphabet[random.nextInt(alphabet.length)] })

    @Test
    fun matchesOldDistanceOnRandomInputs() {
        val random = Random(42)
        // A small alphabet makes near-matches common, which is where the two differ if at all.
        for (alphabet in listOf("ab", "abc", "abcdefghij ")) {
            repeat(20_000) {
                val query = randomString(random, random.nextInt(1, 12), alphabet)
                val haystack = randomString(random, random.nextInt(0, 20), alphabet)
                val threshold = PlayListSearch.fuzzyThreshold(query.length)
                assertEquals(
                    "haystack=\"$haystack\" query=\"$query\" t=$threshold",
                    oldBestEditDistance(haystack, query, threshold),
                    newDistance(haystack, query, threshold),
                )
            }
        }
    }
}
