package yos.music.player.code.utils.lrc

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class YosTtmlFactory {
    fun formatTtmlEntries(ttmlText: String): YosParsedLyricData? {
        if (!isTtmlText(ttmlText)) {
            return null
        }

        return runCatching {
            val documentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeatureIfSupported("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeatureIfSupported("http://xml.org/sax/features/external-general-entities", false)
                setFeatureIfSupported("http://xml.org/sax/features/external-parameter-entities", false)
            }
            val document = documentBuilderFactory.newDocumentBuilder().parse(
                InputSource(StringReader(ttmlText))
            )
            val rootElement = document.documentElement ?: return null
            if (rootElement.localTagName() != "tt") {
                return null
            }

            val bodyElement = rootElement.descendantsByLocalName("body").firstOrNull() ?: return null
            val subtitleByKey = rootElement.parseMetadataTextByKey("translations")
            val transliterationByKey = rootElement.parseMetadataTextByKey("transliterations")
            val lyricEntries = mutableListOf<List<Pair<Float, String>>>()
            val backgroundEntries = mutableListOf<List<Pair<Float, String>>?>()
            val endTimes = mutableListOf<Float>()
            val otherSideForLines = mutableListOf<Boolean>()
            val transliterations = mutableListOf<String?>()
            val subtitles = mutableListOf<String?>()

            bodyElement.descendantsByLocalName("p").forEach { lineElement ->
                val lineBegin = lineElement.readTimeAttribute("begin") ?: return@forEach
                val backgroundElements = mutableListOf<Element>()
                var wordSegments = lineElement.readWordSegments(lineBegin, backgroundElements)
                // Each span is stripped on its own, then the merged line again, for a
                // parenthetical split across spans: "(oh" + "oh)".
                var background = backgroundElements
                    .mapNotNull { it.readBackgroundLine(lineBegin) }
                    .reduceOrNull { first, second -> first.mergeWith(second) }
                    ?.withoutWrappingParentheses()
                var mainText = if (wordSegments.isEmpty()) {
                    lineElement.textWithoutBackground().normalizeMetadataText()
                } else {
                    ""
                }

                // A line that is only background vocals: show it as the main line. It starts at
                // the <p> begin like every other line, so lines stay in time order. Its pairs come
                // from toPairs(), which keeps the start markers before words that follow a gap,
                // with a marker before the first word when that starts later than the <p>. Times
                // are clamped to the <p> begin, so a container that begins earlier can't leave a
                // word part-swept when the line becomes current.
                var promotedPairs: List<Pair<Float, String>>? = null
                var promotedEnd: Float? = null
                if (wordSegments.isEmpty() && mainText.isBlank() && background != null) {
                    wordSegments = background.segments
                    val pairs = background.toPairs().map { (time, text) -> maxOf(time, lineBegin) to text }
                    promotedPairs = buildList {
                        add(lineBegin to "")
                        if (pairs.first().first > lineBegin + BackgroundGapMillis) {
                            add(pairs.first().first to "")
                        }
                        // Markers clamped onto the line begin add nothing.
                        addAll(pairs.drop(1).dropWhile { it.second.isEmpty() && it.first <= lineBegin })
                    }
                    promotedEnd = background.endTime
                    mainText = ""
                    background = null
                }

                val lineEnd = listOfNotNull(
                    lineElement.readTimeAttribute("end"),
                    wordSegments.lastOrNull()?.endTime,
                    background?.endTime,
                    promotedEnd
                ).maxOrNull() ?: lineBegin
                val linePairs = mutableListOf<Pair<Float, String>>()

                if (promotedPairs != null) {
                    linePairs.addAll(promotedPairs)
                } else if (wordSegments.isNotEmpty()) {
                    linePairs.add(lineBegin to "")
                    wordSegments.forEach { segment ->
                        linePairs.add(segment.endTime to segment.text)
                    }
                } else {
                    if (mainText.isBlank()) {
                        return@forEach
                    }
                    linePairs.add(lineBegin to "")
                    linePairs.add(lineBegin to mainText)
                }
                linePairs.add(lineBegin to "")

                val lyricKey = lineElement.readAttribute("key")
                lyricEntries.add(linePairs)
                backgroundEntries.add(background?.toPairs())
                endTimes.add(lineEnd.coerceAtLeast(lineBegin))
                otherSideForLines.add(lineElement.readAttribute("agent").equals("v2", ignoreCase = true))
                transliterations.add(lyricKey?.let { transliterationByKey[it] })
                subtitles.add(lyricKey?.let { subtitleByKey[it] })
            }

            if (lyricEntries.isEmpty()) {
                return null
            }

            YosParsedLyricData(
                entries = lyricEntries,
                endTimes = endTimes,
                otherSideForLines = otherSideForLines,
                transliterations = transliterations,
                subtitles = subtitles,
                isTtml = true,
                backgroundEntries = backgroundEntries
            )
        }.getOrNull()
    }

    companion object {
        /** Gap before a background word that gets its own start marker. Times are in ms. */
        private const val BackgroundGapMillis = 50f

        fun isTtmlText(text: String): Boolean {
            val trimmedText = text.trimStart()
            return trimmedText.startsWith("<") && Regex("<\\s*tt(\\s|>|$)").containsMatchIn(trimmedText)
        }
    }

    private data class TtmlWordSegment(
        val beginTime: Float,
        val endTime: Float,
        val text: String
    )

    private class TtmlBackgroundLine(
        val beginTime: Float,
        val endTime: Float,
        val segments: List<TtmlWordSegment>
    ) {
        /**
         * Same shape as a main line without its trailing marker: (begin, ""), then (end, text) per
         * word. A word's start is the previous pair's time, so where a word starts after a gap
         * (a second span, or a first word later than the container's begin) an empty
         * (start, "") pair goes in front of it.
         */
        fun toPairs(): List<Pair<Float, String>> = buildList {
            add(beginTime to "")
            var previousEnd = beginTime
            segments.forEach { segment ->
                if (segment.beginTime > previousEnd + BackgroundGapMillis) {
                    add(segment.beginTime to "")
                }
                add(segment.endTime to segment.text)
                previousEnd = segment.endTime
            }
        }

        fun mergeWith(other: TtmlBackgroundLine): TtmlBackgroundLine {
            // The joining space goes on the first word with text; leading empty segments are
            // timing markers.
            val firstWord = other.segments.indexOfFirst { it.text.isNotBlank() }
            val lastWord = segments.indexOfLast { it.text.isNotBlank() }
            // Blank segments at the join keep their timing but lose their text, so the join has
            // exactly one space.
            val joined = if (lastWord >= 0 && firstWord >= 0) {
                other.segments.mapIndexed { index, segment ->
                    when {
                        index < firstWord -> segment.copy(text = "")
                        index == firstWord -> segment.copy(text = " " + segment.text.trimStart())
                        else -> segment
                    }
                }
            } else {
                other.segments
            }
            val own = if (lastWord >= 0) {
                segments.mapIndexed { index, segment ->
                    when {
                        index == lastWord -> segment.copy(text = segment.text.trimEnd())
                        index > lastWord -> segment.copy(text = "")
                        else -> segment
                    }
                }
            } else {
                segments
            }
            return TtmlBackgroundLine(
                beginTime = minOf(beginTime, other.beginTime),
                endTime = maxOf(endTime, other.endTime),
                segments = own + joined
            )
        }
    }

    private fun DocumentBuilderFactory.setFeatureIfSupported(feature: String, enabled: Boolean) {
        runCatching {
            setFeature(feature, enabled)
        }
    }

    /**
     * Reads the timed spans under this element in document order. Background-vocal spans
     * (ttm:role="x-bg") are not part of the main line: they go to [backgroundSink] when one is
     * given, so their text and timing don't leak into the main words.
     */
    private fun Element.readWordSegments(
        lineBegin: Float,
        backgroundSink: MutableList<Element>?
    ): List<TtmlWordSegment> {
        val wordSegments = mutableListOf<TtmlWordSegment>()
        val pendingText = StringBuilder()

        fun visit(parent: Element) {
            val childNodes = parent.childNodes
            for (childIndex in 0 until childNodes.length) {
                val childNode = childNodes.item(childIndex)
                when (childNode.nodeType) {
                    Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                        pendingText.append(childNode.nodeValue)
                    }

                    Node.ELEMENT_NODE -> {
                        val childElement = childNode as Element
                        when {
                            childElement.localTagName() != "span" -> {
                                pendingText.append(childElement.textContent)
                            }

                            childElement.isBackgroundSpan() && backgroundSink != null -> {
                                backgroundSink.add(childElement)
                                // Whitespace inside the background span still separates the
                                // main words around it.
                                if (childElement.textContent.hasEdgeWhitespace()) {
                                    pendingText.append(' ')
                                }
                            }

                            childElement.hasTimedOrBackgroundChildSpans() -> {
                                // Nested spans (a background container, or syllables grouped in
                                // a word span): keep the inner timing.
                                visit(childElement)
                            }

                            else -> {
                                val segmentEnd = childElement.readTimeAttribute("end")
                                    ?: childElement.readTimeAttribute("begin")
                                    ?: lineBegin
                                val segmentBegin = childElement.readTimeAttribute("begin")
                                    ?: wordSegments.lastOrNull()?.endTime
                                    ?: lineBegin
                                val segmentText = (pendingText.toString() + childElement.textContent)
                                    .normalizeSegmentText(wordSegments.isEmpty())
                                pendingText.clear()

                                if (segmentText.isNotEmpty()) {
                                    wordSegments.add(TtmlWordSegment(segmentBegin, segmentEnd, segmentText))
                                }
                            }
                        }
                    }
                }
            }
        }

        visit(this)

        if (pendingText.isNotBlank() && wordSegments.isNotEmpty()) {
            val lastSegment = wordSegments.removeAt(wordSegments.lastIndex)
            wordSegments.add(
                lastSegment.copy(
                    text = lastSegment.text + pendingText.toString().normalizeSegmentText(false)
                )
            )
        }

        return wordSegments
    }

    private fun Element.readBackgroundLine(lineBegin: Float): TtmlBackgroundLine? {
        val ownBegin = readTimeAttribute("begin")
        val ownEnd = readTimeAttribute("end")
        var segments = readWordSegments(ownBegin ?: lineBegin, null)

        if (segments.isEmpty()) {
            val text = textContent.normalizeMetadataText()
            if (text.isBlank()) {
                return null
            }
            val begin = ownBegin ?: lineBegin
            segments = listOf(TtmlWordSegment(begin, ownEnd ?: begin, text))
        }

        segments = segments.stripWrappingParentheses()
        if (segments.all { it.text.isBlank() }) {
            return null
        }

        val begin = ownBegin ?: segments.first().beginTime
        val end = listOfNotNull(ownEnd, segments.last().endTime).max()
        return TtmlBackgroundLine(begin, end.coerceAtLeast(begin), segments)
    }

    private fun TtmlBackgroundLine.withoutWrappingParentheses(): TtmlBackgroundLine? {
        val stripped = segments.stripWrappingParentheses()
        if (stripped.all { it.text.isBlank() }) return null
        return TtmlBackgroundLine(beginTime, endTime, stripped)
    }

    /**
     * Apple Music TTML wraps background vocals in parentheses, "(ooh ooh)". The app shows them on
     * their own smaller line, as Apple Music does, so the parentheses go. Only a pair that wraps
     * the whole line is removed: "(ooh) (ah)" stays as it is.
     */
    private fun List<TtmlWordSegment>.stripWrappingParentheses(): List<TtmlWordSegment> {
        if (isEmpty()) return this
        val firstIndex = indexOfFirst { it.text.isNotBlank() }
        val lastIndex = indexOfLast { it.text.isNotBlank() }
        if (firstIndex < 0) return this
        val joined = joinToString("") { it.text }.trim()
        if (!joined.startsWith("(") || !joined.endsWith(")") || !joined.isWrappedInOneParenPair()) {
            return this
        }

        // Keep empty segments: the next word's start time is read from them.
        val result = toMutableList()
        for (index in 0 until firstIndex) {
            result[index] = result[index].copy(text = "")
        }
        result[firstIndex] = result[firstIndex].copy(
            text = result[firstIndex].text.trimStart().removePrefix("(")
        )
        result[lastIndex] = result[lastIndex].copy(
            text = result[lastIndex].text.trimEnd().removeSuffix(")")
        )
        // A "(" in its own span leaves the next word with a leading space.
        val firstWord = result.indexOfFirst { it.text.isNotBlank() }
        if (firstWord >= 0) {
            for (index in 0 until firstWord) {
                result[index] = result[index].copy(text = "")
            }
            result[firstWord] = result[firstWord].copy(text = result[firstWord].text.trimStart())
        }
        return result
    }

    /** True when the "(" at the start is closed by the ")" at the end. */
    private fun String.isWrappedInOneParenPair(): Boolean {
        var depth = 0
        forEachIndexed { index, char ->
            when (char) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0 && index != lastIndex) return false
                }
            }
        }
        return depth == 0
    }

    private fun String.hasEdgeWhitespace(): Boolean =
        isNotEmpty() && (first().isWhitespace() || last().isWhitespace())

    private fun Element.isBackgroundSpan(): Boolean {
        return readAttribute("role").equals("x-bg", ignoreCase = true)
    }

    /**
     * True when a span below this one has its own timing or is a background span, so the inner
     * spans have to be read one by one. A timed span around untimed ones is a single word with
     * the outer timing, as the parser always treated it.
     */
    private fun Element.hasTimedOrBackgroundChildSpans(): Boolean {
        val childNodes = childNodes
        for (childIndex in 0 until childNodes.length) {
            val childNode = childNodes.item(childIndex)
            if (childNode.nodeType != Node.ELEMENT_NODE) continue
            val childElement = childNode as Element
            if (childElement.localTagName() != "span") continue
            if (childElement.isBackgroundSpan() ||
                childElement.readAttribute("begin") != null ||
                childElement.readAttribute("end") != null ||
                childElement.hasTimedOrBackgroundChildSpans()
            ) {
                return true
            }
        }
        return false
    }

    /** Text content of this element, minus any background-vocal spans. */
    private fun Element.textWithoutBackground(): String {
        val result = StringBuilder()

        fun visit(node: Node) {
            val childNodes = node.childNodes
            for (childIndex in 0 until childNodes.length) {
                val childNode = childNodes.item(childIndex)
                when (childNode.nodeType) {
                    Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> result.append(childNode.nodeValue)
                    Node.ELEMENT_NODE -> {
                        val childElement = childNode as Element
                        if (!(childElement.localTagName() == "span" && childElement.isBackgroundSpan())) {
                            visit(childElement)
                        } else if (childElement.textContent.hasEdgeWhitespace()) {
                            result.append(' ')
                        }
                    }
                }
            }
        }

        visit(this)
        return result.toString()
    }

    private fun Element.parseMetadataTextByKey(containerLocalName: String): Map<String, String> {
        val result = mutableMapOf<String, String>()

        descendantsByLocalName(containerLocalName).forEach { containerElement ->
            containerElement.descendantsByLocalName("text").forEach { textElement ->
                val textKey = textElement.readAttribute("for") ?: return@forEach
                val text = textElement.textContent.normalizeMetadataText()
                if (text.isNotBlank() && !result.containsKey(textKey)) {
                    result[textKey] = text
                }
            }
        }

        return result
    }

    private fun Element.descendantsByLocalName(localName: String): List<Element> {
        val result = mutableListOf<Element>()

        fun visit(node: Node) {
            val childNodes = node.childNodes
            for (childIndex in 0 until childNodes.length) {
                val childNode = childNodes.item(childIndex)
                if (childNode.nodeType == Node.ELEMENT_NODE) {
                    val childElement = childNode as Element
                    if (childElement.localTagName() == localName) {
                        result.add(childElement)
                    }
                    visit(childElement)
                }
            }
        }

        visit(this)
        return result
    }

    private fun Element.readTimeAttribute(localName: String): Float? {
        return readAttribute(localName)?.parseTtmlTime()
    }

    private fun Element.readAttribute(localName: String): String? {
        if (hasAttribute(localName)) {
            return getAttribute(localName).takeIf { it.isNotBlank() }
        }

        for (attributeIndex in 0 until attributes.length) {
            val attribute = attributes.item(attributeIndex)
            if (attribute.localName == localName || attribute.nodeName.substringAfter(':') == localName) {
                return attribute.nodeValue.takeIf { it.isNotBlank() }
            }
        }

        return null
    }

    private fun Element.localTagName(): String {
        return localName ?: tagName.substringAfter(':')
    }

    private fun String.parseTtmlTime(): Float? {
        val normalizedTime = trim().removeSuffix("s")
        if (normalizedTime.isBlank()) {
            return null
        }

        val timeParts = normalizedTime.split(':')
        val seconds = when (timeParts.size) {
            1 -> timeParts[0].toFloatOrNull()
            2 -> {
                val minutes = timeParts[0].toFloatOrNull() ?: return null
                val seconds = timeParts[1].toFloatOrNull() ?: return null
                minutes * 60f + seconds
            }
            3 -> {
                val hours = timeParts[0].toFloatOrNull() ?: return null
                val minutes = timeParts[1].toFloatOrNull() ?: return null
                val seconds = timeParts[2].toFloatOrNull() ?: return null
                hours * 3600f + minutes * 60f + seconds
            }
            else -> return null
        } ?: return null

        return seconds * 1000f
    }

    private fun String.normalizeMetadataText(): String {
        return replace(Regex("\\s+"), " ").trim()
    }

    private fun String.normalizeSegmentText(firstSegment: Boolean): String {
        val normalizedText = replace(Regex("\\s+"), " ")
        return if (firstSegment) {
            normalizedText.trimStart()
        } else {
            normalizedText
        }
    }
}
