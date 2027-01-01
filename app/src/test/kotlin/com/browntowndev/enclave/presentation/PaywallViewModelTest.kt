package com.browntowndev.enclave.presentation

import app.cash.turbine.test
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeCheckoutSessionPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension

private class RecordingViewModelErrorHandler : ViewModelErrorHandler {
    val requests = mutableListOf<ViewModelErrorRequest>()

    override val errorEvents: Flow<String> = emptyFlow()

    override fun handleError(request: ViewModelErrorRequest) {
        requests += request
    }
}

private class FakeAutoAssignLocalModelsUseCase :
    AutoAssignLocalModelsUseCase(
        getLocalModelAssetsUseCase = GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
        getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(FakeDefaultModelPort()),
        setDefaultModelUseCase = FakeSetDefaultModelUseCase(),
        getApiModelAssetsUseCase = GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
        getTtsProvidersUseCase = GetTtsProvidersUseCase(FakeTtsProviderPort()),
        getMediaProvidersUseCase = GetMediaProvidersUseCase(FakeMediaProviderPort()),
        capabilityPort = FakeLocalImageGenerationCapability(),
        observeProvidedRoster =
            ObserveProvidedRosterUseCase(FakeProvidedCatalogPort(), FakeLiveProvidedCatalogPort()),
    ) {
    override suspend fun invoke() = Unit
}

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class PaywallViewModelTest {
    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

    private val authManager = FakeAuthManager()
    private val settingsPort = FakeSettingsPort()

    private fun logoutUseCase(): LogoutUseCase =
        LogoutUseCase(
            authManager,
            FakeCleanupRepository(),
            FakeCloudSyncPort(),
            FakeAutoAssignLocalModelsUseCase(),
            FakeBiometricPort(),
            EnabledModelsGuard(
                FakeEnabledModelsPort(EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true)),
            ),
            FakeLiveProvidedCatalogPort(),
            ByokEnabledModelsGuard(
                FakeByokEnabledModelsPort(ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1"), isSeeded = true)),
            ),
            LocalEnabledModelsGuard(
                FakeLocalEnabledModelsPort(
                    LocalEnabledModelsState(enabledConfigIds = setOf("cfg-loc-1"), isSeeded = true),
                ),
            ),
            settingsPort,
        )

    private fun viewModel(
        checkoutPort: FakeCheckoutSessionPort = FakeCheckoutSessionPort(),
        entitlementPort: FakeEntitlementPort = FakeEntitlementPort(),
        errorHandler: ViewModelErrorHandler = RecordingViewModelErrorHandler(),
        startCheckoutUseCase: StartCheckoutSessionUseCase? = null,
    ): PaywallViewModel =
        PaywallViewModel(
            startCheckoutSessionUseCase = startCheckoutUseCase ?: StartCheckoutSessionUseCase(checkoutPort),
            logoutUseCase = logoutUseCase(),
            retryEntitlementCheckUseCase = RetryEntitlementCheckUseCase(entitlementPort),
            errorHandler = errorHandler,
        )

    @Test
    fun `resume after checkout triggers entitlement retry once`() =
        runTest {
            val entitlementPort = FakeEntitlementPort()
            val viewModel = viewModel(entitlementPort = entitlementPort)
            viewModel.onResume()
            assertEquals(0, entitlementPort.retryCount)

            viewModel.onSubscribeClick()
            advanceUntilIdle()
            viewModel.onResume()
            assertEquals(1, entitlementPort.retryCount)
            viewModel.onResume()
            assertEquals(1, entitlementPort.retryCount)
        }

    @Test
    fun `subscribe success emits the checkout url as an event`() =
        runTest {
            val viewModel = viewModel()
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                assertEquals(FakeCheckoutSessionPort.DEFAULT_CHECKOUT_URL, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `subscribe failure shows an error and stays on the paywall`() =
        runTest {
            val port = FakeCheckoutSessionPort().apply { shouldFail = true }
            val viewModel = viewModel(port)
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.errorMessage,
            )
        }

    @Test
    fun `checkout open failure shows its error`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            viewModel.onCheckoutOpenFailed()
            assertEquals(
                "Could not open checkout. No charge was made. Please try again.",
                viewModel.uiState.value.errorMessage,
            )
        }

    @Test
    fun `sign out during checkout drops the stale success`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            authManager.signOutResult = Result.success(Unit)
            val port = FakeCheckoutSessionPort().apply { this.gate = gate }
            val viewModel = viewModel(port)
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                viewModel.onSignOutClick()
                gate.complete(Unit)
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `sign out clears a prior checkout error`() =
        runTest {
            authManager.signOutResult = Result.success(Unit)
            val port = FakeCheckoutSessionPort().apply { shouldFail = true }
            val viewModel = viewModel(port)
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.errorMessage,
            )
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.isStartingCheckout)
        }

    @Test
    fun `sign out lands in no-account presence choice`() =
        runTest {
            authManager.signOutResult = Result.success(Unit)
            val viewModel = viewModel()
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(
                AccountPresenceChoice.NoAccount,
                settingsPort.settingsFlow.first().accountPresenceChoice,
            )
        }

    @Test
    fun `sign out failure shows an error`() =
        runTest {
            authManager.signOutResult = Result.failure(RuntimeException("boom"))
            val viewModel = viewModel()
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertEquals(
                "Could not sign out. You are still signed in. Please try again.",
                viewModel.uiState.value.errorMessage,
            )
        }

    @Test
    fun `billing selection switches period and clears the error`() =
        runTest {
            val port = FakeCheckoutSessionPort().apply { shouldFail = true }
            val viewModel = viewModel(port)
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.errorMessage,
            )

            viewModel.onBillingPeriodSelected(PaywallBillingPeriod.YEARLY)
            assertEquals(PaywallBillingPeriod.YEARLY, viewModel.uiState.value.billingPeriod)
            assertNull(viewModel.uiState.value.errorMessage)
            // ENC-1375 C7: the block reason derives immediately on selection.
            assertEquals(YEARLY_BILLING_UNAVAILABLE_MESSAGE, viewModel.uiState.value.yearlyBlockReason)

            viewModel.onBillingPeriodSelected(PaywallBillingPeriod.MONTHLY)
            assertEquals(PaywallBillingPeriod.MONTHLY, viewModel.uiState.value.billingPeriod)
            assertNull(viewModel.uiState.value.yearlyBlockReason)
        }

    @Test
    fun `subscribe while yearly is selected is blocked without calling checkout`() =
        runTest {
            val port = FakeCheckoutSessionPort()
            val viewModel = viewModel(port)
            viewModel.onBillingPeriodSelected(PaywallBillingPeriod.YEARLY)
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(0, port.callCount)
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertEquals(YEARLY_BILLING_UNAVAILABLE_MESSAGE, viewModel.uiState.value.yearlyBlockReason)
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `throwing checkout is recorded and shows the no-charge error`() =
        runTest {
            val failure = RuntimeException("thrown")
            val handler = RecordingViewModelErrorHandler()
            val throwingUseCase =
                object : StartCheckoutSessionUseCase(FakeCheckoutSessionPort()) {
                    override suspend fun invoke(): Result<String> = throw failure
                }
            val viewModel = viewModel(errorHandler = handler, startCheckoutUseCase = throwingUseCase)
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertEquals(1, handler.requests.size)
            assertEquals("paywall.checkout.start", handler.requests.single().operationName)
            assertTrue(handler.requests.single().cause === failure)
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.errorMessage,
            )
        }

    @Test
    fun `subscribe works again after switching back to monthly`() =
        runTest {
            val port = FakeCheckoutSessionPort()
            val viewModel = viewModel(port)
            viewModel.onBillingPeriodSelected(PaywallBillingPeriod.YEARLY)
            viewModel.onSubscribeClick()
            assertEquals(0, port.callCount)

            viewModel.onBillingPeriodSelected(PaywallBillingPeriod.MONTHLY)
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                assertEquals(FakeCheckoutSessionPort.DEFAULT_CHECKOUT_URL, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(1, port.callCount)
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `refresh status retries the entitlement check`() =
        runTest {
            val entitlementPort = FakeEntitlementPort()
            val viewModel = viewModel(entitlementPort = entitlementPort)
            assertEquals(0, entitlementPort.retryCount)
            viewModel.onRefreshStatusClick()
            assertEquals(1, entitlementPort.retryCount)
        }

    @Test
    fun `sign out resets the billing selection to monthly`() =
        runTest {
            authManager.signOutResult = Result.success(Unit)
            val viewModel = viewModel()
            viewModel.onBillingPeriodSelected(PaywallBillingPeriod.YEARLY)
            viewModel.onSignOutClick()
            advanceUntilIdle()
            assertEquals(PaywallBillingPeriod.MONTHLY, viewModel.uiState.value.billingPeriod)
            assertNull(viewModel.uiState.value.errorMessage)
            assertNull(viewModel.uiState.value.yearlyBlockReason)
        }
}
