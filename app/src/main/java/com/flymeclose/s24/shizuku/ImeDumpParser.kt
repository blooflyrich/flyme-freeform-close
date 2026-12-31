package com.flymeclose.s24.shizuku

data class ParsedImeState(
    val visible: Boolean,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val height: Int = 0
)

internal data class ParsedImeTouchableState(
    val bounds: PixelRect? = null,
    val isTransient: Boolean = false
)

data class ParsedDisplayImeState(
    val hasImeSource: Boolean = false,
    val imeSourceVisible: Boolean = false,
    val imeRequestedVisible: Boolean? = null,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val height: Int = 0
)

object ImeDumpParser {
    private val inputShownRegex = Regex("""\bmInputShown=(true|false)\b""")
    private val imeVisRegex = Regex("""\bmImeWindowVis=(?:0x([0-9a-fA-F]+)|(\d+))\b""")
    private val windowHeaderRegex = Regex("""^\s*Window\s+#\d+\s+Window\{.*$""", RegexOption.MULTILINE)
    private val frameRectRegex = Regex(
        """(?:mFrame|frame|mShownFrame)=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]"""
    )
    private val framesContainingRegex = Regex(
        """Frames:\s+containing=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]"""
    )
    private val givenVisibleInsetsRegex = Regex(
        """mGivenVisibleInsets=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]"""
    )
    private val givenContentInsetsRegex = Regex(
        """mGivenContentInsets=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]"""
    )
    private val touchableSingleRectRegex = Regex(
        """touchable region=SkRegion\(\((-?\d+),(-?\d+),(-?\d+),(-?\d+)\)\)(?=\s|$)"""
    )
    private val displayImeControlRegex = Regex(
        """mImeControlTarget=.*\brequestedVisibleTypes=(\d+)\b"""
    )
    private val displayImeSourceRegex = Regex(
        """InsetsSource\b.*\btype=ime\b.*\bframe=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)].*\bvisible=(true|false)\b"""
    )
    private const val IME_INSETS_TYPE_MASK = 1 shl 3

    fun extractInputMethodLines(lines: Sequence<String>): String {
        val sb = StringBuilder(256)
        for (line in lines) {
            if (line.contains("mInputShown=") || line.contains("mImeWindowVis=")) {
                sb.appendLine(line)
            }
        }
        return sb.toString()
    }

    fun extractImeWindowBlock(lines: Sequence<String>): String {
        val sb = StringBuilder(512)
        var capturing = false
        for (line in lines) {
            val start = firstNonWhitespaceIndex(line)
            if (start < line.length && line.startsWith("Window #", startIndex = start)) {
                capturing = line.contains("InputMethod", ignoreCase = true)
            } else if (capturing && start == 0 && line.startsWith("WINDOW MANAGER ")) {
                capturing = false
            }
            if (capturing) {
                sb.appendLine(line)
            }
        }
        return sb.toString()
    }

    private fun firstNonWhitespaceIndex(line: String): Int {
        var idx = 0
        while (idx < line.length && line[idx].isWhitespace()) {
            idx++
        }
        return idx
    }

    fun extractDisplayImeLines(lines: Sequence<String>): String {
        val sb = StringBuilder(256)
        var foundControlTarget = false
        var foundImeSource = false
        var inTargetDisplay = true
        for (line in lines) {
            if (foundControlTarget && foundImeSource) {
                // Drain remaining lines to EOF so binder.dump() write side never hits Broken Pipe.
                continue
            }
            val trimmed = line.trimStart()
            if (trimmed.startsWith("Display: mDisplayId=")) {
                inTargetDisplay = isDisplayZeroHeader(trimmed, "Display: mDisplayId=0")
                continue
            }
            if (trimmed.startsWith("Display #")) {
                inTargetDisplay = isDisplayZeroHeader(trimmed, "Display #0")
                continue
            }
            if (!inTargetDisplay) {
                continue
            }
            if (!foundControlTarget && line.contains("mImeControlTarget=")) {
                sb.appendLine(line)
                foundControlTarget = true
            } else if (!foundImeSource &&
                line.contains("type=ime ") &&
                line.contains("InsetsSource") &&
                line.contains("frame=[")
            ) {
                sb.appendLine(line)
                foundImeSource = true
            }
        }
        return sb.toString()
    }

