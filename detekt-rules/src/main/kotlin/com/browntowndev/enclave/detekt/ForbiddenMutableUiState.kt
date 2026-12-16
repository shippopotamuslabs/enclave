package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtValVarKeywordOwner

/**
 * Presentation state is an immutable data-class `copy` (ENC-901). A `var`
 * or a mutable collection inside a `*UiState` / `*State` / `*Ui` data class
 * lets a screen mutate state the ViewModel did not emit. Zero allowlist.
 * Domain and infrastructure types are out of scope.
 */
class ForbiddenMutableUiState(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Presentation *UiState, *State, and *Ui data classes must be immutable. " +
                    "Use val and read-only collections, and update with copy.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        val path = klass.containingKtFile.virtualFilePath ?: return
        if (!PresentationStateTargets.isPresentationSource(path)) return
        if (!klass.hasModifier(KtTokens.DATA_KEYWORD)) return
        val name = klass.name ?: return
        if (!PresentationStateTargets.isMutableStateClass(name)) return
        klass.primaryConstructorParameters.forEach { parameter ->
            reportIfMutable(
                entity = parameter,
                typeReference = parameter.typeReference,
                initializer = parameter.defaultValue,
                isVar = parameter.isVarDeclaration(),
            )
        }
        klass.declarations.filterIsInstance<KtProperty>().forEach { property ->
            reportIfMutable(
                entity = property,
                typeReference = property.typeReference,
                initializer = property.initializer,
                isVar = property.isVarDeclaration(),
            )
        }
    }

    private fun KtValVarKeywordOwner.isVarDeclaration(): Boolean = valOrVarKeyword?.text == "var"

    private fun reportIfMutable(
        entity: KtElement,
        typeReference: KtTypeReference?,
        initializer: KtExpression?,
        isVar: Boolean,
    ) {
        val typeText = typeReference?.text.orEmpty()
        val mutableType = DomainTypeReference.firstMatchingSimpleName(typeText, MUTABLE_TYPES)
        val inferredFactory = if (typeReference == null) mutableFactoryName(initializer) else null
        if (!isVar && mutableType == null && inferredFactory == null) return
        val mutableName = mutableType ?: inferredFactory
        val reason =
            when {
                isVar && mutableName != null -> "a var of mutable type `$mutableName`"
                isVar -> "a var"
                else -> "mutable type `$mutableName`"
            }
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(entity),
                message =
                    "Presentation state must not expose $reason. " +
                        "Keep the data class immutable and update it with copy (ENC-901).",
            ),
        )
    }

    private fun mutableFactoryName(expression: KtExpression?): String? {
        val call = expression as? KtCallExpression ?: return null
        val callee =
            call.calleeExpression
                ?.text
                ?.substringBefore('<')
                ?.trim()
                ?.substringAfterLast('.')
                ?: return null
        return callee.takeIf { name -> name in MUTABLE_FACTORIES || name in MUTABLE_TYPES }
    }

    companion object {
        const val RULE_ID = "ForbiddenMutableUiState"
        private val MUTABLE_TYPES =
            setOf(
                "MutableList",
                "MutableMap",
                "MutableSet",
                "MutableCollection",
                "MutableIterable",
                "ArrayList",
                "HashMap",
                "HashSet",
                "LinkedHashMap",
                "LinkedHashSet",
                "LinkedList",
                "TreeMap",
                "TreeSet",
                "ArrayDeque",
                "ConcurrentHashMap",
                "Array",
                "IntArray",
                "LongArray",
                "ShortArray",
                "ByteArray",
                "BooleanArray",
                "CharArray",
                "FloatArray",
                "DoubleArray",
            )
        private val MUTABLE_FACTORIES =
            setOf(
                "mutableListOf",
                "mutableMapOf",
                "mutableSetOf",
                "arrayListOf",
                "hashMapOf",
                "hashSetOf",
                "linkedMapOf",
                "linkedSetOf",
            )
    }
}
