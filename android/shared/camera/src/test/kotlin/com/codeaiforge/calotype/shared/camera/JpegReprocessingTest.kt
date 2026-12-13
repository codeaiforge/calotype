// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraMetadata
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** #112: when the camera's JPEG encoder is used, and how our YUV goes into its input image. */
class JpegReprocessingTest {
    private val raw = PixelSize(4000, 3000)

    @Test
    fun the_camera_reprocesses_only_at_the_raw_size() {
        val sizes = listOf(PixelSize(4000, 3000), PixelSize(1920, 1080))
        assertEquals(raw, reprocessSize(raw, sizes, sizes, yuvToJpeg = true))
        assertNull("no YUV → JPEG", reprocessSize(raw, sizes, sizes, yuvToJpeg = false))
        assertNull("not an input size", reprocessSize(raw, listOf(PixelSize(1920, 1080)), sizes, yuvToJpeg = true))
        assertNull("not a JPEG size", reprocessSize(raw, sizes, listOf(PixelSize(1920, 1080)), yuvToJpeg = true))
        assertNull("no RAW stream", reprocessSize(null, sizes, sizes, yuvToJpeg = true))
    }

    @Test
    fun only_a_ready_session_at_the_photos_size_encodes() {
        val ready = Reprocess.Ready(raw, haveResult = true)
        assertNull(declineReason(ready, 4000, 3000))
        assertEquals("camera JPEG off", declineReason(Reprocess.Off, 4000, 3000))
        assertEquals("camera closed", declineReason(Reprocess.Unavailable("camera closed"), 4000, 3000))
        // A 16:9, square or zoomed photo has other pixels than the session's input.
        assertEquals("photo 4000x2250, camera reprocesses 4000x3000 only", declineReason(ready, 4000, 2250))
        assertTrue(declineReason(ready, 3000, 4000)!!.startsWith("photo 3000x4000"))
        assertEquals("no capture result to reprocess against yet", declineReason(ready.copy(haveResult = false), 4000, 3000))
    }

