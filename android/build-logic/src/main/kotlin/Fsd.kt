// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.ProjectDependency

/**
 * Feature-Sliced Design layers, top to bottom (docs/architecture/fsd-guide.md).
 * A module may depend only on layers below its own; `shared` segments may use each other.
 */
enum class Layer {
    APP,
    PAGES,
    WIDGETS,
    FEATURES,
    ENTITIES,
    SHARED,
    ;

    companion object {
        fun of(path: String): Layer? =
            when (path.removePrefix(":").substringBefore(':')) {
                "app" -> APP
                "pages" -> PAGES
                "widgets" -> WIDGETS
                "features" -> FEATURES
                "entities" -> ENTITIES
                "shared" -> SHARED
                else -> null
            }
    }
}

/** Path segments that are Java keywords get another package name. */
private val keywordPackages = mapOf("native" to "nativebridge")

/** `:features:capture-photo` → `com.codeaiforge.calotype.features.capturephoto` */
internal fun namespaceFor(path: String): String =
    "com.codeaiforge.calotype." +
        path.removePrefix(":").split(':').joinToString(".") { keywordPackages[it] ?: it.replace("-", "") }

/** Fails configuration when a project dependency points upward or sideways. */
internal fun Project.enforceFsdDependencies() {
    val own = Layer.of(path) ?: return
    configurations.configureEach {
        dependencies.withType(ProjectDependency::class.java).configureEach {
            val target = Layer.of(path) ?: return@configureEach
            // AGP wires a module to itself for its test variants.
            if (path == this@enforceFsdDependencies.path) return@configureEach
            val allowed = own == Layer.APP || target > own || (own == Layer.SHARED && target == Layer.SHARED)
            if (!allowed) {
                throw GradleException(
                    "FSD: ${this@enforceFsdDependencies.path} (${own.name.lowercase()}) may not depend on " +
                        "$path (${target.name.lowercase()}). Imports go downward only and never sideways " +
                        "(docs/architecture/fsd-guide.md).",
                )
            }
        }
    }
}
