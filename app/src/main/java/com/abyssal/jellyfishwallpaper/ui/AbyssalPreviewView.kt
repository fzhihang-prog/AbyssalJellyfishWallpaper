package com.abyssal.jellyfishwallpaper.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.abyssal.jellyfishwallpaper.engine.AbyssalRenderer
import com.abyssal.jellyfishwallpaper.engine.FoldDisplayMode
import com.abyssal.jellyfishwallpaper.engine.FoldDisplayProfile
import com.abyssal.jellyfishwallpaper.model.WallpaperConfig

/**
 * 設定頁全螢幕即時預覽元件，共用與動態桌布完全相同的 AbyssalRenderer。
 * 支援左右滑動模擬主畫面分頁視差，並可強制切換模擬 Fold 8 封面／展開構圖。
 */
class AbyssalPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr), Choreographer.FrameCallback {

    private val renderer = AbyssalRenderer()
    private var config: WallpaperConfig = WallpaperConfig()
    private var forcedMode: FoldDisplayMode? = null
    private var isAnimating: Boolean = false
    private var lastFrameNanos: Long = 0L
    private var lastRenderNanos: Long = 0L

    private var dragStartX: Float = 0f
    private var swipeOffset: Float = 0.5f

    var onProfileChanged: ((FoldDisplayProfile) -> Unit)? = null

    fun setConfig(newConfig: WallpaperConfig) {
        this.config = newConfig
        renderer.updateConfig(newConfig)
        invalidate()
    }

    fun setForcedFoldMode(mode: FoldDisplayMode?) {
        this.forcedMode = mode
        if (width > 0 && height > 0) {
            renderer.updateSurface(width, height, resources.displayMetrics.density, forcedMode)
            onProfileChanged?.invoke(renderer.currentProfile())
        }
    }

    fun setGyroTilt(tiltX: Float, tiltY: Float) {
        renderer.setGyroTilt(tiltX, tiltY)
    }

    fun startAnimation() {
        if (isAnimating) return
        isAnimating = true
        lastFrameNanos = 0L
        lastRenderNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stopAnimation() {
        if (!isAnimating) return
        isAnimating = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            renderer.updateSurface(w, h, resources.displayMetrics.density, forcedMode)
            onProfileChanged?.invoke(renderer.currentProfile())
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isAnimating) return
        val targetFps = config.fpsCap.fps.toFloat()
        val minInterval = (1_000_000_000L / targetFps).toLong()

        if (lastRenderNanos == 0L || (frameTimeNanos - lastRenderNanos) >= (minInterval - 1_200_000L)) {
            lastRenderNanos = frameTimeNanos
            invalidate()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) {
            1f / 60f
        } else {
            ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        }
        lastFrameNanos = now
        renderer.renderFrame(canvas, dt)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.x
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (width > 0) {
                    val dx = (event.x - dragStartX) / width.toFloat()
                    dragStartX = event.x
                    swipeOffset = (swipeOffset - dx * 0.85f).coerceIn(0f, 1f)
                    renderer.setSwipeOffset(swipeOffset)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }
}
