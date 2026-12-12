package com.arkturis.skytag

import com.arkturis.skytag.data.RequestAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RequestAuthTest {
    @Test fun rfc6238Vectors() {
        // RFC 6238 Appendix B, SHA1, secret "12345678901234567890", 8 digits
        val key = "12345678901234567890".toByteArray()
        val cases = mapOf(59L to "94287082", 1111111109L to "07081804", 1111111111L to "14050471",
            1234567890L to "89005924", 2000000000L to "69279037", 20000000000L to "65353130")
        for ((t, code) in cases) assertEquals("t=$t", code, RequestAuth.totp(key, t / 30))
    }

    @Test fun headerMatchesServer() {
        // Same value the server's feed_server.totp() gives for this key and time
        val hex = (0 until 32).joinToString("") { "%02x".format(it) }
        assertEquals("v1.01173504", RequestAuth.header(hex, 1_800_000_015_000L))
        assertEquals("v1.01173504", RequestAuth.header(hex, 1_800_000_000_000L)) // same 30 s step
    }

    @Test fun noSecretNoHeader() {
        assertNull(RequestAuth.header("", 0L))
        assertNull(RequestAuth.header("not hex at all, not hex at all!!", 0L))
    }
}
