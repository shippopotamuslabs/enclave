package com.browntowndev.enclave.feature.moa.service

import android.content.ContextWrapper
import android.os.PowerManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPowerManager

/**
 * Records the pipeline executor's start and stop calls, which require no backing application context.
 */
class FakeInferenceServiceStarter : InferenceServiceStarter(ContextWrapper(null)) {
    data class StartCall(
        val chatId: String,
        val userMessage: String,
        val stateJson: String?,
    )

    val startCalls = mutableListOf<StartCall>()
    var startFailure: Throwable? = null

    var stopCount = 0
        private set

    override fun startService(
        chatId: String,
        userMessage: String,
        stateJson: String?,
        userMessageId: String?,
        assistantMessageId: String?,
        seatOverrides: Map<com.browntowndev.enclave.domain.model.inference.ModelType, com.browntowndev.enclave.domain.model.chat.ChatModelOverride>,
    ) {
        startCalls += StartCall(chatId, userMessage, stateJson)
        startFailure?.let { throw it }
    }

    override fun stopService() {
        stopCount++
    }
}

/**
 * Robolectric shadow extending the stock [ShadowPowerManager] with a settable
 * thermal-headroom forecast (the stock shadow does not implement
 * `PowerManager.getThermalHeadroom`). Tests set [headroomForecast] per case.
 */
@Implements(PowerManager::class)
class HeadroomPowerManagerShadow : ShadowPowerManager() {
    @Implementation
    fun getThermalHeadroom(forecastSeconds: Int): Float = headroomForecast

    companion object {
        @JvmField
        var headroomForecast: Float = 0.5f
    }
}
