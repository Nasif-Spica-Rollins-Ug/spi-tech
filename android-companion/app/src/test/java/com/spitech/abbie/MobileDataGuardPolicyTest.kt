package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileDataGuardPolicyTest {
    @Test fun emptyAllowListBlocksThirdPartyAppsByDefault() {
        assertTrue(MobileDataGuardPolicy.shouldBeBlocked("com.example.mail", emptySet(), "com.spitech.abbie"))
    }

    @Test fun selectedAppsBypassTheFirewall() {
        val allow = setOf("com.example.mail", "com.example.maps")
        assertFalse(MobileDataGuardPolicy.shouldBeBlocked("com.example.mail", allow, "com.spitech.abbie"))
        assertTrue(MobileDataGuardPolicy.shouldBeBlocked("com.example.video", allow, "com.spitech.abbie"))
    }

    @Test fun abbieIsAlwaysExcludedToKeepControlsReachable() {
        assertFalse(MobileDataGuardPolicy.shouldBeBlocked("com.spitech.abbie", emptySet(), "com.spitech.abbie"))
        assertEquals(setOf("com.example.mail", "com.spitech.abbie"),
            MobileDataGuardPolicy.excludedFromVpn(setOf("com.example.mail"), "com.spitech.abbie"))
    }
}
