package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.handleChatExceptionalFailure
import com.browntowndev.enclave.feature.chat.handleChatFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class LaunchCacActionArgs(
    val scope: CoroutineScope,
    val operationName: String,
    val message: String,
    val userMessage: (Throwable) -> String,
    val onError: suspend () -> Unit = {},
)

/**
 * One launch-and-report shape for CAC chat actions: rethrows
 * cancellation, reports every other failure through the error handler,
 * then runs [LaunchCacActionArgs.onError] so partial UI (e.g. chooser
 * loading) settles instead of sticking.
 */
internal class CacActionRunner(
    private val errorHandler: ViewModelErrorHandler,
) {
    fun reportExceptionalFailure(operationName: String, cause: Exception, devMessage: String) {
        errorHandler.handleChatExceptionalFailure(
            operationName = operationName,
            cause = cause,
            devMessage = devMessage,
        )
    }

    fun launch(
        launchCacActionArgs: LaunchCacActionArgs,
        block: suspend () -> Unit,
    ): Job =
        launchCacActionArgs.scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                errorHandler.handleChatFailure(
                    operationName = launchCacActionArgs.operationName,
                    userMessage = launchCacActionArgs.userMessage(error),
                    cause = error,
                    devMessage = launchCacActionArgs.message,
                )
                launchCacActionArgs.onError()
            }
        }
}
