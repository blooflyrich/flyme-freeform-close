package com.flymeclose.s24.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeDumpParserTest {

    @Test
    fun parsesInputMethodShownTrueAndFalse() {
        val shownDump = """
            Input method manager state:
              mCurMethodId=com.samsung.android.honeyboard/.service.HoneyBoardService
              mInputShown=true mIsInputViewShown=true
        """.trimIndent()
        assertTrue(ImeDumpParser.parseInputMethodDump(shownDump))

        val hiddenDump = """
            Input method manager state:
              mInputShown=false
              mImeWindowVis=0x0
        """.trimIndent()
        assertFalse(ImeDumpParser.parseInputMethodDump(hiddenDump))
    }

    @Test
    fun parsesWindowDumpAndroid14FramesFormat() {
        val winDump = """
            Window #3 Window{12345 u0 com.android.systemui}:
              isVisible=true mHasSurface=true
              Frames: parent=[0,0][1440,3120] frame=[0,0][1440,3120]
            Window #4 Window{abcde u0 InputMethod}:
              mDisplayId=0 isOnScreen=true isVisible=true mHasSurface=true
              Frames: containing=[0,120][1440,3120] parent=[0,120][1440,3120] frame=[0,1980][1440,3120]
        """.trimIndent()

        val parsed = ImeDumpParser.parseWindowDumpForImeBounds(winDump)
        assertTrue(parsed.visible)
        assertEquals(0, parsed.left)
        assertEquals(1980, parsed.top)
        assertEquals(1440, parsed.right)
        assertEquals(3120, parsed.bottom)
        assertEquals(1140, parsed.height)
    }

    @Test
    fun parsesLegacyMFrameFormatAndSkipsHiddenIme() {
        val visibleDump = """
            Window #6 Window{999 u0 InputMethod}:
              mViewVisibility=0x0 mHasSurface=true
              mFrame=[0,2040][1440,3120]
        """.trimIndent()
        val parsedVisible = ImeDumpParser.parseWindowDumpForImeBounds(visibleDump)
        assertTrue(parsedVisible.visible)
        assertEquals(1080, parsedVisible.height)

        val hiddenDump = """
            Window #6 Window{999 u0 InputMethod}:
              mViewVisibility=0x8 mHasSurface=false isVisible=false
              mFrame=[0,2040][1440,3120]
        """.trimIndent()
        val parsedHidden = ImeDumpParser.parseWindowDumpForImeBounds(hiddenDump)
        assertFalse(parsedHidden.visible)
    }

    @Test
    fun extractsOnlyRelevantLinesAndImeWindowBlockFromLargeStream() {
        val largeLines = sequence {
            repeat(500) { idx ->
                yield("  unrelated line $idx with some noise")
            }
            yield("  mInputShown=true mIsInputViewShown=true")
            yield("Window #0 Window{111 u0 StatusBar}:")
            yield("  isVisible=true mHasSurface=true")
            yield("  Frames: frame=[0,0][1440,120]")
            yield("Window #1 Window{222 u0 InputMethod}:")
            yield("  isVisible=true mHasSurface=true")
            yield("  Frames: frame=[0,2000][1440,3120]")
            yield("Window #2 Window{333 u0 NavigationBar}:")
            yield("  isVisible=true mHasSurface=true")
        }

        val list = largeLines.toList()
        val filteredImm = ImeDumpParser.extractInputMethodLines(list.asSequence())
        assertTrue(ImeDumpParser.parseInputMethodDump(filteredImm))

        val filteredWin = ImeDumpParser.extractImeWindowBlock(list.asSequence())
        assertFalse(filteredWin.contains("StatusBar"))
        assertFalse(filteredWin.contains("NavigationBar"))
        val parsed = ImeDumpParser.parseWindowDumpForImeBounds(filteredWin)
        assertTrue(parsed.visible)
        assertEquals(1120, parsed.height)
    }
}
