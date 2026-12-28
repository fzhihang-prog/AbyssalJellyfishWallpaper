package com.abyssal.jellyfishwallpaper.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import com.abyssal.jellyfishwallpaper.model.ThemePalette
import com.abyssal.jellyfishwallpaper.model.WallpaperConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Kurage Ocean Theme 即時 ASCII Art 水母動態渲染引擎。
 *
 * 忠實重現使用者設計的 Kurage Theme 視覺語言：
 * 1. 深海暗底搭配精密終端藍圖網格（每 4×4 ASCII 字元格對齊一條細線）。
 * 2. 即時將立體脈動的半透明水母傘膜、內部發光器官、裙邊與流體觸手光柵化至單寬字元密度場，
 *    依亮度精準映射為 ASCII 字元階梯 ` .:;to%SX#8@`。
 * 3. 在 Fold 8 展開 4:3 大螢幕上呈現左右兩側對稱構圖（中央留白保護摺痕與桌面小工具），
 *    在封面 10:16 螢幕上聚焦優雅漂浮的雙水母構圖。
 * 4. 預配置密度與色彩陣列緩衝區，確保 120Hz LTPO 更新率下近乎零 GC 壓力。
 */
class AbyssalRenderer {

    private data class AsciiJellyfish(
        val id: Int,
        var normX: Float,          // 歸一化中心 X (0..1)
        var normY: Float,          // 歸一化中心 Y (0..1)
        val anchorX: Float,        // 展開模式目標水平錨點（維持左右平衡構圖）
        val anchorY: Float,        // 基礎垂直錨點
        val depthLayer: Int,       // 0 = 遠景, 1 = 中景, 2 = 近景
        val sizeRatio: Float,      // 相對於螢幕短邊之傘膜半徑比例
        val colorChannel: Float,   // 0f = 主色(青藍), 1f = 副色(紫羅蘭)
        var phase: Float,          // 傘膜脈動相位
        val pulseFreq: Float,      // 脈動頻率 (Hz)
        val baseTiltDeg: Float,    // 基礎斜角（水母自然斜向漂浮）
        val swimOrbitX: Float,     // 水平漂浮振幅
        val swimOrbitY: Float,     // 垂直浮沉振幅
        val orbitSpeed: Float,     // 漂浮週期速度
        val tentacleCount: Int,    // 觸手條數
        val unfoldedOnly: Boolean, // 僅在展開 4:3 或高密度時平順浮現
        var visibilityAlpha: Float
    )

    private data class AsciiSparkle(
        var normX: Float,
        var normY: Float,
        val depth: Float,
        val vx: Float,
        val vy: Float,
        val phase: Float,
        val speed: Float,
        val isSecondaryColor: Boolean,
        val cluster2x2: Boolean
    )

    private val jellyfishPool = ArrayList<AsciiJellyfish>(MAX_JELLYFISH)
    private val sparkles = ArrayList<AsciiSparkle>(MAX_SPARKLES)

    private var config: WallpaperConfig = WallpaperConfig()
    private var profile: FoldDisplayProfile = FoldDisplayProfile.fromSurface(1248, 1972, 3f)
    private var isLowPowerThrottled: Boolean = false

    private var elapsedSeconds: Float = 0f
    private var targetSwipeOffset: Float = 0.5f
    private var smoothSwipeOffset: Float = 0.5f
    private var targetGyroX: Float = 0f
    private var targetGyroY: Float = 0f
    private var smoothGyroX: Float = 0f
    private var smoothGyroY: Float = 0f

    // ASCII 密度場緩衝區（避免影格間配置記憶體）
    private var gridCols: Int = 0
    private var gridRows: Int = 0
    private var cellW: Float = 24f
    private var cellH: Float = 30f
    private var densityBuf = FloatArray(1)
    private var colorMixBuf = FloatArray(1)
    private var shimmerBuf = FloatArray(1)

