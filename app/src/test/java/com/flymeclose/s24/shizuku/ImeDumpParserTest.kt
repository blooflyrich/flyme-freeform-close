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

    @Test
    fun appliesGivenVisibleInsetsToFullscreenImeContainerOnOneUiAndroid16() {
        val winDump = """
            Window #26 Window{28c524e u0 InputMethod}:
              mDisplayId=0 mOwnerUid=10441 package=com.cyletix.cyime
              mViewVisibility=0x0 mHaveFrame=true
              mGivenContentInsets=[0,1900][0,0] mGivenVisibleInsets=[0,1900][0,0]
              touchable region=SkRegion((0,2029,1440,3075))
              mHasSurface=true isReadyForDisplay()=true
              Frames: parent=[0,129][1440,3120] display=[0,129][1440,3120] frame=[0,129][1440,3120] last=[0,129][1440,3120]
              isOnScreen=true
              isVisible=true
        """.trimIndent()

        val parsed = ImeDumpParser.parseWindowDumpForImeBounds(winDump)
        assertTrue(parsed.visible)
        assertEquals(0, parsed.left)
        assertEquals(2029, parsed.top)
        assertEquals(1440, parsed.right)
        assertEquals(3120, parsed.bottom)
        assertEquals(1091, parsed.height)
    }

    @Test
    fun treatsIsVisibleFalseAsHiddenEvenWhenViewVisibilityIsZeroDuringHideAnim() {
        val dismissingDump = """
            Window #26 Window{28c524e u0 InputMethod}:
              mViewVisibility=0x0 mHaveFrame=true mHasSurface=true
              mGivenContentInsets=[0,1900][0,0] mGivenVisibleInsets=[0,1900][0,0]
              Frames: frame=[0,129][1440,3120]
              isOnScreen=true
              isVisible=false
        """.trimIndent()

        val parsed = ImeDumpParser.parseWindowDumpForImeBounds(dismissingDump)
        assertFalse(parsed.visible)
    }

    @Test
    fun parsesDisplayImeSourceAndRequestedVisibleTypesAcrossLifecycle() {
        val openDisplay = """
            mImeControlTarget=RemoteInsetsControlTarget{814c333 displayId=0 requestedVisibleTypes=511 animatingTypes=0}
            InsetsSource id=3 type=ime frame=[0,2029][1440,3120] visibleFrame=[0,2029][1440,3120] visible=true flags= sideHint=BOTTOM
            InsetsSource id=27 type=displayCutout frame=[0,0][1440,128] visible=true
        """.trimIndent()
        val openFiltered = ImeDumpParser.extractDisplayImeLines(openDisplay.lineSequence())
        assertFalse(openFiltered.contains("displayCutout"))
        val parsedOpen = ImeDumpParser.parseDisplayImeDump(openFiltered)
        assertTrue(parsedOpen.hasImeSource)
        assertTrue(parsedOpen.imeSourceVisible)
        assertEquals(true, parsedOpen.imeRequestedVisible)
        assertEquals(2029, parsedOpen.top)
        assertEquals(1091, parsedOpen.height)

        val dismissingDisplay = """
            mImeControlTarget=RemoteInsetsControlTarget{814c333 displayId=0 requestedVisibleTypes=503 animatingTypes=8}
            InsetsSource id=3 type=ime frame=[0,2029][1440,3120] visibleFrame=[0,2029][1440,3120] visible=false flags= sideHint=BOTTOM
        """.trimIndent()
        val parsedDismissing = ImeDumpParser.parseDisplayImeDump(dismissingDisplay)
        assertTrue(parsedDismissing.hasImeSource)
        assertFalse(parsedDismissing.imeSourceVisible)
        assertEquals(false, parsedDismissing.imeRequestedVisible)

        val idleDisplay = """
            mImeControlTarget=Window{45199fa u0 com.sec.android.app.launcher}
            InsetsSource id=3 type=ime frame=[0,0][0,0] visibleFrame=[0,2029][1440,3120] visible=false flags=INVALID
        """.trimIndent()
        val parsedIdle = ImeDumpParser.parseDisplayImeDump(idleDisplay)
        assertTrue(parsedIdle.hasImeSource)
        assertFalse(parsedIdle.imeSourceVisible)
        assertEquals(null, parsedIdle.imeRequestedVisible)
        assertEquals(0, parsedIdle.height)
    }

    @Test
    fun extractDisplayImeLinesStopsMatchingAfterDisplayZeroPairWhileDrainingEntireStream() {
        val rawLines = listOf(
            "Display: mDisplayId=0",
            "  InsetsSourceConsumer type=ime mRequestedVisible=true",
            "  mImeControlTarget=RemoteInsetsControlTarget{814c333 displayId=0 requestedVisibleTypes=511 animatingTypes=0}",
            "  InsetsSource id=3 type=ime frame=[0,2029][1440,3120] visibleFrame=[0,2029][1440,3120] visible=true flags= sideHint=BOTTOM",
            "  mImeControlTarget=Window{deadbeef u0 ShouldBeIgnoredAfterEarlyStop}",
            "  InsetsSource id=9 type=ime frame=[0,2500][1440,3120] visible=false",
            "Display: mDisplayId=2",
            "  mImeControlTarget=Window{2222 u0 SecondaryDisplay}",
            "  InsetsSource id=3 type=ime frame=[0,1000][1920,1080] visible=false"
        )
        var consumedCount = 0
        val trackedSequence = rawLines.asSequence().map { line ->
            consumedCount++
            line
        }

        val extracted = ImeDumpParser.extractDisplayImeLines(trackedSequence)
        // Must drain 100% of stream to prevent Broken Pipe on binder.dump()
        assertEquals(rawLines.size, consumedCount)
        // Must exclude non-InsetsSource line and anything after Display #0's pair
        assertFalse(extracted.contains("InsetsSourceConsumer"))
        assertFalse(extracted.contains("ShouldBeIgnoredAfterEarlyStop"))
        assertFalse(extracted.contains("SecondaryDisplay"))

        val parsed = ImeDumpParser.parseDisplayImeDump(extracted)
        assertTrue(parsed.hasImeSource)
        assertTrue(parsed.imeSourceVisible)
        assertEquals(true, parsed.imeRequestedVisible)
        assertEquals(2029, parsed.top)
        assertEquals(1091, parsed.height)
    }

    @Test
    fun parsesDecimalAndHexImeWindowVisIncludingWedgedState() {
        assertTrue(
            ImeDumpParser.parseInputMethodDump(
                """
                    mImeWindowVis=3
                    mInputShown=false
                """.trimIndent()
            )
        )
        assertTrue(
            ImeDumpParser.parseInputMethodDump(
                """
                    mImeWindowVis=0x3
                    mInputShown=false
                """.trimIndent()
            )
        )
        assertFalse(
            ImeDumpParser.parseInputMethodDump(
                """
                    mImeWindowVis=0
                    mInputShown=false
                """.trimIndent()
            )
        )
        assertFalse(
            ImeDumpParser.parseInputMethodDump(
                """
                    mImeWindowVis=1
                    mInputShown=false
                """.trimIndent()
            )
        )
        assertTrue(
            ImeDumpParser.parseInputMethodDump(
                """
                    mImeWindowVis=0
                    mInputShown=true
                """.trimIndent()
            )
        )
    }

    @Test
    fun detectsZombieImeStateOnlyWhenImmShownAndDisplayImeHiddenUnrequested() {
        assertFalse(
            ImeProbe.isZombieImeState(
                immReportsShown = false,
                displayIme = ParsedDisplayImeState(
                    hasImeSource = true,
                    imeSourceVisible = false,
                    imeRequestedVisible = false
                )
            )
        )
        assertFalse(
            ImeProbe.isZombieImeState(
                immReportsShown = true,
                displayIme = null
            )
        )
        assertFalse(
            ImeProbe.isZombieImeState(
                immReportsShown = true,
                displayIme = ParsedDisplayImeState(
                    hasImeSource = false,
                    imeSourceVisible = false,
                    imeRequestedVisible = false
                )
            )
        )
        assertFalse(
            ImeProbe.isZombieImeState(
                immReportsShown = true,
                displayIme = ParsedDisplayImeState(
                    hasImeSource = true,
                    imeSourceVisible = true,
                    imeRequestedVisible = false
                )
            )
        )
        assertFalse(
            ImeProbe.isZombieImeState(
                immReportsShown = true,
                displayIme = ParsedDisplayImeState(
                    hasImeSource = true,
                    imeSourceVisible = false,
                    imeRequestedVisible = true
                )
            )
        )
        assertTrue(
            ImeProbe.isZombieImeState(
                immReportsShown = true,
                displayIme = ParsedDisplayImeState(
                    hasImeSource = true,
                    imeSourceVisible = false,
                    imeRequestedVisible = false
                )
            )
        )
        assertTrue(
            ImeProbe.isZombieImeState(
                immReportsShown = true,
                displayIme = ParsedDisplayImeState(
                    hasImeSource = true,
                    imeSourceVisible = false,
                    imeRequestedVisible = null
                )
            )
        )
    }
}
