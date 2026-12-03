package com.metrolist.android.playback.offlinefirst

import com.metrolist.shared.youtube.playback.PlaybackResource

/** Mirrors [com.metrolist.shared.playback.ffmpeg.DirectPlaybackCache] cache identity for tests and producers. */
internal object DirectPlaybackCacheKey {
    fun materialize(resource: PlaybackResource): List<Any?> =
        listOf(
            resource.videoId,
            resource.itag,
            resource.mimeType?.substringBefore(';')?.trim()?.lowercase(),
            resource.codecs,
            resource.contentLengthBytes,
        )
}