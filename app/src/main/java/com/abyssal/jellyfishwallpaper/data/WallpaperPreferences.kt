package com.abyssal.jellyfishwallpaper.data

import android.content.Context
import android.content.SharedPreferences
import com.abyssal.jellyfishwallpaper.model.FpsCap
import com.abyssal.jellyfishwallpaper.model.ThemePalette
import com.abyssal.jellyfishwallpaper.model.WallpaperConfig

/**
 * 管理動態桌布設定持久化，並通知 WallpaperService 與預覽畫面即時套用變更。
 */
class WallpaperPreferences(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): WallpaperConfig {
        return WallpaperConfig(
            palette = ThemePalette.fromId(prefs.getString(KEY_PALETTE, ThemePalette.ABYSSAL_BIOLUME.id)),
            densityMultiplier = prefs.getFloat(KEY_DENSITY, 1.0f).coerceIn(0.5f, 1.5f),
            swimSpeed = prefs.getFloat(KEY_SPEED, 1.0f).coerceIn(0.4f, 1.6f),
            glowIntensity = prefs.getFloat(KEY_GLOW, 1.0f).coerceIn(0.5f, 1.4f),
            enableCaustics = prefs.getBoolean(KEY_CAUSTICS, true),
            enableMarineSnow = prefs.getBoolean(KEY_MARINE_SNOW, true),
            enableSwipeParallax = prefs.getBoolean(KEY_SWIPE_PARALLAX, true),
            enableGyroParallax = prefs.getBoolean(KEY_GYRO_PARALLAX, true),
            gyroSensitivity = prefs.getFloat(KEY_GYRO_SENSITIVITY, 1.0f).coerceIn(0.3f, 1.5f),
            fpsCap = FpsCap.fromId(prefs.getString(KEY_FPS_CAP, FpsCap.AUTO_120.id)),
            amoledPureBlack = prefs.getBoolean(KEY_AMOLED_BLACK, false),
            batterySaverAutoThrottle = prefs.getBoolean(KEY_BATTERY_THROTTLE, true)
        )
    }

    fun save(config: WallpaperConfig) {
        prefs.edit()
            .putString(KEY_PALETTE, config.palette.id)
            .putFloat(KEY_DENSITY, config.densityMultiplier)
            .putFloat(KEY_SPEED, config.swimSpeed)
            .putFloat(KEY_GLOW, config.glowIntensity)
            .putBoolean(KEY_CAUSTICS, config.enableCaustics)
            .putBoolean(KEY_MARINE_SNOW, config.enableMarineSnow)
            .putBoolean(KEY_SWIPE_PARALLAX, config.enableSwipeParallax)
            .putBoolean(KEY_GYRO_PARALLAX, config.enableGyroParallax)
            .putFloat(KEY_GYRO_SENSITIVITY, config.gyroSensitivity)
            .putString(KEY_FPS_CAP, config.fpsCap.id)
            .putBoolean(KEY_AMOLED_BLACK, config.amoledPureBlack)
            .putBoolean(KEY_BATTERY_THROTTLE, config.batterySaverAutoThrottle)
            .apply()
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "abyssal_jellyfish_prefs"
        const val KEY_PALETTE = "palette"
        const val KEY_DENSITY = "density"
        const val KEY_SPEED = "speed"
        const val KEY_GLOW = "glow"
        const val KEY_CAUSTICS = "caustics"
        const val KEY_MARINE_SNOW = "marine_snow"
        const val KEY_SWIPE_PARALLAX = "swipe_parallax"
        const val KEY_GYRO_PARALLAX = "gyro_parallax"
        const val KEY_GYRO_SENSITIVITY = "gyro_sensitivity"
        const val KEY_FPS_CAP = "fps_cap"
        const val KEY_AMOLED_BLACK = "amoled_pure_black"
        const val KEY_BATTERY_THROTTLE = "battery_throttle"
    }
}
