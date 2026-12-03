package com.metrolist.android.playback.offlinefirst

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.asOfflineFallbackQueueItem
import com.metrolist.shared.playback.isOfflineFallbackQueueSource

internal class OfflineFirstConsumerGate(
    private val readiness: CacheReadinessChecker,
    private val fallbackPool: FallbackPoolProvider,
    private val allowFallback: () -> Boolean,
    private val onInsertFallback: (index: Int, song: SongItem) -> Unit,
    private val onRemoveIndices: (Set<Int>) -> Unit,
) {
    private var lastHandledIndex: Int = -1

    fun onQueueAdvanced(
        songs: List<SongItem>,
        currentIndex: Int,
        playedSongIds: Set<String>,
    ) {
        if (!allowFallback() || songs.isEmpty() || currentIndex < 0) return
        if (currentIndex == lastHandledIndex) return
        lastHandledIndex = currentIndex

        val staleFallback =
            songs.mapIndexedNotNull { index, song ->
                index.takeIf { index < currentIndex && song.queueSourceTitle.isOfflineFallbackQueueSource() }
            }
        if (staleFallback.isNotEmpty()) onRemoveIndices(staleFallback.toSet())

        val nextIndex = currentIndex + 1
        val next = songs.getOrNull(nextIndex) ?: return
        if (next.queueSourceTitle.isOfflineFallbackQueueSource()) return
        if (readiness.isFullyLocal(next.id)) return

        val fallback =
            fallbackPool.select(
                queue = songs,
                unplayedInPlaylist = { id -> id !in playedSongIds },
            ) ?: return
        fallbackPool.recordPlayed(fallback.id)
        onInsertFallback(nextIndex, fallback.asOfflineFallbackQueueItem())
    }
}