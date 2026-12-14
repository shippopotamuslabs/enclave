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
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * Enforces `SharingStarted.WhileSubscribed(5_000)` in ViewModels
 * (`android/presentation.md`, GLO-65). `SharingStarted.Eagerly` keeps
 * upstream repository/DB pipelines active even when no screen is subscribed,
 * unless explicitly allowlisted here with a justification.
 */
class ForbiddenEagerStateInInViewModel(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "ViewModels must derive public states with `SharingStarted.WhileSubscribed(5_000)` " +
                    "rather than `SharingStarted.Eagerly`.",
            debt = Debt.TEN_MINS,
        )

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        if (!isEnforcedMain(klass)) return
        if (klass.isInterface() || klass.isEnum()) return
        if (isAllowlistedFile(klass)) return
        if (!isViewModelClass(klass)) return

        val file = klass.containingKtFile
        val importsEagerlyDirectly =
            file.importDirectives.any { directive ->
                val imported =
                    directive.importedFqName?.asString()
                        ?: directive.importPath?.pathStr?.substringBefore(" as ")?.trim()
                imported == "kotlinx.coroutines.flow.SharingStarted.Companion.Eagerly" ||
                    imported == "kotlinx.coroutines.flow.SharingStarted.Eagerly"
            }

        val reportedQualified = mutableSetOf<KtDotQualifiedExpression>()
        klass.collectDescendantsOfType<KtDotQualifiedExpression>().forEach { expr ->
            val text = expr.text.trim()
            val matchesSuffix =
                text == "SharingStarted.Eagerly" ||
                    text == "kotlinx.coroutines.flow.SharingStarted.Eagerly"
            if (!matchesSuffix) return@forEach
            val parent = expr.parent
            if (parent is KtDotQualifiedExpression && parent.text.trim().endsWith("SharingStarted.Eagerly")) {
                return@forEach
            }
            if (reportedQualified.add(expr)) {
                reportEagerly(expr, klass.name)
            }
        }

        if (importsEagerlyDirectly) {
            klass.collectDescendantsOfType<KtCallExpression>().forEach { call ->
                val callee = call.calleeExpression?.text?.substringAfterLast('.')
                if (callee != "stateIn" && callee != "shareIn") return@forEach
                call.valueArguments.forEach { arg ->
                    arg.collectDescendantsOfType<KtNameReferenceExpression>().forEach { ref ->
                        if (ref.getReferencedName() == "Eagerly" && ref.parent !is KtDotQualifiedExpression) {
                            reportEagerly(ref, klass.name)
                        }
                    }
                }
            }
        }
    }

    private fun reportEagerly(
        element: KtElement,
        className: String?,
    ) {
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(element),
                message =
                    "Forbidden `SharingStarted.Eagerly` in ViewModel `$className`. " +
                        "Use `SharingStarted.WhileSubscribed(5_000)` instead.",
            ),
        )
    }

    private fun isViewModelClass(klass: KtClass): Boolean =
        klass.superTypeListEntries.any { entry ->
            entry.typeAsUserType?.referencedName in VIEW_MODEL_BASE_TYPES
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
        const val RULE_ID = "ForbiddenEagerStateInInViewModel"

        private val VIEW_MODEL_BASE_TYPES = setOf("ViewModel", "AndroidViewModel")

        /**
         * Pre-existing `Eagerly` usages on `main` tracked as debt.
         * Remove `SettingsViewModel.kt` once ENC-886 (PR #439) merges.
         */
        private val ALLOWED_FILE_SUFFIXES =
            setOf(
                "/feature/settings/SettingsViewModel.kt",
                "/feature/chat/ChatViewModel.kt",
                "/feature/download/DownloadViewModel.kt",
            )
    }
}
