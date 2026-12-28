package com.abyssal.jellyfishwallpaper.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import com.abyssal.jellyfishwallpaper.model.ThemePalette
import com.abyssal.jellyfishwallpaper.model.WallpaperConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 深海生物發光水母（Abyssal Biolume）硬體加速 Canvas 渲染引擎。
 *
 * 設計重點：
 * 1. 全程預配置 Paint 與 Path 物件，確保在 Galaxy Z Fold 8 120Hz LTPO 螢幕上幾乎零 GC 抖動。
 * 2. 支援摺疊／展開（10:16 封面 ↔ 4:3 展開內頁）平順過渡與中軸平衡構圖。
 * 3. 多層景深（遠／中／近）結合主畫面滑頁視差與陀螺儀 3D 傾角感應。
 */
class AbyssalRenderer {

    private data class JellyfishEntity(
        val id: Int,
        var normX: Float,          // 歸一化水平位置 (-0.12 .. 1.12)
        var normY: Float,          // 歸一化垂直位置 (-0.18 .. 1.18)
        val depthLayer: Int,       // 0 = 遠景, 1 = 中景, 2 = 近景
        val depthScale: Float,     // 尺寸倍率
        val colorIndex: Int,       // 對應 ThemePalette.jellyColors 索引
        var phase: Float,          // 傘膜脈動相位
        val pulseFreq: Float,      // 脈動頻率 (Hz)
        val driftVx: Float,        // 基礎水平漂移速度
        val baseUpVy: Float,       // 基礎向上浮升速度
        val tiltSeed: Float,       // 身體微幅擺動相位
        val tentacleCount: Int,    // 細長觸手數量
        val oralArmCount: Int,     // 中央流體口腕數量
        val unfoldedOnly: Boolean, // true 表示僅在展開大螢幕或高密度下漸顯
        var visibilityAlpha: Float // 隨摺疊／展開平順淡入淡出 (0..1)
    )

    private data class MarineSnowParticle(
        var normX: Float,
        var normY: Float,
        val depth: Float,          // 0.25 .. 1.0
        val radiusDp: Float,
        val driftX: Float,
        val driftY: Float,
        val twinklePhase: Float,
        val twinkleSpeed: Float,
        val colorSlot: Int         // -1 = 雪白微光, 0..2 = 對應生物發光點綴
    )

    private data class CausticRay(
        val anchorX: Float,        // 頂部進光位置 (0..1)
        val baseAngleDeg: Float,   // 光束傾角
        val widthRatio: Float,     // 光束寬度比例
        val lengthRatio: Float,    // 光束深度比例
        val swayPhase: Float,
        val swaySpeed: Float,
        val intensity: Float
    )

    private val random = Random(20261228L)

    // 固定池大小，切換摺疊與密度時不重建記憶體，改以平順淡入淡出控制
    private val jellyfishPool = ArrayList<JellyfishEntity>(MAX_JELLYFISH)
    private val snowPool = ArrayList<MarineSnowParticle>(MAX_MARINE_SNOW)
    private val causticRays = ArrayList<CausticRay>(MAX_CAUSTICS)

    private var config: WallpaperConfig = WallpaperConfig()
    private var profile: FoldDisplayProfile = FoldDisplayProfile.fromSurface(1248, 1972, 3f)
    private var isLowPowerThrottled: Boolean = false

    // 動畫與平順過渡狀態
    private var elapsedSeconds: Float = 0f
    private var smoothUnfold: Float = 0f
    private var targetSwipeOffset: Float = 0.5f
    private var smoothSwipeOffset: Float = 0.5f
    private var targetGyroX: Float = 0f
    private var targetGyroY: Float = 0f
    private var smoothGyroX: Float = 0f
    private var smoothGyroY: Float = 0f

    // 快取背景漸層，僅在尺寸或配色變更時重建
    private var bgShader: Shader? = null
    private var vignetteShader: Shader? = null
    private var cachedWidth: Int = 0
    private var cachedHeight: Int = 0
    private var cachedPaletteId: String = ""
    private var cachedPureBlack: Boolean = false

