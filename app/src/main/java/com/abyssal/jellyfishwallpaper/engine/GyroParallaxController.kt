package com.abyssal.jellyfishwallpaper.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import kotlin.math.PI
import kotlin.math.sin

/**
 * 輕量化陀螺儀／旋轉向量 3D 深海視差控制器。
 *
 * 僅在桌布或預覽畫面可見時註冊感測器，隱藏或進入低電量節流時立即解除註冊，
 * 並具備自動慢速基準校正（Auto-Recentering），無論以 Fold 8 摺疊單手握持或展開雙手橫持都能保持自然中心點。
 */
class GyroParallaxController(
    context: Context,
    private val onTiltUpdated: (tiltX: Float, tiltY: Float) -> Unit
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private var isRegistered = false
    private var hasBaseline = false
    private var basePitch = 0f
    private var baseRoll = 0f

    fun start() {
        if (isRegistered || sensorManager == null || rotationSensor == null) return
        hasBaseline = false
        isRegistered = sensorManager.registerListener(
            this,
            rotationSensor,
            SensorManager.SENSOR_DELAY_GAME
        )
    }

    fun stop() {
        if (!isRegistered) return
        sensorManager?.unregisterListener(this)
        isRegistered = false
        hasBaseline = false
        onTiltUpdated(0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        val rotation = currentDisplayRotation()
        when (rotation) {
            Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(
                rotationMatrix,
                SensorManager.AXIS_Y,
                SensorManager.AXIS_MINUS_X,
                remappedMatrix
            )
            Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(
                rotationMatrix,
                SensorManager.AXIS_MINUS_X,
                SensorManager.AXIS_MINUS_Y,
                remappedMatrix
            )
            Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(
                rotationMatrix,
                SensorManager.AXIS_MINUS_Y,
                SensorManager.AXIS_X,
                remappedMatrix
            )
            else -> System.arraycopy(rotationMatrix, 0, remappedMatrix, 0, 9)
        }

        SensorManager.getOrientation(remappedMatrix, orientation)
        val pitch = orientation[1] // 前後俯仰
        val roll = orientation[2]  // 左右傾斜

        if (!hasBaseline) {
            basePitch = pitch
            baseRoll = roll
            hasBaseline = true
        } else {
            // 慢速跟隨握持角度漂移，避免改變姿勢後視差鎖死在單側
            basePitch += (pitch - basePitch) * 0.015f
            baseRoll += (roll - baseRoll) * 0.015f
        }

        val deltaRoll = wrapAngle(roll - baseRoll)
        val deltaPitch = wrapAngle(pitch - basePitch)

        // 約 ±28 度對應到完整視差偏移 (-1..1)
        val normX = sin((deltaRoll * 2.0f).toDouble()).toFloat().coerceIn(-1f, 1f)
        val normY = sin((deltaPitch * 2.0f).toDouble()).toFloat().coerceIn(-1f, 1f)
        onTiltUpdated(normX, normY)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                appContext.display?.rotation ?: Surface.ROTATION_0
            } else {
                val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            }
        } catch (_: Throwable) {
            Surface.ROTATION_0
        }
    }

    private fun wrapAngle(angle: Float): Float {
        var a = angle
        val pi = PI.toFloat()
        while (a > pi) a -= 2f * pi
        while (a < -pi) a += 2f * pi
        return a
    }
}
