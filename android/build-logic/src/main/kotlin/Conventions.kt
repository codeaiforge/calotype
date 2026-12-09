// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
import com.android.build.api.dsl.CommonExtension
import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.getByType

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.v(name: String): String = findVersion(name).get().requiredVersion

internal fun VersionCatalog.lib(name: String) = findLibrary(name).get()

/** SDK levels, Java level and Compose for every Android module. */
internal fun Project.configureAndroid(android: CommonExtension) {
    pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
    android.apply {
        val (major, minor) = libs.v("compileSdk").split('.').map(String::toInt)
        compileSdk {
            version = release(major) { minorApiLevel = minor }
        }
        defaultConfig.minSdk = libs.v("minSdk").toInt()
        compileOptions.sourceCompatibility = JavaVersion.toVersion(libs.v("jvmTarget"))
        compileOptions.targetCompatibility = JavaVersion.toVersion(libs.v("jvmTarget"))
        buildFeatures.compose = true
        testOptions.unitTests.isIncludeAndroidResources = true
    }
    dependencies {
        val bom = platform(libs.lib("compose-bom"))
        add("implementation", bom)
        add("implementation", libs.lib("compose-ui"))
        add("implementation", libs.lib("compose-foundation"))
        add("implementation", libs.lib("compose-material3"))
        add("implementation", libs.lib("compose-ui-tooling-preview"))
        add("debugImplementation", libs.lib("compose-ui-tooling"))
        add("debugImplementation", libs.lib("compose-ui-test-manifest"))
        add("testImplementation", bom)
        add("testImplementation", libs.lib("junit4"))
        add("testImplementation", libs.lib("robolectric"))
        add("testImplementation", libs.lib("compose-ui-test-junit4"))
        add("testImplementation", libs.lib("roborazzi"))
        add("testImplementation", libs.lib("roborazzi-compose"))
        add("testImplementation", libs.lib("roborazzi-junit-rule"))
    }
    pluginManager.apply("io.github.takahirom.roborazzi")
    configureQuality()
}

/** ktlint and detekt on every module. */
internal fun Project.configureQuality() {
    pluginManager.apply("org.jlleitschuh.gradle.ktlint")
    pluginManager.apply("io.gitlab.arturbosch.detekt")
    extensions.configure<DetektExtension> {
        buildUponDefaultConfig = true
        config.setFrom(rootProject.file("config/detekt.yml"))
        parallel = true
    }
    // detekt 1.23 rejects the JDK 25 default; analyse as the bytecode level we compile to.
    tasks.withType(Detekt::class.java).configureEach { jvmTarget = libs.v("jvmTarget") }
}
