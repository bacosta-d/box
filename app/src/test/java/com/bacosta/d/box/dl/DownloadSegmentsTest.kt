package com.bacosta.d.box.dl

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSegmentsTest {
    @Test
    fun calculatesTailChunk() {
        assertEquals(100L, DownloadSegments.length(0, 250L, 100L))
        assertEquals(100L, DownloadSegments.length(1, 250L, 100L))
        assertEquals(50L, DownloadSegments.length(2, 250L, 100L))
        assertEquals(99L, DownloadSegments.end(0, 250L, 100L))
        assertEquals(249L, DownloadSegments.end(2, 250L, 100L))
    }

    @Test
    fun returnsUnknownForMissingLength() {
        assertEquals(-1L, DownloadSegments.length(0, -1L, 100L))
        assertEquals(-1L, DownloadSegments.end(0, -1L, 100L))
    }
}
