package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutRecordTest {
    @Test
    fun roundTripsIntentUriLabelAndHostId() {
        val original = listOf(
            ShortcutRecord(
                id = "pin-1",
                label = "Direct dial\nMom",
                intentUri = "intent:#Intent;action=android.intent.action.CALL;end",
                iconFile = "pin-1.png",
                sourcePackage = "com.android.contacts",
            ),
            ShortcutRecord(
                id = "pin-2",
                label = "Incognito",
                intentUri = "",
                iconFile = "",
                sourcePackage = "com.android.chrome",
                hostShortcutId = "new-incognito-tab",
            ),
        )
        val restored = ShortcutRecords.decode(ShortcutRecords.encode(original))
        assertEquals(original, restored)
    }

    @Test
    fun dropsBlankIdsDuplicatesAndRecordsWithNoLaunchTarget() {
        val raw = ShortcutRecords.encode(
            listOf(
                ShortcutRecord(" ", "x", "intent:#Intent;end", "", "", ""),
                ShortcutRecord("same", "a", "intent:#Intent;end", "", "", ""),
                ShortcutRecord("same", "b", "intent:#Intent;end", "", "", ""),
                ShortcutRecord("empty", "x", "  ", "", "", " "),
            ),
        )
        assertEquals(listOf("same"), ShortcutRecords.decode(raw).map { it.id })
    }

    @Test
    fun skipsALineWithABrokenEscape() {
        assertEquals(
            emptyList<ShortcutRecord>(),
            ShortcutRecords.decode("bad\t%\tintent:#Intent;end\t\t\thost"),
        )
    }

    @Test
    fun rejectsIconPaths() {
        assertEquals("pin.png", ShortcutRecords.safeIconFile("pin.png"))
        assertNull(ShortcutRecords.safeIconFile("../pin.png"))
        assertNull(ShortcutRecords.safeIconFile("shortcuts/pin.png"))
        assertNull(ShortcutRecords.safeIconFile(""))
        val decoded = ShortcutRecords.decode(
            ShortcutRecords.encode(
                listOf(
                    ShortcutRecord(
                        id = "pin",
                        label = "x",
                        intentUri = "intent:#Intent;end",
                        iconFile = "../secret.png",
                        sourcePackage = "",
                    ),
                ),
            ),
        )
        assertTrue(decoded.single().iconFile.isEmpty())
    }
}
