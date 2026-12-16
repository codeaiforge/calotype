// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.redevelopphoto.api

import android.content.Context
import android.util.Log
import com.codeaiforge.calotype.entities.burst.api.KeptBurst
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import com.codeaiforge.calotype.entities.camerasession.api.PhotoAspect
import com.codeaiforge.calotype.entities.lens.api.LensCalibrations
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.photo.api.PhotoVersion
import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.shared.c2pa.ContentCredentials
import com.codeaiforge.calotype.shared.lib.withGpsOf
import com.codeaiforge.calotype.shared.ml.FrameModels
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import com.codeaiforge.calotype.shared.nativebridge.DevelopPerformance
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uniffi.calotype_ffi.LensCorrection
import uniffi.calotype_ffi.PhotoAspect as CoreAspect

private const val TAG = "CalotypeRedevelop"

/** The portrait look a photo was taken with (#78), from its record; null for every other photo. */
internal fun portraitLookOf(record: RecordSummary?): Float? = record?.portraitFLook

sealed interface JobStatus {
    data object Waiting : JobStatus

    data object Working : JobStatus

    /** The new version, saved in app storage until the user chooses. */
    data class Done(val jpeg: File) : JobStatus

    data class Failed(val reason: String) : JobStatus
}

data class RedevelopJob(val burst: KeptBurst, val status: JobStatus) {
    val photo: Photo get() = Photo(burst.photo)
}

/** What "Use new versions" replaced, to put back with Undo (Figma screen 23). */
class Replaced internal constructor(internal val previous: List<Pair<KeptBurst, PhotoVersion>>) {
    val count: Int get() = previous.size
}

/** What "Keep both" added, to remove with Undo. */
class Added internal constructor(internal val copies: List<Pair<KeptBurst, Photo>>) {
    val count: Int get() = copies.size
}

/**
 * Re-develops kept photos with the current pipeline (ADR-0011, Figma screen 12): each kept burst
 * whose photo came from another pipeline version is developed again, on the app's one develop
 * queue, and the result waits in app storage. "Use new versions" replaces the gallery photos;
 * "Keep both" adds the new ones next to them. Nothing new is added to the picture: the same frames
 * are merged again. Offline; one instance per process so jobs survive leaving the screen.
 */
