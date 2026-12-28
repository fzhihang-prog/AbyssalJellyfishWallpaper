package com.abyssal.jellyfishwallpaper.ui

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.abyssal.jellyfishwallpaper.R
import com.abyssal.jellyfishwallpaper.data.WallpaperPreferences
import com.abyssal.jellyfishwallpaper.databinding.ActivityMainBinding
import com.abyssal.jellyfishwallpaper.engine.FoldDisplayMode
import com.abyssal.jellyfishwallpaper.engine.FoldDisplayProfile
import com.abyssal.jellyfishwallpaper.engine.GyroParallaxController
import com.abyssal.jellyfishwallpaper.model.FpsCap
import com.abyssal.jellyfishwallpaper.model.ThemePalette
import com.abyssal.jellyfishwallpaper.model.WallpaperConfig
import com.abyssal.jellyfishwallpaper.wallpaper.AbyssalWallpaperService
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 動態桌布即時預覽與進階設定主介面。
 * 整合 Jetpack WindowManager 偵測 Galaxy Z Fold 8 摺疊狀態，並提供一鍵套用為系統動態桌布。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferences: WallpaperPreferences
    private lateinit var gyroController: GyroParallaxController

    private var config: WallpaperConfig = WallpaperConfig()
    private var panelExpanded: Boolean = true
    private var hardwarePostureLabel: String = "自動偵測"
    private var latestProfile: FoldDisplayProfile? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = WallpaperPreferences(this)
        config = preferences.load()

        gyroController = GyroParallaxController(this) { tx, ty ->
            binding.previewView.setGyroTilt(tx, ty)
        }

        applySystemBarInsets()
        bindInitialState()
        bindListeners()
        observeFoldablePosture()
    }

    override fun onResume() {
        super.onResume()
        config = preferences.load()
        binding.previewView.setConfig(config)
        binding.previewView.startAnimation()
        if (config.enableGyroParallax) {
            gyroController.start()
        }
    }

    override fun onPause() {
        super.onPause()
        binding.previewView.stopAnimation()
        gyroController.stop()
    }

    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topBar.setPadding(
                binding.topBar.paddingLeft,
                bars.top + dpToPx(12),
                binding.topBar.paddingRight,
                binding.topBar.paddingBottom
            )
            binding.bottomSheetContainer.setPadding(
                binding.bottomSheetContainer.paddingLeft,
                binding.bottomSheetContainer.paddingTop,
                binding.bottomSheetContainer.paddingRight,
                bars.bottom + dpToPx(14)
            )
            insets
        }
    }

    private fun bindInitialState() {
        binding.previewView.setConfig(config)
        binding.previewView.onProfileChanged = { profile ->
            latestProfile = profile
            updateFoldStatusBadge()
        }

        selectPaletteButton(config.palette)
        selectFpsButton(config.fpsCap)

        binding.sliderDensity.value = config.densityMultiplier
        binding.sliderSpeed.value = config.swimSpeed
        binding.sliderGlow.value = config.glowIntensity
        binding.sliderGyro.value = config.gyroSensitivity

        binding.switchCaustics.isChecked = config.enableCaustics
        binding.switchMarineSnow.isChecked = config.enableMarineSnow
        binding.switchSwipeParallax.isChecked = config.enableSwipeParallax
        binding.switchGyroParallax.isChecked = config.enableGyroParallax
        binding.switchAmoledBlack.isChecked = config.amoledPureBlack
        binding.switchBatteryThrottle.isChecked = config.batterySaverAutoThrottle

        updateReadoutLabels()
    }

    private fun bindListeners() {
        binding.btnApplyWallpaper.setOnClickListener {
            launchSystemLiveWallpaperPicker()
        }

        binding.btnTogglePanel.setOnClickListener {
            panelExpanded = !panelExpanded
            binding.settingsScroll.visibility = if (panelExpanded) View.VISIBLE else View.GONE
            binding.btnTogglePanel.text = if (panelExpanded) {
                getString(R.string.action_hide_controls)
            } else {
                getString(R.string.action_show_controls)
            }
        }

        // 預覽模式切換：自動 / 模擬 Fold 8 封面 10:16 / 模擬 Fold 8 展開 4:3
        binding.toggleFoldPreview.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val forced = when (checkedId) {
                R.id.btnPreviewCover -> FoldDisplayMode.COVER_COMPACT
                R.id.btnPreviewUnfolded -> FoldDisplayMode.INNER_UNFOLDED
                else -> null
            }
            binding.previewView.setForcedFoldMode(forced)
        }

        // 4 組配色主題切換
        binding.togglePalette.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val selected = when (checkedId) {
                R.id.btnPaletteAmoled -> ThemePalette.AMOLED_MIDNIGHT
                R.id.btnPaletteCoral -> ThemePalette.CORAL_NEBULA
                R.id.btnPaletteArctic -> ThemePalette.ARCTIC_TRENCH
                else -> ThemePalette.ABYSSAL_BIOLUME
            }
            updateConfig { it.copy(palette = selected) }
        }

        // LTPO 幀率上限切換
        binding.toggleFps.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val cap = when (checkedId) {
                R.id.btnFps60 -> FpsCap.FPS_60
                R.id.btnFps30 -> FpsCap.FPS_30
                else -> FpsCap.AUTO_120
            }
            updateConfig { it.copy(fpsCap = cap) }
        }

        binding.sliderDensity.addOnChangeListener { _, value, fromUser ->
            if (fromUser) updateConfig { it.copy(densityMultiplier = value) }
        }
        binding.sliderSpeed.addOnChangeListener { _, value, fromUser ->
            if (fromUser) updateConfig { it.copy(swimSpeed = value) }
        }
        binding.sliderGlow.addOnChangeListener { _, value, fromUser ->
            if (fromUser) updateConfig { it.copy(glowIntensity = value) }
        }
        binding.sliderGyro.addOnChangeListener { _, value, fromUser ->
            if (fromUser) updateConfig { it.copy(gyroSensitivity = value) }
        }

        binding.switchCaustics.setOnCheckedChangeListener { _, checked ->
            updateConfig { it.copy(enableCaustics = checked) }
        }
        binding.switchMarineSnow.setOnCheckedChangeListener { _, checked ->
            updateConfig { it.copy(enableMarineSnow = checked) }
        }
        binding.switchSwipeParallax.setOnCheckedChangeListener { _, checked ->
            updateConfig { it.copy(enableSwipeParallax = checked) }
        }
        binding.switchGyroParallax.setOnCheckedChangeListener { _, checked ->
            updateConfig { it.copy(enableGyroParallax = checked) }
            if (checked) gyroController.start() else gyroController.stop()
        }
        binding.switchAmoledBlack.setOnCheckedChangeListener { _, checked ->
            updateConfig { it.copy(amoledPureBlack = checked) }
        }
        binding.switchBatteryThrottle.setOnCheckedChangeListener { _, checked ->
            updateConfig { it.copy(batterySaverAutoThrottle = checked) }
        }
    }

    private fun observeFoldablePosture() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity)
                    .windowLayoutInfo(this@MainActivity)
                    .collect { info ->
                        val foldFeature = info.displayFeatures
                            .filterIsInstance<FoldingFeature>()
                            .firstOrNull()
                        hardwarePostureLabel = when (foldFeature?.state) {
                            FoldingFeature.State.FLAT -> "完全展開（Flat）"
                            FoldingFeature.State.HALF_OPENED -> "半開懸停（Flex）"
                            else -> "單螢幕／封面模式"
                        }
                        updateFoldStatusBadge()
                    }
            }
        }
    }

    private fun updateConfig(transform: (WallpaperConfig) -> WallpaperConfig) {
        config = transform(config)
        preferences.save(config)
        binding.previewView.setConfig(config)
        updateReadoutLabels()
    }

    private fun selectPaletteButton(palette: ThemePalette) {
        val id = when (palette) {
            ThemePalette.ABYSSAL_BIOLUME -> R.id.btnPaletteAbyssal
            ThemePalette.AMOLED_MIDNIGHT -> R.id.btnPaletteAmoled
            ThemePalette.CORAL_NEBULA -> R.id.btnPaletteCoral
            ThemePalette.ARCTIC_TRENCH -> R.id.btnPaletteArctic
        }
        binding.togglePalette.check(id)
    }

    private fun selectFpsButton(cap: FpsCap) {
        val id = when (cap) {
            FpsCap.AUTO_120 -> R.id.btnFps120
            FpsCap.FPS_60 -> R.id.btnFps60
            FpsCap.FPS_30 -> R.id.btnFps30
        }
        binding.toggleFps.check(id)
    }

    private fun updateReadoutLabels() {
        binding.txtPaletteSubtitle.text = config.palette.subtitle
        binding.txtDensityValue.text = "${(config.densityMultiplier * 100).roundToInt()}%"
        binding.txtSpeedValue.text = "${String.format("%.1f", config.swimSpeed)}x"
        binding.txtGlowValue.text = "${(config.glowIntensity * 100).roundToInt()}%"
        binding.txtGyroValue.text = "${(config.gyroSensitivity * 100).roundToInt()}%"
        binding.sliderGyro.isEnabled = config.enableGyroParallax
        updateFoldStatusBadge()
    }

    private fun updateFoldStatusBadge() {
        val p = latestProfile
        val modeText = if (p == null) {
            "初始化構圖中"
        } else if (p.isUnfolded) {
            val count = (7 * config.densityMultiplier).roundToInt().coerceIn(2, 11)
            "展開全景模式（4:3 內頁｜${count} 隻水母）"
        } else {
            val count = (3 * config.densityMultiplier).roundToInt().coerceIn(2, 11)
            "封面聚焦模式（10:16 外屏｜${count} 隻水母）"
        }
        binding.txtFoldStatus.text = "$modeText  |  硬體姿態：$hardwarePostureLabel"
    }

    private fun launchSystemLiveWallpaperPicker() {
        val directIntent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this@MainActivity, AbyssalWallpaperService::class.java)
            )
        }
        try {
            startActivity(directIntent)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (_: Throwable) {
                Toast.makeText(
                    this,
                    getString(R.string.error_wallpaper_picker_unavailable),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).roundToInt()
    }
}
