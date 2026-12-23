package com.arkturis.skytag.data

/**
 * Simple 3D shapes for each class of aircraft, the same ones Airspace 3D draws. Both files are written by
 * scripts/build-models.js from the bundled page. x is right, y is up and z runs from nose to tail; 1 is about half a wingspan.
 */
object Models {
    /** One flat face: x, y, z for each corner. [tone] says what it's part of: see the constants below. */
    class Face(val tone: Float, val pts: FloatArray)

    const val TONE_GLASS = 0.4f
    const val TONE_FIN = 1.15f

    private val shapes: Map<String, List<Face>> by lazy {
        val out = LinkedHashMap<String, MutableList<Face>>()
        var faces: MutableList<Face>? = null
        lines("models.txt") { line ->
            if (line.startsWith("#")) faces = out.getOrPut(line.substring(1)) { ArrayList() }
            else {
                val v = line.split(' ')
                faces?.add(Face(v[0].toInt() / 1000f, FloatArray(v.size - 1) { v[it + 1].toInt() / 1000f }))
            }
        }
        out
    }
    private val types: Map<String, String> by lazy {
        HashMap<String, String>().also { m -> lines("shapes.tsv") { l -> l.split('\t').let { m[it[0]] = it[1] } } }
    }

    /** Emitter categories, for aircraft whose exact type isn't known. */
    private val categories = mapOf(
        "A1" to "single", "A2" to "bizjet", "A3" to "narrow", "A4" to "narrow", "A5" to "wide", "A6" to "fighter",
        "A7" to "heli", "B1" to "glider", "B4" to "single",
    )

    /** Loads both files ahead of time, so the first tap on an aircraft doesn't wait for them. */
    fun preload() { shapes.size; types.size }

    /** The shape's name. "other" is a plain dart that claims nothing about the aircraft. */
    fun shapeOf(ac: Aircraft): String = ac.typeCode?.let { types[it.uppercase()] } ?: categories[ac.category] ?: "other"

    fun faces(shape: String): List<Face> = shapes[shape] ?: shapes["other"].orEmpty()

    private fun lines(file: String, each: (String) -> Unit) {
        Models::class.java.getResourceAsStream("/skytag/$file")?.bufferedReader()?.useLines { s -> s.filter { it.isNotEmpty() }.forEach(each) }
    }
}
