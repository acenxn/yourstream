package dev.yourstream.ui.screens.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.yourstream.ui.screens.R

/**
 * Hands playback off to an external video player via an `ACTION_VIEW` chooser.
 * Returns `false` if no compatible app can handle the URI.
 */
fun launchExternalPlayer(
    context: Context,
    uri: Uri,
    mimeType: String,
    title: String,
    positionMs: Long = 0L,
    headers: Map<String, String> = emptyMap(),
): Boolean {
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType.ifBlank { "video/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        putExtra("title", title)
        if (positionMs > 0L) {
            putExtra("position", positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            putExtra("from_start", false)
        }
        if (headers.isNotEmpty()) {
            val headerArray = headers.entries.flatMap { listOf(it.key, it.value) }.toTypedArray()
            putExtra("headers", headerArray)
        }
    }
    val chooser = Intent.createChooser(viewIntent, context.getString(R.string.player_open_external)).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}
