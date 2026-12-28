package com.abyssal.jellyfishwallpaper.model

import android.graphics.Color

/**
 * 忠實對齊使用者「Kurage Ocean Theme」的三款官方暗色預設，外加 AMOLED 極黑省電預設：
 * - KURAGE_HYBRID：Kurage（青藍 #67E8F9 ＋ 紫羅蘭 #A78BFA 雙色 ASCII 水母）
 * - KURAGE_AUTO：Kurage Auto（深海青藍 #5EEAD4 ／ #38BDF8 單色系 ASCII 水母）
 * - KURAGE_THINK：Kurage Think（深邃紫羅蘭 #A78BFA ／ #C4B5FD 單色系 ASCII 水母）
 * - KURAGE_AMOLED：AMOLED 極黑（純黑 #000000 底色＋高對比青紫雙色 ASCII 水母）
 */
enum class ThemePalette(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val bgTop: Int,
    val bgMid: Int,
    val bgBottom: Int,
    val gridColor: Int,
    val ambientGlowColor: Int,
    val primaryAsciiHigh: Int,
    val primaryAsciiMid: Int,
    val primaryAsciiLow: Int,
    val secondaryAsciiHigh: Int,
    val secondaryAsciiMid: Int,
    val secondaryAsciiLow: Int,
    val sparkleColor: Int,
    val materialPrimary: Int,
    val materialSecondary: Int,
    val materialTertiary: Int,
    val defaultAmoledBlack: Boolean = false
) {
    KURAGE_HYBRID(
        id = "kurage_hybrid",
        displayName = "Kurage",
        subtitle = "雙色深海 ASCII：青藍 #67E8F9 ＋ 紫羅蘭 #A78BFA",
        bgTop = Color.parseColor("#07090E"),
        bgMid = Color.parseColor("#080C14"),
        bgBottom = Color.parseColor("#05070B"),
        gridColor = Color.parseColor("#67E8F9"),
        ambientGlowColor = Color.parseColor("#5EEAD4"),
        primaryAsciiHigh = Color.parseColor("#CCFBF1"),
        primaryAsciiMid = Color.parseColor("#67E8F9"),
        primaryAsciiLow = Color.parseColor("#1B5A70"),
        secondaryAsciiHigh = Color.parseColor("#EDE9FE"),
        secondaryAsciiMid = Color.parseColor("#A78BFA"),
        secondaryAsciiLow = Color.parseColor("#44337A"),
        sparkleColor = Color.parseColor("#67E8F9"),
        materialPrimary = Color.parseColor("#67E8F9"),
        materialSecondary = Color.parseColor("#A78BFA"),
        materialTertiary = Color.parseColor("#5EEAD4")
    ),
    KURAGE_AUTO(
        id = "kurage_auto",
        displayName = "Kurage Auto",
        subtitle = "深海青藍 ASCII：薄荷青 #5EEAD4 ＋ 天青 #38BDF8",
        bgTop = Color.parseColor("#060A0F"),
        bgMid = Color.parseColor("#070E16"),
        bgBottom = Color.parseColor("#04070B"),
        gridColor = Color.parseColor("#5EEAD4"),
        ambientGlowColor = Color.parseColor("#38BDF8"),
        primaryAsciiHigh = Color.parseColor("#CFFAFE"),
        primaryAsciiMid = Color.parseColor("#5EEAD4"),
        primaryAsciiLow = Color.parseColor("#165A69"),
        secondaryAsciiHigh = Color.parseColor("#BAE6FD"),
        secondaryAsciiMid = Color.parseColor("#38BDF8"),
        secondaryAsciiLow = Color.parseColor("#14496E"),
        sparkleColor = Color.parseColor("#5EEAD4"),
        materialPrimary = Color.parseColor("#5EEAD4"),
        materialSecondary = Color.parseColor("#38BDF8"),
        materialTertiary = Color.parseColor("#67E8F9")
    ),
    KURAGE_THINK(
        id = "kurage_think",
        displayName = "Kurage Think",
        subtitle = "深邃紫羅蘭 ASCII：薰衣草紫 #A78BFA ＋ #C4B5FD",
        bgTop = Color.parseColor("#08070F"),
        bgMid = Color.parseColor("#0C0A18"),
        bgBottom = Color.parseColor("#05040A"),
        gridColor = Color.parseColor("#C4B5FD"),
        ambientGlowColor = Color.parseColor("#8B5CF6"),
        primaryAsciiHigh = Color.parseColor("#F3E8FF"),
        primaryAsciiMid = Color.parseColor("#C4B5FD"),
        primaryAsciiLow = Color.parseColor("#4C3882"),
        secondaryAsciiHigh = Color.parseColor("#DDD6FE"),
        secondaryAsciiMid = Color.parseColor("#A78BFA"),
        secondaryAsciiLow = Color.parseColor("#3D2B6E"),
        sparkleColor = Color.parseColor("#C4B5FD"),
        materialPrimary = Color.parseColor("#A78BFA"),
        materialSecondary = Color.parseColor("#C4B5FD"),
        materialTertiary = Color.parseColor("#8B5CF6")
    ),
    KURAGE_AMOLED(
        id = "kurage_amoled",
        displayName = "AMOLED 純黑",
        subtitle = "純黑像素省電底色＋高對比青紫雙色 ASCII",
        bgTop = Color.parseColor("#000000"),
        bgMid = Color.parseColor("#000000"),
        bgBottom = Color.parseColor("#000000"),
        gridColor = Color.parseColor("#67E8F9"),
        ambientGlowColor = Color.parseColor("#5EEAD4"),
        primaryAsciiHigh = Color.parseColor("#E0F2FE"),
        primaryAsciiMid = Color.parseColor("#5EEAD4"),
        primaryAsciiLow = Color.parseColor("#155E75"),
        secondaryAsciiHigh = Color.parseColor("#F3E8FF"),
        secondaryAsciiMid = Color.parseColor("#A78BFA"),
        secondaryAsciiLow = Color.parseColor("#4C1D95"),
        sparkleColor = Color.parseColor("#67E8F9"),
        materialPrimary = Color.parseColor("#5EEAD4"),
        materialSecondary = Color.parseColor("#A78BFA"),
        materialTertiary = Color.parseColor("#67E8F9"),
        defaultAmoledBlack = true
    );

    companion object {
        fun fromId(id: String?): ThemePalette {
            return entries.firstOrNull { it.id == id } ?: KURAGE_HYBRID
        }
    }
}
