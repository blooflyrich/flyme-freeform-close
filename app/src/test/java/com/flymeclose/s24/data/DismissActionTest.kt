package com.flymeclose.s24.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DismissActionTest {

    @Test
    fun resolvesCodesAndPrefValuesWithSafeDefaultFallback() {
        for (action in DismissAction.entries) {
            assertEquals(action, DismissAction.fromCode(action.code))
            assertEquals(action, DismissAction.fromPrefValue(action.prefValue))
        }
        assertEquals(DismissAction.REMOVE_TASK, DismissAction.fromCode(-1))
        assertEquals(DismissAction.REMOVE_TASK, DismissAction.fromCode(99))
        assertEquals(DismissAction.REMOVE_TASK, DismissAction.fromPrefValue(null))
        assertEquals(DismissAction.REMOVE_TASK, DismissAction.fromPrefValue("unknown"))
    }
}