    // 快取背景漸層
    private var cachedWidth: Int = 0
    private var cachedHeight: Int = 0
    private var cachedPaletteId: String = ""
    private var cachedPureBlack: Boolean = false
    private var cachedAsciiScale: Float = -1f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ambientGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val asciiGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val asciiTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    init {
        initSceneEntities()
    }

    private fun initSceneEntities() {
        jellyfishPool.clear()
        // 精心參照 Kurage Theme 雙側構圖（左主水母＋左下伴隨水母、右主水母＋右上遠景水母）
        val presets = arrayOf(
            // 封面與展開皆顯示的核心水母（左前青藍主水母＋右下紫羅蘭伴隨水母）
            PresetJelly(0.24f, 0.38f, 2, 0.145f, 0.0f, 18f, 0.040f, 0.065f, 0.24f, 7, false),
            PresetJelly(0.74f, 0.62f, 1, 0.125f, 1.0f, -20f, 0.045f, 0.060f, 0.21f, 6, false),
            // Fold 8 展開 4:3 全景自動顯現的對稱水母群（左下方紫羅蘭、右上方紫羅蘭遠景、右側青藍主水母）
            PresetJelly(0.78f, 0.36f, 2, 0.142f, 0.0f, -26f, 0.042f, 0.062f, 0.22f, 7, true),
            PresetJelly(0.22f, 0.68f, 1, 0.118f, 1.0f, 14f, 0.036f, 0.058f, 0.26f, 6, true),
            PresetJelly(0.67f, 0.19f, 0, 0.088f, 1.0f, -12f, 0.030f, 0.045f, 0.19f, 5, true),
            PresetJelly(0.36f, 0.20f, 0, 0.082f, 0.0f, 16f, 0.032f, 0.048f, 0.20f, 5, true)
        )

        presets.forEachIndexed { idx, p ->
            jellyfishPool.add(
                AsciiJellyfish(
                    id = idx,
                    normX = p.anchorX,
                    normY = p.anchorY,
                    anchorX = p.anchorX,
                    anchorY = p.anchorY,
                    depthLayer = p.depthLayer,
                    sizeRatio = p.sizeRatio,
                    colorChannel = p.colorChannel,
                    phase = (idx * 1.45f) % TWO_PI,
                    pulseFreq = 0.29f + (idx % 3) * 0.045f,
                    baseTiltDeg = p.baseTiltDeg,
                    swimOrbitX = p.swimOrbitX,
                    swimOrbitY = p.swimOrbitY,
                    orbitSpeed = p.orbitSpeed,
                    tentacleCount = p.tentacleCount,
                    unfoldedOnly = p.unfoldedOnly,
                    visibilityAlpha = if (p.unfoldedOnly) 0f else 1f
                )
            )
        }
        jellyfishPool.sortBy { it.depthLayer }

        sparkles.clear()
        for (i in 0 until MAX_SPARKLES) {
            val depth = 0.35f + ((i * 37) % 100) / 100f * 0.65f
            sparkles.add(
                AsciiSparkle(
                    normX = ((i * 29 + 11) % 94 + 3) / 100f,
                    normY = ((i * 53 + 7) % 92 + 4) / 100f,
                    depth = depth,
                    vx = (((i * 19) % 21) - 10) * 0.00055f,
                    vy = -(0.003f + depth * 0.006f),
                    phase = (i * 1.37f) % TWO_PI,
                    speed = 0.7f + (i % 4) * 0.35f,
                    isSecondaryColor = i % 3 == 0,
                    cluster2x2 = i % 2 == 0
                )
            )
        }
    }

    fun updateConfig(newConfig: WallpaperConfig) {
        val scaleChanged = abs(this.config.asciiScale - newConfig.asciiScale) > 0.005f
        this.config = newConfig
        if (scaleChanged && profile.width > 0 && profile.height > 0) {
            rebuildGridBuffers()
        }
    }

