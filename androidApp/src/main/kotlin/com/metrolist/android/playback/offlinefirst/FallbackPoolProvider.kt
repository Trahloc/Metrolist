package com.metrolist.android.playback.offlinefirst

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.SongLikeState

internal class FallbackPoolProvider(
    private val readiness: CacheReadinessChecker,
) {
    private val recentIds = ArrayDeque<String>(RECENT_CAPACITY)

    fun select(
        queue: List<SongItem>,
        unplayedInPlaylist: (String) -> Boolean,
    ): SongItem? {
        val queueSongIds = queue.map { it.id }
        val poolTier1 =
            queueSongIds
                .filter { id -> readiness.isFullyLocal(id) && unplayedInPlaylist(id) && id !in recentIds }
        poolTier1.firstOrNull()?.let { id -> queue.firstOrNull { it.id == id } }?.let { return it }
        return SongLikeState.likedSongs.value.firstOrNull {
            readiness.isFullyLocal(it.id) && it.id !in recentIds && it.id !in queueSongIds
        }
    }

    fun recordPlayed(songId: String) {
        recentIds.remove(songId)
        recentIds.addLast(songId)
        while (recentIds.size > RECENT_CAPACITY) recentIds.removeFirst()
    }

    companion object {
        private const val RECENT_CAPACITY = 20
    }
}