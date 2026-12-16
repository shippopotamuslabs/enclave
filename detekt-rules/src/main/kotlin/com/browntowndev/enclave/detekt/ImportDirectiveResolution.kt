package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNullableType
import org.jetbrains.kotlin.psi.KtUserType

/**
 * Shared import-directive resolution (ENC-894). Each rule keeps its own
 * FQ-name-to-member mapping. This only extracts the directive's fqName,
 * local name, and star-import flag, including the `as` alias fallback
 * the rules used to copy by hand.
 */
internal data class ResolvedImport(
    val fqName: String,
    val localName: String,
    val isAllUnder: Boolean,
)

internal object ImportDirectiveResolution {
    fun resolve(directive: KtImportDirective): ResolvedImport? {
        val pathStr = directive.importPath?.pathStr ?: return null
        val importedFqName = directive.importedFqName?.asString()
        val alias =
            directive.aliasName?.takeIf { it.isNotBlank() }
                ?: pathStr.substringAfter(" as ", "").takeIf { it.isNotBlank() }
        val fqName = importedFqName ?: pathStr.substringBefore(" as ").trim()
        val localName = alias ?: fqName.substringAfterLast('.')
        return ResolvedImport(
            fqName = fqName,
            localName = localName,
            isAllUnder = directive.isAllUnder,
        )
    }

    /**
     * Local names a file can use for [fqNames].
     *
     * When [includeDefaultsUnconditionally] is true, [defaultNames] are always
     * in the set and only aliases of [fqNames] are added (the collect rules).
     * Otherwise a default name is included only when that member is imported
     * directly, aliased, or brought in by `import kotlinx.coroutines.flow.*`.
     */
    fun localCalleeNames(
        file: KtFile,
        fqNames: Set<String>,
        defaultNames: Set<String>,
        includeDefaultsUnconditionally: Boolean,
    ): Set<String> {
        val names = if (includeDefaultsUnconditionally) defaultNames.toMutableSet() else mutableSetOf()
        var importsFlowStar = false
        file.importDirectives.forEach { directive ->
            val resolved = resolve(directive) ?: return@forEach
            if (resolved.isAllUnder && resolved.fqName == FLOW_PACKAGE_FQ) {
                importsFlowStar = true
            }
            if (resolved.fqName !in fqNames) return@forEach
            val isAlias = resolved.localName != resolved.fqName.substringAfterLast('.')
            if (includeDefaultsUnconditionally) {
                if (isAlias) names += resolved.localName
            } else {
                names += resolved.localName
            }
        }
        if (!includeDefaultsUnconditionally && importsFlowStar) {
            names += defaultNames
        }
        return names
    }

    private const val FLOW_PACKAGE_FQ = "kotlinx.coroutines.flow"
}

/**
 * Simple name of a call, including an import alias and a constructor callee.
 * Pair with [ImportDirectiveResolution.localCalleeNames] for the names in scope.
 */
internal fun KtCallExpression.referencedCalleeName(): String? {
    val callee = calleeExpression ?: return null
    return when (callee) {
        is KtNameReferenceExpression -> callee.getReferencedName()
        is KtDotQualifiedExpression ->
            (callee.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
        is KtConstructorCalleeExpression -> constructorTypeName(callee)
        else -> null
    }
}

private fun constructorTypeName(callee: KtConstructorCalleeExpression): String? {
    var type = callee.typeReference?.typeElement
    while (type is KtNullableType) {
        type = type.innerType
    }
    return (type as? KtUserType)?.referencedName
}
