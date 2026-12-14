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
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * Enforces `SharingStarted.WhileSubscribed(5_000)` in ViewModels
 * (`android/presentation.md`, GLO-65). `SharingStarted.Eagerly` (and
 * `Lazily`) keeps upstream repository/DB pipelines active even when no
 * screen is subscribed, unless explicitly allowlisted here with a
 * justification.
 *
 * Every `Eagerly`/`Lazily` reference in a ViewModel is flagged regardless of
 * indirection: qualified forms are normalized (whitespace, optional
 * `Companion` segment, fully-qualified or import-aliased `SharingStarted`),
 * and directly imported or aliased members are honored wherever they are
 * assigned first. Additionally, the `started` argument of every
 * `stateIn`/`shareIn` call must resolve to `SharingStarted.WhileSubscribed`;
 * custom or unresolved sharing values are flagged.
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

    private data class SharingImports(
        val eagerlyNames: Set<String>,
        val lazilyNames: Set<String>,
        val whileSubscribedNames: Set<String>,
        val sharingStartedAliases: Set<String>,
    )

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        if (!isEnforcedMain(klass)) return
        if (klass.isInterface() || klass.isEnum()) return
        if (isAllowlistedFile(klass)) return
        if (!ViewModelDetection.isViewModelClass(klass)) return

        val imports = collectSharingImports(klass)
        val reported = mutableSetOf<KtElement>()
        val className = klass.name

        fun reportForbidden(
            element: KtElement,
            kind: String,
        ) {
            if (!reported.add(element)) return
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(element),
                    message =
                        "Forbidden `SharingStarted.$kind` in ViewModel `$className`. " +
                            "Use `SharingStarted.WhileSubscribed(5_000)` instead.",
                ),
            )
        }

        klass.collectDescendantsOfType<KtDotQualifiedExpression>().forEach { expr ->
            when (qualifiedSharingKind(expr.text, imports)) {
                "Eagerly" -> reportForbidden(expr, "Eagerly")
                "Lazily" -> reportForbidden(expr, "Lazily")
            }
        }
        klass.collectDescendantsOfType<KtSafeQualifiedExpression>().forEach { expr ->
            when (qualifiedSharingKind(expr.text, imports)) {
                "Eagerly" -> reportForbidden(expr, "Eagerly")
                "Lazily" -> reportForbidden(expr, "Lazily")
            }
        }
        klass.collectDescendantsOfType<KtNameReferenceExpression>().forEach { ref ->
            if (ref.parent is KtDotQualifiedExpression || ref.parent is KtSafeQualifiedExpression) return@forEach
            val referencedName = ref.getReferencedName()
            when (referencedName) {
                in imports.eagerlyNames -> reportForbidden(ref, "Eagerly")
                in imports.lazilyNames -> reportForbidden(ref, "Lazily")
            }
        }

        val propertyInitializers = collectPropertyInitializers(klass)
        klass.collectDescendantsOfType<KtCallExpression>().forEach { call ->
            val callee = call.calleeExpression?.text?.substringAfterLast('.')?.substringBefore('<')
            if (callee != "stateIn" && callee != "shareIn") return@forEach
            val startedArg =
                call.valueArguments.firstOrNull { arg -> arg.getArgumentName()?.asName?.asString() == "started" }
                    ?: call.valueArguments.getOrNull(1)
                    ?: return@forEach
            val startedExpression = startedArg.getArgumentExpression() ?: return@forEach
            if (isWhileSubscribed(startedExpression, imports, propertyInitializers, depth = 0)) return@forEach
            if (resolvesToForbiddenSharing(startedExpression, imports, propertyInitializers, depth = 0)) return@forEach
            if (!reported.add(startedExpression)) return@forEach
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(startedExpression),
                    message =
                        "`started` in ViewModel `$className` must be " +
                            "`SharingStarted.WhileSubscribed(5_000)`; Eagerly, Lazily, and custom " +
                            "sharing values keep upstream pipelines active without subscribers.",
                ),
            )
        }
    }

    private fun collectSharingImports(klass: KtClass): SharingImports {
        val eagerlyNames = mutableSetOf<String>()
        val lazilyNames = mutableSetOf<String>()
        val whileSubscribedNames = mutableSetOf<String>()
        val sharingStartedAliases = mutableSetOf<String>()
        var importsFlowWildcard = false
        klass.containingKtFile.importDirectives.forEach { directive ->
            val pathStr = directive.importPath?.pathStr ?: return@forEach
            val importedFqName = directive.importedFqName?.asString()
            val alias = directive.aliasName?.takeIf { it.isNotBlank() } ?: pathStr.substringAfter(" as ", "").takeIf { it.isNotBlank() }
            val fqName = importedFqName ?: pathStr.substringBefore(" as ").trim()
            val localName = alias ?: fqName.substringAfterLast('.')
            when (fqName) {
                "kotlinx.coroutines.flow.SharingStarted.Eagerly",
                "kotlinx.coroutines.flow.SharingStarted.Companion.Eagerly",
                -> eagerlyNames += localName
                "kotlinx.coroutines.flow.SharingStarted.Lazily",
                "kotlinx.coroutines.flow.SharingStarted.Companion.Lazily",
                -> lazilyNames += localName
                "kotlinx.coroutines.flow.SharingStarted.WhileSubscribed",
                "kotlinx.coroutines.flow.SharingStarted.Companion.WhileSubscribed",
                -> whileSubscribedNames += localName
                "kotlinx.coroutines.flow.SharingStarted",
                "kotlinx.coroutines.flow.SharingStarted.Companion",
                -> sharingStartedAliases += localName
            }
            if (directive.isAllUnder && fqName == "kotlinx.coroutines.flow") {
                importsFlowWildcard = true
            }
        }
        if (importsFlowWildcard) {
            eagerlyNames += "Eagerly"
            lazilyNames += "Lazily"
            whileSubscribedNames += "WhileSubscribed"
        }
        return SharingImports(eagerlyNames, lazilyNames, whileSubscribedNames, sharingStartedAliases)
    }

    private fun qualifiedSharingKind(
        rawText: String,
        imports: SharingImports,
    ): String? {
        val normalized = rawText.replace(Regex("\\s+"), "").replace(".Companion", "")
        return when {
            normalized == "SharingStarted.Eagerly" ||
                normalized == "kotlinx.coroutines.flow.SharingStarted.Eagerly" ||
                imports.sharingStartedAliases.any { alias -> normalized == "$alias.Eagerly" } -> "Eagerly"
            normalized == "SharingStarted.Lazily" ||
                normalized == "kotlinx.coroutines.flow.SharingStarted.Lazily" ||
                imports.sharingStartedAliases.any { alias -> normalized == "$alias.Lazily" } -> "Lazily"
            else -> null
        }
    }

    private fun collectPropertyInitializers(klass: KtClass): Map<String, KtExpression> {
        val initializers = linkedMapOf<String, KtExpression>()
        klass.collectDescendantsOfType<KtProperty>().forEach { prop ->
            val name = prop.name ?: return@forEach
            val initializer = prop.initializer ?: return@forEach
            if (name !in initializers) initializers[name] = initializer
        }
        klass.primaryConstructorParameters.forEach { param ->
            val name = param.name ?: return@forEach
            val defaultValue = param.defaultValue ?: return@forEach
            if (name !in initializers) initializers[name] = defaultValue
        }
        return initializers
    }

    private fun isWhileSubscribed(
        expression: KtExpression,
        imports: SharingImports,
        propertyInitializers: Map<String, KtExpression>,
        depth: Int,
    ): Boolean {
        if (depth > 3) return false
        return when (val unwrapped = unwrapParenthesized(expression)) {
            is KtDotQualifiedExpression, is KtSafeQualifiedExpression -> {
                val calleeText =
                    unwrapped.text
                        .replace(Regex("\\s+"), "")
                        .substringBefore('(')
                        .replace(".Companion", "")
                calleeText == "SharingStarted.WhileSubscribed" ||
                    calleeText == "kotlinx.coroutines.flow.SharingStarted.WhileSubscribed" ||
                    imports.sharingStartedAliases.any { alias -> calleeText == "$alias.WhileSubscribed" }
            }
            is KtCallExpression -> {
                val calleeText = unwrapped.calleeExpression?.text?.replace(Regex("\\s+"), "") ?: return false
                val normalizedCallee = calleeText.replace(".Companion", "")
                normalizedCallee == "SharingStarted.WhileSubscribed" ||
                    normalizedCallee == "kotlinx.coroutines.flow.SharingStarted.WhileSubscribed" ||
                    normalizedCallee in imports.whileSubscribedNames ||
                    imports.sharingStartedAliases.any { alias -> normalizedCallee == "$alias.WhileSubscribed" }
            }
            is KtNameReferenceExpression -> {
                val initializer = propertyInitializers[unwrapped.getReferencedName()] ?: return false
                isWhileSubscribed(initializer, imports, propertyInitializers, depth + 1)
            }
            else -> false
        }
    }

    private fun resolvesToForbiddenSharing(
        expression: KtExpression,
        imports: SharingImports,
        propertyInitializers: Map<String, KtExpression>,
        depth: Int,
    ): Boolean {
        if (depth > 3) return false
        return when (val unwrapped = unwrapParenthesized(expression)) {
            is KtDotQualifiedExpression, is KtSafeQualifiedExpression ->
                qualifiedSharingKind(unwrapped.text, imports) != null
            is KtNameReferenceExpression -> {
                val referencedName = unwrapped.getReferencedName()
                if (referencedName in imports.eagerlyNames || referencedName in imports.lazilyNames) {
                    true
                } else {
                    val initializer = propertyInitializers[referencedName] ?: return false
                    resolvesToForbiddenSharing(initializer, imports, propertyInitializers, depth + 1)
                }
            }
            else -> false
        }
    }

    private fun unwrapParenthesized(expression: KtExpression): KtExpression {
        var current = expression
        while (current is KtParenthesizedExpression) {
            current = current.expression ?: break
        }
        return current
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