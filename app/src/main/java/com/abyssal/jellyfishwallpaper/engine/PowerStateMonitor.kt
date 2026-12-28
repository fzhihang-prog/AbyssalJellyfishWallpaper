package com.abyssal.jellyfishwallpaper.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager

/**
 * 監聽系統省電模式與低電量狀態（電量 ≤ 20% 且未充電），
 * 讓動態桌布自動降載幀率與粒子密度，延長摺疊機續航。
 */
class PowerStateMonitor(
    context: Context,
    private val onLowPowerChanged: (Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var isRegistered = false
    private var lastLowPower = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            evaluate(intent)
        }
    }

    fun isLowPowerActive(): Boolean = lastLowPower

    fun start() {
        if (isRegistered) return
        val filter = IntentFilter().apply {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val stickyBattery = appContext.registerReceiver(receiver, filter)
        isRegistered = true
        evaluate(stickyBattery)
    }

    fun stop() {
        if (!isRegistered) return
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // 忽略未註冊狀態
        }
        isRegistered = false
    }

    private fun evaluate(batteryIntent: Intent?) {
        val powerSave = powerManager?.isPowerSaveMode == true
        var lowBatteryUnplugged = false

        val statusIntent = if (batteryIntent?.action == Intent.ACTION_BATTERY_CHANGED) {
            batteryIntent
        } else {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }

        if (statusIntent != null) {
            val level = statusIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = statusIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val plugged = statusIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            if (level >= 0 && scale > 0) {
                val pct = (level * 100f) / scale
                lowBatteryUnplugged = pct <= LOW_BATTERY_THRESHOLD_PCT && plugged == 0
            }
        }

        val lowPower = powerSave || lowBatteryUnplugged
        if (lowPower != lastLowPower) {
            lastLowPower = lowPower
            onLowPowerChanged(lowPower)
        } else {
            lastLowPower = lowPower
        }
    }

    companion object {
        private const val LOW_BATTERY_THRESHOLD_PCT = 20f
    }
}