    fun updateSurface(
        width: Int,
        height: Int,
        density: Float,
        forcedMode: FoldDisplayMode? = null
    ) {
        if (width <= 0 || height <= 0) return
        this.profile = FoldDisplayProfile.fromSurface(width, height, density, forcedMode)
        rebuildStaticShadersIfNeeded()
        rebuildGridBuffers()
    }

    fun setSwipeOffset(xOffset: Float) {
        targetSwipeOffset = xOffset.coerceIn(0f, 1f)
    }

    fun setGyroTilt(tiltX: Float, tiltY: Float) {
        targetGyroX = tiltX.coerceIn(-1f, 1f)
        targetGyroY = tiltY.coerceIn(-1f, 1f)
    }

    fun setLowPowerThrottled(throttled: Boolean) {
        isLowPowerThrottled = throttled
    }

    fun currentProfile(): FoldDisplayProfile = profile

    fun renderFrame(canvas: Canvas, deltaSeconds: Float) {
        val dt = deltaSeconds.coerceIn(0.001f, 0.06f)
        val speedScale = config.swimSpeed * (if (isLowPowerThrottled) 0.72f else 1f)
        elapsedSeconds += dt * speedScale

        val lerpRate = (dt * 4.5f).coerceAtMost(1f)
        smoothSwipeOffset += (targetSwipeOffset - smoothSwipeOffset) * lerpRate
        smoothGyroX += (targetGyroX - smoothGyroX) * lerpRate
        smoothGyroY += (targetGyroY - smoothGyroY) * lerpRate

        rebuildStaticShadersIfNeeded()
        if (gridCols <= 0 || gridRows <= 0) {
            rebuildGridBuffers()
        }

        updateEntities(dt * speedScale)

        val w = profile.width.toFloat()
        val h = profile.height.toFloat()

        // 1. 深海終端暗底漸層（支援 AMOLED 純黑）
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // 2. 極柔和環境深海微光（AMOLED 純黑時保持極低調以省電）
        if (!config.isPureBlackBackground()) {
            canvas.drawRect(0f, 0f, w, h, ambientGlowPaint)
        }

        // 3. 精密終端機藍圖網格（對齊 4×4 ASCII 字元方格，支援視差微移）
        if (config.enableGrid) {
            drawTerminalGrid(canvas, w, h)
        }

        // 4. 清空 ASCII 密度場並光柵化漂浮微粒與所有水母
        clearAsciiBuffers()
        if (config.enableSparkles) {
            rasterizeSparkles()
        }
        rasterizeAllJellyfish()

        // 5. 將密度場渲染為帶微幅螢光輝光的單寬 ASCII 字元矩陣
        drawAsciiField(canvas)
    }

    private fun rebuildGridBuffers() {
        val w = profile.width.toFloat()
        val h = profile.height.toFloat()
        if (w <= 0f || h <= 0f) return

        val scale = config.asciiScale.coerceIn(0.75f, 1.35f)
        cachedAsciiScale = scale

        val targetCellH = (profile.baseCellDp * profile.density * scale).coerceIn(14f, 64f)
        val targetCellW = targetCellH * 0.66f

        gridCols = max(18, floor(w / targetCellW).toInt()).coerceAtMost(140)
        gridRows = max(24, floor(h / targetCellH).toInt()).coerceAtMost(160)
        cellW = w / gridCols.toFloat()
        cellH = h / gridRows.toFloat()

        val total = gridCols * gridRows
        if (densityBuf.size != total) {
            densityBuf = FloatArray(total)
            colorMixBuf = FloatArray(total)
            shimmerBuf = FloatArray(total)
        }

        // 設定單寬字體大小，略大於格寬使字元呈現緊密精緻的終端 ASCII 質感
        asciiTextPaint.textSize = cellH * 0.94f
    }

