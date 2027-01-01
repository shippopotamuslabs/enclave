package com.browntowndev.enclave.core.ui.checkout

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Shared Enclave Cloud checkout session state (ENC-1375, extracted from the
 * paywall and onboarding copies of ENC-1453). Owns the request token, the
 * in-flight flag, the awaiting-return flag, and the checkout-URL channel.
 * Every state transition is handed to the owner as ONE atomic
 * [applyCheckoutState] call (starting, error), so the owning ViewModel
 * applies a single `update { copy(...) }` per transition and rendered
 * state stays in the surface that already owns it.
 *
 * Semantics (identical on both surfaces): a second subscribe tap while a
 * request is in flight is ignored; a success emits the checkout URL for the
 * route to open and arms the resume retry; a failure surfaces the no-charge
 * message inline; invalidating drops a late success and any buffered URL.
 * A throwing [startCheckout] is reported via [onStartException] (required:
 * every site states its recording policy) and then treated as the same
 * failure. [CancellationException] always propagates.
 */
class CheckoutCoordinator(
    private val scope: CoroutineScope,
    private val startCheckout: suspend () -> Result<String>,
    private val retryEntitlement: () -> Unit,
    private val applyCheckoutState: (starting: Boolean, error: String?) -> Unit,
    private val onStartException: (Exception) -> Unit,
) {
    private val checkoutChannel = Channel<String>(Channel.BUFFERED)
    val checkoutUrlEvents: Flow<String> = checkoutChannel.receiveAsFlow()

    private var activeCheckoutRequest = 0
    private var starting = false
    private var awaitingCheckoutReturn = false

    fun subscribe() {
        if (starting) return
        val request = ++activeCheckoutRequest
        starting = true
        applyCheckoutState(true, null)
        scope.launch {
            val result =
                try {
                    startCheckout()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onStartException(e)
                    Result.failure(e)
                }
            result
                .onSuccess { url ->
                    if (request == activeCheckoutRequest) {
                        awaitingCheckoutReturn = true
                        starting = false
                        applyCheckoutState(false, null)
                        checkoutChannel.trySend(url)
                    }
                }.onFailure {
                    if (request == activeCheckoutRequest) {
                        starting = false
                        applyCheckoutState(false, START_CHECKOUT_ERROR_MESSAGE)
                    }
                }
        }
    }

    fun onCheckoutOpenFailed() {
        awaitingCheckoutReturn = false
        applyCheckoutState(starting, OPEN_CHECKOUT_ERROR_MESSAGE)
    }

    fun onResume() {
        if (!awaitingCheckoutReturn) return
        awaitingCheckoutReturn = false
        retryEntitlement()
    }

    fun invalidate() {
        activeCheckoutRequest++
        awaitingCheckoutReturn = false
        while (checkoutChannel.tryReceive().isSuccess) {
            Unit
        }
        starting = false
        applyCheckoutState(false, null)
    }

    companion object {
        const val START_CHECKOUT_ERROR_MESSAGE =
            "Could not start checkout. No charge was made. Please try again."
        const val OPEN_CHECKOUT_ERROR_MESSAGE =
            "Could not open checkout. No charge was made. Please try again."
    }
}
