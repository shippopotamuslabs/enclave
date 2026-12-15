package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

/**
 * Enforces narrow suppressions (ENC-778): a blanket `@file:Suppress` header
 * silences every present and future finding of the named rules in a file, so
 * debt hides instead of being fixed or filed. File-level suppressions are
 * capped at [MAX_FILE_LEVEL_SUPPRESSIONS] rule IDs; anything wider belongs on
 * the specific declaration that needs it. Suppressing a custom `enclave` rule
 * is forbidden at any level, because those rules encode architecture and
 * testing contracts — the sanctioned exceptions are
 * `ForbiddenMockKInTests` in test sources, where MockK is allowed for
 * third-party SDK types with a justification comment (see
 * [ForbiddenMockKInTests]), and `ForbiddenRawColorLiteralInFeatures` in
 * `ShieldOverlay.kt` only, for the UI_DESIGN_SPEC.md §1 shield-red
 * exception (ENC-779), and `ForbiddenProductionRunBlockingAndRawScope`
 * in the ENC-780 sanctioned files only: the genuine synchronous bridges
 * over suspend APIs (ExoPlayer's TtsDataSource, the committed prompt
 * store, the LiteRT native toolsets) and the legitimate long-lived
 * scope owners (services and SupervisorJob singletons), each exempted
 * for that one file in the path-scoped table below. Matching is
 * syntax-only (annotation entries and their string arguments),
 * mirroring the other rules in this set.
 */
class ForbiddenBlanketSuppression(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenBlanketSuppression",
            severity = Severity.CodeSmell,
            description =
                "Do not use blanket suppressions. A @file:Suppress may name at most " +
                    "$MAX_FILE_LEVEL_SUPPRESSIONS rules, and custom enclave rules may not be " +
                    "suppressed outside the test-source ForbiddenMockKInTests allowlist. " +
                    "Fix the finding or suppress it on the specific declaration instead.",
            debt = Debt.TWENTY_MINS,
        )

    override fun visitKtFile(file: KtFile) {
        // The cap applies to the file's file-level suppressions in aggregate:
        // splitting one blanket header into several @file:Suppress entries of
        // three IDs each must not bypass it (ENC-778).
        val fileLevelEntries =
            file.fileAnnotationList?.annotationEntries.orEmpty()
                .filter { entry -> entry.shortName?.asString() == SUPPRESS_ANNOTATION }
        val aggregatedIds =
            fileLevelEntries.flatMap { entry ->
                entry.valueArguments.mapNotNull { argument -> stringValue(argument.getArgumentExpression()) }
            }
        if (aggregatedIds.distinct().size > MAX_FILE_LEVEL_SUPPRESSIONS) {
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(fileLevelEntries.first()),
                    message =
                        "Blanket @file:Suppress names ${aggregatedIds.distinct().size} rules in aggregate; at most " +
                            "$MAX_FILE_LEVEL_SUPPRESSIONS are allowed per file. Remove the header, fix the " +
                            "findings, and suppress any remainder on the specific declaration (ENC-778).",
                ),
            )
        }
        super.visitKtFile(file)
    }

    override fun visitAnnotationEntry(annotationEntry: KtAnnotationEntry) {
        super.visitAnnotationEntry(annotationEntry)
        if (annotationEntry.shortName?.asString() != SUPPRESS_ANNOTATION) return
        val ruleIds = annotationEntry.valueArguments.mapNotNull { argument -> stringValue(argument.getArgumentExpression()) }
        if (ruleIds.isEmpty()) return

        val path = annotationEntry.containingKtFile.virtualFilePath ?: ""
        val isTestSource = TestPathFilters.isTestSource(path)

        for (ruleId in ruleIds) {
            val normalizedId = ruleId.substringAfterLast(':')
            if (normalizedId !in ENCLAVE_RULE_IDS) continue
            if (isTestSource && normalizedId in TEST_SOURCE_ALLOWLIST) continue
            // Path-scoped sanctioned exceptions (ENC-779): each entry exempts
            // one rule in one file only; no other site qualifies.
            if (PATH_SCOPED_EXEMPTIONS.any { it.ruleId == normalizedId && path.endsWith(it.pathSuffix) }) continue
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(annotationEntry),
                    message =
                        "Forbidden suppression of custom enclave rule `$normalizedId`. Fix the finding " +
                            "instead of suppressing the contract it enforces (ENC-778).",
                ),
            )
        }
    }

    private fun stringValue(expression: KtExpression?): String? =
        when (expression) {
            is KtStringTemplateExpression ->
                expression.entries.singleOrNull()?.let { entry ->
                    (entry as? KtLiteralStringTemplateEntry)?.text
                }
            else -> null
        }

    companion object {
        private const val SUPPRESS_ANNOTATION = "Suppress"
        private const val MAX_FILE_LEVEL_SUPPRESSIONS = 3

        private val TEST_SOURCE_ALLOWLIST = setOf("ForbiddenMockKInTests")

        /** One rule exempted in one file (matched by path suffix). */
        private data class PathScopedExemption(val ruleId: String, val pathSuffix: String)

        // UI_DESIGN_SPEC.md §1 names the shield red `Color.Red` a semantic
        // exception, so ShieldOverlay may suppress the raw-color rule there.
        // ENC-780: each entry below exempts the runBlocking/raw-scope rule
        // in exactly one sanctioned file (synchronous bridges and
        // long-lived scope owners; see ForbiddenProductionRunBlockingAndRawScope).
        private val PATH_SCOPED_EXEMPTIONS =
            setOf(
                PathScopedExemption(
                    ruleId = "ForbiddenRawColorLiteralInFeatures",
                    pathSuffix = "/ShieldOverlay.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/tts/TtsDataSource.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/inference/RoomCommittedInferencePromptStore.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/conversation/LiteRtNativeToolsets.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/tts/TtsPlaybackController.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/telemetry/FirebaseIdTokenCache.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/repository/StudioRepositoryImpl.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/security/ApiKeyManager.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/sync/SearchToolSettingsSyncQueue.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/inference/ActiveChatTurnStore.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/service/ChatInferenceService.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/service/CacSessionProgressService.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/moa/service/InferenceService.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/service/MultimediaGenerationService.kt",
                ),
                PathScopedExemption(
                    ruleId = "ForbiddenProductionRunBlockingAndRawScope",
                    pathSuffix = "/delegates/LiveVoiceCoordinator.kt",
                ),
            )

        // Derived from the rule-set provider's registered rules (ENC-782),
        // never a hand-copied list: a rule added to EnclaveRuleSetProvider
        // is covered here automatically. Lazy so provider instantiation
        // (which constructs this rule) never re-enters this initializer.
        private val ENCLAVE_RULE_IDS: Set<String> by lazy { EnclaveRuleSetProvider.registeredRuleIds() }
    }
}
