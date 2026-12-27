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

    @Test
    fun resolvesHandleBarActionCodesAndPrefValuesWithCustomDefaults() {
        for (action in HandleBarAction.entries) {
            assertEquals(action, HandleBarAction.fromCode(action.code))
            assertEquals(action, HandleBarAction.fromPrefValue(action.prefValue))
        }
        assertEquals(HandleBarAction.NONE, HandleBarAction.fromCode(-99))
        assertEquals(
            HandleBarAction.EXPAND_FULLSCREEN,
            HandleBarAction.fromCode(-99, default = HandleBarAction.EXPAND_FULLSCREEN)
        )
        assertEquals(HandleBarAction.NONE, HandleBarAction.fromPrefValue(null))
        assertEquals(
            HandleBarAction.MINIMIZE_BUBBLE,
            HandleBarAction.fromPrefValue("unknown", default = HandleBarAction.MINIMIZE_BUBBLE)
        )
    }
}
