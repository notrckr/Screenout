package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherCatalogTest {
    @Test
    fun addsInOrderAndIgnoresDuplicatesAndBlanks() {
        val catalog = LauncherCatalog()
        assertTrue(catalog.add("com.a"))
        assertTrue(catalog.add(" com.b "))
        assertFalse(catalog.add("com.a"))
        assertFalse(catalog.add("  "))
        assertEquals(listOf("com.a", "com.b"), catalog.packages())
    }

    @Test
    fun roundTripsOrder() {
        val original = listOf("com.a", "com.b", "com.c")
        val restored = LauncherCatalog(LauncherCatalog.decode(LauncherCatalog.encode(original)))
        assertEquals(original, restored.packages())
    }

    @Test
    fun retainInstalledDropsMissingPackagesAndKeepsOrder() {
        val catalog = LauncherCatalog(listOf("com.a", "com.gone", "com.b"))
        val removed = catalog.retainInstalled(setOf("com.b", "com.a"))
        assertEquals(listOf("com.gone"), removed)
        assertEquals(listOf("com.a", "com.b"), catalog.packages())
    }

    @Test
    fun removeOnlyDeletesTheNamedPackage() {
        val catalog = LauncherCatalog(listOf("com.a", "com.b"))
        assertTrue(catalog.remove("com.a"))
        assertFalse(catalog.remove("com.missing"))
        assertEquals(listOf("com.b"), catalog.packages())
    }

    @Test
    fun decodeDropsBlankLinesAndDuplicates() {
        assertEquals(listOf("com.a", "com.b"), LauncherCatalog.decode("com.a\n\ncom.a\n com.b \n"))
        assertEquals(emptyList<String>(), LauncherCatalog.decode(null))
    }
}
