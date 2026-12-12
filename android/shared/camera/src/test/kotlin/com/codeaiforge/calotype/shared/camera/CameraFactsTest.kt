// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.util.SizeF
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowCameraCharacteristics

@RunWith(RobolectricTestRunner::class)
class CameraFactsTest {
    @Test
    fun the_redmi_ultra_wide_maps_to_its_camprobe_facts() {
        // docs/device-notes/redmi-note-14-5g.md: id 2, 1.65 mm on 3.66 × 2.74 mm → 16 mm, RAW.
        val c = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(c).apply {
            set(CameraCharacteristics.LENS_FACING, CameraMetadata.LENS_FACING_BACK)
            set(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL, CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3)
            set(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
                intArrayOf(
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW,
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING
                )
            )
            set(
                CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,
                intArrayOf(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            )
            set(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, floatArrayOf(1.65f))
            set(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE, SizeF(3.66f, 2.74f))
        }
        val f = cameraFacts("2", c)
        assertEquals(
            CameraFacts(
                id = "2",
                facing = "back",
                hardwareLevel = "LEVEL_3",
                raw = true,
                manualSensor = true,
                yuvReprocessing = true,
                logical = false,
                ois = false,
                equivalentMm = f.equivalentMm
            ),
            f
        )
        assertEquals(16f, f.equivalentMm!!, 0.5f)
    }

    @Test
    fun missing_keys_mean_not_offered() {
        val f = cameraFacts("9", ShadowCameraCharacteristics.newCameraCharacteristics())
        assertEquals(CameraFacts("9", "external", "unknown", false, false, false, false, false, null), f)
    }
}
