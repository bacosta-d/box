package com.bacosta.d.box

import org.junit.Assert.assertEquals
import org.junit.Test

class GitHubMirrorTest {
    @Test
    fun mirroredAndUnmirroredRoundTrip() {
        val raw = "https://github.com/bacosta-d/box/releases/download/v1.9.30-release/box-1.9.30-release.apk"
        val mirrored = GitHub.mirrored(raw)
        assertEquals("${GitHub.MIRROR}/$raw", mirrored)
        assertEquals(raw, GitHub.unmirrored(mirrored))
        assertEquals(mirrored, GitHub.mirrored(mirrored))
        assertEquals(raw, GitHub.unmirrored(raw))
    }

    @Test
    fun keepsNonReleaseUrls() {
        val repo = "https://github.com/bacosta-d/box"
        assertEquals(repo, GitHub.mirrored(repo))
        assertEquals(repo, GitHub.unmirrored(repo))
    }
}
