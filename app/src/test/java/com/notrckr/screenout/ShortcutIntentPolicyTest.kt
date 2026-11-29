package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutIntentPolicyTest {
    private val own = "com.notrckr.screenout"

    @Test
    fun stripsGrantFlagsFromADialShortcut() {
        val uri = "intent:#Intent;action=android.intent.action.CALL;package=com.android.server.telecom;flags=0x1;end"
        val decision = ShortcutIntentPolicy.decide(uri, own) { true }
        assertTrue(decision is ShortcutIntentPolicy.Decision.Allow)
        assertEquals(0, (decision as ShortcutIntentPolicy.Decision.Allow).flags)
        assertEquals("com.android.server.telecom", ShortcutIntentPolicy.targetPackage(uri))
    }

    @Test
    fun stripsEveryGrantFlagBit() {
        val flags = ShortcutIntentPolicy.GRANT_FLAGS
        val uri = "intent:#Intent;action=android.intent.action.VIEW;package=com.example;flags=0x${flags.toString(16)};end"
        val decision = ShortcutIntentPolicy.decide(uri, own) { true } as ShortcutIntentPolicy.Decision.Allow
        assertEquals(0, decision.flags and ShortcutIntentPolicy.GRANT_FLAGS)
    }

    @Test
    fun refusesAPrivateScreenoutComponent() {
        val uri = "intent:#Intent;component=com.notrckr.screenout/.PreviewActivity;flags=0x1;end"
        val decision = ShortcutIntentPolicy.decide(uri, own) { className -> className.endsWith("MainActivity") }
        assertTrue(decision is ShortcutIntentPolicy.Decision.Refuse)
        assertEquals("com.notrckr.screenout", ShortcutIntentPolicy.targetPackage(uri))
    }

    @Test
    fun allowsAnExportedScreenoutComponentAndKeepsNonGrantFlags() {
        val uri = "intent:#Intent;component=com.notrckr.screenout/.MainActivity;flags=0x10000001;end"
        val decision = ShortcutIntentPolicy.decide(uri, own) { className -> className.endsWith("MainActivity") }
        assertEquals(0x10000000, (decision as ShortcutIntentPolicy.Decision.Allow).flags)
    }

    @Test
    fun refusesAnImplicitIntentAimedAtScreenout() {
        val uri = "intent:#Intent;action=android.intent.action.VIEW;package=com.notrckr.screenout;end"
        val decision = ShortcutIntentPolicy.decide(uri, own) { true }
        assertTrue(decision is ShortcutIntentPolicy.Decision.Refuse)
    }

    @Test
    fun refusesAUriThatIsNotAnIntentScheme() {
        val decision = ShortcutIntentPolicy.decide("https://example.com", own) { true }
        assertTrue(decision is ShortcutIntentPolicy.Decision.Refuse)
        assertNull(ShortcutIntentPolicy.targetPackage("https://example.com"))
    }

    @Test
    fun expandsARelativeComponentClass() {
        val parsed = ShortcutIntentPolicy.parse(
            "intent:#Intent;component=com.example/.ui.Dial;end",
        )
        assertEquals("com.example", parsed?.componentPackage)
        assertEquals("com.example.ui.Dial", parsed?.componentClass)
    }
}
