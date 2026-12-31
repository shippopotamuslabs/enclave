package com.browntowndev.enclave.core.ui.component

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

internal class ExoAudioPlaybackHandle(
    context: Context,
    localUri: String,
    autoPlay: Boolean,
    muted: Boolean,
) {
    val player: ExoPlayer =
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(localUri.toUri()))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = autoPlay
            volume = if (muted) 0f else 1f
            prepare()
        }

    var playWhenReady: Boolean
        get() = player.playWhenReady
        set(value) {
            player.playWhenReady = value
        }

    var volume: Float
        get() = player.volume
        set(value) {
            player.volume = value
        }

    fun release() {
        player.release()
    }
}
