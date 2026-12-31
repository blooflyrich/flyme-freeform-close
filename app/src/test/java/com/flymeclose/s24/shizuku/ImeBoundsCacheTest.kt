package com.flymeclose.s24.shizuku

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeBoundsCacheTest {

    @Test
    fun invalidatesCachedImeBoundsWhenEmptyUnsetExpiredOrSkewed() {
        val t0 = 10_000_000_000L
        val ttlMs = ImeProbe.BOUNDS_CACHE_TTL_MS

        assertTrue(
            ImeProbe.isBoundsCacheValid(
                hasCachedBounds = true,
                nowNs = t0 + 500_000_000L,
                updatedAtNs = t0,
                ttlMs = ttlMs
            )
        )
        assertFalse(
            ImeProbe.isBoundsCacheValid(
                hasCachedBounds = true,
                nowNs = t0 + ttlMs * 1_000_000L,
                updatedAtNs = t0,
                ttlMs = ttlMs
            )
        )
        assertFalse(
            ImeProbe.isBoundsCacheValid(
                hasCachedBounds = false,
                nowNs = t0 + 100_000_000L,
                updatedAtNs = t0,
                ttlMs = ttlMs
            )
        )
        assertFalse(
            ImeProbe.isBoundsCacheValid(
                hasCachedBounds = true,
                nowNs = t0,
                updatedAtNs = 0L,
                ttlMs = ttlMs
            )
        )
        assertFalse(
            ImeProbe.isBoundsCacheValid(
                hasCachedBounds = true,
                nowNs = t0 - 1L,
                updatedAtNs = t0,
                ttlMs = ttlMs
            )
        )
    }

    @Test
    fun validatesTouchableBoundsCacheByInsetsRectAndTtl() {
        val t0 = 20_000_000_000L
        val insets = PixelRect(0, 2029, 1440, 3120)
        val changedInsets = PixelRect(0, 1980, 1440, 3120)

        assertTrue(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = insets,
                currentInsets = insets,
                nowNs = t0 + 4_500_000_000L,
                updatedAtNs = t0,
                ttlMs = ImeProbe.TOUCHABLE_CACHE_TTL_MS
            )
        )
        assertFalse(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = insets,
                currentInsets = changedInsets,
                nowNs = t0 + 100_000_000L,
                updatedAtNs = t0,
                ttlMs = ImeProbe.TOUCHABLE_CACHE_TTL_MS
            )
        )
        assertFalse(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = insets,
                currentInsets = insets,
                nowNs = t0 + ImeProbe.TOUCHABLE_CACHE_TTL_MS * 1_000_000L,
                updatedAtNs = t0,
                ttlMs = ImeProbe.TOUCHABLE_CACHE_TTL_MS
            )
        )
        assertTrue(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = insets,
                currentInsets = insets,
                nowNs = t0 + 150_000_000L,
                updatedAtNs = t0,
                ttlMs = ImeProbe.TOUCHABLE_RETRY_TTL_MS
            )
        )
        assertFalse(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = insets,
                currentInsets = insets,
                nowNs = t0 + ImeProbe.TOUCHABLE_RETRY_TTL_MS * 1_000_000L,
                updatedAtNs = t0,
                ttlMs = ImeProbe.TOUCHABLE_RETRY_TTL_MS
            )
        )
        assertFalse(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = PixelRect(),
                currentInsets = insets,
                nowNs = t0 + 100_000_000L,
                updatedAtNs = t0,
                ttlMs = ImeProbe.TOUCHABLE_CACHE_TTL_MS
            )
        )
        assertFalse(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = insets,
                currentInsets = insets,
                nowNs = t0,
                updatedAtNs = 0L,
                ttlMs = ImeProbe.TOUCHABLE_CACHE_TTL_MS
            )
        )
        assertFalse(
            ImeProbe.isTouchableBoundsCacheValid(
                cachedForInsets = insets,
                currentInsets = insets,
                nowNs = t0 - 1L,
                updatedAtNs = t0,
                ttlMs = ImeProbe.TOUCHABLE_CACHE_TTL_MS
            )
        )
    }
}
