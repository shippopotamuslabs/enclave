package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtTypeParameter
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType

/**
 * Enforces [contracts/ARCHITECTURE_RULES.md] §4 — feature composables take presentation types,
 * not domain models. Scoped to all composables (any visibility, ENC-651) in feature
 * modules that import `com.browntowndev.enclave.domain.*`.
 *
 * ENC-781 hardening: scope also covers shared components under
 * `:core:presentation:ui` `core/ui/component/` (full-screen media viewer, BYOK
 * credential fields), and — in both scopes — composable BODIES and default
 * parameter values are inspected, not only parameter types: a body that reaches
 * for `ApiProvider.entries`, `MediaCapability.VIDEO`, `ZaiEndpoint.*`, or
 * constructs a domain result in a default value is the same boundary leak as a
 * domain-typed parameter. Body detection is name-based (no type resolution):
 * type references, qualified receivers, constructor calls, and bare value
 * references to domain-imported PascalCase names. The composable's own
 * parameter types and return type are excluded from the body walk (parameters
 * are reported by the parameter check against the same rules).
 */
class ForbiddenDomainTypeInComposable(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenDomainTypeInComposable",
            severity = Severity.CodeSmell,
            description =
                "Feature/shared-component @Composable functions must not take or reference domain " +
                    "model types in parameters, bodies, or default values. " +
                    "Map domain → presentation in the ViewModel instead.",
            debt = Debt.FIVE_MINS,
        )

    private var domainImportedTypes: Set<String> = emptySet()

    private data class ComposableContext(
        val function: KtNamedFunction,
        val inScope: Boolean,
        val ownParameters: Set<KtParameter>,
    )

    private val composableStack = mutableListOf<ComposableContext>()

    override fun visitKtFile(file: KtFile) {
        domainImportedTypes = emptySet()
        composableStack.clear()
        super.visitKtFile(file)
    }

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)

        val importPath = importDirective.importPath?.pathStr ?: return
        if (!importPath.startsWith(DomainTypeReference.DOMAIN_PACKAGE_PREFIX)) {
            return
        }

        domainImportedTypes =
            DomainTypeReference.collectDomainImportedTypes(importDirective, domainImportedTypes)
    }

    override fun visitNamedFunction(function: KtNamedFunction) {
        val path = function.containingKtFile.virtualFilePath ?: ""
        val inScope =
            function.hasComposableAnnotation() &&
                domainImportedTypes.isNotEmpty() &&
                (EnclavePathFilters.isFeatureModule(path) || EnclavePathFilters.isCoreUiComponentMain(path))

        if (inScope) {
            // ALL composables are checked, including private/internal (ENC-651):
            // visibility does not make a domain-typed parameter a presentation type.
            function.valueParameters.forEach { parameter ->
                checkParameterType(function, parameter)
            }
        }

        composableStack.add(
            ComposableContext(
                function = function,
                inScope = inScope,
                ownParameters = function.valueParameters.toSet(),
            ),
        )
        try {
            super.visitNamedFunction(function)
        } finally {
            composableStack.removeAt(composableStack.lastIndex)
        }
    }

    private fun checkParameterType(
        function: KtNamedFunction,
        parameter: KtParameter,
    ) {
        val typeText = parameter.typeReference?.text ?: return
        if (DomainTypeReference.isAllowedType(typeText)) {
            return
        }
        if (DomainTypeReference.referencesAnyType(typeText, EXEMPT_DOMAIN_TYPES)) {
            return
        }
        if (!DomainTypeReference.typeReferencesDomain(typeText, domainImportedTypes)) {
            return
        }
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(parameter),
                message =
                    "Composable `${function.name}` must not take domain type `$typeText`. " +
                        "Expose presentation models from the ViewModel. See contracts/ARCHITECTURE_RULES.md §4.",
            ),
        )
    }

    // Body/default type references: local variable types, casts, is-checks,
    // type arguments, lambda parameter types inside the composable body and
    // in default parameter values. Own parameter types and the return type
    // are excluded (handled / out of body scope).
    override fun visitTypeReference(typeReference: KtTypeReference) {
        super.visitTypeReference(typeReference)
        val context = activeContext() ?: return
        if (isOwnParameterType(typeReference, context)) {
            return
        }
        if (typeReference.parent is KtNamedFunction) {
            return
        }
        val typeText = typeReference.text.trim()
        if (DomainTypeReference.isAllowedType(typeText)) {
            return
        }
        if (DomainTypeReference.referencesAnyType(typeText, EXEMPT_DOMAIN_TYPES)) {
            return
        }
        if (!DomainTypeReference.typeReferencesDomain(typeText, domainImportedTypes)) {
            return
        }
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(typeReference),
                message =
                    "Composable `${context.function.name}` must not reference domain type `$typeText` " +
                        "in its body or default values. Expose presentation models from the ViewModel. " +
                        "See contracts/ARCHITECTURE_RULES.md §4.",
            ),
        )
    }

    // Body/default value references: qualified receivers (MediaCapability.VIDEO),
    // constructor calls (DownloadModelsResult(...)), and bare value references to
    // domain-imported PascalCase names. Type-position names are handled once by
    // visitTypeReference, so KtUserType children are skipped here.
    override fun visitSimpleNameExpression(expression: KtSimpleNameExpression) {
        super.visitSimpleNameExpression(expression)
        val nameExpression = expression as? KtNameReferenceExpression ?: return
        val context = activeContext() ?: return
        val referencedName = nameExpression.getReferencedName()
        if (referencedName.firstOrNull()?.isUpperCase() != true) {
            return
        }
        if (referencedName !in domainImportedTypes || referencedName in EXEMPT_DOMAIN_TYPES) {
            return
        }
        if (!isBodyValueReference(nameExpression)) {
            return
        }
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(nameExpression),
                message =
                    "Composable `${context.function.name}` must not reference domain type `$referencedName` " +
                        "in its body or default values. Expose presentation models from the ViewModel. " +
                        "See contracts/ARCHITECTURE_RULES.md §4.",
            ),
        )
    }

    private fun activeContext(): ComposableContext? = composableStack.lastOrNull { it.inScope }

    private fun isOwnParameterType(
        typeReference: KtTypeReference,
        context: ComposableContext,
    ): Boolean {
        var current: org.jetbrains.kotlin.psi.KtElement? = typeReference.parent as? org.jetbrains.kotlin.psi.KtElement
        while (current != null) {
            if (current in context.ownParameters) {
                return true
            }
            if (current is KtNamedFunction) {
                return false
            }
            current = current.parent as? org.jetbrains.kotlin.psi.KtElement
        }
        return false
    }

    private fun isBodyValueReference(expression: KtNameReferenceExpression): Boolean =
        when (val parent = expression.parent) {
            is KtUserType -> false
            is KtQualifiedExpression -> parent.receiverExpression == expression
            is KtCallExpression -> parent.calleeExpression == expression
            is KtNamedFunction, is KtClass, is KtProperty, is KtParameter, is KtTypeParameter -> false
            else -> true
        }

    companion object {
        // ENC-781 census: domain types exempted here are sanctioned shared
        // UI-adjacent vocabulary already carried by presentation models; each
        // entry carries its justification. Keep this list narrow and enumerated —
        // wholesale domain-model migrations are follow-ups (owner noted), not
        // silent exemptions. Types fixed by ui-model migration in ENC-781
        // (PipelineStep, ApiModelPricingFormat, LocalModelConfiguration,
        // AnalysisPass, DownloadModelsResult/ModelScanResult) are NOT listed.
        val EXEMPT_DOMAIN_TYPES: Set<String> =
            setOf(
                // Media-kind enum carried in gallery/studio/fullscreen ui models;
                // presentation mirror migration is a studio follow-up.
                "MediaCapability",
                // Provider identity enum; ApiProviderUi mirrors assignment
                // selection, but BYOK/media/TTS forms branch on provider voice,
                // capability, and base-URL policy owned by domain. Follow-up:
                // mirror the remaining reads (owner: settings/BYOK).
                "ApiProvider",
                // Opaque string-backed identity wrappers shared by navigation
                // arguments, route lambdas, ViewModels, and domain. Routes are
                // the sanctioned construction site (nav-arg String -> id).
                "ChatId",
                "MessageId",
                "LocalModelConfigurationId",
                "ApiModelConfigurationId",
                "TtsProviderId",
                "MediaProviderId",
                "LiveVoiceProviderId",
                "ApiCredentialsId",
                "LocalModelId",
                // Provider endpoint constants + stored-URL migration policy
                // displayed by BYOK credential fields; a presentation mirror
                // would duplicate the migration logic. Owner: settings/BYOK.
                "DeepSeekEndpoint",
                "ZaiEndpoint",
                // Catalog constants: system-prompt templates per model type and
                // the TTS voice catalog (voice ids are provider wire values).
                "SystemPromptTemplates",
                "TtsVoices",
            )

        private fun KtAnnotated.hasComposableAnnotation(): Boolean =
            annotationEntries.any { entry ->
                entry.shortName?.asString() == "Composable" ||
                    entry.typeReference?.text?.endsWith("Composable") == true
            }
    }
}
