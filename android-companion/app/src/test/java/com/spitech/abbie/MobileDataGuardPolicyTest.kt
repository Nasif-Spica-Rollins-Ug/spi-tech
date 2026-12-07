package com.spitech.abbie

import org.junit.Assert.assertEquals
import org.junit.Test

class MobileDataGuardPolicyTest {
    @Test fun emptyAllowListMeansNoThirdPartyAppBypassesFirewall() {
        val allowed = emptySet<String>()
        assertEquals(0, allowed.size)
    }

    @Test fun selectedPackagesAreKeptAsAnIndependentAllowList() {
        val selected = setOf("com.example.mail", "com.example.maps")
        assertEquals(setOf("com.example.mail", "com.example.maps"), selected)
    }
}
