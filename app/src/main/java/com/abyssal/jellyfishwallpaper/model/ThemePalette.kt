package com.abyssal.jellyfishwallpaper.model

import android.graphics.Color

/**
 * 深海生物發光配色主題，預設忠實還原 Antigravity「Abyssal Biolume」風格，
 * 並針對 Galaxy Z Fold 8 Dynamic LTPO AMOLED 2X 螢幕調校高對比與低功耗表現。
 */
enum class ThemePalette(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val bgTop: Int,
    val bgMid: Int,
    val bgBottom: Int,
    val jellyColors: IntArray,
    val causticColor: Int,
    val snowColor: Int,
    val materialPrimary: Int,
    val materialSecondary: Int,
    val materialTertiary: Int,
    val defaultAmoledBlack: Boolean = false
) {
    ABYSSAL_BIOLUME(
        id = "abyssal_biolume",
        displayName = "Abyssal Biolume",
        subtitle = "經典深海生物光：青藍、珊瑚粉與紫羅蘭",
        bgTop = Color.parseColor("#041022"),
        bgMid = Color.parseColor("#030A18"),
        bgBottom = Color.parseColor("#01040B"),
        jellyColors = intArrayOf(
            Color.parseColor("#2EE8D6"), // Aqua 青藍
            Color.parseColor("#FF6B9D"), // Coral-Pink 珊瑚粉
            Color.parseColor("#9B6BFF")  // Violet 紫羅蘭
        ),
        causticColor = Color.parseColor("#42E8E0"),
        snowColor = Color.parseColor("#B8F7FF"),
        materialPrimary = Color.parseColor("#2EE8D6"),
        materialSecondary = Color.parseColor("#FF6B9D"),
        materialTertiary = Color.parseColor("#9B6BFF")
    ),
    AMOLED_MIDNIGHT(
        id = "amoled_midnight",
        displayName = "AMOLED 極黑深淵",
        subtitle = "純黑像素省電底色＋高對比霓虹水母",
        bgTop = Color.parseColor("#000000"),
        bgMid = Color.parseColor("#02050B"),
        bgBottom = Color.parseColor("#000000"),
        jellyColors = intArrayOf(
            Color.parseColor("#00F5D4"), // Electric Aqua
            Color.parseColor("#FF4D8D"), // Neon Coral
            Color.parseColor("#8B5CF6")  // Electric Violet
        ),
        causticColor = Color.parseColor("#22D3EE"),
        snowColor = Color.parseColor("#A5F3FC"),
        materialPrimary = Color.parseColor("#00F5D4"),
        materialSecondary = Color.parseColor("#FF4D8D"),
        materialTertiary = Color.parseColor("#8B5CF6"),
        defaultAmoledBlack = true
    ),
    CORAL_NEBULA(
        id = "coral_nebula",
        displayName = "珊瑚紫光海溝",
        subtitle = "深紫靛夜色＋暖珊瑚粉與薰衣草光暈",
        bgTop = Color.parseColor("#110722"),
        bgMid = Color.parseColor("#090416"),
        bgBottom = Color.parseColor("#030109"),
        jellyColors = intArrayOf(
            Color.parseColor("#FF6B9D"), // Coral-Pink
            Color.parseColor("#FF9E7D"), // Warm Peach Coral
            Color.parseColor("#C084FC")  // Soft Violet
        ),
        causticColor = Color.parseColor("#D8B4FE"),
        snowColor = Color.parseColor("#FBCFE8"),
        materialPrimary = Color.parseColor("#FF6B9D"),
        materialSecondary = Color.parseColor("#C084FC"),
        materialTertiary = Color.parseColor("#FF9E7D")
    ),
    ARCTIC_TRENCH(
        id = "arctic_trench",
        displayName = "極光冰藍深海",
        subtitle = "極地深海湛藍＋冰青與薄荷微光",
        bgTop = Color.parseColor("#031726"),
        bgMid = Color.parseColor("#020D1A"),
        bgBottom = Color.parseColor("#01050C"),
        jellyColors = intArrayOf(
            Color.parseColor("#38F9D7"), // Biolume Mint
            Color.parseColor("#38BDF8"), // Deep Sky Cyan
            Color.parseColor("#818CF8")  // Abyssal Indigo
        ),
        causticColor = Color.parseColor("#67E8F9"),
        snowColor = Color.parseColor("#CFFAFE"),
        materialPrimary = Color.parseColor("#38F9D7"),
        materialSecondary = Color.parseColor("#38BDF8"),
        materialTertiary = Color.parseColor("#818CF8")
    );

    companion object {
        fun fromId(id: String?): ThemePalette {
            return entries.firstOrNull { it.id == id } ?: ABYSSAL_BIOLUME
        }
    }
}
