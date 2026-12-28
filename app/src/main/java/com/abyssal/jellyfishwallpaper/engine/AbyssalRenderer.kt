package com.abyssal.jellyfishwallpaper.engine

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import com.abyssal.jellyfishwallpaper.model.ThemePalette
import com.abyssal.jellyfishwallpaper.model.WallpaperConfig
import kotlin.math.PI
import kotlin.math.abs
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
 * 純即時運算 3D 體積 ASCII Art 水母動態渲染引擎（Kurage Ocean Style）。
 *
 * 技術架構：
 * 1. 每隻水母皆以即時 3D 參數幾何建構：
 *    - 3D 脈動傘膜曲面（肌肉收縮波由傘頂向裙邊傳導，結合視角 Fresnel 邊緣發光與半透明內腔透視）。
 *    - 4 條 3D 摺皺波浪口腕（Oral Arms）隨水流扭轉擺動。
 *    - 多條具物理延遲慣性（Velocity Lag）的 3D 細長拖尾觸手。
 * 2. 所有 3D 頂點與微粒即時投影至單寬字元密度場（` .:;to%SX#8@`），並支援陀螺儀 3D 相機微幅繞轉。
 * 3. 使用預烘焙 GPU 字元圖集（Glyph Atlas，僅於尺寸或配色變動時重建），每影格以單一紋理批次繪製，
 *    即使在 Galaxy Z Fold 8 展開 4:3 高精細網格下仍能維持低耗電與流暢 120Hz。
 */
class AbyssalRenderer {

    private data class Jellyfish3D(
        val id: Int,
        var normX: Float,
        var normY: Float,
        var prevX: Float,
        var prevY: Float,
        var velX: Float,
        var velY: Float,
        val anchorX: Float,
        val anchorY: Float,
        val depthLayer: Int,       // 0 = 遠景, 1 = 中景, 2 = 近景
        val radiusRatio: Float,    // 相對螢幕短邊之 3D 傘膜半徑
        val colorChannel: Float,   // 0f = 主色 (Cyan), 1f = 副色 (Violet)
        var phase: Float,          // 脈動相位
        val pulseFreq: Float,      // 脈動頻率 (Hz)
        val baseYaw: Float,        // 基礎水平朝向
        val basePitch: Float,      // 基礎俯仰角（微微仰視可見傘膜內腔）
        val baseRoll: Float,       // 基礎斜向游動傾角
        val orbitRx: Float,
        val orbitRy: Float,
        val orbitSpeed: Float,
        val tentacleCount: Int,
        val unfoldedOnly: Boolean,
        var visibilityAlpha: Float,
        // 物理拖尾觸手狀態：儲存每個節點之平滑偏移量
        val trailLagX: FloatArray = FloatArray(TRAIL_SEGMENTS),
        val trailLagY: FloatArray = FloatArray(TRAIL_SEGMENTS)
    )

    private data class AsciiSparkle(
        var normX: Float,
        var normY: Float,
        val depth: Float,
        val vx: Float,
        val vy: Float,
        val phase: Float,
        val speed: Float,
        val isSecondary: Boolean,
        val isCluster: Boolean
    )

    private val jellyfishPool = ArrayList<Jellyfish3D>(MAX_JELLYFISH)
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

    // ASCII 場緩衝區（零影格記憶體配置）
    private var gridCols: Int = 0
    private var gridRows: Int = 0
    private var cellW: Float = 16f
    private var cellH: Float = 20f
    private var densityBuf = FloatArray(1)
    private var colorMixBuf = FloatArray(1)

    // 預烘焙字元圖集（3 階色相混合 × 12 階 ASCII 字元）
    private var glyphAtlas: Bitmap? = null
    private var atlasTileW: Int = 16
    private var atlasTileH: Int = 20
    private var atlasPad: Int = 4
    private var atlasDirty: Boolean = true

    // 快取背景與網格狀態
    private var cachedWidth: Int = 0
    private var cachedHeight: Int = 0
    private var cachedPaletteId: String = ""
    private var cachedPureBlack: Boolean = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ambientGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val atlasDrawPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val srcRect = Rect()
    private val dstRect = Rect()