    private fun isDisplayZeroHeader(trimmed: String, zeroPrefix: String): Boolean {
        if (!trimmed.startsWith(zeroPrefix)) return false
        val nextIdx = zeroPrefix.length
        return nextIdx >= trimmed.length || trimmed[nextIdx] !in '0'..'9'
    }

    fun parseDisplayImeDump(text: String): ParsedDisplayImeState {
        val controlMatch = displayImeControlRegex.find(text)
        val imeRequestedVisible = controlMatch?.groupValues?.get(1)?.toIntOrNull()?.let { mask ->
            (mask and IME_INSETS_TYPE_MASK) != 0
        }

        val sourceMatch = displayImeSourceRegex.find(text)
            ?: return ParsedDisplayImeState(
                hasImeSource = false,
                imeRequestedVisible = imeRequestedVisible
            )

        val left = sourceMatch.groupValues[1].toIntOrNull() ?: 0
        val top = sourceMatch.groupValues[2].toIntOrNull() ?: 0
        val right = sourceMatch.groupValues[3].toIntOrNull() ?: 0
        val bottom = sourceMatch.groupValues[4].toIntOrNull() ?: 0
        val imeSourceVisible = sourceMatch.groupValues[5] == "true"
        val validRect = right > left && bottom > top
        val height = if (validRect) (bottom - top).coerceAtLeast(0) else 0

        return ParsedDisplayImeState(
            hasImeSource = true,
            imeSourceVisible = imeSourceVisible,
            imeRequestedVisible = imeRequestedVisible,
            left = if (validRect) left else 0,
            top = if (validRect) top else 0,
            right = if (validRect) right else 0,
            bottom = if (validRect) bottom else 0,
            height = height
        )
    }

    fun parseInputMethodDump(text: String): Boolean {
        val shown = inputShownRegex.find(text)?.groupValues?.get(1) == "true"
        val visShown = imeVisRegex.find(text)?.let { match ->
            val flags = match.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull(16)
                ?: match.groupValues[2].toIntOrNull(10)
                ?: 0
            // InputMethodService.IME_ACTIVE = 0x1, IME_VISIBLE = 0x2
            (flags and 0x2) != 0
        } == true
        return shown || visShown
    }

