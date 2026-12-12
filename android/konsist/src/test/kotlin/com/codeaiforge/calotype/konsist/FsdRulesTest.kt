// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.konsist

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Feature-Sliced Design rules of docs/architecture/fsd-guide.md, checked on source.
 * (Gradle checks the module dependencies; these tests check the imports.)
 */
class FsdRulesTest {
    private val root = "com.codeaiforge.calotype."
    private val layers = listOf("app", "pages", "widgets", "features", "entities", "shared")
    private val sliced = setOf("pages", "widgets", "features", "entities")

    private val files by lazy { Konsist.scopeFromProduction().files.filter { f -> f.packagee?.name?.let(::locate) != null } }

    /** (layer, slice, rest of the package) of a fully qualified name in our namespace. */
    private data class Loc(val layer: String, val slice: String?, val segment: String?)

    private fun locate(name: String): Loc? {
        val parts = name.removePrefix(root).split('.')
        val layer = parts.first()
        return if (name.startsWith(root) && layer in layers) Loc(layer, parts.getOrNull(1), parts.getOrNull(2)) else null
    }

    private fun KoFileDeclaration.loc() = locate(packagee!!.name)!!

    private fun KoFileDeclaration.ourImports() = imports.mapNotNull { imp -> locate(imp.name)?.let { imp.name to it } }

    private fun check(rule: String, violations: List<String>) =
        assertTrue("$rule\n" + violations.joinToString("\n") { "  - $it" }, violations.isEmpty())

    @Test
    fun `1 imports go downward only`() {
        val v =
            files.flatMap { f ->
                val own = layers.indexOf(f.loc().layer)
                f.ourImports().filter { (_, to) -> layers.indexOf(to.layer) < own }.map { (name, _) -> "${f.path}: $name" }
            }
        check("FSD rule 1: a layer may import only layers below it.", v)
    }

    @Test
    fun `2 no imports between slices of the same layer`() {
        val v =
            files.flatMap { f ->
                val own = f.loc()
                f
                    .ourImports()
                    .filter { (_, to) -> own.layer in sliced && to.layer == own.layer && to.slice != own.slice }
                    .map { (name, _) -> "${f.path}: $name" }
            }
        check("FSD rule 2: slices on the same layer never import each other; compose them higher up.", v)
    }

    @Test
    fun `3 other slices are imported through their api package only`() {
        val v =
            files.flatMap { f ->
                val own = f.loc()
                f
                    .ourImports()
                    .filter { (_, to) -> to.layer in sliced && to.slice != own.slice && to.segment != "api" }
                    .map { (name, _) -> "${f.path}: $name" }
            }
        check("FSD rule 3: import other slices only from their `api` package.", v)
    }

    @Test
    fun `4 shared has no business words`() {
        val words = Regex("Photo|Burst|Lens")
        val v =
            files.filter { it.loc().layer == "shared" }.flatMap { f ->
                (f.classesAndInterfacesAndObjects().map { it.name } + f.functions().map { it.name } + f.properties().map { it.name })
                    .filter { words.containsMatchIn(it) }
                    .map { "${f.path}: $it" }
            }
        check("FSD rule 4: shared holds infrastructure only; move business types to entities.", v)
    }

    @Test
    fun `5 pixels never enter compose`() {
        val pixelTypes = setOf("android.media.Image", "android.hardware.HardwareBuffer", "android.graphics.Bitmap")
        val allowed = setOf("gl", "nativebridge", "camera")
        val v =
            files
                .filterNot { it.loc().layer == "shared" && it.loc().slice in allowed }
                .flatMap { f -> f.imports.filter { it.name in pixelTypes }.map { "${f.path}: ${it.name}" } }
        check("FSD rule 5: only shared/gl, shared/native and shared/camera touch frame buffers.", v)
    }

    /**
     * ADR-0029: what the phone offers is probed in shared/hardware (and Camera2 ids/characteristics in
     * shared/camera, which it reuses); everyone else asks the `Hardware` snapshot. Applies to new code
     * only for now: the files in [probesNotYetMigrated] predate the rule. To be tightened: remove each
     * entry as its slice moves to shared/hardware (#113), then also forbid `CameraCharacteristics`
     * capability reads outside shared/camera.
     */
    @Test
    fun `8 hardware capabilities are probed in shared hardware only`() {
        val probes =
            Regex(
                "\\b(cameraIdList|getCameraCharacteristics|getDefaultSensor|getSensorList|hdrCapabilities|isHdrSdrRatioAvailable|" +
                    "getThermalHeadroom|PerformanceHintManager|getMemoryInfo|memoryClass|FEATURE_VULKAN_\\w+|availableProcessors)\\b"
            )
        val owners = setOf("hardware", "camera")
        val v =
            files
                .filterNot { it.loc().layer == "shared" && it.loc().slice in owners }
                .filterNot { f -> probesNotYetMigrated.any { f.path.endsWith(it) } }
                .filter { probes.containsMatchIn(it.text) }
                .map { "${it.path}: ${probes.find(it.text)!!.value}" }
        check("ADR-0029: ask shared/hardware's Hardware snapshot instead of probing the phone.", v)
    }

    /** Probes written before ADR-0029; to be migrated and removed from this list. */
    private val probesNotYetMigrated =
        listOf(
            // Gravity readings for the level, not a capability probe; may stay once reviewed.
            "shared/lib/src/main/kotlin/com/codeaiforge/calotype/shared/lib/DeviceRoll.kt",
            // Uses a hint session and reads live thermal headroom per develop (#109), not a capability
            // probe; whether hints are supported at all is in the Hardware snapshot.
            "shared/native/src/main/kotlin/com/codeaiforge/calotype/shared/nativebridge/DevelopPerformance.kt"
        )

    @Test
    fun `7 every page with a screen has an accessibility test`() {
        val tests = Konsist.scopeFromTest().files.map { it.path }
        val pages =
            files
                .filter { f ->
                    f.loc().layer == "pages" &&
                        f.functions().any { it.hasAnnotationWithName("Composable") && it.hasPublicOrDefaultModifier }
                }
                .map { it.loc().slice!! }
                .toSet()
        val v = pages.filterNot { slice -> tests.any { it.contains("/pages/") && it.contains("$slice") && it.contains("A11y") } }
        check("FSD rule 7: each page slice needs an *A11yTest (TalkBack labels, touch targets ≥ 48 dp).", v)
    }
}
