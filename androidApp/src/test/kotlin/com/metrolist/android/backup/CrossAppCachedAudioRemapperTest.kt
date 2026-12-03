package com.metrolist.android.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class CrossAppCachedAudioRemapperTest {
    @Test
    fun remapsForeignPackageInternalDownloadPath() {
        val filesDir = File("/data/user/0/com.metrolist.music.offline/files")
        val foreign = "/data/user/0/com.metrolist.music/files/downloads/track.opus"
        assertEquals(
            File(filesDir, "downloads/track.opus").absolutePath,
            CrossAppCachedAudioRemapper.remappedInternalPath(filesDir, foreign),
        )
    }

    @Test
    fun leavesContentUriUnchanged() {
        assertNull(
            CrossAppCachedAudioRemapper.remappedInternalPath(
                File("/tmp"),
                "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Ftrack.opus",
            ),
        )
    }
}