    private fun rebuildStaticShadersIfNeeded() {
        val w = profile.width
        val h = profile.height
        val pureBlack = config.isPureBlackBackground()
        val palette = config.palette
        if (w == cachedWidth && h == cachedHeight && palette.id == cachedPaletteId && pureBlack == cachedPureBlack) {
            return
        }
        cachedWidth = w
        cachedHeight = h
        cachedPaletteId = palette.id
        cachedPureBlack = pureBlack

        val topColor = if (pureBlack) Color.BLACK else palette.bgTop
        val midColor = if (pureBlack) Color.BLACK else palette.bgMid
        val bottomColor = if (pureBlack) Color.BLACK else palette.bgBottom

        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(topColor, midColor, bottomColor),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )

        val glowR = max(w, h) * 0.72f
        val gCol = palette.ambientGlowColor
        ambientGlowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.44f, glowR,
            intArrayOf(
                Color.argb(26, Color.red(gCol), Color.green(gCol), Color.blue(gCol)),
                Color.argb(10, Color.red(gCol), Color.green(gCol), Color.blue(gCol)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun updateEntities(dt: Float) {
        val baseCount = profile.baseJellyfishCount
        val targetCount = (baseCount * config.densityMultiplier).roundToInt()
            .coerceIn(1, MAX_JELLYFISH)

        var activeCover = 0
        var activeExtra = 0
        val extraQuota = (targetCount - 2).coerceAtLeast(0)

        for (j in jellyfishPool) {
            val shouldShow = if (!j.unfoldedOnly) {
                activeCover++
                activeCover <= targetCount
            } else {
                val show = activeExtra < extraQuota
                if (show) activeExtra++
                show
            }

            val targetAlpha = if (shouldShow) 1f else 0f
            j.visibilityAlpha += (targetAlpha - j.visibilityAlpha) * (dt * 2.4f).coerceAtMost(1f)

            // 推進水母傘膜脈動週期與優雅漂浮軌跡
            j.phase = (j.phase + dt * j.pulseFreq * TWO_PI) % TWO_PI
            val orbitT = elapsedSeconds * j.orbitSpeed + j.id * 1.7f

            // 封面模式集中於中央偏上下；展開模式呈現 Kurage 左右雙側全景構圖
            val targetAnchorX = if (profile.isUnfolded) {
                j.anchorX
            } else {
                when (j.id) {
                    0 -> 0.44f
                    1 -> 0.62f
                    else -> j.anchorX
                }
            }
            val targetAnchorY = if (profile.isUnfolded) {
                j.anchorY
            } else {
                when (j.id) {
                    0 -> 0.34f
                    1 -> 0.68f
                    else -> j.anchorY
                }
            }

            val pulseLift = -max(0f, sin(j.phase)).pow(1.8f) * 0.018f
            val desiredX = targetAnchorX + sin(orbitT) * j.swimOrbitX
            val desiredY = targetAnchorY + cos(orbitT * 0.78f) * j.swimOrbitY + pulseLift
            j.normX += (desiredX - j.normX) * (dt * 3.0f).coerceAtMost(1f)
            j.normY += (desiredY - j.normY) * (dt * 3.0f).coerceAtMost(1f)
        }

        if (config.enableSparkles) {
            val count = activeSparkleCount()
            for (i in 0 until count) {
                val s = sparkles[i]
                s.normX += s.vx * dt
                s.normY += s.vy * dt
                if (s.normY < 0.02f) s.normY = 0.98f
                if (s.normX < 0.02f) s.normX = 0.98f
                if (s.normX > 0.98f) s.normX = 0.02f
            }
        }
    }

    private fun activeSparkleCount(): Int {
        val base = profile.sparkleCount
        return if (isLowPowerThrottled) (base / 2).coerceAtLeast(6) else base.coerceAtMost(MAX_SPARKLES)
    }

    private fun parallaxCellsX(depthMult: Float): Float {
        var dx = 0f
        if (config.enableSwipeParallax) {
            dx += (0.5f - smoothSwipeOffset) * gridCols * 0.14f * depthMult
        }
        if (config.enableGyroParallax && !isLowPowerThrottled) {
            dx += smoothGyroX * gridCols * 0.065f * config.gyroSensitivity * depthMult
        }
        return dx
    }

    private fun parallaxCellsY(depthMult: Float): Float {
        if (!config.enableGyroParallax || isLowPowerThrottled) return 0f
        return smoothGyroY * gridRows * 0.045f * config.gyroSensitivity * depthMult
    }

    private fun drawTerminalGrid(canvas: Canvas, w: Float, h: Float) {
        val gridCol = config.palette.gridColor
        val alpha = if (config.isPureBlackBackground()) 14 else 22
        gridLinePaint.color = Color.argb(alpha, Color.red(gridCol), Color.green(gridCol), Color.blue(gridCol))
        gridLinePaint.strokeWidth = max(1f, profile.density * 0.55f)

        // 每個方格約包覆 4×3 個 ASCII 字元，呈現 Kurage Theme 獨特的精密藍圖方格感
        val majorStepX = cellW * 4f
        val majorStepY = cellH * 3f
        val shiftX = ((parallaxCellsX(0.22f) * cellW) % majorStepX + majorStepX) % majorStepX
        val shiftY = ((parallaxCellsY(0.22f) * cellH) % majorStepY + majorStepY) % majorStepY

        var x = shiftX
        while (x <= w) {
            canvas.drawLine(x, 0f, x, h, gridLinePaint)
            x += majorStepX
        }
        var y = shiftY
        while (y <= h) {
            canvas.drawLine(0f, y, w, y, gridLinePaint)
            y += majorStepY
        }
    }

    private fun clearAsciiBuffers() {
        densityBuf.fill(0f)
        colorMixBuf.fill(0f)
        shimmerBuf.fill(0f)
    }

    private fun rasterizeSparkles() {
        val count = activeSparkleCount()
        for (i in 0 until count) {
            val s = sparkles[i]
            val col = ((s.normX * gridCols + parallaxCellsX(s.depth * 0.7f)).roundToInt() % gridCols + gridCols) % gridCols
            val row = ((s.normY * gridRows + parallaxCellsY(s.depth * 0.7f)).roundToInt() % gridRows + gridRows) % gridRows
            val twinkle = 0.25f + 0.75f * (0.5f + 0.5f * sin(elapsedSeconds * s.speed + s.phase))
            val d = 0.22f * twinkle
            val mix = if (s.isSecondaryColor) 1f else 0f

            stampCell(col, row, d, mix, 0.2f)
            if (s.cluster2x2) {
                stampCell(col + 1, row, d * 0.85f, mix, 0.1f)
                stampCell(col, row + 1, d * 0.75f, mix, 0.15f)
                stampCell(col + 1, row + 1, d * 0.65f, mix, 0.05f)
            }
        }
    }

    private fun rasterizeAllJellyfish() {
        val minDimPx = min(profile.width, profile.height).toFloat()

        for (j in jellyfishPool) {
            if (j.visibilityAlpha <= 0.03f) continue

            val depthMult = when (j.depthLayer) {
                0 -> 0.42f
                1 -> 0.82f
                else -> 1.24f
            }
            val depthBrightness = when (j.depthLayer) {
                0 -> 0.66f
                1 -> 0.88f
                else -> 1.0f
            }

            val cxPx = j.normX * profile.width + parallaxCellsX(depthMult) * cellW
            val cyPx = j.normY * profile.height + parallaxCellsY(depthMult) * cellH
            val baseRadiusPx = minDimPx * j.sizeRatio * (if (profile.isUnfolded) 1.0f else 1.18f)

            val pulse = sin(j.phase)
            val bellRx = baseRadiusPx * (1.0f - 0.13f * pulse)
            val bellRy = baseRadiusPx * (0.78f + 0.15f * pulse)

            val tiltDeg = j.baseTiltDeg + sin(elapsedSeconds * 0.55f + j.id * 1.9f) * 9.5f
            val tiltRad = Math.toRadians(tiltDeg.toDouble()).toFloat()
            val cosT = cos(-tiltRad)
            val sinT = sin(-tiltRad)
            val cosFwd = cos(tiltRad)
            val sinFwd = sin(tiltRad)

            val masterScale = j.visibilityAlpha * depthBrightness

            // A. 光柵化立體水母傘膜（含 3D 邊緣高光、半透明中空內腔、放射脈絡與波浪裙邊）
            val bellPad = baseRadiusPx * 1.45f
            val minCol = max(0, floor((cxPx - bellPad) / cellW).toInt())
            val maxCol = min(gridCols - 1, ceil((cxPx + bellPad) / cellW).toInt())
            val minRow = max(0, floor((cyPx - bellPad) / cellH).toInt())
            val maxRow = min(gridRows - 1, ceil((cyPx + bellPad * 1.25f) / cellH).toInt())

            for (row in minRow..maxRow) {
                val py = (row + 0.5f) * cellH - cyPx
                for (col in minCol..maxCol) {
                    val px = (col + 0.5f) * cellW - cxPx

                    // 轉入水母局部座標系（頂部為負 Y，觸手方向為正 Y）
                    val lx = px * cosT - py * sinT
                    val ly = px * sinT + py * cosT

                    val nx = lx / bellRx
                    val ny = ly / bellRy

                    // 計算平滑圓頂外輪廓與底部波浪裙邊
                    val scallop = 0.08f * sin(nx * 9.5f + j.phase * 1.2f)
                    val rimLine = 0.20f + scallop

                    if (abs(nx) <= 1.12f && ny >= -1.08f && ny <= rimLine + 0.18f) {
                        val domeTop = if (abs(nx) < 1.0f) -sqrt(max(0f, 1f - nx * nx)) else 0.15f
                        if (ny >= domeTop - 0.12f && ny <= rimLine + 0.12f) {
                            // 計算距離外殼與裙邊的距離，營造真實半透明發光傘膜質感
                            val radialDist = sqrt(nx * nx + (ny + 0.08f).coerceAtMost(0f).pow(2))
                            val domeShell = exp(-((radialDist - 0.90f) / 0.19f).pow(2))
                            val rimBand = exp(-((ny - rimLine) / 0.15f).pow(2)) *
                                (1f - (nx * nx).coerceAtMost(1f) * 0.25f)

                            // 內部發光核心與放射狀脈絡
                            val coreDist = sqrt((nx * 1.75f).pow(2) + ((ny + 0.30f) * 1.55f).pow(2))
                            val innerCore = exp(-coreDist * coreDist * 1.6f) * (0.68f + 0.22f * max(0f, pulse))
                            val radialRibs = (0.5f + 0.5f * cos(nx * 13.5f)) *
                                (1f - abs(ny + 0.25f)).coerceIn(0f, 1f) * 0.26f

                            // 頂部外緣柔和衰減，避免生硬切齊
                            val topMask = smoothStep(domeTop - 0.10f, domeTop + 0.14f, ny)
                            val botMask = 1f - smoothStep(rimLine - 0.04f, rimLine + 0.12f, ny)
                            val sideMask = 1f - smoothStep(0.86f, 1.08f, abs(nx))
                            val insideMask = topMask * botMask * sideMask

                            if (insideMask > 0.01f) {
                                // 細微動態生物發光紋理，讓 ASCII 字元像真正在閃爍呼吸
                                val bioRipple = 0.88f + 0.14f * sin(nx * 5.2f - ny * 4.5f + elapsedSeconds * 2.1f + j.id)
                                val rawDensity = (
                                    domeShell * 0.88f +
                                        rimBand * 0.72f +
                                        innerCore * 0.62f +
                                        radialRibs
                                    ) * insideMask * bioRipple * masterScale

                                if (rawDensity > 0.06f) {
                                    // 在 Hybrid 雙色模式下，同一隻水母邊緣也可帶有一點微妙漸層色調
                                    val edgeTint = (j.colorChannel + (if (j.colorChannel < 0.5f) 0.12f else -0.12f) * rimBand)
                                        .coerceIn(0f, 1f)
                                    stampCell(col, row, rawDensity, edgeTint, bioRipple - 0.85f)
                                }
                            }
                        }
                    }
                }
            }

            // B. 光柵化中央流體口腕與細長觸手（沿著彎曲曲線於密度場中沉積字元）
            val maxTentacleLen = bellRy * (2.65f + 0.22f * pulse)
            for (tIdx in 0 until j.tentacleCount) {
                val frac = if (j.tentacleCount <= 1) 0f else (tIdx.toFloat() / (j.tentacleCount - 1) - 0.5f) * 2f
                val isOralArm = abs(frac) <= 0.36f
                val anchorLx = frac * bellRx * 0.78f
                val startLy = bellRy * 0.16f
                val strandLen = maxTentacleLen * (if (isOralArm) 0.94f else (0.72f + 0.25f * (1f - abs(frac))))
                val wavePhase = j.phase * 0.9f + tIdx * 0.95f + elapsedSeconds * 1.65f

                val steps = if (isLowPowerThrottled) 18 else 26
                for (s in 0..steps) {
                    val u = s.toFloat() / steps
                    val swayAmp = bellRx * (0.10f + 0.34f * u * u)
                    val dragSpread = frac * bellRx * 0.26f * u
                    val lx = anchorLx + dragSpread + sin(wavePhase - u * 4.8f) * swayAmp
                    val ly = startLy + strandLen * u

                    // 轉回螢幕座標
                    val wx = cxPx + lx * cosFwd - ly * sinFwd
                    val wy = cyPx + lx * sinFwd + ly * cosFwd

                    val cCenter = floor(wx / cellW).toInt()
                    val rCenter = floor(wy / cellH).toInt()

                    // 由近傘膜處較密 (% S o) 漸淡至尾端 (; : .)
                    val taper = (1f - u).pow(1.25f)
                    val baseStrength = (if (isOralArm) 0.74f else 0.54f) * (0.20f + 0.80f * taper) * masterScale
                    val knotPulse = 0.86f + 0.18f * sin(u * 10f - elapsedSeconds * 2.5f + tIdx)
                    val strength = baseStrength * knotPulse

                    stampCell(cCenter, rCenter, strength, j.colorChannel, 0.08f)
                    if (isOralArm && u < 0.72f) {
                        // 中央口腕具較寬的流體層次
                        stampCell(cCenter - 1, rCenter, strength * 0.56f, j.colorChannel, 0.04f)
                        stampCell(cCenter + 1, rCenter, strength * 0.56f, j.colorChannel, 0.04f)
                    } else if (u < 0.55f) {
                        stampCell(cCenter + (if (s % 2 == 0) 1 else -1), rCenter, strength * 0.36f, j.colorChannel, 0.02f)
                    }
                }
            }
        }
    }

    private fun stampCell(col: Int, row: Int, value: Float, colorMix: Float, shimmer: Float) {
        if (col < 0 || col >= gridCols || row < 0 || row >= gridRows || value <= 0.01f) return
        val idx = row * gridCols + col
        val prev = densityBuf[idx]
        // 使用平順疊加避免交疊水母過度飽和成死白
        val combined = prev + value * (1f - prev * 0.55f)
        if (value > prev * 0.45f) {
            val blendWeight = (value / (prev + value + 0.0001f)).coerceIn(0f, 1f)
            colorMixBuf[idx] = colorMixBuf[idx] * (1f - blendWeight) + colorMix * blendWeight
        }
        densityBuf[idx] = combined.coerceAtMost(1.15f)
        shimmerBuf[idx] = shimmer
    }

    private fun drawAsciiField(canvas: Canvas) {
        val palette = config.palette
        val glowScale = config.glowIntensity.coerceIn(0.5f, 1.4f)
        val rampLast = RAMP_STRINGS.size - 1
        val baselineOffset = (asciiTextPaint.descent() + asciiTextPaint.ascent()) * 0.5f

        for (row in 0 until gridRows) {
            val cy = (row + 0.5f) * cellH
            val rowOffset = row * gridCols

            for (col in 0 until gridCols) {
                val idx = rowOffset + col
                val rawD = densityBuf[idx]
                if (rawD < 0.055f) continue

                val adjustedD = (rawD * (0.82f + 0.24f * glowScale)).coerceIn(0f, 1f)
                val rampIdx = (adjustedD * rampLast).roundToInt().coerceIn(1, rampLast)
                val cx = (col + 0.5f) * cellW
                val mix = colorMixBuf[idx]

                val glyphColor = computeAsciiColor(palette, adjustedD, mix)

                // 高密度發光字元加上柔和生物螢光底暈（忠實還原終端螢光感）
                if (rampIdx >= 6 && !isLowPowerThrottled) {
                    val haloAlpha = ((adjustedD - 0.45f) * 86f * glowScale).roundToInt().coerceIn(6, 72)
                    asciiGlowPaint.color = Color.argb(
                        haloAlpha,
                        Color.red(glyphColor),
                        Color.green(glyphColor),
                        Color.blue(glyphColor)
                    )
                    canvas.drawCircle(cx, cy, cellH * 0.78f, asciiGlowPaint)
                }

                val textAlpha = (75f + adjustedD * 180f).roundToInt().coerceIn(60, 255)
                asciiTextPaint.color = Color.argb(
                    textAlpha,
                    Color.red(glyphColor),
                    Color.green(glyphColor),
                    Color.blue(glyphColor)
                )
                canvas.drawText(RAMP_STRINGS[rampIdx], cx, cy - baselineOffset, asciiTextPaint)
            }
        }
    }

    private fun computeAsciiColor(palette: ThemePalette, brightness: Float, channelMix: Float): Int {
        val primaryColor = sampleRampColor(
            palette.primaryAsciiLow,
            palette.primaryAsciiMid,
            palette.primaryAsciiHigh,
            brightness
        )
        if (channelMix <= 0.02f) return primaryColor

        val secondaryColor = sampleRampColor(
            palette.secondaryAsciiLow,
            palette.secondaryAsciiMid,
            palette.secondaryAsciiHigh,
            brightness
        )
        if (channelMix >= 0.98f) return secondaryColor

        return lerpColor(primaryColor, secondaryColor, channelMix)
    }

    private fun sampleRampColor(low: Int, mid: Int, high: Int, t: Float): Int {
        val clamped = t.coerceIn(0f, 1f)
        return if (clamped < 0.62f) {
            lerpColor(low, mid, clamped / 0.62f)
        } else {
            lerpColor(mid, high, (clamped - 0.62f) / 0.38f)
        }
    }

    private fun lerpColor(c0: Int, c1: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * f).roundToInt()
        val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * f).roundToInt()
        val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * f).roundToInt()
        return Color.rgb(r, g, b)
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private data class PresetJelly(
        val anchorX: Float,
        val anchorY: Float,
        val depthLayer: Int,
        val sizeRatio: Float,
        val colorChannel: Float,
        val baseTiltDeg: Float,
        val swimOrbitX: Float,
        val swimOrbitY: Float,
        val orbitSpeed: Float,
        val tentacleCount: Int,
        val unfoldedOnly: Boolean
    )

    companion object {
        private const val TWO_PI = (PI * 2.0).toFloat()
        private const val MAX_JELLYFISH = 6
        private const val MAX_SPARKLES = 24

        // 與 Kurage Theme 完全一致的 12 階 ASCII 亮度字元表
        private val RAMP_STRINGS = arrayOf(
            " ", ".", ":", ";", "t", "o", "%", "S", "X", "#", "8", "@"
        )
    }
}