    init {
        initSceneEntities()
    }

    private fun initSceneEntities() {
        jellyfishPool.clear()
        // 忠實延續 Kurage Theme 左右兩側分組構圖（中央留白避開 Fold 8 摺痕與小工具）
        val presets = arrayOf(
            // 封面與展開皆顯示的核心水母（左上主青藍水母＋右下紫羅蘭伴隨水母）
            PresetJelly(0.22f, 0.30f, 2, 0.148f, 0.0f, 0.22f, 0.30f, 0.30f, 0.042f, 0.068f, 0.23f, 9, false),
            PresetJelly(0.20f, 0.66f, 1, 0.118f, 1.0f, 0.30f, 0.22f, 0.16f, 0.036f, 0.058f, 0.20f, 7, false),
            // 展開 4:3 全景自動顯現的對稱水母群（右主青藍水母、右上遠景紫羅蘭水母、右下與左上補充層次）
            PresetJelly(0.79f, 0.36f, 2, 0.145f, 0.0f, -0.26f, 0.28f, -0.38f, 0.042f, 0.065f, 0.21f, 9, true),
            PresetJelly(0.66f, 0.16f, 0, 0.082f, 1.0f, -0.18f, 0.20f, -0.18f, 0.030f, 0.042f, 0.18f, 6, true),
            PresetJelly(0.76f, 0.72f, 1, 0.112f, 1.0f, -0.30f, 0.24f, -0.28f, 0.038f, 0.056f, 0.24f, 7, true),
            PresetJelly(0.35f, 0.18f, 0, 0.078f, 0.0f, 0.20f, 0.18f, 0.24f, 0.030f, 0.045f, 0.19f, 6, true)
        )

        presets.forEachIndexed { idx, p ->
            jellyfishPool.add(
                Jellyfish3D(
                    id = idx,
                    normX = p.anchorX,
                    normY = p.anchorY,
                    prevX = p.anchorX,
                    prevY = p.anchorY,
                    velX = 0f,
                    velY = 0f,
                    anchorX = p.anchorX,
                    anchorY = p.anchorY,
                    depthLayer = p.depthLayer,
                    radiusRatio = p.radiusRatio,
                    colorChannel = p.colorChannel,
                    phase = (idx * 1.55f) % TWO_PI,
                    pulseFreq = 0.26f + (idx % 3) * 0.042f,
                    baseYaw = p.baseYaw,
                    basePitch = p.basePitch,
                    baseRoll = p.baseRoll,
                    orbitRx = p.orbitRx,
                    orbitRy = p.orbitRy,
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
                    vx = (((i * 19) % 21) - 10) * 0.0005f,
                    vy = -(0.0028f + depth * 0.0055f),
                    phase = (i * 1.37f) % TWO_PI,
                    speed = 0.65f + (i % 4) * 0.32f,
                    isSecondary = i % 3 == 0,
                    isCluster = i % 2 == 0
                )
            )
        }
    }

