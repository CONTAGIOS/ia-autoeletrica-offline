package io.github.contagios.iaauto

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.StatFs

/** Leituras reais do aparelho: modelo, processador, memória, temperatura e bateria. */
class DeviceProbe(private val context: Context) {
  private val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
  private val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager

  fun info(): Map<String, Any?> {
    val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    return mapOf(
      "fabricante" to Build.MANUFACTURER,
      "modelo" to Build.MODEL,                 // SM-G780F = Exynos 990, SM-G780G = Snapdragon 865
      "hardware" to Build.HARDWARE,
      "soc_fabricante" to Build.SOC_MANUFACTURER,
      "soc_modelo" to Build.SOC_MODEL,
      "android" to Build.VERSION.RELEASE,
      "api" to Build.VERSION.SDK_INT,
      "ram_total_mb" to (mi.totalMem / MB).toInt(),
      "ram_livre_mb" to (mi.availMem / MB).toInt(),
      "limite_memoria_baixa_mb" to (mi.threshold / MB).toInt(),
      "heap_max_app_mb" to (Runtime.getRuntime().maxMemory() / MB).toInt(),
      "armazenamento_livre_mb" to (freeStorageBytes() / MB).toInt(),
    )
  }

  fun freeStorageBytes(): Long = StatFs(context.filesDir.absolutePath).availableBytes

  /** Memória do próprio app (PSS, em MB). Debug.getMemoryInfo não tem limite de frequência para o próprio processo. */
  fun appPssMb(): Int {
    val mi = Debug.MemoryInfo()
    Debug.getMemoryInfo(mi)
    return mi.totalPss / 1024
  }

  fun systemAvailMb(): Int {
    val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    return (mi.availMem / MB).toInt()
  }

  fun thermalStatus(): Int = pm.currentThermalStatus

  /** Pode devolver NaN em aparelhos sem suporte; chamar no máximo a cada poucos segundos. */
  fun thermalHeadroom(): Float? = pm.getThermalHeadroom(10).takeIf { !it.isNaN() }

  fun battery(): Pair<Int?, Float?> {
    val i: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    if (i == null) return null to null
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
    val pct = if (level >= 0 && scale > 0) level * 100 / scale else null
    val tc = if (temp != Int.MIN_VALUE) temp / 10f else null
    return pct to tc
  }

  companion object {
    private const val MB = 1024L * 1024L
    fun thermalName(s: Int?): String = when (s) {
      null -> "?"
      PowerManager.THERMAL_STATUS_NONE -> "normal"
      PowerManager.THERMAL_STATUS_LIGHT -> "leve"
      PowerManager.THERMAL_STATUS_MODERATE -> "moderado"
      PowerManager.THERMAL_STATUS_SEVERE -> "severo"
      PowerManager.THERMAL_STATUS_CRITICAL -> "crítico"
      PowerManager.THERMAL_STATUS_EMERGENCY -> "emergência"
      PowerManager.THERMAL_STATUS_SHUTDOWN -> "desligamento"
      else -> s.toString()
    }
  }
}
