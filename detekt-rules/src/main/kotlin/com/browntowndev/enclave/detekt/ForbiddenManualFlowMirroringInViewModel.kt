package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Enforces `android/presentation.md` (GLO-65, ENC-894): ViewModels and
 * presentation coordinators/delegates derive state with
 * `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)`
 * instead of manually subscribing in `launch { flow.collect { ... } }`.
 *
 * A receiver call named `collect` or `collectLatest` (including an import
 * alias of `kotlinx.coroutines.flow.collect` / `collectLatest`) is flagged
 * when it takes a lambda or any other collector argument. The zero-argument
 * `Flow.collect()` terminal — the form `ModelReDownloadViewModel` uses after
 * `takeWhile` — is a different call shape and is not this rule.
 *
 * Scope is ViewModel classes (see [ViewModelDetection]) plus classes whose
 * simple name ends in `Coordinator` or `Delegate`. Composable `LaunchedEffect`
 * collectors stay legal because they are not those classes.
 *
 * [ALLOWED_FILE_SUFFIXES] is the exact shrinking debt list. ENC-895 and
 * ENC-896 remove entries; do not add a file to hide a new violation.
 */
class ForbiddenManualFlowMirroringInViewModel(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "ViewModels and presentation coordinators must derive state with " +
                    "`stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)` " +
                    "instead of manually collecting a Flow.",
            debt = Debt.TWENTY_MINS,
        )

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        if (!isEnforcedMain(klass)) return
        if (!isInScope(klass)) return
        if (isAllowlistedFile(klass)) return

        val collectNames = collectCalleeNames(klass)
        klass.collectDescendantsOfType<KtCallExpression>().forEach { call ->
            if (nearestInScopeClass(call) != klass) return@forEach
            if (!isManualCollect(call, collectNames)) return@forEach
            val className = klass.name ?: "anonymous"
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(call),
                    message =
                        "Forbidden manual Flow collection in `$className`. " +
                            "Derive state with `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)` " +
                            "instead of `launch { flow.collect { ... } }`.",
                ),
            )
        }
    }

    private fun collectCalleeNames(klass: KtClass): Set<String> {
        val names = mutableSetOf("collect", "collectLatest")
        klass.containingKtFile.importDirectives.forEach { directive ->
            val pathStr = directive.importPath?.pathStr ?: return@forEach
            val importedFqName = directive.importedFqName?.asString()
            val alias =
                directive.aliasName?.takeIf { it.isNotBlank() }
                    ?: pathStr.substringAfter(" as ", "").takeIf { it.isNotBlank() }
            val fqName = (importedFqName ?: pathStr.substringBefore(" as ").trim())
            if (fqName != FLOW_COLLECT_FQ && fqName != FLOW_COLLECT_LATEST_FQ) return@forEach
            if (alias != null) names += alias
        }
        return names
    }

    private fun isManualCollect(
        call: KtCallExpression,
        collectNames: Set<String>,
    ): Boolean {
        val callee = call.calleeExpression as? KtNameReferenceExpression ?: return false
        if (callee.getReferencedName() !in collectNames) return false
        val parent = call.parent
        val selector =
            when (parent) {
                is KtDotQualifiedExpression -> parent.selectorExpression
                is KtSafeQualifiedExpression -> parent.selectorExpression
                else -> return false
            }
        if (selector != call) return false
        return hasCollectorArgument(call)
    }

    private fun hasCollectorArgument(call: KtCallExpression): Boolean =
        call.lambdaArguments.isNotEmpty() || call.valueArguments.isNotEmpty()

    private fun nearestInScopeClass(element: KtElement): KtClass? =
        element.parents.filterIsInstance<KtClass>().firstOrNull { candidate -> isInScope(candidate) }

    private fun isInScope(klass: KtClass): Boolean {
        if (klass.isInterface() || klass.isEnum() || klass.isAnnotation()) return false
        val name = klass.name
        if (name != null && (name.endsWith("Coordinator") || name.endsWith("Delegate"))) return true
        return ViewModelDetection.isViewModelClass(klass)
    }

    private fun isEnforcedMain(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath
        return EnclavePathFilters.isEnforced(path) && EnclavePathFilters.isMainSource(path)
    }

    private fun isAllowlistedFile(element: KtElement): Boolean {
        val normalized = element.containingKtFile.virtualFilePath.replace('\\', '/')
        return ALLOWED_FILE_SUFFIXES.any { suffix -> normalized.endsWith(suffix) }
    }

    companion object {
        const val RULE_ID = "ForbiddenManualFlowMirroringInViewModel"

        private const val FLOW_COLLECT_FQ = "kotlinx.coroutines.flow.collect"
        private const val FLOW_COLLECT_LATEST_FQ = "kotlinx.coroutines.flow.collectLatest"

        /**
         * Pre-existing manual `collect` subscriptions on `main`.
         * ENC-895 removes the ProfileBuilder, Download, Main, and Studio entries.
         * ENC-896 removes the chat entries. Do not grow this set.
         */
        private val ALLOWED_FILE_SUFFIXES =
            setOf(
                "/feature/settings/ProfileBuilderViewModel.kt",
                "/feature/download/OptionalPackBatchCoordinator.kt",
                "/presentation/MainViewModel.kt",
                "/feature/download/DownloadViewModel.kt",
                "/feature/chat/ChatViewModel.kt",
                "/delegates/CacSessionCoordinator.kt",
                "/delegates/ChatTelemetryCoordinator.kt",
                "/delegates/LiveVoiceCoordinator.kt",
                "/coordinators/StudioPlaybackCoordinator.kt",
            )
    }
}