    // 重複使用的繪圖物件（零影格配置）
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bellFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bellStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tentaclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val oralArmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val reusablePath = Path()
    private val bellPath = Path()
    private val innerBellPath = Path()

    init {
        initSceneEntities()
    }

    private fun initSceneEntities() {
        jellyfishPool.clear()
        // 精心編排 11 隻分層水母槽位：前 3 隻為封面螢幕焦點構圖，後續槽位在 Fold 8 展開時平順加入兩側形成全景深海
        val presets = arrayOf(
            // (normX, normY, depthLayer, depthScale, colorIndex, unfoldedOnly)
            PresetJelly(0.24f, 0.34f, 0, 0.54f, 2, false), // 封面遠景紫羅蘭
            PresetJelly(0.74f, 0.62f, 1, 0.84f, 1, false), // 封面中景珊瑚粉
            PresetJelly(0.36f, 0.72f, 2, 1.06f, 0, false), // 封面近景主視覺青藍
            // 以下於 Fold 8 展開 4:3 大螢幕或高密度模式時平順顯現（左右分佈避免過度擠在中軸摺痕上）
            PresetJelly(0.84f, 0.24f, 0, 0.48f, 0, true),  // 右上遠景青藍
            PresetJelly(0.14f, 0.78f, 0, 0.52f, 1, true),  // 左下遠景珊瑚粉
            PresetJelly(0.18f, 0.28f, 1, 0.80f, 0, true),  // 左上中景青藍
            PresetJelly(0.82f, 0.46f, 1, 0.88f, 2, true),  // 右側中景紫羅蘭
            PresetJelly(0.64f, 0.22f, 2, 0.98f, 1, true),  // 右上近景珊瑚粉
            PresetJelly(0.26f, 0.56f, 1, 0.76f, 2, true),  // 左中景紫羅蘭
            PresetJelly(0.52f, 0.86f, 0, 0.50f, 0, true),  // 底部遠景青藍
            PresetJelly(0.88f, 0.78f, 2, 0.94f, 0, true)   // 右下近景青藍
        )

        presets.forEachIndexed { idx, p ->
            val speedByDepth = when (p.depthLayer) {
                0 -> 0.011f
                1 -> 0.018f
                else -> 0.025f
            }
            jellyfishPool.add(
                JellyfishEntity(
                    id = idx,
                    normX = p.normX,
                    normY = p.normY,
                    depthLayer = p.depthLayer,
                    depthScale = p.depthScale,
                    colorIndex = p.colorIndex,
                    phase = (idx * 1.17f) % TWO_PI,
                    pulseFreq = 0.28f + (idx % 4) * 0.045f,
                    driftVx = (if (idx % 2 == 0) 1f else -1f) * (0.0045f + (idx % 3) * 0.002f),
                    baseUpVy = speedByDepth,
                    tiltSeed = idx * 1.93f,
                    tentacleCount = if (p.depthLayer == 0) 5 else if (p.depthLayer == 1) 7 else 9,
                    oralArmCount = if (p.depthLayer == 0) 2 else 4,
                    unfoldedOnly = p.unfoldedOnly,
                    visibilityAlpha = if (p.unfoldedOnly) 0f else 1f
                )
            )
        }
        // 依深度由遠到近排序，確保近景水母自然覆蓋遠景
        jellyfishPool.sortBy { it.depthLayer }

        snowPool.clear()
        for (i in 0 until MAX_MARINE_SNOW) {
            val depth = 0.25f + random.nextFloat() * 0.75f
            snowPool.add(
                MarineSnowParticle(
                    normX = random.nextFloat(),
                    normY = random.nextFloat(),
                    depth = depth,
                    radiusDp = 0.8f + depth * 1.9f,
                    driftX = (random.nextFloat() - 0.5f) * 0.008f,
                    driftY = -(0.004f + depth * 0.012f),
                    twinklePhase = random.nextFloat() * TWO_PI,
                    twinkleSpeed = 0.6f + random.nextFloat() * 1.4f,
                    colorSlot = if (i % 5 == 0) i % 3 else -1
                )
            )
        }

        causticRays.clear()
        for (i in 0 until MAX_CAUSTICS) {
            val spread = (i + 0.5f) / MAX_CAUSTICS.toFloat()
            causticRays.add(
                CausticRay(
                    anchorX = spread * 1.15f - 0.075f,
                    baseAngleDeg = -14f + spread * 28f,
                    widthRatio = 0.065f + (i % 3) * 0.028f,
                    lengthRatio = 0.56f + (i % 4) * 0.10f,
                    swayPhase = i * 1.3f,
                    swaySpeed = 0.22f + (i % 3) * 0.07f,
                    intensity = 0.45f + (i % 3) * 0.2f
                )
            )
        }
    }

