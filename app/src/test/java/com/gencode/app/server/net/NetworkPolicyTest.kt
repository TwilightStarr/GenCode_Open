package com.gencode.app.server.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyTest {

    @Test fun tailscaleAndLoopbackAreTrusted() {
        assertTrue(NetworkPolicy.isTrusted("100.64.0.1"))
        assertTrue(NetworkPolicy.isTrusted("100.127.255.255"))
        assertTrue(NetworkPolicy.isTrusted("/100.101.102.103"))
        assertTrue(NetworkPolicy.isTrusted("fd7a:115c:a1e0:ab12::1"))
        assertTrue(NetworkPolicy.isTrusted("[fd7a:115c:a1e0::5]"))
        assertTrue(NetworkPolicy.isTrusted("127.0.0.1"))
        assertTrue(NetworkPolicy.isTrusted("0:0:0:0:0:0:0:1"))
        assertTrue(NetworkPolicy.isTrusted("::1"))
        assertTrue(NetworkPolicy.isTrusted("localhost"))
        assertTrue(NetworkPolicy.isTrusted("::ffff:100.64.0.7"))
    }

    @Test fun lanAndOtherAddressesAreNotTrusted() {
        assertFalse(NetworkPolicy.isTrusted("192.168.1.20"))
        assertFalse(NetworkPolicy.isTrusted("10.0.0.9"))
        assertFalse(NetworkPolicy.isTrusted("172.16.4.2"))
        assertFalse(NetworkPolicy.isTrusted("100.63.255.255"))
        assertFalse(NetworkPolicy.isTrusted("100.128.0.1"))
        assertFalse(NetworkPolicy.isTrusted("fe80::1%wlan0"))
        assertFalse(NetworkPolicy.isTrusted("fd7a:115c:a1e1::1"))
        assertFalse(NetworkPolicy.isTrusted("8.8.8.8"))
        assertFalse(NetworkPolicy.isTrusted("unknown"))
        assertFalse(NetworkPolicy.isTrusted(""))
        assertFalse(NetworkPolicy.isTrusted("dead.beef.cafe.face"))
    }

    @Test fun lanRequestsAreRejectedUnlessAllowed() {
        assertTrue(NetworkPolicy.allows("100.64.0.1", "100.70.1.2", lanAllowed = false))
        assertTrue(NetworkPolicy.allows("127.0.0.1", "127.0.0.1", lanAllowed = false))
        assertFalse(NetworkPolicy.allows("192.168.1.20", "192.168.1.33", lanAllowed = false))
        // Arayüz adresi bilinmese bile LAN'dan gelen istemci reddedilir.
        assertFalse(NetworkPolicy.allows("localhost", "192.168.1.33", lanAllowed = false))
        assertTrue(NetworkPolicy.allows("192.168.1.20", "192.168.1.33", lanAllowed = true))
    }
}
