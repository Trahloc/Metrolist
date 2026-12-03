package com.metrolist.android.playback.offlinefirst

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * In-memory index of song ids that can play without network I/O.
 * Updated from Room cached_audio; path checks run on [Dispatchers.IO] only.
 */
internal class LocalPlaybackIndex(
    private val database: MusicDatabase,
) {
    private val _localSongIds = MutableStateFlow<Set<String>>(emptySet())
    val localSongIds: StateFlow<Set<String>> = _localSongIds.asStateFlow()

    private val _downloadedSongIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedSongIds: StateFlow<Set<String>> = _downloadedSongIds.asStateFlow()

    fun isFullyLocal(mediaId: String): Boolean = mediaId in _localSongIds.value

    fun isDownloadedLocal(mediaId: String): Boolean = mediaId in _downloadedSongIds.value

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            database.dao().cachedAudio().distinctUntilChanged().collect { entries ->
                val (downloaded, playable) = withContext(Dispatchers.IO) { partitionPlayable(entries) }
                _downloadedSongIds.value = downloaded
                _localSongIds.value = playable
            }
        }
    }

    private fun partitionPlayable(
        entries: List<com.metrolist.shared.db.entities.CachedAudioEntity>,
    ): Pair<Set<String>, Set<String>> {
        val downloaded = mutableSetOf<String>()
        val playable = mutableSetOf<String>()
        for (entry in entries) {
            if (!pathAvailable(entry.filePath)) continue
            playable += entry.songId
            if (entry.kind == KIND_DOWNLOAD) downloaded += entry.songId
        }
        return downloaded to playable
    }

    private fun pathAvailable(path: String): Boolean {
        if (path.isBlank()) return false
        return path.startsWith("content:") || File(path).isFile
    }
}