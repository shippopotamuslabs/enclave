package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Enforces `android/presentation.md` (GLO-65) on ViewModels:
 * - Never expose a public `MutableStateFlow` (always forbidden, no allowlist).
 * - Expose at most one public `StateFlow` per ViewModel by default. Narrow
 *   secondary `StateFlow`s that satisfy the gospel criteria (independent
 *   upstream pipeline, distinct frequency or independent async lifecycle,
 *   leaf-collected, no duplicate fields) must be explicitly sanctioned in
 *   [SANCTIONED_MULTI_STATEFLOW_VIEWMODELS].
 */
class ForbiddenMultiplePublicStateFlowsInViewModel(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "ViewModels must expose at most one public StateFlow by default and never " +
                    "expose MutableStateFlow.",
            debt = Debt.TEN_MINS,
        )

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        if (!isEnforcedMain(klass)) return
        if (klass.isInterface() || klass.isEnum()) return
        if (!isViewModelClass(klass)) return

        val publicStateFlows = mutableListOf<KtProperty>()
        for (prop in klass.getProperties()) {
            if (prop.hasModifier(KtTokens.PRIVATE_KEYWORD)) continue
            val typeText = prop.typeReference?.text?.trim()
            val initializerText = prop.initializer?.text?.trim()

            if (isExposedMutableStateFlow(typeText, initializerText)) {
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(prop),
                        message =
                            "ViewModel `${klass.name}` exposes `MutableStateFlow` on `${prop.name}`. " +
                                "Keep `MutableStateFlow` private and expose an immutable `StateFlow`.",
                    ),
                )
                continue
            }

            if (isPublicStateFlow(typeText, initializerText)) {
                publicStateFlows += prop
            }
        }

        val className = klass.name
        if (publicStateFlows.size > 1 && className !in SANCTIONED_MULTI_STATEFLOW_VIEWMODELS) {
            publicStateFlows.drop(1).forEach { extraFlow ->
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(extraFlow),
                        message =
                            "ViewModel `$className` exposes ${publicStateFlows.size} public StateFlows " +
                                "(extra: `${extraFlow.name}`). Default is one `StateFlow<UiState>` per " +
                                "destination-scoped ViewModel; split by destination first or sanction a " +
                                "genuinely independent secondary stream in `$RULE_ID`.",
                    ),
                )
            }
        }
    }

    private fun isViewModelClass(klass: KtClass): Boolean =
        klass.superTypeListEntries.any { entry ->
            entry.typeAsUserType?.referencedName in VIEW_MODEL_BASE_TYPES
        }

    private fun isExposedMutableStateFlow(
        typeText: String?,
        initializerText: String?,
    ): Boolean {
        if (typeText != null) {
            return typeText.startsWith("MutableStateFlow") ||
                typeText.startsWith("kotlinx.coroutines.flow.MutableStateFlow")
        }
        if (initializerText == null) return false
        return (
            initializerText.startsWith("MutableStateFlow(") ||
                initializerText.startsWith("MutableStateFlow<") ||
                initializerText.startsWith("kotlinx.coroutines.flow.MutableStateFlow")
            ) && !initializerText.endsWith(".asStateFlow()")
    }

    private fun isPublicStateFlow(
        typeText: String?,
        initializerText: String?,
    ): Boolean {
        if (typeText != null) {
            return typeText == "StateFlow" ||
                typeText.startsWith("StateFlow<") ||
                typeText.startsWith("kotlinx.coroutines.flow.StateFlow<") ||
                typeText == "kotlinx.coroutines.flow.StateFlow"
        }
        if (initializerText == null) return false
        return initializerText.endsWith(".asStateFlow()") || initializerText.contains(".stateIn(")
    }

    private fun isEnforcedMain(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath
        return EnclavePathFilters.isEnforced(path) && EnclavePathFilters.isMainSource(path)
    }

    companion object {
        const val RULE_ID = "ForbiddenMultiplePublicStateFlowsInViewModel"

        private val VIEW_MODEL_BASE_TYPES = setOf("ViewModel", "AndroidViewModel")

        /**
         * ViewModels sanctioned for >1 public `StateFlow` under `android/presentation.md`
         * (independent upstream pipeline + distinct update frequency or independent async
         * lifecycle, leaf-collected, no duplicate fields). Keep empty unless explicitly ratified.
         */
        private val SANCTIONED_MULTI_STATEFLOW_VIEWMODELS: Set<String> = emptySet()
    }
}
