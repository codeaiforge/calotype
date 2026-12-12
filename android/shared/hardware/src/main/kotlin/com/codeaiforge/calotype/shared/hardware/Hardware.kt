// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.hardware

import com.codeaiforge.calotype.shared.camera.CameraFacts

/**
 * What this phone's hardware offers, probed once per process by [HardwareProbe] (ADR-0029). Plain,
 * immutable data: features ask it ("can I use X?") instead of probing Android themselves.
 */
data class Hardware(
    /** Every camera, the hidden ones (ids 0–9 that answer) included. */
    val cameras: List<CameraFacts>,
    val gpu: Gpu,
    /**
     * The NPU path, e.g. "MediaTek Neuron via LiteRT". Null until shared/ml knows whether LiteRT can
     * use the NPU (#108); shared/ml fills it then. Not probed here.
     */
    val npu: String? = null,
    val display: DisplayFacts,
    val sensors: Sensors,
    val performance: Performance,
    val memory: Memory
)

data class Gpu(
    /** FEATURE_VULKAN_HARDWARE_LEVEL (0 or 1), null without Vulkan. */
    val vulkanLevel: Int?,
    /** FEATURE_VULKAN_HARDWARE_VERSION decoded, e.g. "1.3.0". */
    val vulkanVersion: String?,
    /** The core's compute backend ("vulkan", "cpu" …), from its GPU self-test (ADR-0004). */
    val coreBackend: String?,
    /** The wgpu adapter the core picked, e.g. "PowerVR BXM-8-256". */
    val coreAdapter: String?
)

data class DisplayFacts(
    /** Display.HdrCapabilities types: "HDR10", "HLG", "HDR10+", "Dolby Vision". */
    val hdrTypes: List<String>,
    /** Desired max luminance in nits; null when the display does not say. */
    val maxLuminanceNits: Float?,
    /** Display.isHdrSdrRatioAvailable (API 34+): HDR and SDR content can be mixed (Ultra HDR). */
    val hdrSdrRatioAvailable: Boolean
)

data class Sensors(
    val gyroscope: Boolean,
    /** The gyroscope's fastest rate (1 / Sensor.minDelay), 0 when absent or on-change only. */
    val gyroscopeMaxHz: Int
)

data class Performance(
    /** PowerManager.getThermalHeadroom answers (not NaN). */
    val thermalHeadroom: Boolean,
    /** PerformanceHintManager is available and reports a preferred update rate. */
    val performanceHint: Boolean
)

data class Memory(
    val totalRamMb: Long,
    /** ActivityManager.memoryClass: this app's heap limit in MB. */
    val memoryClassMb: Int,
    val lowRamDevice: Boolean,
    val cpuCores: Int
)
