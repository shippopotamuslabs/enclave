package com.browntowndev.enclave.core.ui.component

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

internal fun createVideoPlaybackHandle(
    context: Context,
    localUri: String,
    autoPlay: Boolean,
    muted: Boolean,
): VideoPlaybackHandle =
    ExoVideoPlaybackHandle(
        context = context,
        localUri = localUri,
        autoPlay = autoPlay,
        muted = muted,
    )

interface VideoPlaybackHandle {
    val player: Player
    var playWhenReady: Boolean
    var volume: Float

    fun release()
}

private class ExoVideoPlaybackHandle(
    context: Context,
    localUri: String,
    autoPlay: Boolean,
    muted: Boolean,
) : VideoPlaybackHandle {
    override val player: ExoPlayer =
        ExoPlayer.Builder(context).build().apply {
            val audioAttributes =
                AudioAttributes
                    .Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
            setAudioAttributes(audioAttributes, true)

            setMediaItem(MediaItem.fromUri(localUri.toUri()))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = autoPlay
            volume = if (muted) 0f else 1f
            prepare()
        }

    override var playWhenReady: Boolean
        get() = player.playWhenReady
        set(value) {
            player.playWhenReady = value
        }

    override var volume: Float
        get() = player.volume
        set(value) {
            player.volume = value
        }

    override fun release() {
        player.release()
    }
}

internal const val CONTROL_FADE_DELAY_MILLIS = 1_000L
