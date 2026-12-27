package com.bacosta.d.box

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubMirrorTest {
    private val raw = "https://github.com/bacosta-d/box/releases/download/v1.9.30-release/box-1.9.30-release.apk"

    @Test
    fun mirrorsSelectedByUser() {
        assertTrue(GitHub.MIRRORS.size >= 4)
        assertEquals("", GitHub.MIRRORS.first().id)
        for (mirror in GitHub.MIRRORS.drop(1)) {
            assertEquals("${mirror.id.trimEnd('/')}/$raw", GitHub.mirrored(raw, mirror.id))
            assertEquals(raw, GitHub.unmirrored(GitHub.mirrored(raw, mirror.id)))
        }
    }

    @Test
    fun directReturnsOriginalUrl() {
        assertEquals(raw, GitHub.mirrored(raw, GitHub.DIRECT))
        assertEquals(raw, GitHub.mirrored(raw, ""))
    }

    @Test
    fun switchingMirrorDoesNotStackPrefixes() {
        val a = GitHub.MIRRORS[1].id
        val b = GitHub.MIRRORS[2].id
        val mirroredA = GitHub.mirrored(raw, a)
        val mirroredB = GitHub.mirrored(mirroredA, b)
        assertEquals("${b.trimEnd('/')}/$raw", mirroredB)
        assertEquals(raw, GitHub.mirrored(mirroredB, GitHub.DIRECT))
    }

    @Test
    fun keepsNonReleaseUrls() {
        val repo = "https://github.com/bacosta-d/box"
        assertEquals(repo, GitHub.mirrored(repo, GitHub.MIRRORS[1].id))
        assertEquals(repo, GitHub.unmirrored(repo))
    }
}
