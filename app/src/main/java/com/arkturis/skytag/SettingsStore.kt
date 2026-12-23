package com.arkturis.skytag

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/**
 * Keeps [Settings] in the app's private storage (Jetpack DataStore). Only display choices and compass
 * calibration are stored; nothing about the user, their location or the device's identity. The file is
 * deleted with the app and excluded from backup and device transfer (see data_extraction_rules.xml).
 */
class SettingsStore(private val context: Context) {

    suspend fun load(): Settings = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }                 // unreadable file: start from defaults
        .map { prefs -> Settings.fromMap(prefs.asMap().mapKeys { it.key.name }) }
        .first()

    suspend fun save(s: Settings) {
        context.settingsDataStore.edit { p ->
            p[floatPreferencesKey(Settings.K_RANGE)] = s.rangeNm
            p[floatPreferencesKey(Settings.K_SCALE)] = s.scale
            p[floatPreferencesKey(Settings.K_MIN_EL)] = s.minElevationDeg
            p[floatPreferencesKey(Settings.K_OFFSET)] = s.headingOffsetDeg
            p[booleanPreferencesKey(Settings.K_GROUND)] = s.showGround
            p[booleanPreferencesKey(Settings.K_LOW_POWER)] = s.lowPower
            p[booleanPreferencesKey(Settings.K_CLOUDS)] = s.cloudCheck
            p[booleanPreferencesKey(Settings.K_HAZE)] = s.hazeCheck
            p[booleanPreferencesKey(Settings.K_ALLOW_3D)] = s.allow3d
            p[booleanPreferencesKey(Settings.K_VIEW_3D)] = s.showViewIn3d
            p[stringPreferencesKey(Settings.K_ALERT)] = s.contactAlert.id
            p[booleanPreferencesKey(Settings.K_ALERT_LONG)] = s.alertLong
            p[booleanPreferencesKey(Settings.K_SUN_MOON)] = s.showSunMoon
            p[booleanPreferencesKey(Settings.K_ASK_SIGHT)] = s.askSightOnLaunch
            p[stringPreferencesKey(Settings.K_PALETTE)] = s.paletteId
            p[stringPreferencesKey(Settings.K_SKIN)] = s.skinId
        }
    }

    suspend fun clear() {
        context.settingsDataStore.edit { it.clear() }
    }
}
