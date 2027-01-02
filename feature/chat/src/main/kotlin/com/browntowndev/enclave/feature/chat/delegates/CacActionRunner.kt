package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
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
    val hooks: CacActionOutcomeHooks = CacActionOutcomeHooks(),
)

/**
 * Per-type outcome hooks for actions that settle UI differently per
 * failure kind (ENC-1492 checkpoint-stop). A null remote/generic hook
 * keeps the default [CacActionRunner.launch] reporting for that kind.
 */
internal class CacActionOutcomeHooks(
    val onSuccess: suspend () -> Unit = {},
    val onRemoteFailure: ((CacRemoteException) -> Unit)? = null,
    val onGenericFailure: ((Exception) -> Unit)? = null,
    val onCancelled: suspend () -> Unit = {},
    val onFinally: suspend () -> Unit = {},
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
            val hooks = launchCacActionArgs.hooks
            try {
                block()
                hooks.onSuccess()
            } catch (error: CancellationException) {
                hooks.onCancelled()
                throw error
            } catch (error: CacRemoteException) {
                val hook = hooks.onRemoteFailure
                if (hook != null) {
                    hook(error)
                } else {
                    reportDefaultFailure(launchCacActionArgs, error)
                }
            } catch (error: Exception) {
                val hook = hooks.onGenericFailure
                if (hook != null) {
                    hook(error)
                } else {
                    reportDefaultFailure(launchCacActionArgs, error)
                }
            } finally {
                hooks.onFinally()
            }
        }

    private suspend fun reportDefaultFailure(
        launchCacActionArgs: LaunchCacActionArgs,
        error: Exception,
    ) {
        errorHandler.handleChatFailure(
            operationName = launchCacActionArgs.operationName,
            userMessage = launchCacActionArgs.userMessage(error),
            cause = error,
            devMessage = launchCacActionArgs.message,
        )
        launchCacActionArgs.onError()
    }
}
