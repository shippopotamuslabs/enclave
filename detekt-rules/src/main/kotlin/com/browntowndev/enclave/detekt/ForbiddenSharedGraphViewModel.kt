package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Forbids sharing a parent-graph or activity-scoped ViewModel across
 * navigation destinations (`android/presentation.md`, GLO-65).
 *
 * Callees are resolved against the file's import directives (including
 * aliases and known wildcard packages) or fully-qualified names before
 * flagging, so an aliased `hiltViewModel` import cannot evade the rule and
 * an unrelated local function that merely shares a name is not flagged.
 * Member calls such as `navController.getBackStackEntry(...)` are the
 * exception: they are flagged by callee name unless the file declares its
 * own extension with that name.
 *
 * Flags:
 * - `hiltViewModel(...)` when passed an explicit `ViewModelStoreOwner`
 *   (any argument other than `key`, `creationCallback`, or a trailing lambda).
 * - `getBackStackEntry(...)` calls used to look up an ancestor entry.
 * - `activityViewModel(...)` / `activityViewModels(...)`.
 * - `viewModel(...)` with an explicit `viewModelStoreOwner` argument or a
 *   positional non-lambda first argument.
 * - `CompositionLocalProvider(LocalViewModelStoreOwner provides ...)`
 *   overriding the ambient ViewModelStoreOwner to share a parent entry.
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

    private enum class SharedKind { HILT_VIEW_MODEL, VIEW_MODEL, GET_BACK_STACK_ENTRY, ACTIVITY_VIEW_MODEL }

    private data class ImportResolution(
        val localNameToFqName: Map<String, String>,
        val wildcardPackages: Set<String>,
    )

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isEnforcedMain(expression)) return
        if (isAllowlistedFile(expression)) return

        if (checkCompositionLocalProviderOverride(expression)) return

        val resolution = collectImportResolution(expression.containingKtFile)
        when (resolveSharedKind(expression, resolution)) {
            SharedKind.HILT_VIEW_MODEL -> checkHiltViewModelCall(expression)
            SharedKind.GET_BACK_STACK_ENTRY ->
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
            SharedKind.ACTIVITY_VIEW_MODEL -> {
                val callee = expression.calleeExpression?.text?.substringAfterLast('.') ?: return
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(expression),
                        message =
                            "Forbidden `$callee(...)`: do not share an activity-scoped " +
                                "ViewModel across destinations. Scope ViewModels to their destination.",
                    ),
                )
            }
            SharedKind.VIEW_MODEL -> checkViewModelCall(expression)
            null -> Unit
        }
    }

    /**
     * Reconstructs the full dotted callee text for a call. In PSI a
     * qualified call is a dot-qualified expression wrapping a selector call,
     * so the selector's own callee text is only the simple name; walking up
     * through enclosing qualified expressions recovers the receiver chain.
     * Argument lists (and anything after the first opening paren) are
     * stripped.
     */
    private fun qualifiedCalleeText(expression: KtCallExpression): String {
        var current: PsiElement = expression
        while (true) {
            val parent = current.parent ?: break
            val isSelector =
                when (parent) {
                    is KtDotQualifiedExpression -> parent.selectorExpression == current
                    is KtSafeQualifiedExpression -> parent.selectorExpression == current
                    else -> false
                }
            if (!isSelector) break
            current = parent
        }
        return current.text.replace(Regex("\\s+"), "").substringBefore('(')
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

    private fun checkCompositionLocalProviderOverride(expression: KtCallExpression): Boolean {
        val calleeText = qualifiedCalleeText(expression)
        if (calleeText.substringAfterLast('.').substringBefore('<') != "CompositionLocalProvider") return false
        val resolution = collectImportResolution(expression.containingKtFile)
        val resolvesToProvider =
            if (calleeText.contains('.')) {
                calleeText.substringBefore('<') == "androidx.compose.runtime.CompositionLocalProvider"
            } else if (isShadowedByLocalDeclaration(expression, "CompositionLocalProvider")) {
                false
            } else {
                resolution.localNameToFqName[calleeText.substringAfterLast('.').substringBefore('<')] ==
                    "androidx.compose.runtime.CompositionLocalProvider" ||
                    "androidx.compose.runtime" in resolution.wildcardPackages
            }
        if (!resolvesToProvider) return false

        val overridesViewModelStoreOwner =
            expression.valueArguments.any { arg ->
                val argExpression = arg.getArgumentExpression() ?: return@any false
                collectProvidesExpressions(argExpression).any { binary ->
                    isLocalViewModelStoreOwner(binary.left, resolution)
                }
            }
        if (!overridesViewModelStoreOwner) return false

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Forbidden `CompositionLocalProvider(LocalViewModelStoreOwner provides ...)`: " +
                        "do not share a parent-graph ViewModel across destinations by overriding " +
                        "the ambient ViewModelStoreOwner. Scope each destination's ViewModel " +
                        "to its own NavBackStackEntry.",
            ),
        )
        return true
    }

    private fun collectProvidesExpressions(expression: KtExpression): List<KtBinaryExpression> {
        val binaries = mutableListOf<KtBinaryExpression>()
        if (expression is KtBinaryExpression) binaries += expression
        binaries += expression.collectDescendantsOfType<KtBinaryExpression>()
        return binaries.filter { binary -> binary.operationReference.text == "provides" }
    }

    private fun isLocalViewModelStoreOwner(
        left: KtExpression?,
        resolution: ImportResolution,
    ): Boolean {
        val leftText = left?.text?.replace(Regex("\\s+"), "") ?: return false
        if (leftText == "androidx.lifecycle.compose.LocalViewModelStoreOwner") return true
        val simpleName = leftText.substringAfterLast('.')
        if (simpleName != "LocalViewModelStoreOwner" && resolution.localNameToFqName[simpleName] != LOCAL_VIEW_MODEL_STORE_OWNER_FQ) {
            return false
        }
        val importedFqName = resolution.localNameToFqName[simpleName]
        return importedFqName == null || importedFqName == LOCAL_VIEW_MODEL_STORE_OWNER_FQ
    }

    private fun resolveSharedKind(
        expression: KtCallExpression,
        resolution: ImportResolution,
    ): SharedKind? {
        val calleeText = qualifiedCalleeText(expression)
        if (calleeText.isEmpty()) return null
        val simpleName = calleeText.substringAfterLast('.').substringBefore('<')
        if (calleeText.contains('.')) {
            // Fully-qualified call: the kind is decided by the written name.
            KNOWN_FQ_NAMES_BY_KIND.entries
                .firstOrNull { (_, fqNames) -> calleeText.substringBefore('<') in fqNames }
                ?.let { (kind, _) -> return kind }
            // Member/extension call on a receiver (e.g. navController.getBackStackEntry):
            // flag unless the file declares its own function with that name.
            if (simpleName == "getBackStackEntry" &&
                !isShadowedByLocalDeclaration(expression, simpleName)
            ) {
                return SharedKind.GET_BACK_STACK_ENTRY
            }
            return null
        }
        // Bare call: resolve the local name (canonical or import alias) to its
        // fully-qualified import first, then decide the kind by that name.
        if (isShadowedByLocalDeclaration(expression, simpleName)) return null
        val importedFqName = resolution.localNameToFqName[simpleName]
        if (importedFqName != null) {
            return KNOWN_FQ_NAMES_BY_KIND.entries
                .firstOrNull { (_, fqNames) -> importedFqName in fqNames }
                ?.key
        }
        return resolution.wildcardPackages
            .map { pkg -> "$pkg.$simpleName" }
            .firstNotNullOfOrNull { candidate ->
                KNOWN_FQ_NAMES_BY_KIND.entries.firstOrNull { (_, fqNames) -> candidate in fqNames }?.key
            }
    }

    private fun isShadowedByLocalDeclaration(
        expression: KtCallExpression,
        simpleName: String,
    ): Boolean {
        val file = expression.containingKtFile
        val topLevelDeclared =
            file.declarations.filterIsInstance<KtNamedFunction>().any { fn -> fn.name == simpleName }
        if (topLevelDeclared) return true
        return expression.parents
            .filterIsInstance<KtNamedFunction>()
            .any { enclosing ->
                enclosing.bodyExpression
                    ?.collectDescendantsOfType<KtNamedFunction>()
                    ?.any { local -> local.name == simpleName } == true
            }
    }

    private fun collectImportResolution(file: KtFile): ImportResolution {
        val localNameToFqName = mutableMapOf<String, String>()
        val wildcardPackages = mutableSetOf<String>()
        file.importDirectives.forEach { directive ->
            val pathStr = directive.importPath?.pathStr ?: return@forEach
            val fqName = directive.importedFqName?.asString() ?: pathStr.substringBefore(" as ").trim()
            if (directive.isAllUnder) {
                wildcardPackages += fqName
                return@forEach
            }
            val alias =
                directive.aliasName?.takeIf { it.isNotBlank() }
                    ?: pathStr.substringAfter(" as ", "").takeIf { it.isNotBlank() }
            val localName = alias ?: fqName.substringAfterLast('.')
            localNameToFqName[localName] = fqName
        }
        return ImportResolution(localNameToFqName, wildcardPackages)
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

        private const val LOCAL_VIEW_MODEL_STORE_OWNER_FQ = "androidx.lifecycle.compose.LocalViewModelStoreOwner"

        private val ALLOWED_HILT_VM_NAMED_ARGS = setOf("key", "creationCallback")

        private val KNOWN_FQ_NAMES_BY_KIND =
            mapOf(
                SharedKind.HILT_VIEW_MODEL to
                    setOf(
                        "androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel",
                        "androidx.hilt.navigation.compose.hiltViewModel",
                    ),
                SharedKind.VIEW_MODEL to
                    setOf("androidx.lifecycle.viewmodel.compose.viewModel"),
                SharedKind.GET_BACK_STACK_ENTRY to
                    setOf(
                        "androidx.navigation.getBackStackEntry",
                        "androidx.navigation.NavBackStackEntryKt.getBackStackEntry",
                    ),
                SharedKind.ACTIVITY_VIEW_MODEL to
                    setOf(
                        "androidx.activity.compose.activityViewModel",
                        "androidx.activity.compose.activityViewModels",
                        "androidx.fragment.app.activityViewModels",
                    ),
            )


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