    fun updateConfig(newConfig: WallpaperConfig) {
        val prev = this.config
        val scaleChanged = abs(prev.asciiScale - newConfig.asciiScale) > 0.005f
        val lookChanged = prev.palette.id != newConfig.palette.id ||
            abs(prev.glowIntensity - newConfig.glowIntensity) > 0.02f ||
            prev.isPureBlackBackground() != newConfig.isPureBlackBackground()
        this.config = newConfig
        if (scaleChanged && profile.width > 0 && profile.height > 0) {
            rebuildGridBuffers()
        }
        if (lookChanged) {
            atlasDirty = true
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
        val dt = deltaSeconds.coerceIn(0.001f, 0.055f)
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
        if (atlasDirty || glyphAtlas == null) {
            rebuildGlyphAtlas()
        }

        updateEntities(dt * speedScale)

        val w = profile.width.toFloat()
        val h = profile.height.toFloat()

        // 1. 深海終端暗底
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // 2. 極低調深海環境柔光
        if (!config.isPureBlackBackground()) {
            canvas.drawRect(0f, 0f, w, h, ambientGlowPaint)
        }

        // 3. 精密終端機藍圖格線（對齊 6×4 字元方格，重現 Kurage 背景質感）
        if (config.enableGrid) {
            drawTerminalGrid(canvas, w, h)
        }

        // 4. 清空密度場並即時光柵化 3D 水母與漂浮微粒
        densityBuf.fill(0f)
        colorMixBuf.fill(0f)

        if (config.enableSparkles) {
            rasterizeSparkles()
        }
        rasterizeAll3DJellyfish()

        // 5. 透過預烘焙字元圖集高速繪製整個 ASCII 矩陣
        drawAsciiAtlasField(canvas)
    }

    private fun rebuildGridBuffers() {
        val w = profile.width.toFloat()
        val h = profile.height.toFloat()
        if (w <= 0f || h <= 0f) return

        val scale = config.asciiScale.coerceIn(0.75f, 1.35f)
        val targetCellH = (profile.baseCellDp * profile.density * scale).coerceIn(11f, 48f)
        val targetCellW = targetCellH * 0.62f

        gridCols = max(28, floor(w / targetCellW).toInt()).coerceAtMost(160)
        gridRows = max(36, floor(h / targetCellH).toInt()).coerceAtMost(180)
        cellW = w / gridCols.toFloat()
        cellH = h / gridRows.toFloat()

        val total = gridCols * gridRows
        if (densityBuf.size != total) {
            densityBuf = FloatArray(total)
            colorMixBuf = FloatArray(total)
        }
        atlasDirty = true
    }

    /**
     * 預烘焙 3 色相階層 × 12 階 ASCII 字元圖集，將字體光柵與細微螢光光暈一次完成，
     * 使每影格繪製全部字元僅需單一紋理批次，確保 120Hz 絲滑不掉幀。
     */
    private fun rebuildGlyphAtlas() {
        atlasDirty = false
        glyphAtlas?.recycle()

        val tileW = max(8, cellW.roundToInt())
        val tileH = max(10, cellH.roundToInt())
        val pad = max(2, (tileH * 0.22f).roundToInt())
        atlasTileW = tileW
        atlasTileH = tileH
        atlasPad = pad

        val strideX = tileW + pad * 2
        val strideY = tileH + pad * 2
        val bmpW = strideX * RAMP_STRINGS.size
        val bmpH = strideY * COLOR_TIERS

        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val palette = config.palette
        val glowScale = config.glowIntensity.coerceIn(0.5f, 1.4f)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
            textSize = tileH * 0.96f
            isFakeBoldText = true
        }
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
            textSize = tileH * 0.96f
            isFakeBoldText = true
            maskFilter = BlurMaskFilter(max(1.5f, pad * 0.85f), BlurMaskFilter.Blur.NORMAL)
        }

        val baselineOffset = (textPaint.descent() + textPaint.ascent()) * 0.5f
        val rampMax = (RAMP_STRINGS.size - 1).toFloat()

        for (tier in 0 until COLOR_TIERS) {
            val channelMix = tier.toFloat() / (COLOR_TIERS - 1).toFloat()
            val cy = tier * strideY + strideY * 0.5f

            for (ri in 1 until RAMP_STRINGS.size) {
                val brightness = ri / rampMax
                val cx = ri * strideX + strideX * 0.5f
                val glyph = RAMP_STRINGS[ri]
                val col = computeAsciiColor(palette, brightness, channelMix)

                // 高亮度字元（% S X # 8 @）加上細緻的終端機螢光微暈
                if (ri >= 6) {
                    val gAlpha = ((brightness - 0.35f) * 165f * glowScale).roundToInt().coerceIn(24, 190)
                    glowPaint.color = Color.argb(gAlpha, Color.red(col), Color.green(col), Color.blue(col))
                    c.drawText(glyph, cx, cy - baselineOffset, glowPaint)
                }

                val tAlpha = (95f + brightness * 160f).roundToInt().coerceIn(85, 255)
                textPaint.color = Color.argb(tAlpha, Color.red(col), Color.green(col), Color.blue(col))
                c.drawText(glyph, cx, cy - baselineOffset, textPaint)
            }
        }

