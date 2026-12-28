package com.abyssal.jellyfishwallpaper.model

/**
 * LTPO AMOLED 螢幕的目標更新率上限設定。
 */
enum class FpsCap(val id: String, val fps: Int, val label: String) {
    AUTO_120("auto_120", 120, "120Hz 流暢"),
    FPS_60("fps_60", 60, "60Hz 均衡"),
    FPS_30("fps_30", 30, "30Hz 省電");

    companion object {
        fun fromId(id: String?): FpsCap {
            return entries.firstOrNull { it.id == id } ?: AUTO_120
        }
    }
}

/**
 * 動態桌布即時渲染與省電設定快照。
 */
data class WallpaperConfig(
    val palette: ThemePalette = ThemePalette.ABYSSAL_BIOLUME,
    val densityMultiplier: Float = 1.0f,
    val swimSpeed: Float = 1.0f,
    val glowIntensity: Float = 1.0f,
    val enableCaustics: Boolean = true,
    val enableMarineSnow: Boolean = true,
    val enableSwipeParallax: Boolean = true,
    val enableGyroParallax: Boolean = true,
    val gyroSensitivity: Float = 1.0f,
    val fpsCap: FpsCap = FpsCap.AUTO_120,
    val amoledPureBlack: Boolean = false,
    val batterySaverAutoThrottle: Boolean = true
) {
    /**
     * 判斷目前是否應呈現 AMOLED 純黑底色。
     */
    fun isPureBlackBackground(): Boolean = amoledPureBlack || palette.defaultAmoledBlack
}
