package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.psi.KtImportDirective

internal object DomainTypeReference {
    const val DOMAIN_PACKAGE_PREFIX = "com.browntowndev.enclave.domain"

    private val ALLOWED_SIMPLE_TYPES =
        setOf(
            "String",
            "Int",
            "Boolean",
            "Float",
            "Double",
            "Long",
            "Short",
            "Byte",
            "Char",
            "Unit",
            "Modifier",
            "Any",
        )

    fun collectDomainImportedTypes(importDirective: KtImportDirective, current: Set<String>): Set<String> {
        val importPath = importDirective.importPath?.pathStr ?: return current
        if (!importPath.startsWith(DOMAIN_PACKAGE_PREFIX)) {
            return current
        }
        val simpleName =
            importDirective.importedName?.asString()
                ?: importPath.substringAfterLast('.')
        return current + simpleName
    }

    fun isAllowedType(typeText: String): Boolean {
        // No blanket lambda exemption (ENC-651): "(DownloadState) -> Unit" must be
        // token-checked, while "(String) -> Unit" passes via typeReferencesDomain.
        val root = typeText.substringBefore('<').trim()
        return root in ALLOWED_SIMPLE_TYPES
    }

    fun typeReferencesDomain(typeText: String, domainTypes: Set<String>): Boolean {
        val tokens =
            typeText
                .split(TOKEN_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        return tokens.any { token ->
            token.startsWith(DOMAIN_PACKAGE_PREFIX) || token in domainTypes
        }
    }

    fun referencesAnyType(typeText: String, simpleNames: Set<String>): Boolean =
        firstMatchingSimpleName(typeText, simpleNames) != null

    /** First simple name in [typeText] that is a member of [simpleNames], or null. */
    fun firstMatchingSimpleName(typeText: String, simpleNames: Set<String>): String? {
        if (simpleNames.isEmpty()) {
            return null
        }
        return simpleNameTokens(typeText).firstOrNull { it in simpleNames }
    }

    /** True for `android.*` tokens. `androidx` does not match. */
    fun referencesAndroidFramework(typeText: String): Boolean =
        rawTokens(typeText).any { token -> token.startsWith("android.") }

    private fun simpleNameTokens(typeText: String): List<String> =
        rawTokens(typeText).map { token -> token.substringAfterLast('.') }

    private fun rawTokens(typeText: String): List<String> =
        typeText
            .split(TOKEN_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private val TOKEN_SPLIT_REGEX = Regex("[<>,\\s()?.]+")
}
