package com.metrolist.android.playback.offlinefirst

/**
 * Synchronous local-playback lookup with no disk I/O on read.
 */
internal class CacheReadinessChecker(
    private val probe: (String) -> Boolean,
) {
    constructor(index: LocalPlaybackIndex) : this(index::isFullyLocal)

    fun isFullyLocal(mediaId: String): Boolean = probe(mediaId)
}