package com.bacosta.d.box.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxVersionTest {
    @Test
    fun comparesNumericSegments() {
        assertTrue(BoxVersion.compare("1.10", "1.9") > 0)
        assertTrue(BoxVersion.compare("1.2.7", "1.2.7") == 0)
        assertTrue(BoxVersion.compare("2.0", "1.99.99") > 0)
    }

    @Test
    fun ignoresCommonVersionDecorations() {
        assertEquals(0, BoxVersion.compare("v1.2.7-beta", "1.2.7+build"))
        assertTrue(BoxVersion.compare("v1.0.1", "1.0") > 0)
    }
}
