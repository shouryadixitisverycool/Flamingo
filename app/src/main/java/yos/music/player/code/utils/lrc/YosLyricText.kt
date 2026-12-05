package yos.music.player.code.utils.lrc

/**
 * Text helpers shared by the lyric parsers and the lyric view.
 */
object YosLyricText {
    /**
     * True when the first character with a strong direction is right-to-left (Arabic, Hebrew,
     * Persian, ...). Lines with no strong character (digits, punctuation) count as LTR. This
     * matches how Android picks a paragraph direction for TextDirection.Content.
     */
    fun isRtl(text: CharSequence): Boolean {
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            when (Character.getDirectionality(codePoint)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ISOLATE -> return true

                Character.DIRECTIONALITY_LEFT_TO_RIGHT,
                Character.DIRECTIONALITY_LEFT_TO_RIGHT_EMBEDDING,
                Character.DIRECTIONALITY_LEFT_TO_RIGHT_OVERRIDE,
                Character.DIRECTIONALITY_LEFT_TO_RIGHT_ISOLATE -> return false
            }
            index += Character.charCount(codePoint)
        }
        return false
    }

    /** Joins the text of a parsed lyric line, skipping the timing-only markers. */
    fun lineText(pairs: List<Pair<Float, String>>): String = buildString {
        pairs.forEach { append(it.second) }
    }
}
