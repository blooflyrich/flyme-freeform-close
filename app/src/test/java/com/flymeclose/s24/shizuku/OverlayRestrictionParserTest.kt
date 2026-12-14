package com.flymeclose.s24.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayRestrictionParserTest {

    @Test
    fun detectsOwnForceHiddenMasksAndVisibleHidingPackageWhileDrainingFullStream() {
        val rawLines = listOf(
            "  Window #10 Window{1111 u0 FlymeCloseMask_TOP}:",
            "    mDisplayId=0 mOwnerUid=10455 package=com.flymeclose.s24 appop=SYSTEM_ALERT_WINDOW",
            "    mPolicyVisibility=false mAppOpVisibility=true mIsForceHiddenNonSystemOverlayWindow=true",
            "    isOnScreen=false",
            "    isVisible=false",
            "  Window #24 Window{2222 u0 com.android.systemui}:",
            "    mDisplayId=0 package=com.android.systemui",
            "    pfl=80000",
            "    isVisible=true",
            "  Window #32 Window{8b7dd6b u0 com.android.settings/com.android.settings.Settings}:",
            "    mDisplayId=0 taskId=32884 package=com.android.settings appop=NONE",
            "    mAttrs={(0,0)(fillxfill) pfl=10088840}",
            "    isOnScreen=true",
            "    isVisible=true",
            "  Window #45 Window{9999 u0 com.example.dexapp/com.example.Main}:",
            "    mDisplayId=2 package=com.example.dexapp",
            "    pfl=80000",
            "    isVisible=true"
        )
        var consumedCount = 0
        val tracked = rawLines.asSequence().map { line ->
            consumedCount++
            line
        }

        val state = OverlayRestrictionParser.parseWindowDump(tracked)
        assertEquals(rawLines.size, consumedCount)
        assertTrue(state.restricted)
        assertEquals("com.android.settings", state.hidingPackage)
    }

    @Test
    fun ignoresHiddenBackgroundWindowsWithHideFlagAndExternalDisplays() {
        val dump = """
            Window #10 Window{1111 u0 FlymeCloseMask_TOP}:
              mDisplayId=0 package=com.flymeclose.s24
              mPolicyVisibility=true mIsForceHiddenNonSystemOverlayWindow=false
              isVisible=true
            Window #40 Window{8b7dd6b u0 com.android.settings/com.android.settings.Settings}:
              mDisplayId=0 package=com.android.settings
              pfl=10088840
              isOnScreen=false
              isVisible=false
            Window #41 Window{5555 u0 com.example.external}:
              mDisplayId=2 package=com.example.external
              pfl=10088840
              isVisible=true
        """.trimIndent()

        val state = OverlayRestrictionParser.parseWindowDump(dump.lineSequence())
        assertFalse(state.restricted)
        assertEquals("", state.hidingPackage)
    }

    @Test
    fun returnsRestrictedEvenIfOwnMaskIsHiddenWithoutExplicitHidingPackage() {
        val dump = """
            Window #11 Window{1111 u0 FlymeCloseMask_LEFT}:
              mDisplayId=0 package=com.flymeclose.s24
              mIsForceHiddenNonSystemOverlayWindow=true
              isVisible=false
        """.trimIndent()

        val state = OverlayRestrictionParser.parseWindowDump(dump.lineSequence())
        assertTrue(state.restricted)
        assertEquals("", state.hidingPackage)
    }
}
