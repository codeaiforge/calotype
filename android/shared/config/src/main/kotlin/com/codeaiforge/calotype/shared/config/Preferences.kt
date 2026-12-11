// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.config

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Name of the app's one preferences file (app-private; "Delete all app data" clears it). */
private const val FILE = "calotype"

/** A boolean the user chose, kept across restarts. */
fun readFlag(context: Context, key: String, default: Boolean): Boolean =
    context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(key, default)

fun writeFlag(context: Context, key: String, value: Boolean) {
    context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(key, value).apply()
}

/** One of several options the user chose (stored by name), kept across restarts. */
fun readChoice(context: Context, key: String, default: String): String =
    context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(key, default) ?: default

fun writeChoice(context: Context, key: String, value: String) {
    context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(key, value).apply()
}

/** [readFlag] as Compose state; setting it writes through. */
@Composable
fun rememberFlag(key: String, default: Boolean): MutableState<Boolean> {
    val context = LocalContext.current.applicationContext
    return remember(key) {
        object : MutableState<Boolean> {
            private var current by mutableStateOf(readFlag(context, key, default))
            override var value: Boolean
                get() = current
                set(v) {
                    current = v
                    writeFlag(context, key, v)
                }

            override fun component1() = value

            override fun component2(): (Boolean) -> Unit = { value = it }
        }
    }
}

/** Forgets every choice ("Delete all app data"). */
fun clearFlags(context: Context) {
    context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().commit()
}
