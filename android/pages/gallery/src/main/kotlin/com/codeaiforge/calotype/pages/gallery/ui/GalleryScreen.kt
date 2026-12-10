// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Screen 8, Photos (Figma node 6:104): a 3-column grid of 126 dp tiles with 3 dp gaps, newest
 * first. The filters (Night, RAW, Assist), re-develop banner and kept-frames footer arrive with
 * their features (M9).
 */
@Composable
fun GalleryScreen(tiles: List<Tile>, onBack: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas)) {
        PageTopBar("Photos", onBack)
        if (tiles.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No photos yet. Photos you take appear here.",
                    style = CalotypeType.Text13Regular,
                    color = CalotypeColor.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp)
                )
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            contentPadding = PaddingValues(start = 3.dp, end = 3.dp, top = 8.dp, bottom = 3.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding()
        ) {
            items(tiles, key = { it.key }) { tile ->
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .background(CalotypeColor.BorderDefault)
                        .clickable(role = Role.Button) { onOpen(tile.key) }
                        .semantics { contentDescription = tile.label }
                ) {
                    tile.thumbnail()?.let {
                        Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}
