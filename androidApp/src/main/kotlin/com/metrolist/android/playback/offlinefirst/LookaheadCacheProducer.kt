package com.metrolist.android.playback.offlinefirst

import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.android.playback.cacheableAudioResource
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.ffmpeg.DirectPlaybackCache
import com.metrolist.shared.playback.isOfflineFallbackQueueSource
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class LookaheadCacheProducer(
    private val scope: CoroutineScope,
    private val readiness: CacheReadinessChecker,
    private val audioCacheManager: AudioCacheManager,
    private val resolveResource: suspend (SongItem) -> PlaybackResource?,
    private val queueSnapshot: () -> Pair<Int, List<SongItem>>,
    private val enabled: () -> Boolean,
    private val watermarkItems: Int = DEFAULT_WATERMARK,
    private val tickDelayMs: Long = 60_000L,
) {
    private val workerMutex = Mutex()
    private var workerJob: Job? = null
    private var lastDownloadStartMs = 0L
    private var backoffMs = 30_000L
    private val _activeDownload = MutableStateFlow<ActiveDownload?>(null)
    val activeDownload: StateFlow<ActiveDownload?> = _activeDownload.asStateFlow()

    private var lastProgressEmitMs = 0L
    private var lastProgressValue = -1f

    fun start() {
        workerJob =
            scope.launch {
                while (true) {
                    delay(tickDelayMs)
                    if (!enabled()) continue
                    runCycle()
                }
            }
        scope.launch {
            // Re-run soon after queue index changes.
            var lastKey = -1 to ""
            while (true) {
                delay(500)
                val (index, songs) = queueSnapshot()
                val key = index to songs.joinToString { it.id }
                if (key != lastKey) {
                    lastKey = key
                    if (enabled()) runCycle()
                }
            }
        }
    }

    fun stop() {
        workerJob?.cancel()
        workerJob = null
        _activeDownload.value = null
    }

    private suspend fun runCycle() {
        if (!workerMutex.tryLock()) return
        try {
            val (currentIndex, songs) = queueSnapshot()
            if (currentIndex < 0 || songs.isEmpty()) return
            val candidates =
                songs
                    .drop(currentIndex + 1)
                    .filterNot { it.queueSourceTitle.isOfflineFallbackQueueSource() }
                    .take(watermarkItems)
            if (candidates.isEmpty()) return
            if (candidates.all { readiness.isFullyLocal(it.id) }) return
            val target = candidates.firstOrNull { !readiness.isFullyLocal(it.id) } ?: return
            val now = System.currentTimeMillis()
            if (now - lastDownloadStartMs < MIN_DOWNLOAD_INTERVAL_MS) return
            lastDownloadStartMs = now
            prefetch(target)
        } finally {
            workerMutex.unlock()
        }
    }

    private suspend fun prefetch(song: SongItem) {
        try {
            val resource = resolveResource(song) ?: return onPrefetchFailure()
            val cacheable = cacheableAudioResource(resource) ?: return onPrefetchFailure()
            val coverage = DirectPlaybackCache.coverage(cacheable)
            _activeDownload.value = ActiveDownload(song.id, 0f)
            audioCacheManager.prefetchPlayback(cacheable)
            if (coverage != null) {
                coverage.distinctUntilChanged().collectLatest { fraction ->
                    emitProgress(song.id, fraction)
                    if (fraction >= 1f) {
                        _activeDownload.value = null
                        backoffMs = 30_000L
                    }
                }
            } else {
                _activeDownload.value = null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            onPrefetchFailure()
        }
    }

    private fun emitProgress(mediaId: String, fraction: Float) {
        val now = System.currentTimeMillis()
        val clamped = fraction.coerceIn(0f, 1f)
        if (abs(clamped - lastProgressValue) < 0.02f && now - lastProgressEmitMs < 150L) return
        lastProgressValue = clamped
        lastProgressEmitMs = now
        _activeDownload.value = ActiveDownload(mediaId, clamped)
    }

    private suspend fun onPrefetchFailure() {
        _activeDownload.value = null
        delay(backoffMs.milliseconds)
        backoffMs = (backoffMs * 2).coerceAtMost(120_000L)
    }

    companion object {
        private const val DEFAULT_WATERMARK = 3
        private const val MIN_DOWNLOAD_INTERVAL_MS = 60_000L
    }
}