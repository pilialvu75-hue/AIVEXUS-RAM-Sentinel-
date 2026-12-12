package com.aivexus.ramsentinel

import org.junit.Assert.*
import org.junit.Test

class SentinelUpdatePolicyTest {
    private val installed = setOf("cert-a")
    private fun accepted(actual: Long = 2L, offered: Long = 2L,
                         name: String = SentinelUpdatePolicy.PACKAGE, debug: Boolean = false,
                         signers: Set<String> = installed) =
        SentinelUpdatePolicy.accept(1L, offered, actual, name, debug, installed, signers)

    @Test fun onlyStrictlyNewExactReleaseOfSameIdentity() {
        assertTrue(accepted())
        assertFalse(accepted(actual = 1))
        assertFalse(accepted(actual = 1, offered = 1))
        assertFalse(accepted(actual = 3))
        assertFalse(accepted(name = SentinelUpdatePolicy.PACKAGE + ".pilot"))
        assertFalse(accepted(debug = true))
        assertFalse(accepted(signers = setOf("cert-b")))
        assertFalse(accepted(signers = setOf("cert-a", "cert-b")))
        assertFalse(accepted(signers = emptySet()))
        assertFalse(SentinelUpdatePolicy.accept(1, 2, 2, SentinelUpdatePolicy.PACKAGE, false, emptySet(), emptySet()))
    }

    @Test fun tagsAndChecksumsCannotBeAmbiguous() {
        assertEquals(2L, SentinelUpdatePolicy.build("sentinel-android-beta-2"))
        assertNull(SentinelUpdatePolicy.build("sentinel-android-beta-02"))
        assertNull(SentinelUpdatePolicy.build("sentinel-android-beta-2/extra"))
        assertNull(SentinelUpdatePolicy.build("v1.0.1"))
        assertEquals("a".repeat(64), SentinelUpdatePolicy.digest("sha256:" + "a".repeat(64)))
        assertNull(SentinelUpdatePolicy.digest("a".repeat(64)))
        assertNull(SentinelUpdatePolicy.digest("sha256:abc"))
    }
}
