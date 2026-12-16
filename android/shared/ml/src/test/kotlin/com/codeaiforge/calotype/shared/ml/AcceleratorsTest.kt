// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AcceleratorsTest {
    @Test
    fun fallback_goes_npu_gpu_cpu_from_the_preferred_one() {
        assertEquals(listOf(ModelAccelerator.NPU, ModelAccelerator.GPU, ModelAccelerator.CPU), fallbackChain(ModelAccelerator.NPU))
        assertEquals(listOf(ModelAccelerator.GPU, ModelAccelerator.CPU), fallbackChain(ModelAccelerator.GPU))
        assertEquals(listOf(ModelAccelerator.CPU), fallbackChain(ModelAccelerator.CPU))
    }

    @Test
    fun the_gpu_stays_the_default_until_the_phone_says_otherwise() {
        // ADR-0027: flip to NPU only with docs/tests/model-accelerators.md showing it faster with parity.
        assertEquals(ModelAccelerator.GPU, PREFERRED_ACCELERATOR)
    }

    @Test
    fun gpu_runs_the_models_at_full_precision() {
        // FP16 left a noise floor and ghosts in the person mask (#78).
        val options = compileOptions(setOf(Accelerator.GPU, Accelerator.CPU))
        assertEquals(CompiledModel.GpuOptions.Precision.FP32, options.gpuOptions?.precision)
    }

    @Test
    fun record_names_where_each_model_ran() {
        assertEquals("faces on npu", recordedPurpose("faces", ModelAccelerator.NPU))
        assertEquals("segmentation on gpu", recordedPurpose("segmentation", ModelAccelerator.GPU))
    }

    @Test
    fun npu_options_point_litert_at_the_folder_with_the_dispatch_library() {
        val dir = createTempDirectory("native").toFile()
        try {
            File(dir, "libLiteRt.so").writeText("")
            assertNull(npuEnvironmentOptions(dir))
            File(dir, "libLiteRtDispatch_MediaTek.so").writeText("")
            val options = checkNotNull(npuEnvironmentOptions(dir))
            assertEquals(dir.path, options[Environment.Option.DispatchLibraryDir])
            assertEquals(dir.path, options[Environment.Option.CompilerPluginLibraryDir])
        } finally {
            dir.deleteRecursively()
        }
        assertNull(npuEnvironmentOptions(File("does-not-exist")))
    }

    @Test
    fun mask_iou_counts_pixels_above_one_half() {
        val a = floatArrayOf(0.9f, 0.9f, 0.1f, 0.6f)
        val b = floatArrayOf(0.9f, 0.2f, 0.1f, 0.7f)
        assertEquals(2f / 3, maskIou(a, b), 1e-6f)
        assertEquals(1f, maskIou(FloatArray(4), FloatArray(4)), 0f)
    }

    @Test
    fun landmark_error_is_the_mean_2d_distance() {
        val a = floatArrayOf(0f, 0f, 5f, 10f, 10f, 0f)
        val b = floatArrayOf(3f, 4f, -5f, 10f, 10f, 9f) // z ignored: distances 5 and 0
        assertEquals(2.5f, meanPointError(a, b), 1e-6f)
    }

    @Test
    fun face_iou_matches_each_reference_face_to_its_best_counterpart() {
        val a = Face(0.1f, 0.1f, 0.5f, 0.5f, 0.9f)
        val b = Face(0.6f, 0.6f, 0.9f, 0.9f, 0.8f)
        assertEquals(1f, faceIou(listOf(a, b), listOf(b, a)), 1e-6f)
        assertEquals(0.5f, faceIou(listOf(a, b), listOf(a)), 1e-6f)
        assertEquals(1f, faceIou(emptyList(), emptyList()), 0f)
        assertEquals(0.25f, maxAbsDiff(floatArrayOf(0.5f, 0.1f), floatArrayOf(0.25f, 0.1f)), 1e-6f)
    }
}
