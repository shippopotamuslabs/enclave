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
 * exception (ENC-779). Matching is syntax-only (annotation entries and
 * their string arguments), mirroring the other rules in this set.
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
        // ENC-782: the typography/shape rule's remaining feature sites are
        // preserve-mode values with no sanctioned token at the same size
        // (off-scale 15.sp/10.sp indicator and badge text, deliberate
        // letter-spacing on uppercase headings, and the 18/29 reading-body
        // override); each file below may suppress that one rule on the
        // specific declaration only, exactly as ShieldOverlay does.
        private val PATH_SCOPED_EXEMPTIONS =
            setOf(
                PathScopedExemption(
                    ruleId = "ForbiddenRawColorLiteralInFeatures",
                    pathSuffix = "/ShieldOverlay.kt",
                ),
            ) +
                listOf(
                    "EngineLoadingIndicator.kt",
                    "GeneratingIndicator.kt",
                    "ProcessingIndicator.kt",
                    "ThoughtForHeader.kt",
                    "ThinkingIndicator.kt",
                    "ToolCallBanner.kt",
                    "AssistantResponseCards.kt",
                    "AssistantResponseTypography.kt",
                    "CompletionStep.kt",
                    "MediaStep.kt",
                    "ModelChoiceStep.kt",
                    "WelcomeAgeGateStep.kt",
                    "CostEstimateStep.kt",
                ).map { fileName ->
                    PathScopedExemption(
                        ruleId = "ForbiddenRawTypographyAndShapeLiteralsInFeatures",
                        pathSuffix = "/$fileName",
                    )
                }

        private val ENCLAVE_RULE_IDS =
            setOf(
                "ForbiddenMaterialComposeInFeatures",
                "ForbiddenRawColorLiteralInFeatures",
                "ForbiddenMockKInTests",
                "ForbiddenVerifyInViewModelTests",
                "ForbiddenRepositoryInViewModel",
                "ForbiddenDomainTypeInComposable",
                "ForbiddenPortInViewModel",
                "ForbiddenDomainTypeInUiState",
                "ForbiddenUseCaseInFeatureMapper",
                "ForbiddenDomainLogging",
                "ForbiddenJsonEncodingInApplication",
                "ForbiddenNonNullAssertion",
                "ForbiddenSystemClockInCore",
                "ForbiddenDirectAndroidLog",
                "ForbiddenBlanketSuppression",
                "ForbiddenInlineJsonCreation",
                "ForbiddenRawTypographyAndShapeLiteralsInFeatures",
            )
    }
}
