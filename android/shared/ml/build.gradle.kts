// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

// The model files live in models/ at the repository root (Git LFS, one folder and model card per
// model); only the .tflite files go into the app, as assets of this module.
val modelAssets = layout.buildDirectory.dir("generated/models")
val copyModels by tasks.registering(Sync::class) {
    from(rootProject.layout.projectDirectory.dir("../models")) {
        include("*/*.tflite")
        eachFile { path = name }
    }
    includeEmptyDirs = false
    into(modelAssets)
    val target = modelAssets.get().asFile
    doLast {
        val files = target.listFiles().orEmpty()
        // A checkout without Git LFS has 130-byte pointer files instead of the models.
        check(files.isNotEmpty() && files.all { it.length() > 1024 }) {
            "Model files missing or LFS pointers: run git lfs pull (models/README.md)"
        }
    }
}
tasks.named("preBuild") { dependsOn(copyModels) }

android {
    sourceSets["main"].assets.directories.add(modelAssets.get().asFile.path)
}

// LiteRT pulls Play AI-pack delivery (WorkManager, Play services) for downloadable models.
// Our models ship as plain assets, so it stays out: no Play services in a no-network app.
configurations.configureEach { exclude(group = "com.google.android.play") }

dependencies {
    implementation(project(":shared:native"))
    implementation(libs.litert)
    implementation(libs.litert.gpu)
    // MediaTek NPU: LiteRT's dispatch and on-device compiler plugin (Apache-2.0, about 0.5 MB);
    // they load the phone's own NeuroPilot libraries at run time (ADR-0027).
    implementation(libs.litert.npu.mediatek)
}
