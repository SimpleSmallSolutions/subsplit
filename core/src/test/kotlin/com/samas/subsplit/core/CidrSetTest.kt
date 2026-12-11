package com.samas.subsplit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CidrSetTest {
    @Test fun ipv4MembershipAndBounds() {
        val cs = CidrSet(sequenceOf("10.0.0.0/8", "192.168.0.0/16"))
        assertTrue("10.0.0.0" in cs)
        assertTrue("10.255.255.255" in cs)
        assertTrue("192.168.1.255" in cs)
        assertFalse("11.0.0.0" in cs)
        assertFalse("192.169.0.0" in cs)
        assertEquals(2, cs.size)
    }

    @Test fun overlapsAndAdjacentRangesAreMerged() {
        // 10.0.0.0/8 swallows 10.1.0.0/16; the two /23s are adjacent and merge into one range
        val cs = CidrSet(sequenceOf("10.0.0.0/8", "10.1.0.0/16", "192.168.0.0/23", "192.168.2.0/23"))
        assertTrue("10.2.3.4" in cs)
        assertTrue("10.1.255.254" in cs)
        assertTrue("192.168.1.255" in cs)
        assertTrue("192.168.3.0" in cs)
        assertFalse("192.168.4.1" in cs)
        assertEquals(4, cs.size)   // size counts input lines, not merged ranges
    }

    @Test fun hostBitsAreMasked() {
        // "10.1.2.3/8" is not a network address; the host bits must be masked so it behaves as 10.0.0.0/8
        val cs = CidrSet(sequenceOf("10.1.2.3/8"))
        assertTrue("10.9.9.9" in cs)
        assertFalse("11.9.9.9" in cs)
    }

    @Test fun commentsAndBlankLinesAreIgnored() {
        val cs = CidrSet(sequenceOf("# whole line", "", "172.16.0.0/12 # trailing", "   "))
        assertTrue("172.16.5.5" in cs)
        assertTrue("172.31.255.255" in cs)
        assertFalse("172.32.0.0" in cs)
        assertEquals(1, cs.size)
    }

    @Test fun ipv6IsIndependentOfIpv4() {
        val cs = CidrSet(sequenceOf("2a00:1450::/32"))
        assertTrue("2a00:1450:4001::1" in cs)
        assertTrue("2a00:1450::" in cs)
        assertFalse("2a00:1451::1" in cs)
        assertFalse("10.0.0.1" in cs)   // a different family never matches
    }

    @Test fun emptySetMatchesNothing() {
        val cs = CidrSet(emptySequence())
        assertEquals(0, cs.size)
        assertFalse("10.0.0.1" in cs)
        assertFalse("::1" in cs)
    }
}