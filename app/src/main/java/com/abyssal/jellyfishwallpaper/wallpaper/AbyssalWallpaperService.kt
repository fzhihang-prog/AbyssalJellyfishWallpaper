package com.abyssal.jellyfishwallpaper.wallpaper

import android.app.WallpaperColors
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import com.abyssal.jellyfishwallpaper.data.WallpaperPreferences
import com.abyssal.jellyfishwallpaper.engine.AbyssalRenderer
import com.abyssal.jellyfishwallpaper.engine.GyroParallaxController
import com.abyssal.jellyfishwallpaper.engine.PowerStateMonitor
import com.abyssal.jellyfishwallpaper.model.WallpaperConfig

/**
 * Android 原生動態桌布服務（Abyssal Biolume）。
 *
 * 完整支援：
 * - Samsung Galaxy Z Fold 8 封面螢幕（10:16）與展開內頁螢幕（4:3）即時切換構圖
 * - Material You 動態取色（onComputeColors + notifyColorsChanged）
 * - 主畫面滑頁視差（onOffsetsChanged）＋陀螺儀 3D 景深
 * - LTPO AMOLED 螢幕動態更新率請求（Surface.setFrameRate）與低電量自動降載
 */
class AbyssalWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AbyssalEngine()

    inner class AbyssalEngine : Engine(), Choreographer.FrameCallback,
        SharedPreferences.OnSharedPreferenceChangeListener {

        private val renderer = AbyssalRenderer()
        private lateinit var preferences: WallpaperPreferences
        private lateinit var gyroController: GyroParallaxController
        private lateinit var powerMonitor: PowerStateMonitor

        private var config: WallpaperConfig = WallpaperConfig()
        private var visible: Boolean = false
        private var surfaceValid: Boolean = false
        private var lastFrameNanos: Long = 0L
        private var lastRenderNanos: Long = 0L
        private var appliedFrameRate: Float = -1f

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            preferences = WallpaperPreferences(this@AbyssalWallpaperService)
            config = preferences.load()
            renderer.updateConfig(config)

            gyroController = GyroParallaxController(this@AbyssalWallpaperService) { tx, ty ->
                renderer.setGyroTilt(tx, ty)
            }
            powerMonitor = PowerStateMonitor(this@AbyssalWallpaperService) { lowPower ->
                applyPowerAndFrameRate()
            }

            preferences.registerListener(this)
            powerMonitor.start()
            setOffsetNotificationsEnabled(true)
            applyPowerAndFrameRate()
        }

        override fun onDestroy() {
            super.onDestroy()
            stopFrameLoop()
            gyroController.stop()
            powerMonitor.stop()
            preferences.unregisterListener(this)
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceValid = true
            appliedFrameRate = -1f
            applyPowerAndFrameRate()
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceValid = width > 0 && height > 0
            val density = resources.displayMetrics.density
            renderer.updateSurface(width, height, density)
            appliedFrameRate = -1f
            applyPowerAndFrameRate()
            if (visible && surfaceValid) {
                drawImmediateFrame()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            surfaceValid = false
            stopFrameLoop()
            gyroController.stop()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                config = preferences.load()
                renderer.updateConfig(config)
                applyPowerAndFrameRate()
                updateGyroState()
                startFrameLoop()
            } else {
                stopFrameLoop()
                gyroController.stop()
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            super.onOffsetsChanged(
                xOffset,
                yOffset,
                xOffsetStep,
                yOffsetStep,
                xPixelOffset,
                yPixelOffset
            )
            renderer.setSwipeOffset(xOffset)
        }

        override fun onComputeColors(): WallpaperColors {
            val palette = config.palette
            val primary = Color.valueOf(palette.materialPrimary)
            val secondary = Color.valueOf(palette.materialSecondary)
            val tertiary = Color.valueOf(palette.materialTertiary)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                WallpaperColors(
                    primary,
                    secondary,
                    tertiary,
                    WallpaperColors.HINT_SUPPORTS_DARK_THEME
                )
            } else {
                WallpaperColors(primary, secondary, tertiary)
            }
        }

        override fun onSharedPreferenceChanged(
            sharedPreferences: SharedPreferences?,
            key: String?
        ) {
            val previousPalette = config.palette
            config = preferences.load()
            renderer.updateConfig(config)
            applyPowerAndFrameRate()
            updateGyroState()

            if (previousPalette != config.palette) {
                notifyColorsChanged()
            }
            if (visible && surfaceValid) {
                drawImmediateFrame()
            }
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!visible || !surfaceValid) return

            val targetFps = effectiveTargetFps()
            val minIntervalNanos = (1_000_000_000L / targetFps).toLong()

            if (lastRenderNanos == 0L || (frameTimeNanos - lastRenderNanos) >= (minIntervalNanos - 1_200_000L)) {
                val deltaSec = if (lastFrameNanos == 0L) {
                    1f / targetFps
                } else {
                    (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
                }
                lastFrameNanos = frameTimeNanos
                lastRenderNanos = frameTimeNanos
                drawFrame(deltaSec)
            }

            Choreographer.getInstance().postFrameCallback(this)
        }

        private fun startFrameLoop() {
            stopFrameLoop()
            lastFrameNanos = 0L
            lastRenderNanos = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }

        private fun stopFrameLoop() {
            Choreographer.getInstance().removeFrameCallback(this)
        }

        private fun updateGyroState() {
            val throttle = isLowPowerThrottled()
            if (visible && config.enableGyroParallax && !throttle) {
                gyroController.start()
            } else {
                gyroController.stop()
            }
        }

        private fun isLowPowerThrottled(): Boolean {
            return config.batterySaverAutoThrottle && powerMonitor.isLowPowerActive()
        }

        private fun effectiveTargetFps(): Float {
            return if (isLowPowerThrottled()) {
                minOf(config.fpsCap.fps, 30).toFloat()
            } else {
                config.fpsCap.fps.toFloat()
            }
        }

        private fun applyPowerAndFrameRate() {
            renderer.setLowPowerThrottled(isLowPowerThrottled())
            updateGyroState()
            applySurfaceFrameRate(effectiveTargetFps())
        }

        private fun applySurfaceFrameRate(targetFps: Float) {
            if (!surfaceValid || appliedFrameRate == targetFps) return
            val surface = surfaceHolder?.surface ?: return
            if (!surface.isValid) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    surface.setFrameRate(
                        targetFps,
                        Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                        Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                    )
                    appliedFrameRate = targetFps
                } catch (_: Throwable) {
                    // 某些裝置或預覽 Surface 不支援 seamless 切換時忽略即可
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    surface.setFrameRate(targetFps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                    appliedFrameRate = targetFps
                } catch (_: Throwable) {
                    // 忽略不支援情形
                }
            }
        }

        private fun drawImmediateFrame() {
            drawFrame(1f / effectiveTargetFps())
        }

        private fun drawFrame(deltaSeconds: Float) {
            val holder = surfaceHolder ?: return
            var canvas: Canvas? = null
            try {
                canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    holder.lockHardwareCanvas()
                } else {
                    holder.lockCanvas()
                }
                if (canvas != null) {
                    renderer.renderFrame(canvas, deltaSeconds)
                }
            } catch (_: Throwable) {
                // 若 Surface 正於摺疊切換中短暫釋放，略過此影格等待下一次回呼
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Throwable) {
                        // 忽略 Surface 已銷毀時之例外
                    }
                }
            }
        }
    }
}
