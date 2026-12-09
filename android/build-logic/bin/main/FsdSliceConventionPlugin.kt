// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.project

/** One FSD slice (or shared segment) = one Android library module. */
class FsdSliceConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("com.android.library")
            extensions.configure<LibraryExtension> {
                namespace = namespaceFor(path)
                configureAndroid(this)
            }
            enforceFsdDependencies()
            // Every layer above shared draws with the design system.
            if (Layer.of(path) != Layer.SHARED) {
                dependencies { add("implementation", project(":shared:ui")) }
            }
        }
}
