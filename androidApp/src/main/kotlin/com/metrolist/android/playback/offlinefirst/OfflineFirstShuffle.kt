package com.metrolist.android.playback.offlinefirst

import com.metrolist.shared.model.SongItem

internal object OfflineFirstShuffle {
    private const val LOCAL_RUNWAY = 3

    /**
     * Reorders upcoming songs so verified-local tracks lead (capped runway), then shuffled locals, then remote.
     */
    fun weightedUpcoming(
        songs: List<SongItem>,
        currentIndex: Int,
        isLocal: (String) -> Boolean,
        shuffleRemoteAndLocalTail: Boolean = true,
    ): List<SongItem>? {
        if (currentIndex < 0 || currentIndex >= songs.lastIndex) return null
        val prefix = songs.take(currentIndex + 1)
        val upcoming = songs.drop(currentIndex + 1)
        if (upcoming.isEmpty()) return null
        val (local, remote) = upcoming.partition { isLocal(it.id) }
        val runway = local.take(LOCAL_RUNWAY)
        val restLocal = local.drop(LOCAL_RUNWAY).let { if (shuffleRemoteAndLocalTail) it.shuffled() else it }
        val tailRemote = if (shuffleRemoteAndLocalTail) remote.shuffled() else remote
        return prefix + runway + restLocal + tailRemote
    }
}