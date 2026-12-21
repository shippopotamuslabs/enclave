package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.RuleSet
import io.gitlab.arturbosch.detekt.api.RuleSetProvider

class EnclaveRuleSetProvider : RuleSetProvider {
    override val ruleSetId: String = RULE_SET_ID

    override fun instance(config: Config): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ForbiddenMaterialComposeInFeatures(config),
                ForbiddenRawColorLiteralInFeatures(config),
                ForbiddenMockKInTests(config),
                ForbiddenVerifyInViewModelTests(config),
                ForbiddenRepositoryInViewModel(config),
                ForbiddenPortInViewModel(config),
                ForbiddenDomainTypeInComposable(config),
                ForbiddenDomainTypeInUiState(config),
                ForbiddenUseCaseInFeatureMapper(config),
                ForbiddenDomainLogging(config),
                ForbiddenJsonEncodingInApplication(config),
                SwallowedCancellationInSuspend(config),
                ForbiddenTelemetrySdkOutsideRouter(config),
                ForbiddenNonNullAssertion(config),
                ForbiddenSystemClockInCore(config),
                ForbiddenDirectAndroidLog(config),
                ForbiddenBlanketSuppression(config),
                ForbiddenInlineJsonCreation(config),
                ForbiddenRawTypographyAndShapeLiteralsInFeatures(config),
                ForbiddenProductionRunBlockingAndRawScope(config),
                ForbiddenHardcodedDispatchersInApplication(config),
                ForbiddenSharedGraphViewModel(config),
                ForbiddenMultiplePublicStateFlowsInViewModel(config),
                ForbiddenEagerStateInInViewModel(config),
                ForbiddenManualFlowMirroringInViewModel(config),
                ForbiddenCombinePyramidInViewModel(config),
                ForbiddenThreadSleepAndGlobalScope(config),
                ForbiddenMutableUiState(config),
                ForbiddenAndroidTypesInUiState(config),
                ForbiddenNonLifecycleCollectAsState(config),
                ForbiddenSharedFlowForEvents(config),
                RequireStableKeysInLazyLists(config),
                ForbiddenJUnit4InTests(config),
            ),
        )

    companion object {
        const val RULE_SET_ID = "enclave"

        /**
         * The IDs of every rule this provider registers, derived from the
         * registered rule instances themselves (ENC-782): consumers such
         * as ForbiddenBlanketSuppression read this instead of keeping a
         * hand-copied ID list, so adding a rule here covers it everywhere
         * with no second edit.
         */
        fun registeredRuleIds(): Set<String> =
            EnclaveRuleSetProvider().instance(Config.empty).rules.map { rule -> rule.ruleId }.toSet()
    }
}
