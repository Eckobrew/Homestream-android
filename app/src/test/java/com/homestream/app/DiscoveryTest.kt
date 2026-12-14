package com.homestream.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryTest {
    @Test
    fun canonicalHostResolvesLocalAliasToIpv4() {
        val resolved = NetworkDiscovery.canonicalHost("homestream.local") { host ->
            if (host == "homestream.local") "192.168.1.110" else null
        }
        assertEquals("192.168.1.110", resolved)
        assertEquals("192.168.1.110", NetworkDiscovery.canonicalHost("192.168.1.110") { error("should not resolve literal IP") })
    }

    @Test
    fun deduplicatorCollapsesAliasesAndSharedServerIds() {
        val dedup = DiscoveryDeduplicator()
        assertTrue(dedup.claimProbe("192.168.1.110:3000"))
        assertFalse(dedup.claimProbe("192.168.1.110:3000"))

        assertTrue(dedup.accept("192.168.1.110:3000", "srv-abc-123"))
        // Same server reachable over a second IP or reverse proxy must collapse to one entry.
        assertFalse(dedup.accept("192.168.1.146:3000", "srv-abc-123"))
        assertFalse(dedup.accept("192.168.1.110:3000", "srv-other-999"))
        // A genuinely distinct HomeStream instance is still accepted.
        assertTrue(dedup.accept("192.168.1.120:3000", "srv-other-999"))
        assertTrue(dedup.accept("192.168.1.121:3000", null))
    }
}
