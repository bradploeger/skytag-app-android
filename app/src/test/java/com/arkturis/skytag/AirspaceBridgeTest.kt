package com.arkturis.skytag

import com.arkturis.skytag.geo.Projector
import com.arkturis.skytag.privacy.CoarseLocation
import com.arkturis.skytag.sensors.UserPosition
import com.arkturis.skytag.view3d.AirspaceBridge
import com.arkturis.skytag.view3d.AirspaceBridge.Event
import com.arkturis.skytag.view3d.Map3d
import com.arkturis.skytag.view3d.View3d
import org.json.JSONTokener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AirspaceBridgeTest {
    private val assets = File("src/main/assets")

    @Test fun onlyTheRoundedCellIsUsed() {
        val cell = CoarseLocation.of(40.74512, -73.95671)
        assertEquals("https://appassets.androidplatform.net/index.html#40.7,-74.0/60", AirspaceBridge.startUrl(cell))
        assertEquals("airspace.goTo({lat:40.7,lon:-74.0});", AirspaceBridge.goTo(cell))
    }

    @Test fun areaFollowsTheAircraftOnlyWhenItGetsFar() {
        val first = AirspaceBridge.center(null, 40.94, -73.61)
        assertEquals(CoarseLocation.of(40.9, -73.6), first)
        assertEquals(first, AirspaceBridge.center(first, 41.3, -73.6))           // 24 nm away
        assertEquals(CoarseLocation.of(41.5, -73.6), AirspaceBridge.center(first, 41.5, -73.6))   // 36 nm away
        val pacific = CoarseLocation.of(52.0, 179.9)
        assertEquals(pacific, AirspaceBridge.center(pacific, 52.0, -179.9))      // across the date line
    }

    @Test fun trafficTextSurvivesQuoting() {
        val body = "{\"ac\":[{\"flight\":\"A\\\"B'</script>\\\\\",\"r\":\"\u2028é\"}]}"
        val js = AirspaceBridge.setTraffic(body)
        assertEquals(body, JSONTokener(js.removePrefix("airspace.setTraffic(").removeSuffix(");")).nextValue())
    }

    @Test fun selectsAircraft() {
        assertEquals("airspace.select({hex:\"a1b2c3\",look:true});", AirspaceBridge.select("A1B2C3", "{\"hex\":\"a1b2c3\"}", true))
        assertEquals("airspace.select({hex:\"~2c0f1e\",look:false});", AirspaceBridge.select("2c0f1e", "{\"hex\":\"~2C0F1E\"}", false))
        assertEquals("airspace.select(null);", AirspaceBridge.select(null, null, true))
        assertEquals("airspace.select(null);", AirspaceBridge.select("\"});alert(1)", null, true))
    }

    @Test fun sendsWhereThePhonePoints() {
        // Upright phone facing magnetic north, where magnetic north is 13 degrees west of true north.
        val facingNorth = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        val cone = Projector(facingNorth, 1000f, 2000f, 1000f).viewCone(-13.0)
        assertEquals(347.0, cone.look.bearingDeg, 0.01); assertEquals(0.0, cone.look.elevationDeg, 0.01)
        assertEquals(90.0, cone.up.elevationDeg, 0.01); assertEquals(0.5, cone.tanX, 1e-6); assertEquals(1.0, cone.tanY, 1e-6)
        val u = UserPosition(40.74512, -73.95671, heightM = -20.0, hasAltitude = true, accuracyM = 5f, geoidSepM = -32.0, declinationDeg = -13.0)
        assertEquals(
            "airspace.setViewer({lat:40.74512,lon:-73.95671,altFt:39,look:[-0.2250,0.9744,0.0000],up:[0.0000,0.0000,1.0000],tanX:0.5000,tanY:1.0000,rangeNm:30});",
            AirspaceBridge.setViewer(u, cone, 30f).replace("-0.0000", "0.0000"),
        )
        assertTrue(AirspaceBridge.setViewer(u.copy(hasAltitude = false), cone, 30f).contains("altFt:null"))
        assertEquals("airspace.setViewer(null);", AirspaceBridge.setViewer(null, cone, 30f))
        assertEquals("airspace.setViewer(null);", AirspaceBridge.setViewer(u, null, 30f))
        assertTrue(File(assets, "airspace/index.html").readText().contains("setViewer(v) {"))
    }

    @Test fun readsEvents() {
        assertEquals(Event.Ready, AirspaceBridge.parseEvent("{\"type\":\"ready\",\"version\":1}"))
        assertEquals(Event.Status(null, false), AirspaceBridge.parseEvent("{\"type\":\"status\",\"text\":null,\"progress\":null,\"error\":false}"))
        assertEquals(Event.Selected(null), AirspaceBridge.parseEvent("{\"type\":\"selection\",\"selection\":null}"))
        val ac = AirspaceBridge.parseEvent("{\"type\":\"selection\",\"selection\":{\"kind\":\"aircraft\",\"hex\":\"~2c0f1e\",\"callsign\":null,\"flight\":null,\"typeName\":\"Bell 407\",\"altitudeFt\":1250.4,\"onGround\":false}}") as Event.Selected
        assertEquals("2c0f1e", ac.item?.hex); assertEquals("2C0F1E", ac.item?.title); assertEquals(listOf("Bell 407", "1,250 ft"), ac.item?.lines)
        val vol = AirspaceBridge.parseEvent("{\"type\":\"selection\",\"selection\":{\"kind\":\"airspace\",\"name\":\"NEW YORK CLASS B\",\"detail\":null,\"floor\":\"Surface\",\"ceiling\":\"7,000 ft\",\"tfr\":null}}") as Event.Selected
        assertNull(vol.item?.hex); assertEquals(listOf("Floor: Surface", "Ceiling: 7,000 ft"), vol.item?.lines)
        for (bad in listOf("", "x", "[]", "{}", "{\"type\":\"other\"}")) assertNull(AirspaceBridge.parseEvent(bad))
    }

    @Test fun servesOnlyBundledFiles() {
        assertEquals("airspace/index.html", AirspaceBridge.assetPath("/index.html"))
        for (bad in listOf(null, "", "/", "/../secret", "/a/../../b", "/a b", "/%2e%2e/x")) assertNull(AirspaceBridge.assetPath(bad))
        assertEquals("text/javascript", AirspaceBridge.mimeType("airspace/vendor/three/three.module.min.js"))
        assertFalse("ads-b.arkturis.com" in AirspaceBridge.ALLOWED_HOSTS)
    }

    @Test fun bundledPageIsCompleteAndLoadsNoRemoteCode() {
        val html = File(assets, "airspace/index.html").readText()
        assertTrue(html.contains("<html lang=\"en\" data-app>"))
        assertFalse(Regex("<script[^>]+src=|cdn\\.jsdelivr|fonts\\.googleapis").containsMatchIn(html))
        for (m in Regex("(?:from 'three/addons/([^']+)')").findAll(html)) assertTrue(m.value, File(assets, "airspace/vendor/three/addons/${m.groupValues[1]}").exists())
        assertTrue(File(assets, "airspace/vendor/three/three.module.min.js").exists())
        // Every id the app sends is one the page knows.
        for (m in Map3d.entries) assertTrue(html.contains("<option value=\"${m.id}\">"))
        for (v in View3d.entries) assertTrue(html.contains("${v.id}: view"))
    }
}
