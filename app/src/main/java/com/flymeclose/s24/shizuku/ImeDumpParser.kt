package com.flymeclose.s24.shizuku

data class ParsedImeState(
    val visible: Boolean,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val height: Int = 0
)

object ImeDumpParser {
    private val inputShownRegex = Regex("""\bmInputShown=(true|false)\b""")
    private val imeVisRegex = Regex("""\bmImeWindowVis=0x([0-9a-fA-F]+)\b""")
    private val windowHeaderRegex = Regex("""^\s*Window\s+#\d+\s+Window\{.*$""", RegexOption.MULTILINE)
    private val frameRectRegex = Regex(
        """(?:mFrame|frame|mShownFrame)=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]"""
    )
    private val framesContainingRegex = Regex(
        """Frames:\s+containing=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]"""
    )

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
            val trimmed = line.trimStart()
            if (trimmed.startsWith("Window #")) {
                capturing = trimmed.contains("InputMethod", ignoreCase = true)
            }
            if (capturing) {
                sb.appendLine(line)
            }
        }
        return sb.toString()
    }

    fun parseInputMethodDump(text: String): Boolean {
        val shownMatch = inputShownRegex.find(text)
        if (shownMatch != null) {
            return shownMatch.groupValues[1] == "true"
        }
        val visMatch = imeVisRegex.find(text)
        if (visMatch != null) {
            val flags = visMatch.groupValues[1].toIntOrNull(16) ?: 0
            // InputMethodService.IME_ACTIVE = 0x1, IME_VISIBLE = 0x2
            return (flags and 0x2) != 0
        }
        return false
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
            val isVisible = block.contains("isVisible=true") ||
                block.contains("mViewVisibility=0x0") ||
                block.contains("isOnScreen=true")
            val hasSurface = !block.contains("mHasSurface=false")
            if (!isVisible || !hasSurface) {
                continue
            }

            val rectMatch = frameRectRegex.find(block) ?: framesContainingRegex.find(block)
            if (rectMatch != null) {
                val left = rectMatch.groupValues[1].toIntOrNull() ?: 0
                val top = rectMatch.groupValues[2].toIntOrNull() ?: 0
                val right = rectMatch.groupValues[3].toIntOrNull() ?: 0
                val bottom = rectMatch.groupValues[4].toIntOrNull() ?: 0
                val height = (bottom - top).coerceAtLeast(0)
                if (height > 0 && right > left) {
                    return ParsedImeState(
                        visible = true,
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom,
                        height = height
                    )
                }
            }
            return ParsedImeState(visible = true)
        }
        return ParsedImeState(visible = false)
    }
}
