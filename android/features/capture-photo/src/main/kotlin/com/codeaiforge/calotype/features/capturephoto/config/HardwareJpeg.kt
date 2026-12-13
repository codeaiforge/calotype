// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.config

/**
 * The camera's JPEG encoder through YUV reprocessing (#112, ADR-0041) for photos taken with the
 * camera open; the software encoder otherwise and whenever the camera declines.
 *
 * Off until its time and fidelity are measured on the phone (docs/tests/hardware-jpeg.md): on by
 * default only if it is faster and the decoded JPEG matches the software one by the numbers.
 */
internal const val HARDWARE_JPEG = false

/**
 * Debug builds only: this file in the app's files dir turns the camera's encoder on and also
 * encodes every photo in software, saving both into [HARDWARE_JPEG_DIR] and logging their
 * difference (docs/tests/hardware-jpeg.md). `adb shell run-as <package> touch files/<name>`.
 */
internal const val HARDWARE_JPEG_SWITCH = "hardware-jpeg-compare"

/** Where the debug comparison keeps its JPEG pairs (the app's files dir). */
internal const val HARDWARE_JPEG_DIR = "hardware-jpeg"
