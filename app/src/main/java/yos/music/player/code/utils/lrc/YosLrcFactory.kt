package yos.music.player.code.utils.lrc

import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastJoinToString

// Compiled once; these used to be rebuilt for every lyric line.
private val WHITESPACE_REGEX = Regex("(?!\\n)\\s+")
private val DUPLICATE_BRACKET_REGEX = Regex("([\\[\\]]){2,}")
private val ANGLE_TAG_REGEX = Regex("<([^>]+)>")
private val DUPLICATE_TIMESTAMP_REGEX = Regex("(\\[\\d{2}:\\d{2}\\.\\d{2,3}]){2,}")
private val SINGER_REGEX = Regex(".+\\s*:\\s*")

/**
 * Lrc 歌词文本处理
 */
class YosLrcFactory(private val formatText: Boolean = true) {
    /** Duet side per entry from the last [formatLrcEntries] call. */
    var otherSideForLines: List<Boolean> = emptyList()
        private set

    /**
     * Lrc 歌词文本处理方法
     * @param lrcText Lrc 格式的文本
     */
    fun formatLrcEntries(lrcText: String): List<List<Pair<Float, String>>> {
        val lrcLines = lrcText.lines()
        val timeLyricPairs = mutableListOf<MutableList<Pair<Float, String>>>()
        lrcLines.fastForEachIndexed { index, line ->
            //将文本中完全相同而且重复的两个时间轴修改为一个
            //比如[12:34.56][12:34.56]改为[12:34.56]
            var remainingLine =
                line.replace(DUPLICATE_BRACKET_REGEX, "$1").replace(ANGLE_TAG_REGEX, "[$1]")
                    .replace(DUPLICATE_TIMESTAMP_REGEX, "$1")
            val currentLinePairs = mutableListOf<Pair<Float, String>>()
            while (remainingLine.isNotEmpty()) {
                val timeIndex = remainingLine.indexOf('[')
                if (timeIndex == -1) break
                // Search after the "[": a stray "]" earlier in the line would give an
                // inverted range and throw.
                val timeAfter = remainingLine.indexOf(']', timeIndex + 1)
                if (timeAfter == -1) break
                val time = parseTimestampMs(remainingLine.substring(timeIndex + 1, timeAfter)) ?: break

                if (remainingLine.substring(timeAfter + 1, remainingLine.length)
                        .isBlank() && remainingLine.substring(0, timeIndex).isBlank()
                ) {
                    // 检查下一行的时间差
                    if (index + 1 < lrcLines.size) {
                        val nextLine = lrcLines[index + 1]
                        val nextTimeIndex = nextLine.indexOf('[')
                        val nextTimeAfter = if (nextTimeIndex == -1) -1 else nextLine.indexOf(']', nextTimeIndex + 1)
                        if (nextTimeAfter != -1) {
                            val nextTime = parseTimestampMs(nextLine.substring(nextTimeIndex + 1, nextTimeAfter))
                            if (nextTime != null && nextTime - time <= 4200) {
                                // 忽略当前行的处理，进行下一行的处理
                                break
                            }
                        }
                    } else {
                        // 这是最后一行，且为空行
                        break
                    }
                }

                val trailingText = remainingLine.substring(timeAfter + 1)
                val nextTimeIndex = trailingText.indexOf('[')

                // 逐行起始或逐字末尾: when a line has a single timestamp followed by lyrics, any
                // text before "[" (such as a stray "]") is prefix junk, not an end-timed syllable.
                var lyric = if (currentLinePairs.isEmpty() && nextTimeIndex == -1 && trailingText.isNotBlank()) {
                    ""
                } else {
                    remainingLine.substring(0, timeIndex)
                }

                if (lyric.isEmpty()) {
                    // 句子起始
                    lyric = ""
                    currentLinePairs.add(time to lyric.replace(WHITESPACE_REGEX, " ").trimStart())
                } else {
                    // 正常句子成分
                    if (/*lyric.isNotBlank() && */lyric.trim() != "//") {
                        currentLinePairs.add(
                            time to lyric.replace(WHITESPACE_REGEX, " ").trimStart()
                        )
                    }
                }

                remainingLine = trailingText
                if (nextTimeIndex == -1) {
                    if (lyric == "") {
                        currentLinePairs.add(
                            time to remainingLine.replace("//", "").replace(
                                WHITESPACE_REGEX,
                                " "
                            ).trimStart()/*.trim()*/
                        )
                    }
                    remainingLine = ""
                }
            }
            if (currentLinePairs.isNotEmpty()) {
                val existingList =
                    timeLyricPairs.find { it.first().first == currentLinePairs.first().first }
                if (existingList != null) {
                    // existingList.remove(currentLinePairs[0].first to "")
                    existingList.addAll(currentLinePairs)
                } else {
                    currentLinePairs.add(currentLinePairs[0].first to "")
                    timeLyricPairs.add(currentLinePairs)
                }
            }
        }
        val processedEntries = processOtherSide(timeLyricPairs)
        return processedEntries.filter { it.isNotEmpty() }
    }

    /**
     * "mm:ss.xx" to milliseconds, or null for anything else. Rejects negative components
     * and non-finite / overflowing results so malformed tags can't poison the lyric timeline.
     */
    private fun parseTimestampMs(timeText: String): Float? {
        val timeParts = timeText.split(":")
        if (timeParts.size != 2) return null
        val minutes = timeParts[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val seconds = timeParts[1].toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: return null
        return ((minutes * 60.0 + seconds) * 1000.0).toFloat().takeIf { it.isFinite() }
    }

    private fun processOtherSide(lrcEntries: List<List<Pair<Float, String>>>): List<List<Pair<Float, String>>> {
        // 对唱处理
        val otherSideResult = ArrayList<Boolean>(lrcEntries.size)
        var otherSide = false
        var lastSinger: String? = null
        var otherSideFirstTime = false

        val filteredLrcEntries = lrcEntries.map { lines ->
            val lyric = lines.fastJoinToString(separator = "", transform = {
                it.second
            })

            var deleteType = -1

            if (lyric.endsWith(":") || lyric.endsWith("：")) {
                otherSide = !otherSide
            } else if (lines.size > 1) {
                val currentSinger = lines[1].second
                if (currentSinger.matches(SINGER_REGEX)) {
                    deleteType = 0
                    val fixedOtherSide = currentSinger.toFixedOtherSide()
                    if (fixedOtherSide != null) {
                        otherSide = fixedOtherSide
                    } else if (lastSinger != null && lastSinger == currentSinger) {
                        // 保持 otherSide 不变
                    } else {
                        if (otherSideFirstTime) {
                            otherSide = !otherSide
                        } else {
                            otherSideFirstTime = true
                        }
                    }
                    lastSinger = currentSinger
                }
            }

            otherSideResult.add(otherSide)


            lines.filterIndexed { index, char ->
                !((index == 1 && char.second.matches(SINGER_REGEX)) && deleteType == 0)
            }
        }

        // Kept on the instance so parsing can run off the main thread; the caller
        // publishes it to MediaViewModelObject on Main.
        otherSideForLines = otherSideResult
        //println(MediaViewModelObject.otherSideForLines)

        //println(filteredLrcEntries)
        return filteredLrcEntries
    }

    private fun String.toFixedOtherSide(): Boolean? {
        val singerTag = this.substringBefore(":").substringBefore("：").trim().lowercase()
        return when (singerTag) {
            "v1" -> false
            "v2" -> true
            else -> null
        }
    }
}
