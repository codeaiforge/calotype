// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.camerasession.api.portraitFNumber
import com.codeaiforge.calotype.entities.camerasession.api.setPortraitFNumber
import com.codeaiforge.calotype.widgets.portraitblur.api.PortraitBanner
import com.codeaiforge.calotype.widgets.portraitblur.api.PortraitBlurSlider

/** Under the shutter in Portrait (Figma 38:575): what the blur is and is not. */
internal const val PORTRAIT_FOOTER = "Blur around people · the subject is never changed"

/** After a Portrait shot that found nobody to blur around. */
internal const val NO_PERSON_TEXT = "No person found — saved without blur"

/** Portrait's blur slider as screen state: the f-number, written through to preferences. */
@Stable
internal class PortraitBlur(private val context: Context) {
    var fNumber by mutableFloatStateOf(portraitFNumber(context))
        private set

    fun choose(value: Float) {
        fNumber = value
        setPortraitFNumber(context, value)
    }
}

@Composable
internal fun rememberPortraitBlur(): PortraitBlur {
    val context = LocalContext.current.applicationContext
    return remember { PortraitBlur(context) }
}

/** The f-number a shot carries: the slider's when Portrait is chosen ([portrait]), none in the other modes. */
internal fun PortraitBlur.shotF(portrait: Boolean): Float? = fNumber.takeIf { portrait }

/** The banner under the overlay chips while Portrait is chosen; TalkBack hears it when it appears. */
@Composable
internal fun PortraitBannerSlot(mode: ViewfinderMode) {
    if (mode.isPortrait) PortraitBanner(Modifier.padding(top = 8.dp))
}

/** The blur slider in its bar above the mode strip while Portrait is chosen (Figma 38:575). */
@Composable
internal fun PortraitSliderSlot(mode: ViewfinderMode, blur: PortraitBlur) {
    if (mode.isPortrait) PortraitBlurSlider(blur.fNumber, blur::choose, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}