    fun updateConfig(newConfig: WallpaperConfig) {
        this.config = newConfig
    }

    fun updateSurface(
        width: Int,
        height: Int,
        density: Float,
        forcedMode: FoldDisplayMode? = null
    ) {
        if (width <= 0 || height <= 0) return
        val newProfile = FoldDisplayProfile.fromSurface(width, height, density, forcedMode)
        val firstInit = cachedWidth == 0
        this.profile = newProfile
        if (firstInit) {
            smoothUnfold = newProfile.unfoldFactor
        }
        rebuildStaticShadersIfNeeded()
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

    /**
     * 推進物理與動畫狀態並繪製單一影格。
     */
    fun renderFrame(canvas: Canvas, deltaSeconds: Float) {
        val dt = deltaSeconds.coerceIn(0.001f, 0.06f)
        val speedScale = config.swimSpeed * (if (isLowPowerThrottled) 0.72f else 1f)
        elapsedSeconds += dt * speedScale

        // 平順內插摺疊切換、滑頁視差與陀螺儀傾角
        val lerpRate = (dt * 4.5f).coerceAtMost(1f)
        smoothUnfold += (profile.unfoldFactor - smoothUnfold) * (dt * 2.8f).coerceAtMost(1f)
        smoothSwipeOffset += (targetSwipeOffset - smoothSwipeOffset) * lerpRate
        smoothGyroX += (targetGyroX - smoothGyroX) * lerpRate
        smoothGyroY += (targetGyroY - smoothGyroY) * lerpRate

        rebuildStaticShadersIfNeeded()
        updateEntities(dt * speedScale)

        val w = profile.width.toFloat()
        val h = profile.height.toFloat()

        // 1. 深海漸層底色（支援 AMOLED 純黑）
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // 2. 搖曳水波焦散光束
        if (config.enableCaustics) {
            drawCausticRays(canvas, w, h)
        }

        // 3. 遠景海洋雪粒子
        if (config.enableMarineSnow) {
            drawMarineSnowLayer(canvas, w, h, nearLayer = false)
        }

        // 4. 分層繪製生物發光水母（遠景 -> 中景 -> 近景）
        drawJellyfishLayers(canvas, w, h)

        // 5. 近景發光浮游微粒
        if (config.enableMarineSnow && !isLowPowerThrottled) {
            drawMarineSnowLayer(canvas, w, h, nearLayer = true)
        }

        // 6. 微幅邊緣深海暗角，確保桌面圖示與小工具清晰易讀
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }

    private fun updateEntities(dt: Float) {
        // 根據目前摺疊狀態與使用者密度滑桿，決定應啟用的水母數量
        val baseCount = if (profile.isUnfolded) 7 else 3
        val targetCount = (baseCount * config.densityMultiplier).roundToInt()
            .coerceIn(2, MAX_JELLYFISH)

        var activeCoverSlots = 0
        var activeExtraSlots = 0
        val extraQuota = (targetCount - 3).coerceAtLeast(0)

        for (j in jellyfishPool) {
            val shouldBeVisible = if (!j.unfoldedOnly) {
                activeCoverSlots++
                activeCoverSlots <= targetCount
            } else {
                val show = activeExtraSlots < extraQuota
                if (show) activeExtraSlots++
                show
            }

            val targetAlpha = if (shouldBeVisible) 1f else 0f
            j.visibilityAlpha += (targetAlpha - j.visibilityAlpha) * (dt * 2.2f).coerceAtMost(1f)

            // 推進傘膜脈動相位：收縮期推進速度較快，舒張期緩慢滑行
            j.phase = (j.phase + dt * j.pulseFreq * TWO_PI) % TWO_PI
            val contractionBurst = max(0f, sin(j.phase)).pow(2.2f)
            val thrust = j.baseUpVy * (0.42f + 1.45f * contractionBurst)

            // 優雅弧形橫向微擺
            val sway = sin(elapsedSeconds * 0.45f + j.tiltSeed) * 0.008f
            j.normX += (j.driftVx + sway) * dt
            j.normY -= thrust * dt

            // 越過頂部後平順從海底底部重新浮現
            if (j.normY < -0.22f) {
                j.normY = 1.20f
                // 在展開模式稍微避開正中央 0.45..0.55 摺痕區，讓畫面雙側更平衡
                var nextX = 0.12f + ((j.normX + 0.37f) % 0.76f)
                if (profile.isUnfolded && nextX in 0.45f..0.55f) {
                    nextX = if (j.id % 2 == 0) 0.28f else 0.72f
                }
                j.normX = nextX
            }
            if (j.normX < -0.14f) j.normX = 1.14f
            if (j.normX > 1.14f) j.normX = -0.14f
        }

        if (config.enableMarineSnow) {
            val activeSnow = activeMarineSnowCount()
            for (i in 0 until activeSnow) {
                val p = snowPool[i]
                val swayX = sin(elapsedSeconds * 0.35f + p.twinklePhase) * 0.004f
                p.normX += (p.driftX + swayX) * dt
                p.normY += p.driftY * dt

                if (p.normY < -0.04f) {
                    p.normY = 1.04f
                    p.normX = (p.normX + 0.29f) % 1.0f
                }
                if (p.normX < -0.04f) p.normX += 1.08f
                if (p.normX > 1.04f) p.normX -= 1.08f
            }
        }
    }

    private fun activeMarineSnowCount(): Int {
        val base = profile.marineSnowCount
        val scaled = if (isLowPowerThrottled) (base * 0.5f).roundToInt() else base
        return scaled.coerceIn(18, MAX_MARINE_SNOW)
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
        val midColor = if (pureBlack) Color.parseColor("#02050A") else palette.bgMid
        val bottomColor = if (pureBlack) Color.BLACK else palette.bgBottom

        bgShader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(topColor, midColor, bottomColor),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        bgPaint.shader = bgShader

        val radius = max(w, h) * 0.78f
        vignetteShader = RadialGradient(
            w * 0.5f, h * 0.45f, radius,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(if (pureBlack) 40 else 72, 0, 2, 8),
                Color.argb(if (pureBlack) 90 else 155, 0, 1, 5)
            ),
            floatArrayOf(0.45f, 0.80f, 1f),
            Shader.TileMode.CLAMP
        )
        vignettePaint.shader = vignetteShader
    }

