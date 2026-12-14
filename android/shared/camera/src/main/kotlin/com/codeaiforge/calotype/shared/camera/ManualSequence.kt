// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** After a manual sequence's last result, its last image may still be on its way. */
internal const val IMAGE_SLACK_MS = 500L

private const val NS_PER_MS = 1_000_000L

/**
 * What the camera reports about one manual sequence (#97): the camera thread records each frame's
 * start and the end, the capture path waits for them.
 */
internal class SequenceProgress {
    /** Sensor timestamps of the first and last frame started; 0 until one has. */
    @Volatile var firstStartNs = 0L
        private set

    @Volatile var lastStartNs = 0L
        private set

    private val ended = CompletableDeferred<Boolean>()

    @Synchronized
    fun started(timestampNs: Long) {
        firstStartNs = if (firstStartNs == 0L) timestampNs else minOf(firstStartNs, timestampNs)
        lastStartNs = maxOf(lastStartNs, timestampNs)
    }

    /** Every frame's result arrived. */
    fun completed() = ended.complete(true)

    /** The camera gave up on the sequence (session closed, abortCaptures). */
    fun aborted() = ended.complete(false)

    /** Ended by [ManualStop]: the frames delivered so far are kept. */
    @Volatile var stopped = false
        private set

    fun stop() {
        stopped = true
        ended.complete(false)
    }

    /** True if completed, false if aborted or stopped, null if [timeoutMs] passed first. */
    suspend fun await(timeoutMs: Long): Boolean? = withTimeoutOrNull(timeoutMs) { ended.await() }
}

/**
 * Never fewer frames after a Stop: the merge's own minimum (the core's `MIN_FRAMES`).
 */
internal const val MIN_STOPPED_FRAMES = 3

/**
 * Ends a running manual sequence early (#76, Night's Stop): the frames delivered so far are kept
 * when there are at least [MIN_STOPPED_FRAMES]. Stopping before the sequence starts ends it at once.
 */
class ManualStop {
    private var progress: SequenceProgress? = null

    /** [stop] was called. */
    @Volatile var stopped = false
        private set

    fun stop() = synchronized(this) {
        stopped = true
        progress?.stop()
    }

    internal fun attach(p: SequenceProgress) = synchronized(this) {
        progress = p
        if (stopped) p.stop()
    }
}

/** The camera a manual sequence runs on; [CameraController] in the app, a fake in tests. */
internal interface SequenceHost {
    /**
     * Pauses RAW in the repeating request, empties the ring and submits [count] frames of
     * [exposureNs] at [iso], reporting to [progress]. Returns the session it started on, or null
     * when it could not start. From here until [finish], RAW stays paused ([CameraController.resumeRaw] waits).
     */
    suspend fun start(exposureNs: Long, iso: Int, count: Int, progress: SequenceProgress): Any?

    /** The session now in use (a lens switch or leaving the screen replaces it). */
    fun session(): Any?

    /**
     * RAW frames in the ring that started at or after [fromNs]: the sequence's own (frames of the
     * repeating request still in flight when it began land in the ring too).
     */
    fun delivered(fromNs: Long): Int

    /** Sensor timestamp of the newest RAW frame that reached the ring. */
    val rawArrived: StateFlow<Long>

    /**
     * Aborts what is still in flight and empties the ring, so no long frame leaks into the next
     * burst. abortCaptures returns before the camera has discarded everything: frames that started
     * at or before [staleUntilNs] and arrive later are dropped too.
     */
    suspend fun abort(staleUntilNs: Long)

    /**
     * Gets the sequence's last images out: in brighter light the Redmi holds the newest one or two
     * RAW images until another frame is written to the stream (measured: 10 or 11 of 12 arrived).
     * Resumes RAW in the repeating request and drops its frames, those that started after [afterNs].
     */
    fun flush(afterNs: Long)

    /** The ring's frames that started at or after [fromNs] (the rest are closed). */
    fun take(fromNs: Long): TakenFrames

    /** Ends the sequence: RAW may resume again. */
    fun finish()
}

/**
 * Runs one manual sequence on [host] (#97, ADR-0035) and returns its frames, or no frames when it
 * could not start, was aborted, timed out (it is then aborted) or the session changed meanwhile:
 * the frames then in the ring are not the sequence's. Only frames from the sequence's first start
 * on are kept, so RAW frames of the repeating request still in flight when it began are left out.
 * Ended by [stop], it keeps the frames delivered so far when there are at least [MIN_STOPPED_FRAMES].
 */
internal suspend fun runManualSequence(
    host: SequenceHost,
    exposureNs: Long,
    iso: Int,
    count: Int,
    timeoutMs: Long,
    stop: ManualStop? = null
): TakenFrames {
    val progress = SequenceProgress()
    stop?.attach(progress)
    try {
        val session = host.start(exposureNs, iso, count, progress)
        val done = session?.let { progress.await(timeoutMs) }
        // Not started, or the camera changed: nothing of this sequence is in the ring to take or abort.
        val ours = session != null && host.session() === session
        // Stopped: the frames delivered are taken before the abort empties the ring.
        val kept = if (ours && done == false) keptAfterStop(host, progress, exposureNs) else null
        // A frame in flight started at most one exposure after the last start the camera reported.
        if (ours && done != true) host.abort(progress.lastStartNs.takeIf { it > 0 }?.plus(exposureNs) ?: 0L)
        if (kept != null) return kept
        if (ours && done == true) {
            host.flush(progress.lastStartNs)
            withTimeoutOrNull(IMAGE_SLACK_MS) { host.rawArrived.first { it >= progress.lastStartNs } }
        }
        val complete = ours && done == true && host.session() === session
        return if (complete) host.take(progress.firstStartNs) else noFrames()
    } finally {
        host.finish()
    }
}

/**
 * The frames a stopped sequence delivered, when there are enough of its own; null otherwise,
 * also when no frame of it had started (the ring then holds only preview frames).
 */
private suspend fun keptAfterStop(host: SequenceHost, progress: SequenceProgress, exposureNs: Long): TakenFrames? {
    if (!progress.stopped) return null
    // The frame being exposed is let in first: the camera holds the newest back until the next is written.
    val last = progress.lastStartNs
    if (last > 0) withTimeoutOrNull(exposureNs / NS_PER_MS + IMAGE_SLACK_MS) { host.rawArrived.first { it >= last } }
    val from = progress.firstStartNs
    if (from == 0L || host.delivered(from) < MIN_STOPPED_FRAMES) return null
    return host.take(from)
}

internal fun noFrames() = TakenFrames(emptyList(), emptyList(), null)

/**
 * Which of a ring's frames (sensor [timestampsNs], [hasResult] = its capture result arrived) make
 * a burst. A manual sequence ([fromNs] given): those that started at or after its first frame,
 * however long the sequence. The ring: those within [maxSpanNs] of the newest (frames left from
 * before a pause can be seconds old). Frames without a result are left out unless none has one.
 */
internal fun framesToKeep(timestampsNs: List<Long>, hasResult: List<Boolean>, fromNs: Long?, maxSpanNs: Long): List<Int> {
    val newest = timestampsNs.maxOrNull() ?: 0L
    val candidates =
        timestampsNs.indices.filter {
            if (fromNs != null) timestampsNs[it] >= fromNs else newest - timestampsNs[it] <= maxSpanNs
        }
    return candidates.filter { hasResult[it] }.ifEmpty { candidates }
}
