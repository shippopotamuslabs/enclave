package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.psi.KtImportDirective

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
}
