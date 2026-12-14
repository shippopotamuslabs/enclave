package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtValueArgument

/**
 * Forbids sharing a parent-graph or activity-scoped ViewModel across
 * navigation destinations (`android/presentation.md`, GLO-65).
 *
 * Flags:
 * - `hiltViewModel(...)` when passed an explicit `ViewModelStoreOwner`
 *   (any argument other than `key`, `creationCallback`, or a trailing lambda).
 * - `getBackStackEntry(...)` calls used to look up an ancestor entry.
 * - `activityViewModel(...)` / `activityViewModels(...)`.
 * - `viewModel(...)` with an explicit `viewModelStoreOwner` argument or a
 *   positional non-lambda first argument.
 *
 * Sanctioned exceptions and shrinking debt are recorded in
 * [ALLOWED_FILE_SUFFIXES] (no site `@Suppress` allowed):
 * - Sanctioned parent-detail survival (`StudioNavGraph.kt`): `GalleryDetailRoute`
 *   and `StudioDetailRoute` scope to their parent entry so an in-flight delete
 *   or move survives popping the detail screen.
 * - Temporary Settings debt (`SettingsNavigation.kt`,
 *   `SettingsNavigationRoutes.kt`): graph-scoped `SettingsViewModel` shared
 *   across configure destinations until ENC-887 / ENC-888 / ENC-889 extract
 *   their destination-scoped ViewModels.
 */
class ForbiddenSharedGraphViewModel(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Do not share a graph- or activity-scoped ViewModel across unrelated " +
                    "navigation destinations; scope each destination's ViewModel to its own " +
                    "NavBackStackEntry.",
            debt = Debt.TEN_MINS,
        )

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isEnforcedMain(expression)) return
        if (isAllowlistedFile(expression)) return

        val callee = expression.calleeExpression?.text?.substringAfterLast('.') ?: return
        when (callee) {
            "hiltViewModel" -> checkHiltViewModelCall(expression)
            "getBackStackEntry" ->
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(expression),
                        message =
                            "Forbidden `getBackStackEntry(...)` in UI/navigation code: do not " +
                                "share a graph- or parent-scoped ViewModel across destinations. " +
                                "Use destination-scoped `hiltViewModel()` instead.",
                    ),
                )
            "activityViewModel", "activityViewModels" ->
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(expression),
                        message =
                            "Forbidden `$callee(...)`: do not share an activity-scoped " +
                                "ViewModel across destinations. Scope ViewModels to their destination.",
                    ),
                )
            "viewModel" -> checkViewModelCall(expression)
        }
    }

    private fun checkHiltViewModelCall(expression: KtCallExpression) {
        val disallowedArg =
            expression.valueArguments.firstOrNull { arg ->
                !isAllowedHiltViewModelArg(arg)
            } ?: return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(disallowedArg),
                message =
                    "Forbidden explicit ViewModelStoreOwner in `hiltViewModel(...)`: " +
                        "only `key`, `creationCallback`, or a trailing lambda is allowed. " +
                        "Each destination must own its own ViewModel.",
            ),
        )
    }

    private fun isAllowedHiltViewModelArg(arg: KtValueArgument): Boolean {
        val argName = arg.getArgumentName()?.asName?.asString()
        if (argName in ALLOWED_HILT_VM_NAMED_ARGS) return true
        if (argName == null && arg.getArgumentExpression() is KtLambdaExpression) return true
        return false
    }

    private fun checkViewModelCall(expression: KtCallExpression) {
        expression.valueArguments.forEachIndexed { index, arg ->
            val argName = arg.getArgumentName()?.asName?.asString()
            val isExplicitOwner =
                argName == "viewModelStoreOwner" ||
                    (index == 0 && argName == null && arg.getArgumentExpression() !is KtLambdaExpression)
            if (isExplicitOwner) {
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(arg),
                        message =
                            "Forbidden explicit ViewModelStoreOwner in `viewModel(...)`: " +
                                "do not share a parent- or graph-scoped ViewModel across destinations.",
                    ),
                )
            }
        }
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
        const val RULE_ID = "ForbiddenSharedGraphViewModel"

        private val ALLOWED_HILT_VM_NAMED_ARGS = setOf("key", "creationCallback")

        private val ALLOWED_FILE_SUFFIXES =
            setOf(
                // Sanctioned parent-detail survival (GalleryDetailRoute / StudioDetailRoute)
                "/presentation/navigation/StudioNavGraph.kt",
                // Temporary Settings debt until ENC-887 / ENC-888 / ENC-889 extract destination VMs
                "/feature/settings/navigation/SettingsNavigation.kt",
                "/feature/settings/navigation/SettingsNavigationRoutes.kt",
            )
    }
}
