// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    // The develop queue's progress (DevelopProgress) is what the card shows.
    api(project(":features:capture-photo"))
}
