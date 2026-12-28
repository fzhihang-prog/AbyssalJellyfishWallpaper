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
 * Kurage ASCII 動態桌布即時渲染與省電設定快照。
 */
data class WallpaperConfig(
    val palette: ThemePalette = ThemePalette.KURAGE_HYBRID,
    val asciiScale: Float = 1.0f,            // 0.75 (細緻高密度) .. 1.35 (復古大字元)
    val densityMultiplier: Float = 1.0f,     // 水母數量倍率 (0.5 .. 1.5)
    val swimSpeed: Float = 1.0f,             // 游動與脈動速度 (0.4 .. 1.6)
    val glowIntensity: Float = 1.0f,         // 螢光輝光強度 (0.5 .. 1.4)
    val enableGrid: Boolean = true,          // 終端機藍圖背景網格
    val enableSparkles: Boolean = true,      // 漂浮 ASCII 微粒 (::)
    val enableSwipeParallax: Boolean = true, // 主畫面滑頁視差
    val enableGyroParallax: Boolean = true,  // 陀螺儀 3D 傾角感應
    val gyroSensitivity: Float = 1.0f,
    val fpsCap: FpsCap = FpsCap.AUTO_120,
    val amoledPureBlack: Boolean = false,
    val batterySaverAutoThrottle: Boolean = true
) {
    fun isPureBlackBackground(): Boolean = amoledPureBlack || palette.defaultAmoledBlack
}
