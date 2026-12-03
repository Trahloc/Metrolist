package com.metrolist.android.backup

import android.content.Context
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.withDatabaseTransaction
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * After a backup restore into a different application id, [cached_audio] rows may still
 * reference the source app's private storage. Rewrite known internal layouts to this process.
 */
internal object CrossAppCachedAudioRemapper {
    private val internalAudioPath =
        Regex("""/data/(?:user/\d+|data)/[^/]+/files/(downloads|audio_cache)/(.+)""")

    internal fun remappedInternalPath(
        filesDir: File,
        filePath: String,
    ): String? {
        val match = internalAudioPath.matchEntire(filePath) ?: return null
        val (subdir, tail) = match.destructured
        return File(filesDir, "$subdir/$tail").absolutePath
    }

    suspend fun remapAfterRestore(
        context: Context,
        database: MusicDatabase,
    ) {
        database.withDatabaseTransaction {
            val dao = database.dao()
            for (entry in dao.cachedAudio().first()) {
                val path = entry.filePath
                if (path.startsWith("content:")) continue
                val updated = remappedInternalPath(context.filesDir, path) ?: continue
                if (updated != path) {
                    dao.upsert(entry.copy(filePath = updated))
                }
            }
        }
    }
}