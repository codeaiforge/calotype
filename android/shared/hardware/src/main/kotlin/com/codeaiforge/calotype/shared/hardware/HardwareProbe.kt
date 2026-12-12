// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.hardware

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PerformanceHintManager
import android.os.PowerManager
import android.view.Display
import com.codeaiforge.calotype.shared.camera.cameraFacts
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MICROS_PER_SECOND = 1_000_000
internal const val BYTES_PER_MB = 1024L * 1024L

/** VK_MAKE_VERSION bit layout: major 10 bits, minor 10 bits, patch 12 bits. */
private const val VK_MAJOR_SHIFT = 22
private const val VK_MINOR_SHIFT = 12
private const val VK_MINOR_MASK = 0x3ff
private const val VK_PATCH_MASK = 0xfff

/**
 * Probes the [Hardware] once per process, on a background thread, and keeps the result. Each area
 * has one probe function; a probe that fails reports "not available" instead of throwing.
 */
object HardwareProbe {
    private val lock = Mutex()

    @Volatile private var cached: Hardware? = null

    /** The snapshot, probed on first call (off the main thread) and cached. */
    suspend fun get(context: Context): Hardware = cached ?: lock.withLock {
        cached ?: withContext(Dispatchers.IO) { probe(context.applicationContext) }.also { cached = it }
    }

    private fun probe(context: Context) = Hardware(
        cameras = runCatching { cameraFacts(context) }.getOrDefault(emptyList()),
        gpu = gpu(context),
        display = display(context),
        sensors = sensors(context),
        performance = performance(context),
        memory = memory(context)
    )
}

/** Vulkan from PackageManager; the core's backend and adapter from its GPU self-test (runs once). */
internal fun gpu(context: Context): Gpu {
    val features = context.packageManager.systemAvailableFeatures
    fun version(name: String) = features.firstOrNull { it.name == name }?.version
    val core = runCatching { CalotypeCore.capabilities() }.getOrNull()
    return Gpu(
        vulkanLevel = version(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL),
        vulkanVersion = version(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)?.let(::vulkanVersion),
        coreBackend = core?.backend,
        coreAdapter = core?.adapter
    )
}

/** A VK_MAKE_VERSION number as "major.minor.patch" (0x403000 → "1.3.0"). */
internal fun vulkanVersion(v: Int) = "${v ushr VK_MAJOR_SHIFT}.${(v shr VK_MINOR_SHIFT) and VK_MINOR_MASK}.${v and VK_PATCH_MASK}"

/** Display.HdrCapabilities type constants as names. */
internal fun hdrTypeName(type: Int) = when (type) {
    Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
    Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
    Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
    else -> "type $type"
}

internal fun display(context: Context): DisplayFacts {
    val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    val hdr = display?.hdrCapabilities
    val types =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            display?.mode?.supportedHdrTypes
        } else {
            @Suppress("DEPRECATION")
            hdr?.supportedHdrTypes
        }
    return DisplayFacts(
        hdrTypes = types?.sorted()?.map(::hdrTypeName).orEmpty(),
        maxLuminanceNits = hdr?.desiredMaxLuminance?.takeIf { it > 0f },
        hdrSdrRatioAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && display?.isHdrSdrRatioAvailable == true
    )
}

/** Hz from Sensor.minDelay (µs between events; 0 means on-change only). */
internal fun maxRateHz(minDelayMicros: Int) = if (minDelayMicros > 0) MICROS_PER_SECOND / minDelayMicros else 0

internal fun sensors(context: Context): Sensors {
    val gyro = context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    return Sensors(gyroscope = gyro != null, gyroscopeMaxHz = gyro?.let { maxRateHz(it.minDelay) } ?: 0)
}

internal fun performance(context: Context): Performance {
    val headroom = context.getSystemService(PowerManager::class.java)?.getThermalHeadroom(0)
    val hintRate = context.getSystemService(PerformanceHintManager::class.java)?.preferredUpdateRateNanos
    return Performance(
        thermalHeadroom = headroom != null && !headroom.isNaN(),
        performanceHint = hintRate != null && hintRate > 0
    )
}

internal fun memory(context: Context): Memory {
    val am = context.getSystemService(ActivityManager::class.java)
    val info = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
    return Memory(
        totalRamMb = info.totalMem / BYTES_PER_MB,
        memoryClassMb = am?.memoryClass ?: 0,
        lowRamDevice = am?.isLowRamDevice == true,
        cpuCores = Runtime.getRuntime().availableProcessors()
    )
}
