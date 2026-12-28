package com.abyssal.jellyfishwallpaper.engine

import kotlin.math.max
import kotlin.math.min

/**
 * 摺疊螢幕顯示型態分類，針對 Samsung Galaxy Z Fold 8 雙螢幕高精細 ASCII 網格最佳化：
 * - COVER_COMPACT：封面螢幕（5.5 吋、10:16、1972×1248），聚焦 2 隻精細 3D ASCII 水母。
 * - INNER_UNFOLDED：展開內頁（7.6 吋、4:3、2448×1848），左右對稱全景 4 隻以上高密度 3D ASCII 水母。
 */
enum class FoldDisplayMode {
    COVER_COMPACT,
    INNER_UNFOLDED
}

data class FoldDisplayProfile(
    val mode: FoldDisplayMode,
    val width: Int,
    val height: Int,
    val density: Float,
    val unfoldFactor: Float,
    val baseJellyfishCount: Int,
    val sparkleCount: Int,
    val baseCellDp: Float
) {
    val isUnfolded: Boolean
        get() = mode == FoldDisplayMode.INNER_UNFOLDED

    companion object {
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
                    baseJellyfishCount = 2,
                    sparkleCount = 14,
                    // 約 54~68 欄高精細 ASCII 網格，兼顧手機小屏可讀性與細膩度
                    baseCellDp = 6.2f
                )
                FoldDisplayMode.INNER_UNFOLDED -> FoldDisplayProfile(
                    mode = FoldDisplayMode.INNER_UNFOLDED,
                    width = safeW,
                    height = safeH,
                    density = safeDensity,
                    unfoldFactor = 1f,
                    baseJellyfishCount = 4,
                    sparkleCount = 24,
                    // 展開 4:3 螢幕約 105~125 欄，高度還原 Kurage Theme 精細字元密度
                    baseCellDp = 6.4f
                )
            }
        }
    }
}
