package com.arkturis.skytag

/**
 * User settings: display choices and compass calibration. Saved on the phone only (see SettingsStore),
 * never sent anywhere, and excluded from Android backup and device transfer.
 */
data class Settings(
    val rangeNm: Float = 30f,
    /** Multiplies the camera focal length, to fine-tune how far labels sit from the centre. */
    val scale: Float = 1f,
    /** Added to the compass heading, degrees, to correct a compass that reads off. */
    val headingOffsetDeg: Float = 0f,
    val showGround: Boolean = false,
    /** Display colour scheme id, see ui.PfdPalettes. */
    val paletteId: String = "g1000",
    /** Display layout ("skin") id, see ui.Skin. */
    val skinId: String = "scope",
    /** Draw the sun and moon in the main view, so a misaligned compass is easy to spot. */
    val showSunMoon: Boolean = true,
    /** When the app opens with the sun or moon up, offer to sight it. */
    val askSightOnLaunch: Boolean = true,
    /** Hide aircraft less than this many degrees above the horizon (0 = show all), for views blocked by buildings or trees. */
    val minElevationDeg: Float = 0f,
    /** Low power mode: slower traffic polling and location fixes. Also turns on by itself with Android's Battery Saver. */
    val lowPower: Boolean = false,
    /** Gray out aircraft that are probably hidden above the clouds, going by airport weather reports. */
    val cloudCheck: Boolean = true,
    /** Leave out aircraft lost in haze, mist, rain or snow, going by the visibility airports report. */
    val hazeCheck: Boolean = true,
    /** What happens when a new contact comes into range. */
    val contactAlert: ContactAlert = ContactAlert.OFF,
    /** Use the long version of the contact alert. */
    val alertLong: Boolean = false,
    /** In the 3D view, mark where the user is and the part of the sky the phone is pointed at. */
    val showViewIn3d: Boolean = true,
    /** The user has agreed to the 3D view loading maps from other organizations' servers. */
    val allow3d: Boolean = false,
) {
    /** The same settings with every value forced into its allowed range (unknown ids are kept; the UI falls back). */
    fun sanitized(): Settings = copy(
        rangeNm = rangeNm.finiteOr(30f).coerceIn(5f, 40f),
        scale = scale.finiteOr(1f).coerceIn(0.75f, 1.35f),
        headingOffsetDeg = headingOffsetDeg.finiteOr(0f).coerceIn(-30f, 30f),
        minElevationDeg = minElevationDeg.finiteOr(0f).coerceIn(0f, 10f),
        paletteId = paletteId.take(32),
        skinId = skinId.take(32),
    )

    /** Key-value form, as stored. */
    fun toMap(): Map<String, Any> = mapOf(
        K_RANGE to rangeNm, K_SCALE to scale, K_OFFSET to headingOffsetDeg,
        K_GROUND to showGround, K_PALETTE to paletteId, K_SKIN to skinId, K_SUN_MOON to showSunMoon,
        K_ASK_SIGHT to askSightOnLaunch, K_MIN_EL to minElevationDeg, K_LOW_POWER to lowPower,
        K_CLOUDS to cloudCheck, K_HAZE to hazeCheck, K_ALLOW_3D to allow3d, K_VIEW_3D to showViewIn3d,
        K_ALERT to contactAlert.id, K_ALERT_LONG to alertLong,
    )

    companion object {
        const val K_RANGE = "range_nm"
        const val K_SCALE = "scale"
        const val K_OFFSET = "heading_offset_deg"
        const val K_GROUND = "show_ground"
        const val K_PALETTE = "palette"
        const val K_SKIN = "skin"
        const val K_SUN_MOON = "show_sun_moon"
        const val K_ASK_SIGHT = "ask_sight_on_launch"
        const val K_MIN_EL = "min_elevation_deg"
        const val K_LOW_POWER = "low_power"
        const val K_CLOUDS = "cloud_check"
        const val K_HAZE = "haze_check"
        const val K_ALLOW_3D = "allow_3d"
        const val K_VIEW_3D = "show_view_in_3d"
        const val K_ALERT = "contact_alert"
        const val K_ALERT_LONG = "contact_alert_long"

        /** Rebuilds settings from stored values; anything missing or of the wrong type gets its default. */
        fun fromMap(m: Map<String, Any?>): Settings {
            val d = Settings()
            return Settings(
                rangeNm = (m[K_RANGE] as? Float) ?: d.rangeNm,
                scale = (m[K_SCALE] as? Float) ?: d.scale,
                headingOffsetDeg = (m[K_OFFSET] as? Float) ?: d.headingOffsetDeg,
                showGround = (m[K_GROUND] as? Boolean) ?: d.showGround,
                paletteId = (m[K_PALETTE] as? String) ?: d.paletteId,
                skinId = (m[K_SKIN] as? String) ?: d.skinId,
                showSunMoon = (m[K_SUN_MOON] as? Boolean) ?: d.showSunMoon,
                askSightOnLaunch = (m[K_ASK_SIGHT] as? Boolean) ?: d.askSightOnLaunch,
                minElevationDeg = (m[K_MIN_EL] as? Float) ?: d.minElevationDeg,
                lowPower = (m[K_LOW_POWER] as? Boolean) ?: d.lowPower,
                cloudCheck = (m[K_CLOUDS] as? Boolean) ?: d.cloudCheck,
                hazeCheck = (m[K_HAZE] as? Boolean) ?: d.hazeCheck,
                allow3d = (m[K_ALLOW_3D] as? Boolean) ?: d.allow3d,
                showViewIn3d = (m[K_VIEW_3D] as? Boolean) ?: d.showViewIn3d,
                contactAlert = ContactAlert.entries.firstOrNull { it.id == m[K_ALERT] } ?: d.contactAlert,
                alertLong = (m[K_ALERT_LONG] as? Boolean) ?: d.alertLong,
            ).sanitized()
        }
    }
}

/** How the app tells you about a new contact. [id] is what's stored. */
enum class ContactAlert(val id: String) { OFF("off"), SOUND("sound"), VIBRATE("vibrate") }

private fun Float.finiteOr(d: Float) = if (isFinite()) this else d
