// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/** One grid cell: what TalkBack reads, and its thumbnail once loaded. */
class Tile(val key: String, val label: String, val thumbnail: @Composable () -> ImageBitmap?)