class Redevelop private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val kept = KeptBursts.of(appContext.filesDir)
    private val library = PhotoLibrary(appContext)
    private val lenses = LensCalibrations.of(appContext.filesDir)
    private val credentials = ContentCredentials(appContext.filesDir)
    private val pending = File(appContext.filesDir, "redeveloped")
    private val mutableJobs = MutableStateFlow<List<RedevelopJob>>(emptyList())
    val jobs: StateFlow<List<RedevelopJob>> = mutableJobs.asStateFlow()

    /** Kept photos the current pipeline would develop differently. Blocking (file reads). */
    fun candidates(): List<KeptBurst> = kept.redevelopable(CalotypeCore.version).filter { library.jpeg(Photo(it.photo)) != null }

    /** Queues every candidate not already queued or done, and develops them one by one. */
    fun start() {
        val queued = mutableJobs.value.map { it.burst.photo }.toSet()
        val fresh = candidates().filter { it.photo !in queued }
        if (fresh.isEmpty()) return
        mutableJobs.update { it + fresh.map { b -> RedevelopJob(b, JobStatus.Waiting) } }
        fresh.forEach { burst -> CalotypeCore.queue.launch { develop(burst) } }
    }

    private fun develop(burst: KeptBurst) {
        set(burst, JobStatus.Working)
        try {
            val rotation = burst.rotation.toUShort()
            val name = burst.photo
            val oldRecord = library.recordJson(Photo(name))
            // The photo keeps the crop it was taken with (#71): the same zoom, from its record.
            val zoom = oldRecord?.let(RecordSummary::parse)?.cropZoom ?: 1f
            // The photo keeps the shape it was taken in (#73); older records keep the sensor's.
            val aspect = oldRecord?.let(PhotoAspect::ofRecord)?.let { CoreAspect(it.long.toUInt(), it.short.toUInt()) }
            val result =
                CalotypeCore.loadKept(burst.dir.path, burst.device).use { frames ->
                    DevelopPerformance.run(appContext) { thermal ->
                        frames.develop(
                            rotation,
                            FrameModels.analyseLater(
                                appContext,
                                frames,
                                rotation,
                                eyes = oldRecord?.let(RecordSummary::parse)?.faceReference == true
                            ),
                            lenses.get(burst.cameraId)?.let {
                                LensCorrection(it.k1, it.k2)
                            },
                            zoom,
                            aspect,
                            thermal,
                            portrait = portraitLookOf(oldRecord?.let(RecordSummary::parse))
                        )
                    }
                }
            pending.mkdirs()
            // The new record keeps how the photo was taken (gallery filters).
            val mode = oldRecord?.let(CaptureMode::of) ?: CaptureMode.Photo
            // The photo keeps its place (EXIF only), written before signing (ADR-0023).
            val placed = library.current(Photo(name))?.jpeg?.let { withGpsOf(it, result.jpeg, appContext.cacheDir) }
            val (signed, recordJson) = credentials.attach(placed ?: result.jpeg, mode.writeInto(result.recordJson))
            File(pending, "$name.json").writeText(recordJson)
            val jpeg = File(pending, "$name.jpg").apply { writeBytes(signed) }
            set(burst, JobStatus.Done(jpeg))
        } catch (
            // Any failure only affects this photo: it keeps its current version.
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "re-develop failed for ${burst.photo}", e)
            set(burst, JobStatus.Failed(e.message ?: "failed"))
        }
    }

    private fun set(burst: KeptBurst, status: JobStatus) =
        mutableJobs.update { jobs -> jobs.map { if (it.burst.photo == burst.photo) it.copy(status = status) else it } }

    private fun done(): List<Pair<RedevelopJob, PhotoVersion>> = mutableJobs.value.mapNotNull { job ->
        val jpeg = (job.status as? JobStatus.Done)?.jpeg ?: return@mapNotNull null
        job to PhotoVersion(jpeg.readBytes(), File(pending, "${job.burst.photo}.json").readText())
    }

    /** Replaces each finished photo with its new version. Blocking (gallery writes). */
    fun useNewVersions(): Replaced {
        val previous = mutableListOf<Pair<KeptBurst, PhotoVersion>>()
        for ((job, version) in done()) {
            val old = library.current(job.photo) ?: continue
            if (library.replace(job.photo, version)) {
                previous += job.burst to old
                kept.developedWith(job.burst, CalotypeCore.version)
            }
        }
        finish()
        return Replaced(previous)
    }

    /** Puts the replaced versions back. */
    fun undo(replaced: Replaced) {
        // The burst goes back to its old version, so the photo can be re-developed again.
        for ((burst, old) in replaced.previous) {
            if (library.replace(Photo(burst.photo), old)) kept.saved(burst)
        }
    }

    /** Adds each finished new version as its own photo, next to the old one. Blocking. */
    fun keepBoth(): Added {
        val added =
            done().map { (job, version) ->
                // Same moment in the name, so it sorts next to the original.
                val copy = Photo(job.burst.photo + NEW_SUFFIX)
                library.add(copy, version.jpeg, version.recordJson)
                kept.developedWith(job.burst, CalotypeCore.version)
                job.burst to copy
            }
        finish()
        return Added(added)
    }

    /** Removes the photos [keepBoth] added. */
    fun undo(added: Added) {
        for ((burst, copy) in added.copies) {
            if (library.delete(copy)) kept.saved(burst)
        }
    }

    private fun finish() {
        mutableJobs.value = emptyList()
        pending.deleteRecursively()
    }

    companion object {
        /** Suffix of a kept-both new version's name. */
        const val NEW_SUFFIX = "_r"

        @Volatile private var instance: Redevelop? = null

        fun get(context: Context): Redevelop = instance ?: synchronized(this) { instance ?: Redevelop(context).also { instance = it } }
    }
}
