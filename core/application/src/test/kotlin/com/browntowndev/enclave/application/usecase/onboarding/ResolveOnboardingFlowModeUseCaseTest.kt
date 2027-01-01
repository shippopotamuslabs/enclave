package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResolveOnboardingFlowModeUseCaseTest {
    private lateinit var apiModelRepository: FakeApiModelPort
    private lateinit var activeModelProvider: FakeActiveModelProvider
    private lateinit var entitlementPort: FakeEntitlementPort
    private lateinit var useCase: ResolveOnboardingFlowModeUseCaseImpl

    @BeforeEach
    fun setUp() {
        apiModelRepository = FakeApiModelPort()
        activeModelProvider = FakeActiveModelProvider()
        entitlementPort = FakeEntitlementPort()
        useCase =
            ResolveOnboardingFlowModeUseCaseImpl(
                apiModelRepository = apiModelRepository,
                activeModelProvider = activeModelProvider,
                observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(entitlementPort),
            )
    }

    private fun seedCredentials() {
        apiModelRepository.seedCredentials(
            listOf(
                ApiCredentials(
                    id = ApiCredentialsId("cred-1"),
                    displayName = "OpenRouter",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "openrouter",
                ),
            ),
        )
    }

    private fun seedSyncedSlot() {
        activeModelProvider.configurationsByType[ModelType.MAIN] =
            ActiveModelConfiguration(
                id = ApiModelConfigurationId("cfg-main"),
                isLocal = false,
                name = "Synced Main",
                modelId = "gpt-4",
                systemPrompt = null,
                temperature = null,
                topK = null,
                topP = null,
                maxTokens = null,
                minP = null,
                repetitionPenalty = null,
                contextWindow = null,
                thinkingEnabled = false,
            )
    }

    @Test
    @DisplayName("OB-FLOW-01 — No synced data yields FULL flow")
    fun `invoke with no credentials and no slot configs returns FULL`() =
        runTest {
            assertEquals(OnboardingFlowMode.FULL, useCase())
        }

    @Test
    @DisplayName("OB-FLOW-02 — Synced credentials without entitlement yield FULL flow (ENC-1452)")
    fun `invoke with credentials and signed-out entitlement returns FULL`() =
        runTest {
            seedCredentials()

            assertEquals(OnboardingFlowMode.FULL, useCase())
        }

    @Test
    @DisplayName("OB-FLOW-03 — Synced slot without entitlement yields FULL flow (ENC-1452)")
    fun `invoke with configured text slot and signed-out entitlement returns FULL`() =
        runTest {
            seedSyncedSlot()

            assertEquals(OnboardingFlowMode.FULL, useCase())
        }

    @Test
    @DisplayName("OB-FLOW-04 — Synced credentials plus entitled verdict yield RESTORED flow")
    fun `invoke with credentials and entitled verdict returns RESTORED`() =
        runTest {
            seedCredentials()
            entitlementPort.setEntitlementState(EntitlementState.Entitled())

            assertEquals(OnboardingFlowMode.RESTORED, useCase())
        }

    @Test
    @DisplayName("OB-FLOW-05 — Synced slot plus entitled verdict yield RESTORED flow")
    fun `invoke with configured text slot and entitled verdict returns RESTORED`() =
        runTest {
            seedSyncedSlot()
            entitlementPort.setEntitlementState(EntitlementState.Entitled())

            assertEquals(OnboardingFlowMode.RESTORED, useCase())
        }

    @Test
    @DisplayName("OB-FLOW-06 — Checking waits for the verdict, then entitled yields RESTORED (ENC-1452)")
    fun `invoke with synced slot waits out Checking then returns RESTORED on entitled`() =
        runTest {
            seedSyncedSlot()
            entitlementPort.setEntitlementState(EntitlementState.Checking)

            val deferred = async { useCase() }
            runCurrent()
            assertFalse(deferred.isCompleted)

            entitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()

            assertEquals(OnboardingFlowMode.RESTORED, deferred.await())
        }

    @Test
    @DisplayName("OB-FLOW-07 — Checking waits for the verdict, then not entitled yields FULL (ENC-1452)")
    fun `invoke with synced slot waits out Checking then returns FULL on not entitled`() =
        runTest {
            seedSyncedSlot()
            entitlementPort.setEntitlementState(EntitlementState.Checking)

            val deferred = async { useCase() }
            runCurrent()
            assertFalse(deferred.isCompleted)

            entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            advanceUntilIdle()

            assertEquals(OnboardingFlowMode.FULL, deferred.await())
        }

    @Test
    @DisplayName("OB-FLOW-08 — Synced slot plus error verdict yields FULL flow")
    fun `invoke with configured text slot and error verdict returns FULL`() =
        runTest {
            seedSyncedSlot()
            entitlementPort.setEntitlementState(EntitlementState.Error)

            assertEquals(OnboardingFlowMode.FULL, useCase())
        }

    @Test
    @DisplayName("OB-FLOW-09 — Entitled verdict without synced data yields FULL flow")
    fun `invoke with entitled verdict and no synced data returns FULL`() =
        runTest {
            entitlementPort.setEntitlementState(EntitlementState.Entitled())

            assertEquals(OnboardingFlowMode.FULL, useCase())
        }

    @Test
    @DisplayName("OB-FLOW-10 — No synced data resolves FULL without waiting out Checking")
    fun `invoke with no synced data and Checking returns FULL immediately`() =
        runTest {
            entitlementPort.setEntitlementState(EntitlementState.Checking)

            val deferred = async { useCase() }
            runCurrent()

            assertTrue(deferred.isCompleted)
            assertEquals(OnboardingFlowMode.FULL, deferred.await())
        }

    @Test
    @DisplayName("OB-FLOW-11 — Checking that never settles times out to FULL (ENC-1452 C3)")
    fun `invoke with synced slot and unsettled Checking returns FULL after settle timeout`() =
        runTest {
            seedSyncedSlot()
            entitlementPort.setEntitlementState(EntitlementState.Checking)

            val deferred = async { useCase() }
            runCurrent()
            assertFalse(deferred.isCompleted)

            advanceTimeBy(ENTITLEMENT_SETTLE_TIMEOUT_MS)
            runCurrent()

            assertTrue(deferred.isCompleted)
            assertEquals(OnboardingFlowMode.FULL, deferred.await())
        }
}
