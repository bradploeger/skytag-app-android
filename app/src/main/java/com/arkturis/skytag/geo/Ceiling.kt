package com.arkturis.skytag.geo

import kotlin.math.cos
import kotlin.math.hypot

/**
 * How several airports' reports mix over an area, instead of taking the nearest one.
 *
 * The airports are joined into triangles (a Delaunay triangulation), so any spot inside a triangle gets a mix of its three
 * corners' reports, weighted by how close it is to each (barycentric weights). [Clouds] mixes cloud density this way, so it
 * changes smoothly from one airport to the next. Triangles with a side longer than [MAX_EDGE_NM] say little about their
 * middle and are left out; outside the triangles, the nearest airport within [Clouds.MAX_STATION_NM] stands in.
 *
 * Positions are flat x/y in nm around [lat0], which is plenty accurate over the few dozen miles involved.
 */
class Ceiling(reports: List<CloudReport>, private val lat0: Double, private val lon0: Double) {
    private val k = cos(Math.toRadians(lat0))
    private val stations = reports
    private val xs = DoubleArray(reports.size) { (reports[it].lon - lon0) * 60 * k }
    private val ys = DoubleArray(reports.size) { (reports[it].lat - lat0) * 60 }
    /** Corner indexes, three per triangle. */
    internal val triangles: IntArray = triangulate()

    /** One corner's share at a spot. */
    class Share(val report: CloudReport, val weight: Double)

    /** The reports that describe the sky at [lat], [lon], with their weights (summing to 1), or empty if none is near enough. */
    fun sharesAt(lat: Double, lon: Double): List<Share> {
        val x = (lon - lon0) * 60 * k
        val y = (lat - lat0) * 60
        var t = 0
        while (t < triangles.size) {
            val a = triangles[t]; val b = triangles[t + 1]; val c = triangles[t + 2]
            val d = (ys[b] - ys[c]) * (xs[a] - xs[c]) + (xs[c] - xs[b]) * (ys[a] - ys[c])
            val wa = ((ys[b] - ys[c]) * (x - xs[c]) + (xs[c] - xs[b]) * (y - ys[c])) / d
            val wb = ((ys[c] - ys[a]) * (x - xs[c]) + (xs[a] - xs[c]) * (y - ys[c])) / d
            val wc = 1 - wa - wb
            if (wa >= -EPS && wb >= -EPS && wc >= -EPS) {
                return listOf(Share(stations[a], wa.coerceAtLeast(0.0)), Share(stations[b], wb.coerceAtLeast(0.0)), Share(stations[c], wc.coerceAtLeast(0.0)))
            }
            t += 3
        }
        var best = -1
        var bestNm = Clouds.MAX_STATION_NM
        for (i in xs.indices) {
            val nm = hypot(xs[i] - x, ys[i] - y)
            if (nm <= bestNm) { best = i; bestNm = nm }
        }
        return if (best < 0) emptyList() else listOf(Share(stations[best], 1.0))
    }

    /** Bowyer–Watson. A few dozen airports at most, so the simple O(n²) version is fine. */
    private fun triangulate(): IntArray {
        val n = xs.size
        if (n < 3) return IntArray(0)
        // A triangle around everything to start from; its corners are indexes n, n+1, n+2.
        val minX = xs.min(); val maxX = xs.max(); val minY = ys.min(); val maxY = ys.max()
        val span = maxOf(maxX - minX, maxY - minY, 1.0) * 20
        val midX = (minX + maxX) / 2; val midY = (minY + maxY) / 2
        val px = xs.copyOf(n + 3).also { it[n] = midX - span; it[n + 1] = midX; it[n + 2] = midX + span }
        val py = ys.copyOf(n + 3).also { it[n] = midY - span; it[n + 1] = midY + span; it[n + 2] = midY - span }
        var tris = mutableListOf(intArrayOf(n, n + 1, n + 2))
        for (p in 0 until n) {
            val bad = tris.filter { inCircumcircle(px, py, it, px[p], py[p]) }
            // The hole's outline: edges that belong to exactly one bad triangle.
            val edges = mutableMapOf<Long, IntArray>()
            for (t in bad) for (e in 0 until 3) {
                val u = t[e]; val v = t[(e + 1) % 3]
                val key = minOf(u, v).toLong() shl 32 or maxOf(u, v).toLong()
                if (edges.remove(key) == null) edges[key] = intArrayOf(u, v)
            }
            tris = (tris - bad.toSet()).toMutableList()
            for ((u, v) in edges.values) tris += intArrayOf(u, v, p)
        }
        val out = ArrayList<Int>()
        for (t in tris) {
            if (t.any { it >= n }) continue
            if ((0 until 3).any { hypot(px[t[it]] - px[t[(it + 1) % 3]], py[t[it]] - py[t[(it + 1) % 3]]) > MAX_EDGE_NM }) continue
            if (kotlin.math.abs((px[t[1]] - px[t[0]]) * (py[t[2]] - py[t[0]]) - (px[t[2]] - px[t[0]]) * (py[t[1]] - py[t[0]])) < 1e-6) continue
            out += t[0]; out += t[1]; out += t[2]
        }
        return out.toIntArray()
    }

    private fun inCircumcircle(px: DoubleArray, py: DoubleArray, t: IntArray, x: Double, y: Double): Boolean {
        var ax = px[t[0]] - x; var ay = py[t[0]] - y
        var bx = px[t[1]] - x; var by = py[t[1]] - y
        val cx = px[t[2]] - x; val cy = py[t[2]] - y
        // Make the triangle counter-clockwise so the sign of the determinant means inside.
        if ((bx - ax) * (cy - ay) - (cx - ax) * (by - ay) < 0) { val tx = ax; val ty = ay; ax = bx; ay = by; bx = tx; by = ty }
        val det = (ax * ax + ay * ay) * (bx * cy - cx * by) - (bx * bx + by * by) * (ax * cy - cx * ay) + (cx * cx + cy * cy) * (ax * by - bx * ay)
        return det > 0
    }

    companion object {
        /** Airports farther apart than this are too far to say what's between them. */
        const val MAX_EDGE_NM = 2 * Clouds.MAX_STATION_NM
        private const val EPS = 1e-9
    }
}