    @Test
    fun the_isp_must_be_able_to_leave_the_pixels_alone() {
        val off = intArrayOf(CameraMetadata.NOISE_REDUCTION_MODE_OFF, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
        val edgeOff = intArrayOf(CameraMetadata.EDGE_MODE_OFF, CameraMetadata.EDGE_MODE_FAST)
        assertNull(unsupportedReason(true, off, edgeOff))
        assertEquals("no YUV reprocessing on this camera", unsupportedReason(false, off, edgeOff))
        assertEquals(
            "noise reduction cannot be turned off",
            unsupportedReason(true, intArrayOf(CameraMetadata.NOISE_REDUCTION_MODE_FAST), edgeOff)
        )
        assertEquals("edge enhancement cannot be turned off", unsupportedReason(true, off, null))
    }

    /** A 4 × 3 image: Y 0..11, U 100.., V 200.. (chroma 2 × 2). */
    private fun yuv() = Yuv420(
        4,
        3,
        ByteArray(12) { it.toByte() },
        ByteArray(4) { (100 + it).toByte() },
        ByteArray(4) { (200 + it).toByte() }
    )

    @Test
    fun planar_planes_with_padded_rows_get_each_row() {
        val y = PlaneTarget(ByteBuffer.allocate(8 * 2 + 4), rowStride = 8, pixelStride = 1)
        val u = PlaneTarget(ByteBuffer.allocate(4), rowStride = 2, pixelStride = 1)
        val v = PlaneTarget(ByteBuffer.allocate(4), rowStride = 2, pixelStride = 1)
        writeYuv420(yuv(), y, u, v)
        assertArrayEquals(bytes(0, 1, 2, 3, 0, 0, 0, 0, 4, 5, 6, 7, 0, 0, 0, 0, 8, 9, 10, 11), y.buffer.array())
        assertArrayEquals(yuv().u, u.buffer.array())
        assertArrayEquals(yuv().v, v.buffer.array())
    }

    /** NV12 / NV21 as cameras give them: one chroma buffer, U and V views one byte apart, each ending at its own last sample. */
    private fun semiPlanar(rowStride: Int, uFirst: Boolean): Triple<ByteBuffer, PlaneTarget, PlaneTarget> {
        val rows = 2
        val shared = ByteBuffer.allocate(rowStride * rows)
        fun view(offset: Int): ByteBuffer = shared.duplicate().apply {
            position(offset)
            limit(rowStride * (rows - 1) + 2 * 2 - 1 + offset)
        }.slice()
        val first = PlaneTarget(view(0), rowStride, 2)
        val second = PlaneTarget(view(1), rowStride, 2)
        return if (uFirst) Triple(shared, first, second) else Triple(shared, second, first)
    }

    @Test
    fun interleaved_chroma_is_written_either_way_round() {
        for (uFirst in listOf(true, false)) {
            val (shared, u, v) = semiPlanar(rowStride = 6, uFirst = uFirst)
            assertTrue(if (uFirst) startsJustBefore(u.buffer, v.buffer) else startsJustBefore(v.buffer, u.buffer))
            val y = PlaneTarget(ByteBuffer.allocate(12), 4, 1)
            writeYuv420(yuv(), y, u, v)
            val (a, b) = if (uFirst) 100 to 200 else 200 to 100
            val expected =
                bytes(a, b, a + 1, b + 1, 0, 0, a + 2, b + 2, a + 3, b + 3, 0, 0)
            assertArrayEquals("uFirst=$uFirst", expected, shared.array())
        }
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun separate_buffers_are_not_taken_for_interleaved_ones() {
        val a = ByteBuffer.allocate(8).apply { put(1, 7.toByte()) }
        val b = ByteBuffer.allocate(8)
        assertFalse(startsJustBefore(a, b))
        assertEquals("the test byte is put back", 7.toByte(), a.get(1))
        // Pixel stride 2 in separate buffers: written sample by sample.
        val u = PlaneTarget(ByteBuffer.allocate(8), rowStride = 4, pixelStride = 2)
        val v = PlaneTarget(ByteBuffer.allocate(8), rowStride = 4, pixelStride = 2)
        writeYuv420(yuv(), PlaneTarget(ByteBuffer.allocate(12), 4, 1), u, v)
        assertArrayEquals(bytes(100, 0, 101, 0, 102, 0, 103, 0), u.buffer.array())
        assertArrayEquals(bytes(200, 0, 201, 0, 202, 0, 203, 0), v.buffer.array())
    }

    @Test
    fun only_the_awaited_requests_answer_is_taken() {
        val answers = ReprocessAnswers()
        val late = CameraJpeg.Encoded(bytes(1), "camera")
        // Nothing awaited: a stray JPEG is dropped.
        assertFalse(answers.offer(10, late))
        answers.expect(20)
        // The timed-out request 10's JPEG and a late failure of it arrive while 20 is awaited.
        assertFalse(answers.offer(10, late))
        assertFalse(answers.offer(10, CameraJpeg.Declined("failed")))
        assertNull("nothing for 20 yet", answers.await(1))
        val mine = CameraJpeg.Encoded(bytes(2), "camera")
        assertTrue(answers.offer(20, mine))
        assertFalse("only the first answer counts", answers.offer(20, CameraJpeg.Declined("failed")))
        assertSame(mine, answers.await(1))
        answers.expect(null)
        assertFalse(answers.offer(20, mine))
    }

    @Test
    fun an_answer_from_another_thread_wakes_the_wait() {
        val answers = ReprocessAnswers()
        answers.expect(5)
        val jpeg = CameraJpeg.Encoded(bytes(3), "camera")
        Thread { answers.offer(5, jpeg) }.start()
        assertSame(jpeg, answers.await(5_000))
    }

    @Test
    fun a_request_needs_a_newer_result_and_a_free_input_image() {
        assertNull(submitRefusal(open = true, key = 2, lastKey = 1, inFlight = 1))
        assertEquals("camera closed", submitRefusal(open = false, key = 2, lastKey = 1, inFlight = 0))
        assertEquals("the capture result has no timestamp", submitRefusal(open = true, key = null, lastKey = 1, inFlight = 0))
        assertEquals("no new capture result since the last request", submitRefusal(open = true, key = 1, lastKey = 1, inFlight = 0))
        assertEquals("the camera still holds earlier input images", submitRefusal(open = true, key = 2, lastKey = 1, inFlight = 2))
    }
}
