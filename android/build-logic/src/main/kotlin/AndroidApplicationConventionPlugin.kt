// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("com.android.application")
            // Licences of the Android dependencies, generated into the app's resources (ADR-0017).
            pluginManager.apply("com.mikepenz.aboutlibraries.plugin.android")
            extensions.configure<ApplicationExtension> {
                namespace = namespaceFor(path)
                defaultConfig.applicationId = providers.gradleProperty("app.applicationId").get()
                defaultConfig.targetSdk = libs.v("targetSdk").toInt()
                defaultConfig.versionName = providers.gradleProperty("app.versionName").get()
                defaultConfig.versionCode = providers.gradleProperty("app.versionCode").get().toInt()
                buildFeatures.resValues = true
                defaultConfig.resValue("string", "app_name", providers.gradleProperty("app.displayName").get())
                // arm64 only (docs/VERSIONS.md): no 32-bit builds.
                defaultConfig.ndk.abiFilters += "arm64-v8a"
                // Release: R8 and resource shrinking, signed with the upload key when the release
                // workflow provides it (ADR-0043); without it the bundle is built unsigned.
                val uploadStore = providers.environmentVariable("CALOTYPE_UPLOAD_STORE_FILE").orNull
                val upload =
                    uploadStore?.let {
                        signingConfigs.create("upload") {
                            storeFile = file(it)
                            storePassword = providers.environmentVariable("CALOTYPE_UPLOAD_STORE_PASSWORD").get()
                            keyAlias = providers.environmentVariable("CALOTYPE_UPLOAD_KEY_ALIAS").get()
                            keyPassword = providers.environmentVariable("CALOTYPE_UPLOAD_KEY_PASSWORD").get()
                        }
                    }
                buildTypes.getByName("release") {
                    isMinifyEnabled = true
                    isShrinkResources = true
                    proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
                    if (upload != null) signingConfig = upload
                }
                // Release-like build for measuring the budgets on a phone: R8, not debuggable,
                // debug-signed so it installs over an existing debug install (docs/device-notes).
                buildTypes.create("benchmark") {
                    initWith(buildTypes.getByName("release"))
                    signingConfig = signingConfigs.getByName("debug")
                    isDebuggable = false
                    matchingFallbacks += "release"
                }
                configureAndroid(this)
            }
            enforceFsdDependencies()
        }
}