    private fun parallaxOffsetX(depthMultiplier: Float, width: Float): Float {
        var dx = 0f
        if (config.enableSwipeParallax) {
            dx += (0.5f - smoothSwipeOffset) * width * 0.14f * depthMultiplier
        }
        if (config.enableGyroParallax && !isLowPowerThrottled) {
            dx += smoothGyroX * width * 0.065f * config.gyroSensitivity * depthMultiplier
        }
        return dx
    }

    private fun parallaxOffsetY(depthMultiplier: Float, height: Float): Float {
        if (!config.enableGyroParallax || isLowPowerThrottled) return 0f
        return smoothGyroY * height * 0.045f * config.gyroSensitivity * depthMultiplier
    }

    private fun drawCausticRays(canvas: Canvas, w: Float, h: Float) {
        val rayCount = profile.causticRayCount.coerceAtMost(causticRays.size)
        val pureBlackFactor = if (config.isPureBlackBackground()) 0.52f else 1.0f
        val glowBoost = config.glowIntensity * pureBlackFactor
        val baseColor = config.palette.causticColor
        val r = Color.red(baseColor)
        val g = Color.green(baseColor)
        val b = Color.blue(baseColor)

        val parallaxShift = parallaxOffsetX(0.35f, w)

        for (i in 0 until rayCount) {
            val ray = causticRays[i]
            val sway = sin(elapsedSeconds * ray.swaySpeed + ray.swayPhase)
            val shimmer = 0.62f + 0.38f * cos(elapsedSeconds * (ray.swaySpeed * 1.4f) + ray.swayPhase)
            val alpha = (24f * ray.intensity * shimmer * glowBoost).roundToInt().coerceIn(4, 52)

            val topX = ray.anchorX * w + parallaxShift + sway * w * 0.04f
            val topHalfW = w * ray.widthRatio * 0.42f
            val length = h * ray.lengthRatio
            val angleRad = Math.toRadians((ray.baseAngleDeg + sway * 5.5f).toDouble())
            val bottomCenterX = topX + (sin(angleRad) * length).toFloat()
            val bottomHalfW = topHalfW * 3.1f

            reusablePath.reset()
            reusablePath.moveTo(topX - topHalfW, -h * 0.04f)
            reusablePath.lineTo(topX + topHalfW, -h * 0.04f)
            reusablePath.lineTo(bottomCenterX + bottomHalfW, length)
            reusablePath.lineTo(bottomCenterX - bottomHalfW, length)
            reusablePath.close()

            causticPaint.shader = LinearGradient(
                topX, 0f, bottomCenterX, length,
                intArrayOf(
                    Color.argb(alpha, r, g, b),
                    Color.argb((alpha * 0.42f).roundToInt(), r, g, b),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(reusablePath, causticPaint)
        }
    }

    private fun drawMarineSnowLayer(canvas: Canvas, w: Float, h: Float, nearLayer: Boolean) {
        val count = activeMarineSnowCount()
        val palette = config.palette
        val glowScale = config.glowIntensity * (if (config.isPureBlackBackground()) 0.85f else 1f)

        for (i in 0 until count) {
            val p = snowPool[i]
            val isNear = p.depth >= 0.72f
            if (isNear != nearLayer) continue

            val px = p.normX * w + parallaxOffsetX(p.depth * 0.9f, w)
            val py = p.normY * h + parallaxOffsetY(p.depth * 0.9f, h)
            val wrappedX = ((px % w) + w) % w
            val wrappedY = ((py % h) + h) % h

            val twinkle = 0.45f + 0.55f * sin(elapsedSeconds * p.twinkleSpeed + p.twinklePhase)
            val color = if (p.colorSlot >= 0) palette.jellyColors[p.colorSlot] else palette.snowColor
            val alpha = ((45f + p.depth * 115f) * twinkle * glowScale).roundToInt().coerceIn(18, 220)
            val radius = p.radiusDp * profile.density * (0.75f + 0.25f * twinkle)

            // 較近微粒加上柔和發光外圈
            if (isNear && radius > 3.2f) {
                snowPaint.color = withAlpha(color, (alpha * 0.28f).roundToInt())
                canvas.drawCircle(wrappedX, wrappedY, radius * 2.5f, snowPaint)
            }
            snowPaint.color = withAlpha(color, alpha)
            canvas.drawCircle(wrappedX, wrappedY, radius, snowPaint)
        }
    }

    private fun drawJellyfishLayers(canvas: Canvas, w: Float, h: Float) {
        val palette = config.palette
        val baseUnit = min(w, h) * 0.095f * profile.scaleFactor

        for (j in jellyfishPool) {
            if (j.visibilityAlpha <= 0.02f) continue

            val depthParallax = when (j.depthLayer) {
                0 -> 0.36f
                1 -> 0.78f
                else -> 1.24f
            }
            val depthOpacity = when (j.depthLayer) {
                0 -> 0.44f
                1 -> 0.78f
                else -> 0.96f
            }

            val cx = j.normX * w + parallaxOffsetX(depthParallax, w)
            val cy = j.normY * h + parallaxOffsetY(depthParallax, h)
            val radius = baseUnit * j.depthScale

            // 視錐剔除，節省離屏繪圖成本
            if (cx < -radius * 3.2f || cx > w + radius * 3.2f ||
                cy < -radius * 5.0f || cy > h + radius * 3.5f
            ) {
                continue
            }

            val primaryColor = palette.jellyColors[j.colorIndex % palette.jellyColors.size]
            val accentColor = palette.jellyColors[(j.colorIndex + 1) % palette.jellyColors.size]
            val masterAlpha = (j.visibilityAlpha * depthOpacity).coerceIn(0f, 1f)

            drawSingleJellyfish(
                canvas = canvas,
                j = j,
                cx = cx,
                cy = cy,
                baseRadius = radius,
                primaryColor = primaryColor,
                accentColor = accentColor,
                masterAlpha = masterAlpha
            )
        }
    }

    private fun drawSingleJellyfish(
        canvas: Canvas,
        j: JellyfishEntity,
        cx: Float,
        cy: Float,
        baseRadius: Float,
        primaryColor: Int,
        accentColor: Int,
        masterAlpha: Float
    ) {
        // 傘膜脈動變形：sin(phase) > 0 時收縮變窄拉長，< 0 時舒張變寬
        val pulse = sin(j.phase)
        val bellRx = baseRadius * (1.0f - 0.14f * pulse)
        val bellRy = baseRadius * (0.76f + 0.16f * pulse)
        val glowFactor = config.glowIntensity * masterAlpha
        val coreBrightness = 0.76f + 0.24f * max(0f, pulse)

        // 游動傾角隨水平漂移微幅擺動
        val tiltDeg = sin(elapsedSeconds * 0.5f + j.tiltSeed) * 11f + j.driftVx * 520f

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(tiltDeg)

        // A. 柔和生物發光外暈（深海微光散射）
        val auraRadius = bellRx * 2.35f
        glowPaint.shader = RadialGradient(
            0f, -bellRy * 0.12f, auraRadius,
            intArrayOf(
                withAlpha(primaryColor, (72f * glowFactor * coreBrightness).roundToInt()),
                withAlpha(accentColor, (26f * glowFactor).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, -bellRy * 0.12f, auraRadius, glowPaint)

        // B. 細長生物發光觸手（繪於傘膜下緣之後）
        drawTentacles(canvas, j, bellRx, bellRy, primaryColor, accentColor, masterAlpha, pulse)

        // C. 中央半透明波浪口腕（Oral Arms）
        drawOralArms(canvas, j, bellRx, bellRy, accentColor, primaryColor, masterAlpha)

        // D. 半透明發光傘膜（Bell Dome）
        bellPath.reset()
        val rimY = bellRy * 0.18f
        val domeTopY = -bellRy * 1.05f
        bellPath.moveTo(-bellRx, rimY)
        bellPath.cubicTo(
            -bellRx * 1.04f, -bellRy * 0.56f,
            -bellRx * 0.56f, domeTopY,
            0f, domeTopY
        )
        bellPath.cubicTo(
            bellRx * 0.56f, domeTopY,
            bellRx * 1.04f, -bellRy * 0.56f,
            bellRx, rimY
        )
        // 傘膜底部微幅波浪裙邊
        val scallops = 4
        val stepX = (bellRx * 2f) / scallops
        for (s in 0 until scallops) {
            val sx0 = bellRx - s * stepX
            val sx1 = sx0 - stepX
            val midX = (sx0 + sx1) * 0.5f
            val waveLift = bellRy * (0.14f + 0.05f * sin(j.phase + s * 1.2f))
            bellPath.quadTo(midX, rimY - waveLift, sx1, rimY)
        }
        bellPath.close()

        bellFillPaint.shader = RadialGradient(
            0f, -bellRy * 0.34f, bellRx * 1.25f,
            intArrayOf(
                withAlpha(Color.WHITE, (135f * masterAlpha * coreBrightness).roundToInt()),
                withAlpha(primaryColor, (150f * masterAlpha).roundToInt()),
                withAlpha(accentColor, (78f * masterAlpha).roundToInt()),
                withAlpha(primaryColor, (32f * masterAlpha).roundToInt())
            ),
            floatArrayOf(0f, 0.34f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(bellPath, bellFillPaint)

        // E. 內層發光核心器官（隨每次脈動發亮）
        innerBellPath.reset()
        val coreRx = bellRx * 0.46f
        val coreRy = bellRy * 0.56f
        innerBellPath.moveTo(-coreRx, -bellRy * 0.08f)
        innerBellPath.cubicTo(
            -coreRx * 0.95f, -coreRy * 1.08f,
            coreRx * 0.95f, -coreRy * 1.08f,
            coreRx, -bellRy * 0.08f
        )
        innerBellPath.quadTo(0f, bellRy * 0.06f, -coreRx, -bellRy * 0.08f)
        innerBellPath.close()

        bellFillPaint.shader = RadialGradient(
            0f, -coreRy * 0.5f, coreRx * 1.3f,
            intArrayOf(
                withAlpha(Color.WHITE, (195f * masterAlpha * coreBrightness).roundToInt()),
                withAlpha(accentColor, (145f * masterAlpha * coreBrightness).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(innerBellPath, bellFillPaint)

        // F. 傘膜放射狀微光脈絡（Radial Canals）
        bellStrokePaint.shader = null
        bellStrokePaint.color = withAlpha(Color.WHITE, (70f * masterAlpha).roundToInt())
        bellStrokePaint.strokeWidth = max(1.1f, baseRadius * 0.018f)
        val ribOffsets = floatArrayOf(-0.62f, -0.30f, 0f, 0.30f, 0.62f)
        for (rf in ribOffsets) {
            reusablePath.reset()
            reusablePath.moveTo(0f, domeTopY * 0.88f)
            reusablePath.quadTo(bellRx * rf * 0.9f, -bellRy * 0.45f, bellRx * rf, rimY - bellRy * 0.04f)
            canvas.drawPath(reusablePath, bellStrokePaint)
        }

        // G. 傘膜高光外輪廓與發光裙邊
        bellStrokePaint.color = withAlpha(lightenColor(primaryColor, 0.48f), (175f * masterAlpha).roundToInt())
        bellStrokePaint.strokeWidth = max(1.6f, baseRadius * 0.028f)
        canvas.drawPath(bellPath, bellStrokePaint)

        canvas.restore()
    }

    private fun drawOralArms(
        canvas: Canvas,
        j: JellyfishEntity,
        bellRx: Float,
        bellRy: Float,
        accentColor: Int,
        primaryColor: Int,
        masterAlpha: Float
    ) {
        val count = j.oralArmCount
        val armLength = bellRy * 2.55f
        val startY = bellRy * 0.02f

        for (i in 0 until count) {
            val frac = if (count <= 1) 0f else (i.toFloat() / (count - 1) - 0.5f) * 2f
            val baseX = frac * bellRx * 0.36f
            val wavePhase = j.phase * 1.1f + i * 1.45f + elapsedSeconds * 1.4f

            reusablePath.reset()
            reusablePath.moveTo(baseX, startY)

            val segments = 8
            for (s in 1..segments) {
                val t = s.toFloat() / segments
                val amp = bellRx * (0.14f + 0.24f * t)
                val x = baseX + sin(wavePhase - t * 4.4f) * amp
                val y = startY + armLength * t
                reusablePath.lineTo(x, y)
            }

            oralArmPaint.strokeWidth = max(2.2f, bellRx * 0.09f)
            oralArmPaint.shader = LinearGradient(
                baseX, startY, baseX, startY + armLength,
                intArrayOf(
                    withAlpha(accentColor, (120f * masterAlpha).roundToInt()),
                    withAlpha(primaryColor, (72f * masterAlpha).roundToInt()),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(reusablePath, oralArmPaint)
        }
    }

    private fun drawTentacles(
        canvas: Canvas,
        j: JellyfishEntity,
        bellRx: Float,
        bellRy: Float,
        primaryColor: Int,
        accentColor: Int,
        masterAlpha: Float,
        pulse: Float
    ) {
        val count = j.tentacleCount
        val startY = bellRy * 0.14f
        val maxLen = bellRy * (3.15f + 0.25f * pulse)

        for (i in 0 until count) {
            val frac = if (count <= 1) 0f else (i.toFloat() / (count - 1) - 0.5f) * 2f
            val anchorX = frac * bellRx * 0.86f
            val length = maxLen * (0.76f + 0.24f * (1f - abs(frac)))
            val wavePhase = j.phase * 0.95f + i * 0.88f + elapsedSeconds * 1.75f

            reusablePath.reset()
            reusablePath.moveTo(anchorX, startY)

            val segments = 10
            var tipX = anchorX
            var tipY = startY
            for (s in 1..segments) {
                val t = s.toFloat() / segments
                val dragSpread = frac * bellRx * 0.22f * t
                val wave = sin(wavePhase - t * 5.2f) * bellRx * (0.08f + 0.26f * t)
                tipX = anchorX + dragSpread + wave
                tipY = startY + length * t
                reusablePath.lineTo(tipX, tipY)
            }

            val tint = if (i % 3 == 0) accentColor else primaryColor
            tentaclePaint.strokeWidth = max(1.0f, bellRx * (0.022f + (if (i % 2 == 0) 0.008f else 0f)))
            tentaclePaint.shader = LinearGradient(
                anchorX, startY, anchorX, startY + length,
                intArrayOf(
                    withAlpha(tint, (150f * masterAlpha).roundToInt()),
                    withAlpha(tint, (80f * masterAlpha).roundToInt()),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.62f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(reusablePath, tentaclePaint)

            // 觸手中段偶發生物發光小光點
            if (j.depthLayer >= 1 && i % 2 == 0) {
                val beadT = 0.42f + 0.22f * sin(elapsedSeconds * 0.9f + i).coerceIn(-1f, 1f)
                val beadX = anchorX + frac * bellRx * 0.22f * beadT +
                    sin(wavePhase - beadT * 5.2f) * bellRx * (0.08f + 0.26f * beadT)
                val beadY = startY + length * beadT
                snowPaint.color = withAlpha(lightenColor(tint, 0.55f), (155f * masterAlpha).roundToInt())
                canvas.drawCircle(beadX, beadY, max(1.5f, bellRx * 0.026f), snowPaint)
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )
    }

    private fun lightenColor(color: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val r = (Color.red(color) + (255 - Color.red(color)) * f).roundToInt()
        val g = (Color.green(color) + (255 - Color.green(color)) * f).roundToInt()
        val b = (Color.blue(color) + (255 - Color.blue(color)) * f).roundToInt()
        return Color.rgb(r, g, b)
    }

    private data class PresetJelly(
        val normX: Float,
        val normY: Float,
        val depthLayer: Int,
        val depthScale: Float,
        val colorIndex: Int,
        val unfoldedOnly: Boolean
    )

    companion object {
        private const val TWO_PI = (PI * 2.0).toFloat()
        private const val MAX_JELLYFISH = 11
        private const val MAX_MARINE_SNOW = 96
        private const val MAX_CAUSTICS = 9
    }
}
