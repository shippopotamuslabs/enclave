package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.psi.KtFile

/**
 * Shared kotlinx.serialization.json import check (ENC-782, extracted from
 * [ForbiddenJsonEncodingInApplication] so every JSON rule tightens its
 * name-only matching the same way): a member matches when the file imports
 * `kotlinx.serialization.json.<member>` directly or wildcard-imports the
 * `kotlinx.serialization.json` package.
 */
internal object KotlinxJsonImports {
    private const val KOTLINX_JSON_PACKAGE = "kotlinx.serialization.json"

    fun importsMember(
        file: KtFile,
        member: String,
    ): Boolean =
        file.importDirectives.any { directive ->
            val fqName = directive.importedFqName?.asString() ?: return@any false
            fqName == "$KOTLINX_JSON_PACKAGE.$member" ||
                fqName == "kotlinx.serialization.$member" ||
                (directive.isAllUnder && fqName == KOTLINX_JSON_PACKAGE)
        }
}
