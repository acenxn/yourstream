package dev.yourstream.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import dev.yourstream.ui.screens.settings.LocalAppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Picture-in-picture: while a video plays, leaving the app (home button, gesture) shrinks it into
 * a floating window instead of stopping it. The activity enters the mode; players tell it when
 * they are eligible and hide their controls while it is active.
 */
object PictureInPicture {
    private val owners = ConcurrentHashMap<Any, Boolean>()

    /** A player is on screen and playing (and the setting is on). */
    val eligible = MutableStateFlow(false)
    /** The activity is in picture-in-picture right now. */
    val active = MutableStateFlow(false)

    internal fun setEligible(owner: Any, isEligible: Boolean) {
        owners[owner] = isEligible
        eligible.value = owners.values.any { it }
    }

    internal fun clearEligible(owner: Any) {
        owners.remove(owner)
        eligible.value = owners.values.any { it }
    }
}

/** Marks the player as eligible while [playing]; cleared when the player leaves. */
@Composable
internal fun PipEligible(playing: Boolean) {
    val enabled = LocalAppSettings.current.pictureInPicture
    val owner = remember { Any() }
    DisposableEffect(owner, playing, enabled) {
        PictureInPicture.setEligible(owner, playing && enabled)
        onDispose { }
    }
    DisposableEffect(owner) {
        onDispose { PictureInPicture.clearEligible(owner) }
    }
}

@Composable
internal fun inPictureInPicture(): State<Boolean> = PictureInPicture.active.collectAsState()
