// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.burst.api

import java.io.File
import java.util.Locale
import org.json.JSONObject

/**
 * A photo's RAW burst kept for re-developing (ADR-0011): its frames as zstd-compressed DNGs in
 * [dir], and what is needed to develop them again.
 */
data class KeptBurst(
    /** The photo's name (entities/photo `Photo.name`). */
    val photo: String,
    val dir: File,
    val frames: Int,
    val bytes: Long,
    /** Milliseconds since the epoch. */
    val keptAt: Long,
    /** Clockwise rotation that makes the photo upright. */
    val rotation: Int,
    /** The record's device line, naming the camera. */
    val device: String,
    /** The pipeline that developed the photo now in the gallery. */
    val pipelineVersion: String,
    /** The camera that took it, for its lens calibration; null in bursts kept before 0.9. */
    val cameraId: String? = null
) {
    /** Frame [index] as the core keeps it (`00.dng.zst`, …); null if it is not there. */
    fun frame(index: Int): File? = File(dir, "%02d.dng.zst".format(Locale.ROOT, index)).takeIf(File::exists)
}

private const val META_FILE = "kept.json"
private const val ORPHAN_AGE_MS = 5 * 60 * 1000L

/** Deletes burst folders without metadata untouched for [ORPHAN_AGE_MS]: a keep that died, never listed. */
private fun reapOrphans(root: File, now: Long) = root.listFiles().orEmpty()
    .filter { it.isDirectory && !File(it, META_FILE).exists() && now - it.lastModified() > ORPHAN_AGE_MS }
    .forEach { it.deleteRecursively() }

/** Kept bursts in app-private storage, `files/kept/<photo>/`. Not in the gallery, not backed up. */
@Suppress("TooManyFunctions") // The store is one small API over one folder.
class KeptBursts(private val root: File) {
    /** The folder for [photo]'s frames, created empty. */
    fun newDir(photo: String): File = File(root, photo).apply {
        deleteRecursively()
        mkdirs()
    }

    /** Records a burst written to [dir] (see `CopiedFrames.keepBurst`). */
    fun saved(burst: KeptBurst) {
        File(burst.dir, META).writeText(
            JSONObject()
                .put("photo", burst.photo)
                .put("frames", burst.frames)
                .put("bytes", burst.bytes)
                .put("kept_at", burst.keptAt)
                .put("rotation", burst.rotation)
                .put("device", burst.device)
                .put("pipeline_version", burst.pipelineVersion)
                .put("camera_id", burst.cameraId)
                .toString()
        )
    }

    /** Every kept burst, newest first. Folders without metadata (a write cut short) are skipped. */
    fun all(): List<KeptBurst> = root.listFiles().orEmpty().mapNotNull(::read).sortedByDescending { it.keptAt }

    fun totalBytes(): Long = all().sumOf { it.bytes }

    /** Kept photos the current pipeline would develop differently. */
    fun redevelopable(currentVersion: String): List<KeptBurst> = all().filter { it.pipelineVersion != currentVersion }

    /** After the gallery photo was replaced by a re-developed one. */
    fun developedWith(burst: KeptBurst, version: String) = saved(burst.copy(pipelineVersion = version))

    fun delete(photo: String) = File(root, photo).deleteRecursively()

    /** Deletes every burst, waiting for a keep in progress ([exclusive]) so none is left half deleted. */
    fun deleteAll() = exclusive { root.deleteRecursively() }

    /**
     * Runs [block] while no other [exclusive] block runs, in this process: a burst's keep (folder,
     * frames, metadata) and "free all" must not interleave, or frames could be left in a folder
     * without metadata, which nothing lists.
     */
    fun <T> exclusive(block: () -> T): T = synchronized(LOCK, block)

    /** Drops bursts kept longer than [period] (only raw frames: finished photos stay); returns how many. */
    fun prune(period: KeepPeriod, now: Long = System.currentTimeMillis()): Int {
        exclusive { reapOrphans(root, now) }
        val old = expired(period, now)
        old.forEach { delete(it.photo) }
        return old.size
    }

    private fun read(dir: File): KeptBurst? = runCatching {
        val j = JSONObject(File(dir, META).readText())
        KeptBurst(
            photo = j.getString("photo"),
            dir = dir,
            frames = j.getInt("frames"),
            bytes = j.getLong("bytes"),
            keptAt = j.getLong("kept_at"),
            rotation = j.getInt("rotation"),
            device = j.getString("device"),
            pipelineVersion = j.getString("pipeline_version"),
            cameraId = j.optString("camera_id").ifEmpty { null }
        )
    }.getOrNull()

    companion object {
        private const val META = META_FILE
        private val LOCK = Any()

        /** The app's store. */
        fun of(filesDir: File) = KeptBursts(File(filesDir, "kept"))
    }
}
