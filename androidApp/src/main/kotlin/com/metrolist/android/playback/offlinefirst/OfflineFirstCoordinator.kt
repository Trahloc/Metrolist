package com.metrolist.android.playback.offlinefirst

import androidx.compose.runtime.snapshotFlow
import com.metrolist.android.BuildConfig
import com.metrolist.android.playback.AndroidPlaybackPlayer
import com.metrolist.android.playback.AndroidQueueCoordinator
import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal class OfflineFirstCoordinator(
    private val scope: CoroutineScope,
    private val player: AndroidPlaybackPlayer,
    private val queueCoordinator: AndroidQueueCoordinator,
    private val audioCacheManager: AudioCacheManager,
    private val database: MusicDatabase,
    private val resolveResource: suspend (SongItem) -> PlaybackResource?,
) {
    private val index = LocalPlaybackIndex(database)
    private val readiness = CacheReadinessChecker(index)
    private val fallbackPool = FallbackPoolProvider(readiness)
    private val playedInSession = mutableSetOf<String>()

    private val _queueCacheProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val queueCacheProgress: StateFlow<Map<String, Float>> = _queueCacheProgress.asStateFlow()

    private lateinit var consumerGate: OfflineFirstConsumerGate
    private lateinit var lookahead: LookaheadCacheProducer

    fun start() {
        if (BuildConfig.OFFLINE_FIRST_VARIANT) {
            Settings.shared.offlineFirstEnabled = true
        }
        index.start(scope)

        consumerGate =
            OfflineFirstConsumerGate(
                readiness = readiness,
                fallbackPool = fallbackPool,
                allowFallback = ::fallbackAllowed,
                onInsertFallback = { index, song -> player.insertQueueItems(index, listOf(song)) },
                onRemoveIndices = { indices -> player.removeQueueItems(indices) },
            )

        lookahead =
            LookaheadCacheProducer(
                scope = scope,
                readiness = readiness,
                audioCacheManager = audioCacheManager,
                resolveResource = resolveResource,
                queueSnapshot = {
                    player.currentMediaItemIndex.value to player.songQueue.value
                },
                enabled = ::featureEnabled,
            )
        lookahead.start()

        scope.launch {
            combine(
                player.currentMediaItemIndex,
                player.songQueue,
                snapshotFlow { Settings.shared.offlineFirstEnabled },
                snapshotFlow { Settings.shared.allowFallbackInOrderedMode },
            ) { index, songs, enabled, _ -> Triple(index, songs, enabled) }
                .distinctUntilChanged()
                .collect { (index, songs, enabled) ->
                    if (!enabled) return@collect
                    val current = songs.getOrNull(index)
                    if (current != null) playedInSession += current.id
                    consumerGate.onQueueAdvanced(songs, index, playedInSession)
                }
        }

        scope.launch {
            combine(
                player.songQueue,
                index.localSongIds,
                lookahead.activeDownload,
            ) { songs, localIds, active ->
                buildProgressMap(songs.map { it.id }, localIds, active)
            }.collect { _queueCacheProgress.value = it }
        }

        var previousShuffle = player.isShuffleEnabled
        scope.launch {
            player.shuffleEnabled.collect { enabled ->
                if (!featureEnabled() || !enabled || previousShuffle == enabled) {
                    previousShuffle = enabled
                    return@collect
                }
                previousShuffle = enabled
                applyLocalFirstShuffle()
            }
        }
    }

    fun stop() {
        lookahead.stop()
    }

    fun isFullyLocal(mediaId: String): Boolean = readiness.isFullyLocal(mediaId)

    private fun featureEnabled(): Boolean = Settings.shared.offlineFirstEnabled

    private fun fallbackAllowed(): Boolean {
        if (!featureEnabled()) return false
        if (queueCoordinator.isFiniteQueue && !player.isShuffleEnabled && !Settings.shared.allowFallbackInOrderedMode) {
            return false
        }
        return true
    }

    private fun applyLocalFirstShuffle() {
        val songs = player.songQueue.value
        val index = player.currentMediaItemIndex.value
        val reordered = OfflineFirstShuffle.weightedUpcoming(songs, index, readiness::isFullyLocal) ?: return
        if (reordered == songs) return
        // Rebuild queue via replace: remove upcoming and insert reordered tail (thin hook; full reorder API not exposed).
        val tailStart = index + 1
        val toRemove = (tailStart until songs.size).toSet()
        if (toRemove.isNotEmpty()) player.removeQueueItems(toRemove)
        val tail = reordered.drop(tailStart)
        if (tail.isNotEmpty()) player.insertQueueItems(tailStart, tail)
    }

    private fun buildProgressMap(
        queueIds: List<String>,
        localIds: Set<String>,
        active: ActiveDownload?,
    ): Map<String, Float> {
        val map = mutableMapOf<String, Float>()
        for (id in queueIds) {
            when {
                id in localIds -> map[id] = 1f
                active?.mediaId == id -> map[id] = active.progress
                else -> map[id] = 0f
            }
        }
        return map
    }
}