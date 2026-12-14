// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps the newest [capacity] frames for zero-shutter-lag capture; the oldest frame is closed
 * as a new one arrives. Thread-safe: the camera thread adds, the capture path takes.
 */
class FrameRing<T : AutoCloseable>(val capacity: Int) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val items = ArrayDeque<T>()
    private val size = MutableStateFlow(0)

    /** Frames currently held, for the frame-buffer meter. */
    val count: StateFlow<Int> = size.asStateFlow()

    @Synchronized
    fun add(item: T) {
        items.addLast(item)
        while (items.size > capacity) items.removeFirst().close()
        size.value = items.size
    }

    /** How many held frames match [p]. */
    @Synchronized
    fun count(p: (T) -> Boolean): Int = items.count(p)

    /** Hands every held frame to the caller, oldest first; the caller closes them. */
    @Synchronized
    fun takeAll(): List<T> {
        val taken = items.toList()
        items.clear()
        size.value = 0
        return taken
    }

    /** Hands over only the newest frame (the caller closes it); the rest stay for capture. */
    @Synchronized
    fun takeNewest(): T? = items.removeLastOrNull().also { size.value = items.size }

    @Synchronized
    fun clear() {
        items.forEach { it.close() }
        items.clear()
        size.value = 0
    }
}
