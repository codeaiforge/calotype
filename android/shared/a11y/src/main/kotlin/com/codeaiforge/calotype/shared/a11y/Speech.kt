// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.a11y

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

private const val TAG = "CalotypeSpeech"

/**
 * Speaks short phrases with the phone's text-to-speech, using only voices that run on the phone:
 * a voice that needs a network connection is never chosen, so nothing said leaves the phone. If
 * there is no such voice, nothing is spoken (TalkBack still reads the screen).
 */
class Speech(context: Context) : AutoCloseable {
    @Volatile private var ready = false

    /** The latest phrase asked for before the engine was ready: said once it is. */
    @Volatile private var pending: String? = null
    private val tts: TextToSpeech =
        TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS && chooseOfflineVoice()
            pending?.let(::say)
            pending = null
        }

    private fun chooseOfflineVoice(): Boolean {
        val language = Locale.getDefault().language
        val voice =
            tts.voices.orEmpty()
                .filter { !it.isNetworkConnectionRequired && it.locale.language == language }
                .minByOrNull { it.latency }
        if (voice == null) Log.w(TAG, "no on-device voice for $language; speech is off")
        return voice != null && tts.setVoice(voice) == TextToSpeech.SUCCESS
    }

    /** Says [text] now, cutting off whatever was being said. */
    fun say(text: String) {
        if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text) else pending = text
    }

    override fun close() {
        tts.stop()
        tts.shutdown()
    }
}
