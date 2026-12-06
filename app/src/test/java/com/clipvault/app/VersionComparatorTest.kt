package com.clipvault.app

import com.clipvault.app.domain.VersionComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun comparesSemanticVersionsAcrossTagsAndSuffixes() {
        assertTrue(VersionComparator.isNewer("v1.2.0", "1.1.0"))
        assertTrue(VersionComparator.isNewer("v1.10.0", "1.2.0"))
        assertTrue(VersionComparator.isNewer("2.0", "1.9.9"))
        assertTrue(VersionComparator.isNewer("v1.2.1", "1.2.0-debug"))

        assertFalse(VersionComparator.isNewer("v1.2.0", "1.2.0"))
        assertFalse(VersionComparator.isNewer("v1.1.9", "1.2.0"))
        assertFalse(VersionComparator.isNewer("1.2", "1.2.0"))
        assertFalse(VersionComparator.isNewer("", "1.2.0"))
        assertFalse(VersionComparator.isNewer("invalid", "1.2.0"))
    }

    @Test
    fun normalizesDisplayTag() {
        assertEquals("v1.2.0", VersionComparator.normalizeDisplay("1.2.0"))
        assertEquals("v1.2.0", VersionComparator.normalizeDisplay("v1.2.0"))
        assertEquals("v2.0.1", VersionComparator.normalizeDisplay("V2.0.1"))
    }
}