        glyphAtlas = bmp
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
            w * 0.5f, h * 0.45f, glowR,
            intArrayOf(
                Color.argb(22, Color.red(gCol), Color.green(gCol), Color.blue(gCol)),
                Color.argb(8, Color.red(gCol), Color.green(gCol), Color.blue(gCol)),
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

            j.phase = (j.phase + dt * j.pulseFreq * TWO_PI) % TWO_PI
            val orbitT = elapsedSeconds * j.orbitSpeed + j.id * 1.85f

            val targetAnchorX = if (profile.isUnfolded) {
                j.anchorX
            } else {
                when (j.id) {
                    0 -> 0.42f
                    1 -> 0.64f
                    else -> j.anchorX
                }
            }
            val targetAnchorY = if (profile.isUnfolded) {
                j.anchorY
            } else {
                when (j.id) {
                    0 -> 0.32f
                    1 -> 0.68f
                    else -> j.anchorY
                }
            }

            // 傘膜收縮時產生向上的推進脈衝
            val pulseThrust = -max(0f, sin(j.phase)).pow(2.0f) * 0.022f
            val desiredX = targetAnchorX + sin(orbitT) * j.orbitRx + cos(orbitT * 0.53f) * (j.orbitRx * 0.35f)
            val desiredY = targetAnchorY + cos(orbitT * 0.76f) * j.orbitRy + pulseThrust

            j.prevX = j.normX
            j.prevY = j.normY
            j.normX += (desiredX - j.normX) * (dt * 2.6f).coerceAtMost(1f)
            j.normY += (desiredY - j.normY) * (dt * 2.6f).coerceAtMost(1f)

            val instVx = (j.normX - j.prevX) / dt
            val instVy = (j.normY - j.prevY) / dt
            j.velX += (instVx - j.velX) * (dt * 4f).coerceAtMost(1f)
            j.velY += (instVy - j.velY) * (dt * 4f).coerceAtMost(1f)

            // 傳播水母游動慣性至觸手拖尾鏈，使細長觸手如真實水流般滯後擺動
            val follow = (dt * 6.5f).coerceAtMost(0.65f)
            j.trailLagX[0] += (-j.velX * 0.45f - j.trailLagX[0]) * follow
            j.trailLagY[0] += (-j.velY * 0.35f - j.trailLagY[0]) * follow
            for (s in 1 until TRAIL_SEGMENTS) {
                j.trailLagX[s] += (j.trailLagX[s - 1] * 1.06f - j.trailLagX[s]) * follow
                j.trailLagY[s] += (j.trailLagY[s - 1] * 1.04f - j.trailLagY[s]) * follow
            }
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
            dx += smoothGyroX * gridCols * 0.06f * config.gyroSensitivity * depthMult
        }
        return dx
    }

    private fun parallaxCellsY(depthMult: Float): Float {
        if (!config.enableGyroParallax || isLowPowerThrottled) return 0f
        return smoothGyroY * gridRows * 0.045f * config.gyroSensitivity * depthMult
    }

    private fun drawTerminalGrid(canvas: Canvas, w: Float, h: Float) {
        val gridCol = config.palette.gridColor
        val alpha = if (config.isPureBlackBackground()) 14 else 24
        gridLinePaint.color = Color.argb(alpha, Color.red(gridCol), Color.green(gridCol), Color.blue(gridCol))
        gridLinePaint.strokeWidth = max(1f, profile.density * 0.5f)

        // 每 6×4 個 ASCII 字元對齊一格方框，高度貼合 Kurage Theme 終端藍圖格線比例
        val majorStepX = cellW * 6f
        val majorStepY = cellH * 4f
        val shiftX = ((parallaxCellsX(0.20f) * cellW) % majorStepX + majorStepX) % majorStepX
        val shiftY = ((parallaxCellsY(0.20f) * cellH) % majorStepY + majorStepY) % majorStepY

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

    private fun rasterizeSparkles() {
        val count = activeSparkleCount()
        for (i in 0 until count) {
            val s = sparkles[i]
            val col = ((s.normX * gridCols + parallaxCellsX(s.depth * 0.7f)).roundToInt() % gridCols + gridCols) % gridCols
            val row = ((s.normY * gridRows + parallaxCellsY(s.depth * 0.7f)).roundToInt() % gridRows + gridRows) % gridRows
            val twinkle = 0.25f + 0.75f * (0.5f + 0.5f * sin(elapsedSeconds * s.speed + s.phase))
            val d = 0.24f * twinkle
            val mix = if (s.isSecondary) 1f else 0f

            stampCell(col, row, d, mix)
            if (s.isCluster) {
                stampCell(col + 1, row, d * 0.85f, mix)
                stampCell(col, row + 1, d * 0.78f, mix)
                stampCell(col + 1, row + 1, d * 0.65f, mix)
            }
        }
    }

    /**
     * 即時 3D 參數投影水母：在 3D 空間計算旋轉矩陣、傘膜 Fresnel 發光、
     * 內腔發光構造、4 條波浪褶皺口腕與物理慣性觸手，逐點投影至 ASCII 密度場。
     */
    private fun rasterizeAll3DJellyfish() {
        val minDimPx = min(profile.width, profile.height).toFloat()
        val gyroYaw = if (config.enableGyroParallax && !isLowPowerThrottled) smoothGyroX * 0.35f * config.gyroSensitivity else 0f
        val gyroPitch = if (config.enableGyroParallax && !isLowPowerThrottled) smoothGyroY * 0.28f * config.gyroSensitivity else 0f

        for (j in jellyfishPool) {
            if (j.visibilityAlpha <= 0.03f) continue

            val depthMult = when (j.depthLayer) {
                0 -> 0.40f
                1 -> 0.80f
                else -> 1.22f
            }
            val depthBright = when (j.depthLayer) {
                0 -> 0.68f
                1 -> 0.88f
                else -> 1.0f
            }

            val cxPx = j.normX * profile.width + parallaxCellsX(depthMult) * cellW
            val cyPx = j.normY * profile.height + parallaxCellsY(depthMult) * cellH
            val radiusPx = minDimPx * j.radiusRatio * (if (profile.isUnfolded) 1.0f else 1.22f)
            val master = j.visibilityAlpha * depthBright

            // 動態 3D 歐拉角（結合自然擺動、游動方向與陀螺儀 3D 視角）
            val yaw = j.baseYaw + sin(elapsedSeconds * 0.42f + j.id * 1.6f) * 0.32f + gyroYaw
            val pitch = j.basePitch + cos(elapsedSeconds * 0.36f + j.id * 2.1f) * 0.22f + gyroPitch
            val roll = j.baseRoll + sin(elapsedSeconds * 0.52f + j.id * 1.3f) * 0.18f + (j.velX * 2.2f).coerceIn(-0.35f, 0.35f)

            val cy = cos(yaw); val sy = sin(yaw)
            val cp = cos(pitch); val sp = sin(pitch)
            val cr = cos(roll); val sr = sin(roll)

            // 預計算 3×3 旋轉矩陣元素 (R = Rz(roll) * Rx(pitch) * Ry(yaw))
            val m00 = cr * cy - sr * sp * sy
            val m01 = -sr * cp
            val m02 = cr * sy + sr * sp * cy
            val m10 = sr * cy + cr * sp * sy
            val m11 = cr * cp
            val m12 = sr * sy - cr * sp * cy
            val m20 = -cp * sy
            val m21 = sp
            val m22 = cp * cy

            // ---------------------------------------------------------
            // Part 1：3D 脈動半透明傘膜（Jacobian 面積加權＋雙線性子像素沉積）
            // ---------------------------------------------------------
            val vSteps = if (isLowPowerThrottled) 20 else 30
            val maxUSteps = if (isLowPowerThrottled) 38 else 56

            for (vi in 1..vSteps) {
                val v = vi.toFloat() / vSteps // 0 = 傘頂, 1 = 傘緣裙邊
                val contraction = sin(j.phase - v * 2.35f)
                val radialExpand = 1.0f - 0.16f * contraction * (0.35f + 0.65f * v)
                val verticalStretch = 0.86f + 0.14f * sin(j.phase)

                val theta = v * (PI.toFloat() * 0.62f)
                val sinTheta = sin(theta)
                val baseR = sinTheta * radialExpand * (1.0f + 0.08f * v * v)
                val localY = (-cos(theta) * verticalStretch + 0.28f)

                val nR = sinTheta
                val nY = -cos(theta)
                val uSteps = max(12, (maxUSteps * sinTheta).roundToInt())

                for (ui in 0 until uSteps) {
                    val u = (ui.toFloat() / uSteps) * TWO_PI
                    val cosU = cos(u)
                    val sinU = sin(u)

                    val lappet = 1.0f + 0.05f * v * v * sin(u * 8f + j.phase * 1.4f)
                    val lx = baseR * lappet * cosU
                    val lz = baseR * lappet * sinU
                    val ly = localY + 0.03f * v * v * cos(u * 8f - j.phase)

                    val rx = m00 * lx + m01 * ly + m02 * lz
                    val ry = m10 * lx + m11 * ly + m12 * lz
                    val rz = m20 * lx + m21 * ly + m22 * lz

                    val nz = m20 * (nR * cosU) + m21 * nY + m22 * (nR * sinU)
                    val fresnel = (1.0f - abs(nz)).pow(1.35f)

                    val rimGlow = exp(-((v - 0.90f) / 0.14f).pow(2)) * 0.55f
                    val crownGlow = exp(-((v - 0.24f) / 0.22f).pow(2)) * 0.30f
                    val canal = (0.5f + 0.5f * cos(u * 8f)).pow(2.5f) * 0.24f * sin(v * PI.toFloat())
                    val bioShimmer = 0.86f + 0.16f * sin(u * 3f - v * 6f + elapsedSeconds * 2.4f + j.id)

                    val persp = 1.0f / (1.0f - rz * 0.20f)
                    val sx = cxPx + rx * radiusPx * persp
                    val sy = cyPx + ry * radiusPx * persp

                    val frontBias = if (rz >= 0f) 1.0f else 0.48f
                    val lum = (0.14f + fresnel * 0.62f + rimGlow + crownGlow + canal) *
                        bioShimmer * frontBias * master * 0.34f

                    val tint = (j.colorChannel + (if (j.colorChannel < 0.5f) 0.14f else -0.14f) * rimGlow)
                        .coerceIn(0f, 1f)
                    splatSubpixel(sx, sy, lum, tint)
                }
            }

            // ---------------------------------------------------------
            // Part 2：內部發光生殖腺環＋4 條 3D 褶皺波浪口腕（Oral Arms）
            // ---------------------------------------------------------
            val oralSteps = if (isLowPowerThrottled) 24 else 38
            for (arm in 0 until 4) {
                val armAngle = arm * (PI.toFloat() * 0.5f) + 0.4f
                val armCos = cos(armAngle)
                val armSin = sin(armAngle)

                for (si in 0..oralSteps) {
                    val t = si.toFloat() / oralSteps
                    val wave1 = sin(j.phase * 1.1f - t * 5.0f + arm * 1.3f + elapsedSeconds * 1.3f)
                    val wave2 = cos(j.phase * 0.8f - t * 3.4f + arm * 2.1f)

                    val lagIdx = min(TRAIL_SEGMENTS - 1, (t * (TRAIL_SEGMENTS - 1)).toInt())
                    val lagX = j.trailLagX[lagIdx] * 1.4f * t
                    val lagY = j.trailLagY[lagIdx] * 1.2f * t

                    val spread = 0.22f + 0.12f * sin(t * PI.toFloat())
                    val baseLx = armCos * spread + wave1 * (0.10f + 0.30f * t)
                    val baseLz = armSin * spread + wave2 * (0.10f + 0.28f * t)
                    val baseLy = -0.14f + t * 2.05f

                    val ribbonWidth = (0.15f + 0.09f * sin(t * 7f)) * (1f - t * 0.65f)
                    for (rw in -1..1) {
                        val ruffle = rw * ribbonWidth * (0.7f + 0.3f * sin(t * 14f + arm + elapsedSeconds * 2.2f))
                        val lx = baseLx - armSin * ruffle
                        val lz = baseLz + armCos * ruffle
                        val ly = baseLy

                        val rx = m00 * lx + m01 * ly + m02 * lz
                        val ry = m10 * lx + m11 * ly + m12 * lz
                        val rz = m20 * lx + m21 * ly + m22 * lz

                        val persp = 1.0f / (1.0f - rz * 0.20f)
                        val sx = cxPx + (rx * persp + lagX) * radiusPx
                        val sy = cyPx + (ry * persp + lagY) * radiusPx

                        val taper = (1f - t).pow(1.05f)
                        val foldBright = if (rw == 0) 0.44f else 0.30f
                        val lum = foldBright * (0.14f + 0.86f * taper) * master
                        splatSubpixel(sx, sy, lum, j.colorChannel)
                    }
                }
            }

            // ---------------------------------------------------------
            // Part 3：具水流慣性與飄逸弧線的 3D 細長觸手（Trailing Tentacles）
            // ---------------------------------------------------------
            val tentacleSteps = if (isLowPowerThrottled) 24 else 40
            for (ti in 0 until j.tentacleCount) {
                val u = (ti.toFloat() / j.tentacleCount) * TWO_PI + 0.15f
                val cosU = cos(u)
                val sinU = sin(u)
                val lenScale = 1.95f + (ti % 3) * 0.55f
                val driftPhase = j.phase * 0.9f + ti * 0.85f + elapsedSeconds * 1.55f

                for (si in 1..tentacleSteps) {
                    val t = si.toFloat() / tentacleSteps
                    val lagIdx = min(TRAIL_SEGMENTS - 1, (t * (TRAIL_SEGMENTS - 1)).toInt())
                    val currentSweep = sin(elapsedSeconds * 0.35f + j.id) * 0.65f * t * t
                    val lagX = j.trailLagX[lagIdx] * 2.2f * t + currentSweep
                    val lagY = j.trailLagY[lagIdx] * 1.6f * t

                    val waveX = sin(driftPhase - t * 5.6f) * (0.08f + 0.34f * t * t)
                    val waveZ = cos(driftPhase * 0.82f - t * 4.7f) * (0.08f + 0.28f * t * t)

                    val rimR = 0.80f * (1.0f - 0.14f * sin(j.phase - 2.1f))
                    val lx = cosU * rimR * (1.0f + 0.18f * t) + waveX
                    val lz = sinU * rimR * (1.0f + 0.18f * t) + waveZ
                    val ly = 0.24f + t * lenScale

                    val rx = m00 * lx + m01 * ly + m02 * lz
                    val ry = m10 * lx + m11 * ly + m12 * lz
                    val rz = m20 * lx + m21 * ly + m22 * lz

                    val persp = 1.0f / (1.0f - rz * 0.20f)
                    val sx = cxPx + (rx * persp + lagX) * radiusPx
                    val sy = cyPx + (ry * persp + lagY) * radiusPx

                    val taper = (1f - t).pow(1.35f)
                    val frontBias = if (rz >= 0f) 1.0f else 0.58f
                    val lum = 0.36f * (0.12f + 0.88f * taper) * frontBias * master
                    splatSubpixel(sx, sy, lum, j.colorChannel)
                }
            }
        }
    }

    /**
     * 2×2 雙線性子像素沉積，消除移動時的字元閃跳與網格孔洞，呈現絲滑漸層。
     */
    private fun splatSubpixel(sx: Float, sy: Float, value: Float, colorMix: Float) {
        if (value <= 0.004f) return
        val gx = sx / cellW - 0.5f
        val gy = sy / cellH - 0.5f
        val c0 = floor(gx).toInt()
        val r0 = floor(gy).toInt()
        val fx = gx - c0
        val fy = gy - r0
        val invFx = 1f - fx
        val invFy = 1f - fy
        stampCell(c0, r0, value * invFx * invFy, colorMix)
        stampCell(c0 + 1, r0, value * fx * invFy, colorMix)
        stampCell(c0, r0 + 1, value * invFx * fy, colorMix)
        stampCell(c0 + 1, r0 + 1, value * fx * fy, colorMix)
    }

    private fun stampCell(col: Int, row: Int, value: Float, colorMix: Float) {
        if (col < 0 || col >= gridCols || row < 0 || row >= gridRows || value <= 0.004f) return
        val idx = row * gridCols + col
        val prev = densityBuf[idx]
        val combined = prev + value * (1f - prev * 0.65f)
        if (value > prev * 0.25f) {
            val w = (value / (prev + value + 0.0001f)).coerceIn(0f, 1f)
            colorMixBuf[idx] = colorMixBuf[idx] * (1f - w) + colorMix * w
        }
        densityBuf[idx] = combined.coerceAtMost(1.08f)
    }

    private fun drawAsciiAtlasField(canvas: Canvas) {
        val atlas = glyphAtlas ?: return
        val rampLast = RAMP_STRINGS.size - 1
        val glowBoost = 0.82f + 0.26f * config.glowIntensity.coerceIn(0.5f, 1.4f)
        val strideX = atlasTileW + atlasPad * 2
        val strideY = atlasTileH + atlasPad * 2
        val drawHalfW = strideX * 0.5f
        val drawHalfH = strideY * 0.5f

        for (row in 0 until gridRows) {
            val cy = (row + 0.5f) * cellH
            val ro = row * gridCols
            val dstTop = (cy - drawHalfH).roundToInt()
            val dstBottom = dstTop + strideY

            for (col in 0 until gridCols) {
                val idx = ro + col
                val rawD = densityBuf[idx]
                if (rawD < 0.06f) continue

                val normD = (rawD * glowBoost).coerceIn(0f, 1f)
                val rampIdx = (normD * rampLast).roundToInt().coerceIn(1, rampLast)
                val tier = (colorMixBuf[idx] * (COLOR_TIERS - 1)).roundToInt().coerceIn(0, COLOR_TIERS - 1)

                val sx = rampIdx * strideX
                val sy = tier * strideY
                srcRect.set(sx, sy, sx + strideX, sy + strideY)

                val cx = (col + 0.5f) * cellW
                val dstLeft = (cx - drawHalfW).roundToInt()
                dstRect.set(dstLeft, dstTop, dstLeft + strideX, dstBottom)

                canvas.drawBitmap(atlas, srcRect, dstRect, atlasDrawPaint)
            }
        }
    }

    private fun computeAsciiColor(palette: ThemePalette, brightness: Float, channelMix: Float): Int {
        val pCol = sampleRampColor(palette.primaryAsciiLow, palette.primaryAsciiMid, palette.primaryAsciiHigh, brightness)
        if (channelMix <= 0.02f) return pCol
        val sCol = sampleRampColor(palette.secondaryAsciiLow, palette.secondaryAsciiMid, palette.secondaryAsciiHigh, brightness)
        if (channelMix >= 0.98f) return sCol
        return lerpColor(pCol, sCol, channelMix)
    }

    private fun sampleRampColor(low: Int, mid: Int, high: Int, t: Float): Int {
        val c = t.coerceIn(0f, 1f)
        return if (c < 0.62f) lerpColor(low, mid, c / 0.62f)
        else lerpColor(mid, high, (c - 0.62f) / 0.38f)
    }

    private fun lerpColor(c0: Int, c1: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * f).roundToInt()
        val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * f).roundToInt()
        val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * f).roundToInt()
        return Color.rgb(r, g, b)
    }

    private data class PresetJelly(
        val anchorX: Float,
        val anchorY: Float,
        val depthLayer: Int,
        val radiusRatio: Float,
        val colorChannel: Float,
        val baseYaw: Float,
        val basePitch: Float,
        val baseRoll: Float,
        val orbitRx: Float,
        val orbitRy: Float,
        val orbitSpeed: Float,
        val tentacleCount: Int,
        val unfoldedOnly: Boolean
    )

    companion object {
        private const val TWO_PI = (PI * 2.0).toFloat()
        private const val MAX_JELLYFISH = 6
        private const val MAX_SPARKLES = 24
        private const val TRAIL_SEGMENTS = 12
        private const val COLOR_TIERS = 3

        private val RAMP_STRINGS = arrayOf(
            " ", ".", ":", ";", "t", "o", "%", "S", "X", "#", "8", "@"
        )
    }
}
