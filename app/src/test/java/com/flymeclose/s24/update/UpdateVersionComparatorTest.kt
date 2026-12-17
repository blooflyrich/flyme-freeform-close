package com.flymeclose.s24.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionComparatorTest {

    @Test
    fun `newer patch minor major versions are recognized`() {
        assertTrue(UpdateVersionComparator.isRemoteNewer("v1.5.3", "1.5.2"))
        assertTrue(UpdateVersionComparator.isRemoteNewer("1.6.0", "1.5.9"))
        assertTrue(UpdateVersionComparator.isRemoteNewer("v2.0.0", "1.9.9"))
        assertTrue(UpdateVersionComparator.isRemoteNewer("1.10.0", "1.9.0"))
    }

    @Test
    fun `equal or older versions do not trigger updates`() {
        assertFalse(UpdateVersionComparator.isRemoteNewer("v1.6.0", "1.6.0"))
        assertFalse(UpdateVersionComparator.isRemoteNewer("1.5.2", "1.6.0"))
        assertFalse(UpdateVersionComparator.isRemoteNewer("v1.5.10", "1.6.0"))
        assertEquals(0, UpdateVersionComparator.compareVersions("v1.6", "1.6.0"))
    }

    @Test
    fun `stable release outranks prerelease with same numeric core`() {
        assertTrue(UpdateVersionComparator.isRemoteNewer("1.6.0", "1.6.0-rc1"))
        assertFalse(UpdateVersionComparator.isRemoteNewer("1.6.0-rc1", "1.6.0"))
        assertTrue(UpdateVersionComparator.isRemoteNewer("1.6.1-beta1", "1.6.0"))
    }
}
