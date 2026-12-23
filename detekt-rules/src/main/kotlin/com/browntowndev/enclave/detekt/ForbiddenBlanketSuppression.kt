package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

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
 * exception (ENC-779).
 *
 * ENC-897: `@Suppress("LargeClass")`, `@Suppress("TooManyFunctions")`, and
 * `@Suppress("LongParameterList")` on a ViewModel class or its constructor
 * are forbidden outside [VIEW_MODEL_COMPLEXITY_ALLOWLIST]. File-level
 * suppressions of those ids are forbidden in a file that declares a
 * ViewModel, for the same reason. Matching is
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
                    "LargeClass, TooManyFunctions, and LongParameterList may not be suppressed " +
                    "on a ViewModel outside the shrinking allowlist. " +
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
        reportFileLevelViewModelComplexity(file, fileLevelEntries, aggregatedIds)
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
            val normalizedId = normalizedRuleId(ruleId)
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
        reportViewModelComplexitySuppression(annotationEntry, ruleIds, path)
    }

    private fun reportFileLevelViewModelComplexity(
        file: KtFile,
        fileLevelEntries: List<KtAnnotationEntry>,
        aggregatedIds: List<String>,
    ) {
        if (fileLevelEntries.isEmpty()) return
        val path = file.virtualFilePath
        if (!complexitySuppressionInScope(path)) return
        if (!file.collectDescendantsOfType<KtClass>().any { candidate -> ViewModelDetection.isConcreteViewModelClass(candidate) }) return
        reportComplexitySuppressions(Entity.from(fileLevelEntries.first()), aggregatedIds, "this file")
    }

    private fun reportViewModelComplexitySuppression(
        annotationEntry: KtAnnotationEntry,
        ruleIds: List<String>,
        path: String,
    ) {
        if (!complexitySuppressionInScope(path)) return
        val klass = viewModelTarget(annotationEntry) ?: return
        val className = klass.name ?: "anonymous"
        reportComplexitySuppressions(Entity.from(annotationEntry), ruleIds, className)
    }

    private fun complexityRuleIds(ids: List<String>): List<String> =
        ids.map { id -> normalizedRuleId(id) }.filter { id -> id in VIEW_MODEL_COMPLEXITY_RULES }.distinct()

    private fun reportComplexitySuppressions(
        entity: Entity,
        ruleIds: List<String>,
        target: String,
    ) {
        complexityRuleIds(ruleIds).forEach { ruleId ->
            report(
                CodeSmell(
                    issue = issue,
                    entity = entity,
                    message = viewModelComplexityMessage(ruleId, target),
                ),
            )
        }
    }

    private fun normalizedRuleId(ruleId: String): String = ruleId.substringAfterLast(':')

    private fun complexitySuppressionInScope(path: String): Boolean {
        if (!EnclavePathFilters.isEnforcedMain(path)) return false
        return !EnclavePathFilters.isAllowlistedFile(path, VIEW_MODEL_COMPLEXITY_ALLOWLIST)
    }

    private fun viewModelTarget(annotationEntry: KtAnnotationEntry): KtClass? {
        val owner = annotationEntry.parent?.parent
        return when (owner) {
            is KtClass ->
                owner.takeIf { candidate -> ViewModelDetection.isConcreteViewModelClass(candidate) }
                    ?: owner.collectDescendantsOfType<KtClass>().firstOrNull { candidate -> ViewModelDetection.isConcreteViewModelClass(candidate) }
            is KtPrimaryConstructor -> (owner.parent as? KtClass)?.takeIf { candidate -> ViewModelDetection.isConcreteViewModelClass(candidate) }
            is KtSecondaryConstructor -> (owner.parent as? KtClass)?.takeIf { candidate -> ViewModelDetection.isConcreteViewModelClass(candidate) }
            else -> null
        }
    }

    private fun viewModelComplexityMessage(
        ruleId: String,
        target: String,
    ): String =
        "Forbidden suppression of `$ruleId` on ViewModel `$target`. " +
            "Shrink the ViewModel instead of suppressing the complexity rule (ENC-897)."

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

        /** Stock complexity rules that must not hide a God ViewModel (ENC-897). */
        private val VIEW_MODEL_COMPLEXITY_RULES =
            setOf(
                "LargeClass",
                "TooManyFunctions",
                "LongParameterList",
            )

        /**
         * Pre-existing ViewModel complexity suppressions on `main`.
         * ENC-797, ENC-884, and ENC-898 empty this set. Do not grow it.
         *
         * ENC-943 (final detekt thresholds, no baselines): the seven entries
         * below are individually justified per site (see the ENC-943
         * comment above each class-level @Suppress). Each is a screen-scoped
         * facade whose public handlers are the Compose event surface;
         * shrinking them means calling coordinators directly from UI,
         * tracked as follow-up under the ENC-897 shrink intent.
         */
        private val VIEW_MODEL_COMPLEXITY_ALLOWLIST =
            setOf(
                "/feature/chat/ChatViewModel.kt",
                "/feature/settings/SettingsViewModel.kt",
                "/presentation/MainViewModel.kt",
                // ENC-943: GalleryViewModel constructor graph (album/media use cases).
                "/feature/studio/GalleryViewModel.kt",
                // ENC-943: ProfileBuilderViewModel constructor graph (profile use cases + app scope).
                "/feature/settings/ProfileBuilderViewModel.kt",
                // ENC-943: MultimodalViewModel facade over 13 studio coordinators.
                "/feature/studio/MultimodalViewModel.kt",
                // ENC-943: DownloadViewModel facade over the download coordinator.
                "/feature/download/DownloadViewModel.kt",
                // ENC-943: WorkbenchViewModel setup/review/polling/publish lifecycle.
                "/feature/chat/workbench/WorkbenchViewModel.kt",
                // ENC-943: OnboardingViewModel step-event facade over coordinators.
                "/feature/onboarding/OnboardingViewModel.kt",
                // ENC-943: GitHubPrViewerViewModel (chat) load/detail/merge viewer facade.
                "/feature/chat/githubpr/GitHubPrViewerViewModel.kt",
            )

        /** One rule exempted in one file (matched by path suffix). */
        private data class PathScopedExemption(val ruleId: String, val pathSuffix: String)

        // UI_DESIGN_SPEC.md §1 names the shield red `Color.Red` a semantic
        // exception, so ShieldOverlay may suppress the raw-color rule there.
        private val PATH_SCOPED_EXEMPTIONS =
            setOf(
                PathScopedExemption(
                    ruleId = "ForbiddenRawColorLiteralInFeatures",
                    pathSuffix = "/ShieldOverlay.kt",
                ),
            )

        // Derived from the rule-set provider's registered rules (ENC-782),
        // never a hand-copied list: a rule added to EnclaveRuleSetProvider
        // is covered here automatically. Lazy so provider instantiation
        // (which constructs this rule) never re-enters this initializer.
        private val ENCLAVE_RULE_IDS: Set<String> by lazy { EnclaveRuleSetProvider.registeredRuleIds() }
    }
}