    fun parseWindowDumpForImeBounds(text: String): ParsedImeState {
        val headers = windowHeaderRegex.findAll(text).toList()
        if (headers.isEmpty()) {
            return ParsedImeState(visible = false)
        }
        for (i in headers.indices) {
            val start = headers[i].range.first
            val end = if (i + 1 < headers.size) headers[i + 1].range.first else text.length
            val block = text.substring(start, end)
            val firstLine = block.lineSequence().firstOrNull().orEmpty()
            if (!firstLine.contains("InputMethod", ignoreCase = true)) {
                continue
            }
            if (block.contains("isVisible=false")) {
                continue
            }
            val isVisible = block.contains("isVisible=true") ||
                block.contains("mViewVisibility=0x0") ||
                block.contains("isOnScreen=true")
            val hasSurface = !block.contains("mHasSurface=false")
            if (!isVisible || !hasSurface) {
                continue
            }

            val rectMatch = frameRectRegex.find(block) ?: framesContainingRegex.find(block)
            if (rectMatch != null) {
                val frameLeft = rectMatch.groupValues[1].toIntOrNull() ?: 0
                val frameTop = rectMatch.groupValues[2].toIntOrNull() ?: 0
                val frameRight = rectMatch.groupValues[3].toIntOrNull() ?: 0
                val frameBottom = rectMatch.groupValues[4].toIntOrNull() ?: 0
                if (frameRight > frameLeft && frameBottom > frameTop) {
                    var effLeft = frameLeft
                    var effTop = frameTop
                    var effRight = frameRight
                    var effBottom = frameBottom

                    val insetsMatch = givenVisibleInsetsRegex.find(block)
                        ?: givenContentInsetsRegex.find(block)
                    var appliedInsets = false
                    if (insetsMatch != null) {
                        val inL = insetsMatch.groupValues[1].toIntOrNull() ?: 0
                        val inT = insetsMatch.groupValues[2].toIntOrNull() ?: 0
                        val inR = insetsMatch.groupValues[3].toIntOrNull() ?: 0
                        val inB = insetsMatch.groupValues[4].toIntOrNull() ?: 0
                        if (inL > 0 || inT > 0 || inR > 0 || inB > 0) {
                            val candidateLeft = frameLeft + inL
                            val candidateTop = frameTop + inT
                            val candidateRight = frameRight - inR
                            val candidateBottom = frameBottom - inB
                            if (candidateRight > candidateLeft && candidateBottom > candidateTop) {
                                effLeft = candidateLeft
                                effTop = candidateTop
                                effRight = candidateRight
                                effBottom = candidateBottom
                                appliedInsets = true
                            }
                        }
                    }

                    if (!appliedInsets) {
                        val touchMatch = touchableSingleRectRegex.find(block)
                        if (touchMatch != null) {
                            val tL = touchMatch.groupValues[1].toIntOrNull() ?: 0
                            val tT = touchMatch.groupValues[2].toIntOrNull() ?: 0
                            val tR = touchMatch.groupValues[3].toIntOrNull() ?: 0
                            val tB = touchMatch.groupValues[4].toIntOrNull() ?: 0
                            val touchValid = tR > tL && tB > tT
                            val strictlyInsideFrame = tT > frameTop + 100 ||
                                (tR - tL) < ((frameRight - frameLeft) * 0.85f).toInt()
                            if (touchValid && strictlyInsideFrame) {
                                effLeft = tL
                                effTop = tT
                                effRight = tR
                                effBottom = tB
                            }
                        }
                    }

                    val height = (effBottom - effTop).coerceAtLeast(0)
                    if (height > 0 && effRight > effLeft) {
                        return ParsedImeState(
                            visible = true,
                            left = effLeft,
                            top = effTop,
                            right = effRight,
                            bottom = effBottom,
                            height = height
                        )
                    }
                }
            }
            return ParsedImeState(visible = true)
        }
        return ParsedImeState(visible = false)
    }

    fun parseWindowDumpForImeTouchableBounds(text: String): PixelRect? {
        return parseWindowDumpForImeTouchableState(text).bounds
    }

    internal fun parseWindowDumpForImeTouchableState(text: String): ParsedImeTouchableState {
        val headers = windowHeaderRegex.findAll(text).toList()
        if (headers.isEmpty()) {
            return ParsedImeTouchableState(bounds = null, isTransient = true)
        }
        for (i in headers.indices) {
            val start = headers[i].range.first
            val end = if (i + 1 < headers.size) headers[i + 1].range.first else text.length
            val block = text.substring(start, end)
            val firstLine = block.lineSequence().firstOrNull().orEmpty()
            if (!firstLine.contains("InputMethod", ignoreCase = true)) {
                continue
            }
            if (block.contains("isVisible=false")) {
                continue
            }
            val isVisible = block.contains("isVisible=true")
            val hasSurface = !block.contains("mHasSurface=false")
            if (!isVisible || !hasSurface) {
                continue
            }
            if (block.contains("mGivenInsetsPending=true")) {
                return ParsedImeTouchableState(bounds = null, isTransient = true)
            }
            val touchMatch = touchableSingleRectRegex.find(block)
                ?: return ParsedImeTouchableState(bounds = null, isTransient = false)
            val tL = touchMatch.groupValues[1].toIntOrNull()
                ?: return ParsedImeTouchableState(bounds = null, isTransient = false)
            val tT = touchMatch.groupValues[2].toIntOrNull()
                ?: return ParsedImeTouchableState(bounds = null, isTransient = false)
            val tR = touchMatch.groupValues[3].toIntOrNull()
                ?: return ParsedImeTouchableState(bounds = null, isTransient = false)
            val tB = touchMatch.groupValues[4].toIntOrNull()
                ?: return ParsedImeTouchableState(bounds = null, isTransient = false)
            if (tL >= 0 && tT >= 0 && tR > tL && tB > tT) {
                return ParsedImeTouchableState(
                    bounds = PixelRect(tL, tT, tR, tB),
                    isTransient = false
                )
            }
            return ParsedImeTouchableState(bounds = null, isTransient = false)
        }
        return ParsedImeTouchableState(bounds = null, isTransient = true)
    }
}
