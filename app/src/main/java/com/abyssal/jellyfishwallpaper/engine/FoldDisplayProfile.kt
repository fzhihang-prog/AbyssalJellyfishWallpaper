package com.abyssal.jellyfishwallpaper.engine

import kotlin.math.max
import kotlin.math.min

/**
 * 摺疊螢幕顯示型態分類，特別針對 Samsung Galaxy Z Fold 8 雙螢幕最佳化：
 * - COVER_COMPACT：封面螢幕（5.5 吋、10:16、1972×1248）與一般直向手機，聚焦精緻構圖。
 * - INNER_UNFOLDED：展開內頁大螢幕（7.6 吋、4:3、2448×1848）與平板，全景深海多水母構圖。
 */
enum class FoldDisplayMode {
    COVER_COMPACT,
    INNER_UNFOLDED
}

/**
 * 根據實際 Surface 尺寸與像素密度計算當前摺疊構圖參數。
 */
data class FoldDisplayProfile(
    val mode: FoldDisplayMode,
    val width: Int,
    val height: Int,
    val density: Float,
    val unfoldFactor: Float,
    val baseJellyfishCount: Int,
    val causticRayCount: Int,
    val marineSnowCount: Int,
    val scaleFactor: Float
) {
    val isUnfolded: Boolean
        get() = mode == FoldDisplayMode.INNER_UNFOLDED

    companion object {
        /**
         * 由寬高與像素密度自動判斷封面螢幕或展開內頁螢幕。
         * Galaxy Z Fold 8 封面比例為 10:16（短/長 ≈ 0.625），展開內頁為 4:3（短/長 = 0.75，且 sw ≥ 600dp）。
         */
        fun fromSurface(
            width: Int,
            height: Int,
            density: Float,
            forcedMode: FoldDisplayMode? = null
        ): FoldDisplayProfile {
            val safeW = max(width, 1)
            val safeH = max(height, 1)
            val safeDensity = max(density, 1f)
            val minDim = min(safeW, safeH).toFloat()
            val maxDim = max(safeW, safeH).toFloat()
            val aspectShortOverLong = minDim / maxDim
            val smallestWidthDp = minDim / safeDensity

            val mode = forcedMode ?: if (smallestWidthDp >= 560f || aspectShortOverLong >= 0.70f) {
                FoldDisplayMode.INNER_UNFOLDED
            } else {
                FoldDisplayMode.COVER_COMPACT
            }

            return when (mode) {
                FoldDisplayMode.COVER_COMPACT -> FoldDisplayProfile(
                    mode = FoldDisplayMode.COVER_COMPACT,
                    width = safeW,
                    height = safeH,
                    density = safeDensity,
                    unfoldFactor = 0f,
                    baseJellyfishCount = 3,
                    causticRayCount = 5,
                    marineSnowCount = 46,
                    scaleFactor = (minDim / 1080f).coerceIn(0.65f, 1.35f)
                )
                FoldDisplayMode.INNER_UNFOLDED -> FoldDisplayProfile(
                    mode = FoldDisplayMode.INNER_UNFOLDED,
                    width = safeW,
                    height = safeH,
                    density = safeDensity,
                    unfoldFactor = 1f,
                    baseJellyfishCount = 7,
                    causticRayCount = 9,
                    marineSnowCount = 86,
                    scaleFactor = (minDim / 1500f).coerceIn(0.78f, 1.45f)
                )
            }
        }
    }
}
