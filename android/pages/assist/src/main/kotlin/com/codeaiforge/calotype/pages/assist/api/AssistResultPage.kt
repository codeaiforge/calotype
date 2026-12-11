// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.assist.api

import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.features.describescene.api.AssistSettings
import com.codeaiforge.calotype.features.describescene.api.DescribeScene
import com.codeaiforge.calotype.pages.assist.ui.AssistResultScreen
import com.codeaiforge.calotype.pages.assist.ui.ResultText
import com.codeaiforge.calotype.shared.a11y.Speech
import com.codeaiforge.calotype.shared.config.rememberFlag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "CalotypeAssist"

/** The photo on screen is decoded at most this wide (a 300 dp strip). */
private const val SHOWN_SAMPLE = 4

/** Figma screen 15: the saved [photo], described on the phone and read aloud. */
@Composable
fun AssistResultPage(photo: Photo, onBack: () -> Unit, onTakeAnother: () -> Unit) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    val speech = remember { Speech(context) }
    DisposableEffect(Unit) { onDispose { speech.close() } }
    val voice by rememberFlag(AssistSettings.SPOKEN_GUIDANCE, true)
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var text by remember { mutableStateOf<ResultText?>(null) }

    LaunchedEffect(photo) {
        val uri = library.jpeg(photo) ?: return@LaunchedEffect
        val jpeg =
            withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: return@LaunchedEffect
        image =
            withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(
                    jpeg,
                    0,
                    jpeg.size,
                    BitmapFactory.Options().apply {
                        inSampleSize = SHOWN_SAMPLE
                    }
                )?.asImageBitmap()
            }
        val d =
            runCatching { DescribeScene.describePhoto(context, jpeg) }
                .onFailure { Log.w(TAG, "describing the photo failed", it) }
                .getOrNull()
        text = d?.let { ResultText(it.sure, it.notSure) } ?: ResultText("The photo is saved. It could not be described.", null)
    }
    val spoken = text?.let { listOfNotNull(it.sure, it.notSure?.let { n -> "Not sure: $n" }).joinToString(" ") }
    // Speech may still be starting when the text arrives; the card is also a live region for TalkBack.
    LaunchedEffect(spoken) { if (voice && spoken != null) speech.say(spoken) }

    AssistResultScreen(
        photo = image,
        text = text,
        onBack = onBack,
        onReadAgain = { spoken?.let(speech::say) },
        onShare = {
            library.jpeg(photo)?.let { uri ->
                val send =
                    Intent(Intent.ACTION_SEND)
                        .setType("image/jpeg")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, "Share photo"))
            }
        },
        onTakeAnother = onTakeAnother
    )
}
