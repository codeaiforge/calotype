// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log

private const val TAG = "CalotypeCamera"

/** Without HIGH_SAMPLING_RATE_SENSORS, Android 12+ caps a listener at 200 Hz (5000 µs); hand shake is below 20 Hz. */
private const val MIN_PERIOD_US = 5_000

private const val MICROS_PER_SECOND = 1_000_000

/**
 * The newest [capacity] gyroscope samples (about 20 s at 200 Hz, so bursts queued behind a develop
 * still find theirs). Thread-safe: the gyro thread adds, the capture path copies.
 */
class GyroRing(val capacity: Int = 4096) {
    private val time = LongArray(capacity)
    private val x = FloatArray(capacity)
    private val y = FloatArray(capacity)
    private val z = FloatArray(capacity)
    private var next = 0
    private var size = 0

    @Synchronized
    fun add(timeNs: Long, wx: Float, wy: Float, wz: Float) {
        time[next] = timeNs
        x[next] = wx
        y[next] = wy
        z[next] = wz
        next = (next + 1) % capacity
        size = minOf(size + 1, capacity)
    }

    /** The samples from [fromNs] to [toNs] (gyro time), plus one on each side when held, oldest first. */
    @Synchronized
    fun between(fromNs: Long, toNs: Long): GyroSamples {
        val order = (0 until size).map { (next - size + it + capacity) % capacity }
        val first = (order.indexOfLast { time[it] < fromNs }).coerceAtLeast(0)
        val last = order.indexOfFirst { time[it] > toNs }.let { if (it < 0) order.size - 1 else it }
        val picked = if (order.isEmpty()) emptyList() else order.subList(first, last + 1)
        return GyroSamples(
            LongArray(picked.size) { time[picked[it]] },
            FloatArray(picked.size) { x[picked[it]] },
            FloatArray(picked.size) { y[picked[it]] },
            FloatArray(picked.size) { z[picked[it]] }
        )
    }

    @Synchronized
    fun clear() {
        next = 0
        size = 0
    }
}

/**
 * Keeps the gyroscope's samples in a [GyroRing] while the camera streams, for each frame's predicted
 * blur (#100, ADR-0030). Registered by [CameraController] only after the caller checked the
 * Hardware snapshot (ADR-0029) and called [CameraController.useGyroscope]; its own thread, so 200
 * events a second never queue behind Camera2 callbacks.
 */
internal class Gyroscope(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager?
    private val sensor: Sensor? by lazy { manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) }
    private val handler by lazy { Handler(HandlerThread("calotype-gyro").apply { start() }.looper) }
    val ring = GyroRing()

    @Volatile private var running = false

    /** Starts sampling every [periodUs] (never faster than 200 Hz); false when there is no gyroscope. */
    @Synchronized
    fun start(periodUs: Int): Boolean {
        if (running) return true
        val s = sensor ?: return false
        running = manager?.registerListener(this, s, periodUs.coerceAtLeast(MIN_PERIOD_US), handler) == true
        if (running) {
            Log.i(
                TAG,
                "gyroscope: sampling every ${periodUs.coerceAtLeast(MIN_PERIOD_US)} µs"
            )
        } else {
            Log.w(TAG, "gyroscope refused")
        }
        return running
    }

    @Synchronized
    fun stop() {
        if (!running) return
        manager?.unregisterListener(this)
        running = false
        ring.clear()
    }

    override fun onSensorChanged(event: SensorEvent) {
        ring.add(event.timestamp, event.values[0], event.values[1], event.values[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /** The sampling period for a gyroscope whose fastest rate is [maxHz], capped at 200 Hz. */
        fun periodUs(maxHz: Int): Int = if (maxHz <= 0) MIN_PERIOD_US else (MICROS_PER_SECOND / maxHz).coerceAtLeast(MIN_PERIOD_US)
    }
}
