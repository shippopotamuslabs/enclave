package com.browntowndev.enclave.core.infrastructure.data.media

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidVoiceChatAudioRoute
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : VoiceChatAudioRoutePort {
        private val audioManager: AudioManager =
            context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        @Volatile
        private var isActive: Boolean = false

        private val configurationCallbacks =
            object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) {
                    if (isActive) {
                        applySpeakerphoneRoute()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = Unit
            }

        init {
            context.registerComponentCallbacks(configurationCallbacks)
        }

        override fun activateSpeakerphone() {
            isActive = true
            applySpeakerphoneRoute()
        }

        override fun deactivateSpeakerphone() {
            isActive = false
            restoreDefaultRoute()
        }

        private fun applySpeakerphoneRoute() {
            runCatching {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                val speakerDevice =
                    audioManager.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                if (speakerDevice != null) {
                    val routed = audioManager.setCommunicationDevice(speakerDevice)
                    DebugLog.d(TAG, "Speakerphone route applied: routed=$routed")
                } else {
                    DebugLog.d(TAG, "No built-in speaker communication device; keeping platform default")
                }
            }.onFailure { error ->
                DebugLog.e(TAG, "Failed to activate speakerphone route: ${error.message}")
            }
        }

        private fun restoreDefaultRoute() {
            runCatching {
                audioManager.clearCommunicationDevice()
                audioManager.mode = AudioManager.MODE_NORMAL
                DebugLog.d(TAG, "Speakerphone route cleared")
            }.onFailure { error ->
                DebugLog.e(TAG, "Failed to deactivate speakerphone route: ${error.message}")
            }
        }

        private companion object {
            const val TAG = "AndroidVoiceChatAudioRoute"
        }
    }
