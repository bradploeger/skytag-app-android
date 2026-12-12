package com.arkturis.skytag.data

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Marks traffic requests as coming from SkyTag, so only SkyTag decides where the server spends its
 * limited adsb.lol queries (other callers still get answers; they just don't count).
 *
 * The header is "v1." plus an 8-digit TOTP (RFC 6238: HMAC-SHA1, 30 s steps) of a secret every copy
 * of the app shares. At any moment every SkyTag user sends the same code, so it identifies no one.
 * The secret is supplied at build time (see app/build.gradle.kts) and is not in the source.
 */
object RequestAuth {
    const val HEADER = "X-SkyTag-Auth"
    const val VERSION = "v1"
    private const val STEP_S = 30L
    private const val DIGITS = 8

    /** Header value for [nowMs], or null when no secret was built in (a development build). */
    fun header(secretHex: String, nowMs: Long): String? {
        val key = hexToBytes(secretHex) ?: return null
        return "$VERSION." + totp(key, Math.floorDiv(Math.floorDiv(nowMs, 1000L), STEP_S))
    }

    /** RFC 6238 TOTP for one time step. */
    fun totp(key: ByteArray, step: Long, digits: Int = DIGITS): String {
        val msg = ByteArray(8) { i -> (step ushr (8 * (7 - i))).toByte() }
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }
        val h = mac.doFinal(msg)
        val o = h[h.size - 1].toInt() and 0x0F
        val n = ((h[o].toInt() and 0x7F) shl 24) or ((h[o + 1].toInt() and 0xFF) shl 16) or
            ((h[o + 2].toInt() and 0xFF) shl 8) or (h[o + 3].toInt() and 0xFF)
        var mod = 1L
        repeat(digits) { mod *= 10 }
        return (n % mod).toString().padStart(digits, '0')
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val s = hex.trim()
        if (s.length < 32 || s.length % 2 != 0) return null
        return try {
            ByteArray(s.length / 2) { i -> s.substring(2 * i, 2 * i + 2).toInt(16).toByte() }
        } catch (e: NumberFormatException) {
            null
        }
    }
}
