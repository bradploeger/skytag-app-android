package com.arkturis.skytag.geo

/**
 * How good the flying weather is at an airport, from its ceiling (the lowest broken or overcast layer) and visibility. These are
 * the usual U.S. categories. In the two worst, pilots fly by their instruments: [imc].
 */
enum class FlightCategory(val imc: Boolean) {
    VFR(false), MVFR(false), IFR(true), LIFR(true);

    companion object {
        /** The worse of the two decides. Null when the visibility is missing and the ceiling alone doesn't make it [imc], as it could be worse. */
        fun of(r: CloudReport): FlightCategory? {
            val ceiling = r.layers.filter { it.cover >= CloudLayer.Cover.BKN }.minOfOrNull { it.baseFt }
            val byCeiling = when {
                ceiling == null || ceiling > 3_000 -> VFR
                ceiling >= 1_000 -> MVFR
                ceiling >= 500 -> IFR
                else -> LIFR
            }
            val vis = r.visSm ?: return byCeiling.takeIf { it.imc }
            val byVisibility = when {
                vis > 5 -> VFR
                vis >= 3 -> MVFR
                vis >= 1 -> IFR
                else -> LIFR
            }
            return maxOf(byCeiling, byVisibility)
        }
    }
}
