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
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Enforces `android/presentation.md` (GLO-65) on ViewModels:
 * - Never expose a public `MutableStateFlow` (always forbidden, no allowlist).
 * - Expose at most one public `StateFlow` per ViewModel by default. Narrow
 *   secondary `StateFlow`s that satisfy the gospel criteria (independent
 *   upstream pipeline, distinct frequency or independent async lifecycle,
 *   leaf-collected, no duplicate fields) must be explicitly sanctioned in
 *   [SANCTIONED_MULTI_STATEFLOW_VIEWMODELS].
 *
 * Body properties, primary-constructor `val`/`var` properties, and
 * getter-only properties are all inspected. An untyped public property whose
 * initializer (or getter body) resolves to a same-class private
 * `MutableStateFlow`/`StateFlow` declaration is classified by that backing
 * declaration, so plain delegation (`val leaked = _mutable`) cannot bypass
 * either check.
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

    private enum class FlowKind { MUTABLE, STATE_FLOW, NONE }

    private data class FlowProperty(
        val element: KtElement,
        val name: String,
        val isPrivate: Boolean,
        val declaredTypeText: String?,
        val initializer: KtExpression?,
        val getterBody: KtExpression?,
    )

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        if (!isEnforcedMain(klass)) return
        if (klass.isInterface() || klass.isEnum()) return
        if (!ViewModelDetection.isViewModelClass(klass)) return

        val properties = collectFlowProperties(klass)
        val byName = properties.filter { prop -> prop.name.isNotEmpty() }.associateBy { prop -> prop.name }
        val publicStateFlows = mutableListOf<FlowProperty>()
        for (prop in properties) {
            if (prop.isPrivate) continue
            when (resolveKind(prop, byName, mutableSetOf())) {
                FlowKind.MUTABLE ->
                    report(
                        CodeSmell(
                            issue = issue,
                            entity = Entity.from(prop.element),
                            message =
                                "ViewModel `${klass.name}` exposes `MutableStateFlow` on `${prop.name}`. " +
                                    "Keep `MutableStateFlow` private and expose an immutable `StateFlow`.",
                        ),
                    )
                FlowKind.STATE_FLOW -> publicStateFlows += prop
                FlowKind.NONE -> Unit
            }
        }

        val className = klass.name
        if (publicStateFlows.size > 1 && className !in SANCTIONED_MULTI_STATEFLOW_VIEWMODELS) {
            publicStateFlows.drop(1).forEach { extraFlow ->
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(extraFlow.element),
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

    private fun collectFlowProperties(klass: KtClass): List<FlowProperty> {
        val bodyProperties =
            klass.getProperties().map { prop ->
                FlowProperty(
                    element = prop,
                    name = prop.name.orEmpty(),
                    isPrivate = prop.hasModifier(KtTokens.PRIVATE_KEYWORD),
                    declaredTypeText = prop.typeReference?.text,
                    initializer = prop.initializer,
                    getterBody = prop.getter?.bodyExpression,
                )
            }
        val constructorProperties =
            klass.primaryConstructorParameters
                .filter { param -> param.valOrVarKeyword != null }
                .map { param ->
                    FlowProperty(
                        element = param,
                        name = param.name.orEmpty(),
                        isPrivate = param.hasModifier(KtTokens.PRIVATE_KEYWORD),
                        declaredTypeText = param.typeReference?.text,
                        initializer = param.defaultValue,
                        getterBody = null,
                    )
                }
        return bodyProperties + constructorProperties
    }

    private fun resolveKind(
        prop: FlowProperty,
        byName: Map<String, FlowProperty>,
        visited: MutableSet<String>,
    ): FlowKind {
        val declaredKind = declaredTypeKind(prop.declaredTypeText)
        if (declaredKind != FlowKind.NONE) return declaredKind
        if (prop.name.isNotEmpty() && !visited.add(prop.name)) return FlowKind.NONE
        val expression = prop.initializer ?: prop.getterBody ?: return FlowKind.NONE
        return classifyExpression(expression, byName, visited)
    }

    private fun declaredTypeKind(typeText: String?): FlowKind {
        if (typeText == null) return FlowKind.NONE
        val root =
            typeText
                .replace(Regex("\\s+"), "")
                .substringBefore('<')
                .removeSuffix("?")
        return when {
            root == "MutableStateFlow" || root.endsWith(".MutableStateFlow") -> FlowKind.MUTABLE
            root == "StateFlow" || root.endsWith(".StateFlow") -> FlowKind.STATE_FLOW
            else -> FlowKind.NONE
        }
    }

    private fun classifyExpression(
        expression: KtExpression,
        byName: Map<String, FlowProperty>,
        visited: MutableSet<String>,
    ): FlowKind {
        val kind =
            when (expression) {
                is KtParenthesizedExpression -> expression.expression?.let { classifyExpression(it, byName, visited) } ?: FlowKind.NONE
                is KtNameReferenceExpression -> {
                    val target = byName[expression.getReferencedName()]
                    if (target == null) FlowKind.NONE else resolveKind(target, byName, visited)
                }
                is KtCallExpression -> classifyCall(expression)
                is KtDotQualifiedExpression -> classifyQualified(expression.receiverExpression, expression.selectorExpression, byName, visited)
                is KtSafeQualifiedExpression -> classifyQualified(expression.receiverExpression, expression.selectorExpression, byName, visited)
                else -> FlowKind.NONE
            }
        if (kind != FlowKind.NONE) return kind
        // Chained calls (`_flow.stateIn(...)` wrapped further, etc.) keep the
        // previous text-level recognition as a fallback.
        val normalizedText = expression.text.replace(Regex("\\s+"), "")
        return when {
            normalizedText.startsWith("MutableStateFlow(") ||
                normalizedText.startsWith("MutableStateFlow<") ||
                normalizedText.startsWith("kotlinx.coroutines.flow.MutableStateFlow") -> FlowKind.MUTABLE
            normalizedText.contains(".asStateFlow()") || normalizedText.contains(".stateIn(") -> FlowKind.STATE_FLOW
            else -> FlowKind.NONE
        }
    }

    private fun classifyCall(call: KtCallExpression): FlowKind {
        val calleeText =
            call.calleeExpression?.text
                ?.replace(Regex("\\s+"), "")
                ?.substringBefore('<')
                ?: return FlowKind.NONE
        val simpleCallee = calleeText.substringAfterLast('.')
        return when {
            simpleCallee == "MutableStateFlow" -> FlowKind.MUTABLE
            simpleCallee == "asStateFlow" || simpleCallee == "stateIn" -> FlowKind.STATE_FLOW
            else -> FlowKind.NONE
        }
    }

    private fun classifyQualified(
        receiver: KtExpression,
        selector: KtExpression?,
        byName: Map<String, FlowProperty>,
        visited: MutableSet<String>,
    ): FlowKind {
        if (selector is KtCallExpression) return classifyCall(selector)
        if (selector is KtNameReferenceExpression) {
            val receiverText = receiver.text.replace(Regex("\\s+"), "")
            if (receiverText == "this") {
                val target = byName[selector.getReferencedName()]
                if (target != null) return resolveKind(target, byName, visited)
            }
        }
        return FlowKind.NONE
    }

    private fun isEnforcedMain(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath
        return EnclavePathFilters.isEnforced(path) && EnclavePathFilters.isMainSource(path)
    }

    companion object {
        const val RULE_ID = "ForbiddenMultiplePublicStateFlowsInViewModel"

        /**
         * ViewModels sanctioned for >1 public `StateFlow` under `android/presentation.md`
         * (independent upstream pipeline + distinct update frequency or independent async
         * lifecycle, leaf-collected, no duplicate fields). Keep empty unless explicitly ratified.
         */
        private val SANCTIONED_MULTI_STATEFLOW_VIEWMODELS: Set<String> = emptySet()
    }
}