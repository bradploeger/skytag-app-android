package com.arkturis.skytag

import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.data.Cloud3d
import com.arkturis.skytag.view3d.AirspaceBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class Cloud3dTest {
    /** An answer laid out like the forecaster's /v2/clouds/3d (cloud3d.py): header length, JSON header, cloud plane, dBZ plane. */
    private fun answer(nx: Int = 3, ny: Int = 2, nz: Int = 4, planes: String = "[\"cloud\",\"dbz\"]", extra: Int = 0): ByteArray {
        val head = """{"nx":$nx,"ny":$ny,"nz":$nz,"north":40.0,"west":-100.0,"step":0.1,"z0":0.5,"dz":0.5,"planes":$planes,"no_data":255,"time":"2026-12-25T18:31:17Z"}""".toByteArray()
        val size = nx * ny * nz
        val b = ByteBuffer.allocate(4 + head.size + 2 * size + extra).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(head.size).put(head)
        repeat(size) { b.put((it % 101).toByte()) }
        repeat(size) { b.put(0) }
        return b.array()
    }

    @Test fun acceptsAWholeAnswer() = assertTrue(Cloud3d.isValid(answer()))

    @Test fun rejectsBrokenAnswers() {
        assertFalse(Cloud3d.isValid(answer(extra = 1)))                       // wrong length
        assertFalse(Cloud3d.isValid(answer().copyOf(answer().size - 1)))
        assertFalse(Cloud3d.isValid(answer(planes = "[\"dbz\"]")))           // the radar's own format, not clouds
        assertFalse(Cloud3d.isValid(ByteArray(3)))
        assertFalse(Cloud3d.isValid("{\"msg\":\"loading\"}".toByteArray()))
        val bad = answer(); bad[0] = 0x7f; bad[3] = 0x7f                      // header length past the end
        assertFalse(Cloud3d.isValid(bad))
    }

    @Test fun handsTheAnswerToThePageAsBase64() {
        val a = answer()
        val js = AirspaceBridge.setClouds(a)
        val b64 = Regex("^airspace\\.setClouds\\(\"([A-Za-z0-9+/=]+)\"\\);$").find(js)!!.groupValues[1]
        assertTrue(a.contentEquals(Base64.getDecoder().decode(b64)))
        assertEquals("airspace.setClouds(null);", AirspaceBridge.setClouds(null))
    }

    @Test fun bundledPageTakesClouds() {
        val html = File("src/main/assets/airspace/index.html").readText()
        assertTrue(html.contains("setClouds(data) {"))
        assertTrue(AirspaceBridge.options(true, com.arkturis.skytag.view3d.Map3d.NONE, 30).contains("clouds:true"))
    }

    @Test fun asksTheCloudNameFirst() {
        assertEquals("https://msclo.arkturis.com", AdsbClient.CLOUD3D_BASE)
        assertEquals("https://ads-b.arkturis.com", AdsbClient.FORECASTER_BASE)
    }
}
