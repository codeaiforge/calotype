// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.hardware

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSensor

@RunWith(RobolectricTestRunner::class)
class HardwareProbeTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test
    fun vulkan_versions_decode_like_vk_make_version() {
        assertEquals("1.3.0", vulkanVersion((1 shl 22) or (3 shl 12)))
        assertEquals("1.1.131", vulkanVersion(0x401083))
    }

    @Test
    fun hdr_types_are_named_as_dumpsys_lists_them() {
        // The Redmi's display reports types 2, 3 and 4 (#110).
        assertEquals(
            listOf("HDR10", "HLG", "HDR10+"),
            listOf(
                Display.HdrCapabilities.HDR_TYPE_HDR10,
                Display.HdrCapabilities.HDR_TYPE_HLG,
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS
            ).map(::hdrTypeName)
        )
        assertEquals("Dolby Vision", hdrTypeName(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION))
    }

    @Test
    fun sensor_rate_comes_from_min_delay() {
        assertEquals(400, maxRateHz(2500))
        assertEquals(0, maxRateHz(0))
    }

    @Test
    fun a_gyroscope_is_found_with_its_fastest_rate() {
        assertEquals(Sensors(gyroscope = false, gyroscopeMaxHz = 0), sensors(context))
        val gyro = ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE)
        shadowOf(gyro).setMinDelay(2500)
        shadowOf(context.getSystemService(SensorManager::class.java)).addSensor(gyro)
        assertEquals(Sensors(gyroscope = true, gyroscopeMaxHz = 400), sensors(context))
    }

    @Test
    fun memory_and_cores_are_read() {
        val m = memory(context)
        assertTrue(m.cpuCores >= 1)
        assertTrue(m.memoryClassMb > 0)
    }

    @Test
    fun an_emulated_display_without_hdr_reports_none() {
        val d = display(context)
        assertTrue(d.hdrTypes.isEmpty())
        assertFalse(d.hdrSdrRatioAvailable)
    }
}
