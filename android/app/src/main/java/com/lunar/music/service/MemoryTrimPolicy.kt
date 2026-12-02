package com.lunar.music.service

import android.content.ComponentCallbacks2

/**
 * Pure mapping from an `onTrimMemory` level to the Lunar caches that may be dropped at it.
 *
 * Kept free of Context/state on purpose: the coordinator owns the actual caches, this only
 * says which of them the current pressure level justifies clearing. Transient network caches
 * (resolved stream URLs, lyrics) are always safe to drop at any level — everything in them is
 * one round-trip away from being rebuilt.
 */
object MemoryTrimPolicy {

    data class Actions(
        val dropSearchResults: Boolean,
        val dropFeedCache: Boolean,
        val dropLocalLibrary: Boolean,
    )

    fun forLevel(level: Int): Actions = Actions(
        // Running low: stale search hits are the cheapest thing to lose.
        dropSearchResults = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
        // Moderate: home feed shelves go, the mood currently on screen stays.
        dropFeedCache = level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE,
        // Complete / low memory: give up the scanned library too; it is a media-store re-scan.
        dropLocalLibrary = level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
    )
}
