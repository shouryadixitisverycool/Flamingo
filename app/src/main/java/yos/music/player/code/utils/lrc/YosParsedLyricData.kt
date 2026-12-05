package yos.music.player.code.utils.lrc

data class YosParsedLyricData(
    val entries: List<List<Pair<Float, String>>>,
    val endTimes: List<Float>,
    val otherSideForLines: List<Boolean>,
    val transliterations: List<String?>,
    val subtitles: List<String?>,
    val isTtml: Boolean,
    /**
     * Background vocals per line (TTML ttm:role="x-bg"), or null for lines without any. Each entry
     * starts with (begin, "") and then has one (end, text) pair per word, like a main line minus
     * its trailing marker.
     */
    val backgroundEntries: List<List<Pair<Float, String>>?> = emptyList()
)
