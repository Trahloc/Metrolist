package com.metrolist.android.playback.offlinefirst

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.QUEUE_SOURCE_OFFLINE_FALLBACK
import com.metrolist.shared.playback.asOfflineFallbackQueueItem
import com.metrolist.shared.youtube.playback.PlaybackResource
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineFirstLogicTest {
    private fun song(id: String) =
        SongItem(id = id, title = id, thumbnail = null, artists = emptyList(), album = null)

    private fun readiness(local: Set<String>) = CacheReadinessChecker { it in local }

    @Test
    fun consumerGateSplicesFallbackBeforeUncachedNext() {
        val inserted = mutableListOf<Pair<Int, SongItem>>()
        val gate =
            OfflineFirstConsumerGate(
                readiness = readiness(setOf("a", "fallback")),
                fallbackPool = FallbackPoolProvider(readiness(setOf("a", "b", "fallback"))),
                allowFallback = { true },
                onInsertFallback = { index, item -> inserted += index to item },
                onRemoveIndices = {},
            )
        val songs = listOf(song("a"), song("remote"), song("fallback"))
        gate.onQueueAdvanced(songs, currentIndex = 0, playedSongIds = setOf("a"))
        assertEquals(1, inserted.size)
        assertEquals(1, inserted[0].first)
        assertEquals(QUEUE_SOURCE_OFFLINE_FALLBACK, inserted[0].second.queueSourceTitle)
        assertEquals("fallback", inserted[0].second.id)
    }

    @Test
    fun weightedShufflePutsLocalsAhead() {
        val songs = listOf(song("a"), song("r1"), song("l1"), song("r2"), song("l2"))
        val result = OfflineFirstShuffle.weightedUpcoming(songs, 0, { it.startsWith("l") }, shuffleRemoteAndLocalTail = false)
        requireNotNull(result)
        assertEquals(listOf("a", "l1", "l2", "r1", "r2"), result.map { it.id })
    }

    @Test
    fun directPlaybackCacheKeyIgnoresUrlAndHeaders() {
        val resource =
            PlaybackResource(
                videoId = "vid",
                url = "https://example.test/audio",
                headers = emptyMap(),
                loudnessDb = null,
                expiresAt = null,
                contentLengthBytes = 4096L,
                clientName = "test",
                profileId = "test",
                itag = 251,
                mimeType = "audio/webm",
                codecs = "opus",
            )
        val second =
            resource.copy(
                url = "https://other.test/audio",
                headers = mapOf("X-Test" to "1"),
            )
        assertEquals(
            DirectPlaybackCacheKey.materialize(resource),
            DirectPlaybackCacheKey.materialize(second),
        )
    }

    @Test
    fun fallbackTagApplied() {
        assertEquals(QUEUE_SOURCE_OFFLINE_FALLBACK, song("x").asOfflineFallbackQueueItem().queueSourceTitle)
    }
}