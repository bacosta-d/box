package com.bacosta.d.box.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoxArgumentsTest {
    @Test
    fun acceptsOnlyWellFormedPackageNames() {
        assertEquals("com.example.app", BoxArguments.packageName("com.example.app"))
        assertNull(BoxArguments.packageName("com.example.app;rm -rf /"))
        assertNull(BoxArguments.packageName("single"))
    }

    @Test
    fun validatesComponentsRolesAndPids() {
        assertEquals("com.example/.MainActivity", BoxArguments.component("com.example/.MainActivity"))
        assertNull(BoxArguments.component("com.example/.MainActivity;id"))
        assertEquals("android.app.role.SMS", BoxArguments.role("android.app.role.SMS"))
        assertNull(BoxArguments.role("android.app.role.SMS; id"))
        assertEquals("123", BoxArguments.pid(123))
        assertNull(BoxArguments.pid(0))
    }
}
