package com.bacosta.d.box.dl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class DownloadRetryTest {
    @Test
    fun backoffGrowsAndCaps() {
        assertEquals(500L, DownloadRetry.backoffMs(1))
        assertEquals(1000L, DownloadRetry.backoffMs(2))
        assertEquals(2000L, DownloadRetry.backoffMs(3))
        assertEquals(4000L, DownloadRetry.backoffMs(4))
        assertEquals(6000L, DownloadRetry.backoffMs(5))
        assertEquals(6000L, DownloadRetry.backoffMs(99))
    }

    @Test
    fun classifiesRetryableStatus() {
        assertFalse(DownloadRetry.retryableStatus(404))
        assertFalse(DownloadRetry.expiredStatus(404))
        assertTrue(DownloadRetry.retryableStatus(408))
        assertTrue(DownloadRetry.retryableStatus(429))
        assertTrue(DownloadRetry.retryableStatus(500))
        assertTrue(DownloadRetry.retryableStatus(502))
        assertTrue(DownloadRetry.retryableStatus(504))
        assertTrue(DownloadRetry.expiredStatus(403))
        assertTrue(DownloadRetry.expiredStatus(410))
        assertFalse(DownloadRetry.expiredStatus(500))
    }

    @Test
    fun onlyTransientIoErrorsAreRetried() {
        assertTrue(DownloadRetry.isTransient(IOException("Connection reset")))
        assertTrue(DownloadRetry.isTransient(java.net.SocketTimeoutException("timeout")))
        assertFalse(DownloadRetry.isTransient(FileNotFoundException("missing part")))
        assertFalse(DownloadRetry.isTransient(IllegalStateException("bug")))
    }
}
