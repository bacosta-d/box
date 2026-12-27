package com.bacosta.d.box.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxBackupTest {
    @Test
    fun exportsOnlyWhitelistedSettings() {
        val raw = BoxBackup.export(
            mapOf(
                "theme" to "Dark",
                "download_threads" to 32,
                "password" to "secret",
                "source_url" to "https://private.example",
            ),
        )
        assertTrue(raw.contains("box-settings-backup"))
        assertTrue(raw.contains("Dark"))
        assertTrue(!raw.contains("secret"))
        assertTrue(!raw.contains("source_url"))
    }

    @Test
    fun roundTripsSupportedTypes() {
        val restored = BoxBackup.parse(
            BoxBackup.export(mapOf("theme" to "Light", "pure_black" to true, "palette" to 3)),
        )
        assertEquals("Light", restored?.get("theme"))
        assertEquals(true, restored?.get("pure_black"))
        assertEquals(3, restored?.get("palette"))
    }

    @Test
    fun rejectsUnknownSchemaOrFormat() {
        assertNull(BoxBackup.parse("not-json"))
        assertNull(BoxBackup.parse("""{"format":"box-settings-backup","schemaVersion":99,"settings":{}}"""))
    }
}
