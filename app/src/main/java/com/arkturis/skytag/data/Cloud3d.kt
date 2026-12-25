package com.arkturis.skytag.data

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The forecaster's 3D clouds and rain (cloud3d.py, `/v2/clouds/3d/...`): a 4-byte little-endian header length, a JSON header,
 * then two planes of one byte per cell, cloud percent (255 = no data) and radar dBZ. The app doesn't draw it itself: it checks
 * the answer is whole and hands it to the 3D view ([com.arkturis.skytag.view3d.AirspaceBridge.setClouds]).
 */
object Cloud3d {
    /** 150 nm around a point is about 0.2 MB; anything much bigger isn't an answer to what was asked. */
    const val MAX_BYTES = 2_000_000

    fun isValid(body: ByteArray): Boolean {
        if (body.size < 8 || body.size > MAX_BYTES) return false
        val n = ByteBuffer.wrap(body, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (n <= 0 || n > 4096 || 4 + n > body.size) return false
        val h = runCatching { JSONObject(String(body, 4, n, Charsets.UTF_8)) }.getOrNull() ?: return false
        val size = h.optLong("nx") * h.optLong("ny") * h.optLong("nz")
        if (size <= 0 || h.optJSONArray("planes")?.optString(0) != "cloud") return false
        return body.size.toLong() == 4L + n + 2 * size
    }
}
