package com.bacosta.d.box.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BoxShellTest {
    @Test
    fun quotesSpacesAndSingleQuotes() {
        assertEquals("'a b'", BoxShell.quote("a b"))
        assertEquals("'a'\\''b'", BoxShell.quote("a'b"))
        assertEquals("'$(rm -rf /)'", BoxShell.quote("$(rm -rf /)"))
    }
}
