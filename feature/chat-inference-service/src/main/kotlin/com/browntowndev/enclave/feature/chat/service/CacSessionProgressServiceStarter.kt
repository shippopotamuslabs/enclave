package com.browntowndev.enclave.feature.chat.service

import android.content.Context
import android.content.Intent
import com.browntowndev.enclave.application.port.cac.CacSessionProgressStarterPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CacSessionProgressStarterPort] implementation beside
 * [CacSessionProgressService], mirroring ChatInferenceServiceStarter:
 * start/stop intents only, no state observation. Foreground-service starts
 * rejected by the platform (app backgrounded) are logged, not crashed;
 * polling then begins at the next foreground binding transition.
 */
@Singleton
class CacSessionProgressServiceStarter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : CacSessionProgressStarterPort {
        override fun start(chatId: String) {
            val intent =
                Intent(context, CacSessionProgressService::class.java).apply {
                    action = CacSessionProgressService.ACTION_START
                    putExtra(CacSessionProgressService.EXTRA_CHAT_ID, chatId)
                }
            try {
                context.startForegroundService(intent)
                DebugLog.i(TAG, "startForegroundService invoked for chat $chatId")
            } catch (error: IllegalStateException) {
                DebugLog.w(TAG, "startForegroundService rejected for chat $chatId: " + error.message)
            }
        }

        override fun stop(chatId: String) {
            val intent =
                Intent(context, CacSessionProgressService::class.java).apply {
                    action = CacSessionProgressService.ACTION_STOP
                    putExtra(CacSessionProgressService.EXTRA_CHAT_ID, chatId)
                }
            try {
                context.startService(intent)
                DebugLog.i(TAG, "stop intent sent for chat $chatId")
            } catch (error: IllegalStateException) {
                DebugLog.w(TAG, "stop ignored; service not running for chat $chatId: " + error.message)
            }
        }

        private companion object {
            const val TAG = "CacProgressStarter"
        }
    }
