package com.bacosta.d.box

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateVerifierTest {
    @Test
    fun parsesGithubDigest() {
        val digest = "ab".repeat(32)
        assertEquals(digest, UpdateVerifier.parseDigest("sha256:${digest.uppercase()}"))
        assertEquals(digest, UpdateVerifier.parseDigest(digest))
        assertNull(UpdateVerifier.parseDigest("md5:${digest.take(32)}"))
        assertNull(UpdateVerifier.parseDigest("sha256:not-a-digest"))
    }

    @Test
    fun verifiesFileDigest() {
        val file = File.createTempFile("box-update-", ".bin")
        try {
            file.writeText("box")
            val digest = UpdateVerifier.sha256(file)!!
            assertTrue(UpdateVerifier.matchesDigest(file, "sha256:$digest"))
            assertFalse(UpdateVerifier.matchesDigest(file, "sha256:${"0".repeat(64)}"))
        } finally {
            file.delete()
        }
    }
}
