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
}
