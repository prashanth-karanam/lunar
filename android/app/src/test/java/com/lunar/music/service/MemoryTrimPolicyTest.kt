package com.lunar.music.service

import android.content.ComponentCallbacks2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTrimPolicyTest {

    @Test
    fun nothingIsDroppedBelowRunningLow() {
        val actions = MemoryTrimPolicy.forLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE - 1)
        assertFalse(actions.dropSearchResults)
        assertFalse(actions.dropFeedCache)
        assertFalse(actions.dropLocalLibrary)
    }

    @Test
    fun runningLowDropsOnlySearchResults() {
        val actions = MemoryTrimPolicy.forLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertTrue(actions.dropSearchResults)
        assertFalse(actions.dropFeedCache)
        assertFalse(actions.dropLocalLibrary)
    }

    @Test
    fun runningCriticalAndUiHiddenStayBelowModerate() {
        for (level in listOf(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
        )) {
            val actions = MemoryTrimPolicy.forLevel(level)
            assertTrue("search at level $level", actions.dropSearchResults)
            assertFalse("feed at level $level", actions.dropFeedCache)
            assertFalse("library at level $level", actions.dropLocalLibrary)
        }
    }

    @Test
    fun moderateDropsFeedCacheButKeepsLibrary() {
        val actions = MemoryTrimPolicy.forLevel(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        assertTrue(actions.dropSearchResults)
        assertTrue(actions.dropFeedCache)
        assertFalse(actions.dropLocalLibrary)
    }

    @Test
    fun completeDropsEverythingIncludingLibrary() {
        val actions = MemoryTrimPolicy.forLevel(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        assertTrue(actions.dropSearchResults)
        assertTrue(actions.dropFeedCache)
        assertTrue(actions.dropLocalLibrary)
    }

    @Test
    fun highLevelsNeverRevokeLowerTierDrops() {
        val actions = MemoryTrimPolicy.forLevel(Int.MAX_VALUE)
        assertTrue(actions.dropSearchResults)
        assertTrue(actions.dropFeedCache)
        assertTrue(actions.dropLocalLibrary)
    }
}
