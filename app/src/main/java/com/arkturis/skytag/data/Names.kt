package com.arkturis.skytag.data

/**
 * Plain-English names for aircraft types and airlines, read from tables built into the app
 * (src/main/resources/skytag), so looking one up never uses the network.
 */
object Names {
    private val types: Map<String, String> by lazy { table("types.tsv").associate { it[0] to it[1] } }

    /** Airline code to (name, true for airlines with public flight numbers / false for private-jet operators). */
    private val airlines: Map<String, Pair<String, Boolean>> by lazy {
        table("airlines.tsv").associate { it[0] to (it[1] to (it[2] == "1")) }
    }

    /** Emitter categories, for aircraft whose exact type isn't known. */
    private val categories = mapOf(
        "A1" to "Light Aircraft", "A2" to "Small Aircraft", "A3" to "Large Aircraft", "A4" to "Large Aircraft",
        "A5" to "Heavy Aircraft", "A6" to "High-Performance Aircraft", "A7" to "Helicopter",
        "B1" to "Glider", "B2" to "Balloon or Airship", "B4" to "Ultralight", "B6" to "Drone",
    )

    private val CALLSIGN = Regex("([A-Z]{3})0*([0-9][0-9A-Z]*)")

    /** Reads both tables ahead of time, so the first tap on an aircraft doesn't wait for them. */
    fun preload() {
        types.size
        airlines.size
    }

    /** "B738" -> "Boeing 737-800 Narrow Body Jet". Falls back to the feed's description, then the size category. */
    fun type(ac: Aircraft): String =
        ac.typeCode?.let { types[it.uppercase()] } ?: ac.typeDescription ?: categories[ac.category] ?: ac.typeCode ?: "Type not reported"

    /**
     * "DAL123" -> "Delta Air Lines Flight 123", or null when the callsign isn't a known operator's.
     * Callsigns with letters in the number (BAW15K) and private-jet callsigns aren't public flight
     * numbers, so those leave out "Flight".
     */
    fun flight(callsign: String?): String? {
        val m = CALLSIGN.matchEntire(callsign?.trim()?.uppercase() ?: return null) ?: return null
        val (code, number) = m.destructured
        val (name, scheduled) = airlines[code] ?: return null
        return if (scheduled && number.all { it.isDigit() }) "$name Flight $number" else "$name $number"
    }

    private fun table(file: String): List<List<String>> =
        Names::class.java.getResourceAsStream("/skytag/$file")
            ?.bufferedReader(Charsets.UTF_8)
            ?.useLines { lines -> lines.filter { it.isNotBlank() }.map { it.split('\t') }.toList() }
            ?: emptyList()
}
