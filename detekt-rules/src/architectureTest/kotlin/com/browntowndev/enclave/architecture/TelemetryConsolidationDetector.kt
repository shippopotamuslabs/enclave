package com.browntowndev.enclave.architecture

import com.browntowndev.enclave.detekt.TelemetryPolicyAllowlists

/**
 * Pure detection helpers for [TelemetryConsolidationKonsistTest] (ENC-1283),
 * kept independent of Konsist so synthetic unit tests can pin every loophole
 * directly.
 */
internal object TelemetryConsolidationDetector {
    private val FORBIDDEN_TYPE_NAMES: Set<String> =
        setOf(
            "String",
            "kotlin.String",
            "java.lang.String",
            "CharSequence",
            "kotlin.CharSequence",
            "java.lang.CharSequence",
            "StringBuilder",
            "kotlin.text.StringBuilder",
            "java.lang.StringBuilder",
            "StringBuffer",
            "java.lang.StringBuffer",
            "CharBuffer",
            "java.nio.CharBuffer",
            "Throwable",
            "kotlin.Throwable",
            "java.lang.Throwable",
            "Exception",
            "kotlin.Exception",
            "java.lang.Exception",
            "RuntimeException",
            "kotlin.RuntimeException",
            "java.lang.RuntimeException",
            "IllegalStateException",
            "IllegalArgumentException",
            "IOException",
            "Error",
            "java.lang.Error",
            "Any",
            "kotlin.Any",
            "Object",
            "java.lang.Object",
        )

    private val APPROVED_SCALAR_TYPES: Set<String> =
        setOf(
            "String",
            "kotlin.String",
            "java.lang.String",
            "Boolean",
            "kotlin.Boolean",
            "Byte",
            "kotlin.Byte",
            "Short",
            "kotlin.Short",
            "Int",
            "kotlin.Int",
            "Long",
            "kotlin.Long",
            "Float",
            "kotlin.Float",
            "Double",
            "kotlin.Double",
            "Char",
            "kotlin.Char",
            "UByte",
            "UShort",
            "UInt",
            "ULong",
        )

    private val TYPE_ARG_CONTAINER_NAMES: Set<String> =
        setOf(
            "List",
            "MutableList",
            "Set",
            "MutableSet",
            "Collection",
            "MutableCollection",
            "Iterable",
            "MutableIterable",
            "Sequence",
            "Map",
            "MutableMap",
            "Pair",
            "Triple",
            "Array",
            "Result",
            "Optional",
        )

    private val FUNCTION_TYPE_NAME_REGEX = Regex("""^(?:kotlin\.jvm\.functions\.|kotlin\.)?(?:Suspend)?Function\d+$""")
    private val VARIANCE_PREFIX_REGEX = Regex("""^(?:in|out)\s+""")

    enum class TypeKind {
        CLASS,
        VALUE_CLASS,
        ENUM_CLASS,
        INTERFACE,
        OBJECT,
    }

    data class TypeDecl(
        val fqName: String,
        val kind: TypeKind = TypeKind.CLASS,
        val properties: List<PropertyDecl> = emptyList(),
        val superTypes: List<String> = emptyList(),
        val packageName: String = fqName.substringBeforeLast('.', ""),
        val imports: Map<String, String> = emptyMap(),
    )

    data class PropertyDecl(
        val name: String,
        val typeText: String?,
    )

    data class AliasDecl(
        val fqName: String,
        val targetTypeText: String,
        val packageName: String = fqName.substringBeforeLast('.', ""),
        val imports: Map<String, String> = emptyMap(),
    )

    data class SchemaViolation(
        val ownerType: String,
        val propertyPath: String,
        val offendingType: String,
    )

    /** Resolves all direct AND indirect (transitive) subtypes of [rootFqNames] in [allTypes]. */
    fun findTransitiveSubtypes(
        rootFqNames: Set<String>,
        allTypes: Map<String, TypeDecl>,
    ): List<TypeDecl> {
        val simpleToFqns = allTypes.keys.groupBy { it.substringAfterLast('.') }
        val rootSimple = rootFqNames.map { it.substringAfterLast('.') }.toSet()

        fun resolveParent(
            decl: TypeDecl,
            rawParent: String,
        ): String? {
            val cleaned = cleanTypeHead(rawParent)
            if (cleaned.isEmpty()) return null
            if (cleaned in allTypes || cleaned in rootFqNames) return cleaned
            val first = cleaned.substringBefore('.')
            decl.imports[first]?.let { imported ->
                val expanded = imported + cleaned.substring(first.length)
                if (expanded in allTypes || expanded in rootFqNames) return expanded
            }
            if ('.' !in cleaned) {
                val samePkg = if (decl.packageName.isNotEmpty()) "${decl.packageName}.$cleaned" else cleaned
                if (samePkg in allTypes || samePkg in rootFqNames) return samePkg
                val rootMatch = rootFqNames.singleOrNull { it.substringAfterLast('.') == cleaned }
                if (rootMatch != null) return rootMatch
                val matches = simpleToFqns[cleaned].orEmpty()
                if (matches.size == 1) return matches.single()
            }
            return if (cleaned in rootSimple) rootFqNames.firstOrNull { it.substringAfterLast('.') == cleaned } else null
        }

        val subtypeSet = mutableSetOf<String>()
        var changed = true
        while (changed) {
            changed = false
            allTypes.values.forEach { decl ->
                if (decl.fqName in rootFqNames || decl.fqName in subtypeSet) return@forEach
                val inherits =
                    decl.superTypes.any { parent ->
                        val resolved = resolveParent(decl, parent)
                        resolved != null && (resolved in rootFqNames || resolved in subtypeSet)
                    }
                if (inherits) {
                    subtypeSet += decl.fqName
                    changed = true
                }
            }
        }
        return subtypeSet.sorted().map { allTypes.getValue(it) }
    }

    /**
     * Recursively inspects every property reachable from [rootSubtypes].
     * - `@JvmInline value class`: approved ONLY if its wrapped property is `String` or an approved scalar/value class.
     * - `enum class`: approved ONLY if every declared property is a bounded scalar/`String`/enum/value class.
     * - `interface`: inspected both for its own properties and every concrete subtype in [allTypes].
     * - Inferred properties (`typeText == null`): rejected on event/attribute subtypes.
     * - Variance (`in`/`out`), annotations, star projections (`*`), `StringBuilder`/`StringBuffer`/`CharBuffer`,
     *   `FunctionN`, `Throwable` (and subclasses), `Any`, and generic typealiases are checked exhaustively.
     */
    fun findForbiddenSchemaProperties(
        rootSubtypes: List<TypeDecl>,
        allTypes: Map<String, TypeDecl>,
        aliases: Map<String, AliasDecl>,
    ): List<SchemaViolation> {
        val violations = mutableListOf<SchemaViolation>()
        val simpleToTypes: Map<String, List<TypeDecl>> = allTypes.values.groupBy { it.fqName.substringAfterLast('.') }
        val simpleToAliases: Map<String, List<AliasDecl>> = aliases.values.groupBy { it.fqName.substringAfterLast('.') }

        fun resolveTypeCandidates(
            rawHead: String,
            contextPackage: String,
            contextImports: Map<String, String>,
        ): List<TypeDecl> {
            if (rawHead in allTypes) return listOf(allTypes.getValue(rawHead))
            if ('.' in rawHead) {
                val first = rawHead.substringBefore('.')
                val expanded = contextImports[first]?.let { it + rawHead.substring(first.length) }
                if (expanded != null && expanded in allTypes) return listOf(allTypes.getValue(expanded))
                return emptyList()
            }
            contextImports[rawHead]?.let { imported ->
                if (imported in allTypes) return listOf(allTypes.getValue(imported))
            }
            val samePkg = if (contextPackage.isNotEmpty()) "$contextPackage.$rawHead" else rawHead
            if (samePkg in allTypes) return listOf(allTypes.getValue(samePkg))
            // No unambiguous FQN match: return ALL simple-name matches so collisions fail closed instead of shadowing.
            return simpleToTypes[rawHead].orEmpty()
        }

        fun resolveAliasCandidates(
            rawHead: String,
            contextPackage: String,
            contextImports: Map<String, String>,
        ): List<AliasDecl> {
            if (rawHead in aliases) return listOf(aliases.getValue(rawHead))
            if ('.' in rawHead) {
                val first = rawHead.substringBefore('.')
                val expanded = contextImports[first]?.let { it + rawHead.substring(first.length) }
                if (expanded != null && expanded in aliases) return listOf(aliases.getValue(expanded))
                return emptyList()
            }
            contextImports[rawHead]?.let { imported ->
                if (imported in aliases) return listOf(aliases.getValue(imported))
            }
            val samePkg = if (contextPackage.isNotEmpty()) "$contextPackage.$rawHead" else rawHead
            if (samePkg in aliases) return listOf(aliases.getValue(samePkg))
            return simpleToAliases[rawHead].orEmpty()
        }

        fun isThrowableSubtype(
            typeName: String,
            contextPackage: String,
            contextImports: Map<String, String>,
            visited: Set<String>,
        ): Boolean {
            if (typeName in visited) return false
            if (typeName.endsWith("Throwable") || typeName.endsWith("Exception") || typeName.endsWith("Error")) {
                return true
            }
            val next = visited + typeName
            return resolveTypeCandidates(typeName, contextPackage, contextImports).any { decl ->
                decl.superTypes.any { parent ->
                    isThrowableSubtype(cleanTypeHead(parent), decl.packageName, decl.imports, next)
                }
            }
        }

        fun isApprovedClosedPropertyType(
            rawTypeText: String?,
            owner: TypeDecl,
            visited: Set<String>,
        ): Boolean {
            if (rawTypeText == null) return false
            val stripped = stripAnnotationsAndVariance(rawTypeText)
            if (stripped == "*" || stripped.contains("->")) return false
            val head = cleanTypeHead(stripped)
            val simpleHead = head.substringAfterLast('.')
            if (head in APPROVED_SCALAR_TYPES || simpleHead in APPROVED_SCALAR_TYPES) return true
            if (head in FORBIDDEN_TYPE_NAMES || simpleHead in FORBIDDEN_TYPE_NAMES) return false
            if (FUNCTION_TYPE_NAME_REGEX.matches(head) || FUNCTION_TYPE_NAME_REGEX.matches(simpleHead)) return false
            val candidates = resolveTypeCandidates(head, owner.packageName, owner.imports)
            if (candidates.isEmpty()) return false
            return candidates.all { candidate ->
                if (candidate.fqName in visited) return@all true
                val next = visited + candidate.fqName
                when (candidate.kind) {
                    TypeKind.VALUE_CLASS ->
                        candidate.properties.isNotEmpty() &&
                            candidate.properties.all { isApprovedClosedPropertyType(it.typeText, candidate, next) }
                    TypeKind.ENUM_CLASS ->
                        candidate.properties.all { isApprovedClosedPropertyType(it.typeText, candidate, next) }
                    else -> false
                }
            }
        }

        fun checkType(
            ownerType: String,
            path: String,
            rawTypeText: String?,
            contextPackage: String,
            contextImports: Map<String, String>,
            visitedTypes: Set<String>,
        ) {
            if (rawTypeText == null) {
                violations += SchemaViolation(ownerType, path, "<inferred type>")
                return
            }
            val cleaned = stripAnnotationsAndVariance(rawTypeText)
            if (cleaned.isEmpty()) return

            // Star projections, function types, and FunctionN are disallowed.
            if (cleaned == "*" || cleaned.contains("->")) {
                violations += SchemaViolation(ownerType, path, cleaned)
                return
            }

            val head = cleanTypeHead(cleaned)
            val simpleHead = head.substringAfterLast('.')

            if (head in FORBIDDEN_TYPE_NAMES || simpleHead in FORBIDDEN_TYPE_NAMES) {
                violations += SchemaViolation(ownerType, path, head)
                return
            }
            if (FUNCTION_TYPE_NAME_REGEX.matches(head) || FUNCTION_TYPE_NAME_REGEX.matches(simpleHead)) {
                violations += SchemaViolation(ownerType, path, head)
                return
            }

            val typeArgs = extractTypeArguments(cleaned)
            // Always validate type arguments, including on generic typealiases and custom generic types.
            if (typeArgs.isNotEmpty()) {
                typeArgs.forEachIndexed { idx, arg ->
                    checkType(ownerType, "$path[$idx]", arg, contextPackage, contextImports, visitedTypes)
                }
            }

            // Expand typealiases transitively.
            val aliasMatches = resolveAliasCandidates(head, contextPackage, contextImports)
            if (aliasMatches.isNotEmpty()) {
                aliasMatches.forEach { alias ->
                    if (alias.fqName !in visitedTypes) {
                        checkType(
                            ownerType,
                            "$path(alias ${alias.fqName})",
                            alias.targetTypeText,
                            alias.packageName,
                            alias.imports,
                            visitedTypes + alias.fqName,
                        )
                    }
                }
                return
            }

            // Container without type args is equivalent to raw Any.
            if (simpleHead in TYPE_ARG_CONTAINER_NAMES) {
                if (typeArgs.isEmpty()) {
                    violations += SchemaViolation(ownerType, path, cleaned)
                }
                return
            }

            val typeMatches = resolveTypeCandidates(head, contextPackage, contextImports)
            if (typeMatches.isNotEmpty()) {
                typeMatches.forEach { decl ->
                    when (decl.kind) {
                        TypeKind.VALUE_CLASS, TypeKind.ENUM_CLASS -> {
                            val ok =
                                (decl.kind == TypeKind.ENUM_CLASS || decl.properties.isNotEmpty()) &&
                                    decl.properties.all { prop ->
                                        isApprovedClosedPropertyType(prop.typeText, decl, setOf(decl.fqName))
                                    }
                            if (!ok) {
                                violations += SchemaViolation(ownerType, path, decl.fqName)
                            }
                        }
                        TypeKind.INTERFACE -> {
                            if (decl.fqName !in visitedTypes) {
                                val nextVisited = visitedTypes + decl.fqName
                                decl.properties.forEach { nested ->
                                    checkType(ownerType, "$path.${nested.name}", nested.typeText, decl.packageName, decl.imports, nextVisited)
                                }
                                findTransitiveSubtypes(setOf(decl.fqName), allTypes).forEach { impl ->
                                    if (impl.fqName !in nextVisited) {
                                        val implVisited = nextVisited + impl.fqName
                                        impl.properties.forEach { nested ->
                                            checkType(
                                                ownerType,
                                                "$path<${impl.fqName}>.${nested.name}",
                                                nested.typeText,
                                                impl.packageName,
                                                impl.imports,
                                                implVisited,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        TypeKind.CLASS, TypeKind.OBJECT -> {
                            if (isThrowableSubtype(decl.fqName, decl.packageName, decl.imports, emptySet())) {
                                violations += SchemaViolation(ownerType, path, decl.fqName)
                            } else if (decl.fqName !in visitedTypes) {
                                val nextVisited = visitedTypes + decl.fqName
                                decl.properties.forEach { nested ->
                                    checkType(ownerType, "$path.${nested.name}", nested.typeText, decl.packageName, decl.imports, nextVisited)
                                }
                            }
                        }
                    }
                }
            } else if (isThrowableSubtype(head, contextPackage, contextImports, emptySet())) {
                violations += SchemaViolation(ownerType, path, head)
            }
        }

        rootSubtypes.forEach { subtype ->
            val visited = setOf(subtype.fqName)
            subtype.properties.forEach { prop ->
                checkType(subtype.fqName, prop.name, prop.typeText, subtype.packageName, subtype.imports, visited)
            }
        }
        return violations
    }

    private fun stripAnnotationsAndVariance(typeText: String): String =
        ArchitectureTestSupport
            .stripAnnotations(typeText)
            .trim()
            .replace(VARIANCE_PREFIX_REGEX, "")
            .trim()
            .removeSuffix("?")
            .trim()

    private fun cleanTypeHead(typeText: String): String =
        stripAnnotationsAndVariance(typeText)
            .substringBefore('<')
            .substringBefore('(')
            .trim()
            .trimEnd('?')
            .trim()

    private fun extractTypeArguments(typeText: String): List<String> {
        val start = typeText.indexOf('<')
        val end = typeText.lastIndexOf('>')
        if (start < 0 || end <= start) return emptyList()
        val inner = typeText.substring(start + 1, end)
        val args = mutableListOf<String>()
        var depth = 0
        var tokenStart = 0
        inner.forEachIndexed { index, ch ->
            when (ch) {
                '<' -> depth++
                '>' -> depth--
                ',' ->
                    if (depth == 0) {
                        args += inner.substring(tokenStart, index).trim()
                        tokenStart = index + 1
                    }
            }
        }
        args += inner.substring(tokenStart).trim()
        return args.filter { it.isNotEmpty() }
    }

    private val ANDROID_LOG_REF_REGEX = Regex("""\b${Regex.escape(TelemetryPolicyAllowlists.ANDROID_LOG)}\b""")
    private val ANDROID_UTIL_WILDCARD_REGEX = Regex("""(?m)^\s*import\s+android\.util\.\*\s*$""")
    private val ANDROID_LOG_TYPEALIAS_REGEX =
        Regex("""\btypealias\s+[A-Za-z_][A-Za-z0-9_]*\s*=\s*${Regex.escape(TelemetryPolicyAllowlists.ANDROID_LOG)}\b""")
    private val CRASHLYTICS_REF_REGEX = Regex("""\b${Regex.escape(TelemetryPolicyAllowlists.CRASHLYTICS_PREFIX)}\b""")
    private val OTEL_REF_REGEX = Regex("""\b${Regex.escape(TelemetryPolicyAllowlists.OTEL_PREFIX)}\b""")
    private val JUL_REF_REGEX = Regex("""\b${Regex.escape(TelemetryPolicyAllowlists.JAVA_UTIL_LOGGING_PREFIX)}\b""")
    private val PRINT_STACK_TRACE_REGEX = Regex("""\.\s*printStackTrace\s*\(""")
    private val KOTLIN_IO_PRINT_REGEX = Regex("""\bkotlin\.io\.(println|print)\s*\(""")
    private val SYSTEM_PRINT_REGEX = Regex("""\bSystem\.(out|err)\.(println|print)\s*\(""")
    private val STANDALONE_PRINT_REGEX = Regex("""(?<![A-Za-z0-9_.])(println|print)\s*\(""")
    private val PACKAGE_ANDROID_PRINT_REGEX = Regex("""(?m)^\s*package\s+android\.print\b""")

    /**
     * Scans a single Kotlin file's raw source text for forbidden direct
     * logging/SDK imports, wildcard imports, FQNs, aliases, standalone or
     * qualified `kotlin.io`/`System.(out|err)` `print`/`println`, and
     * `.printStackTrace(`. Comments and string literals are stripped first.
     */
    fun findDirectLoggingViolations(
        relativePath: String,
        rawSource: String,
    ): List<String> {
        val stripped = ArchitectureTestSupport.stripCommentsAndStrings(rawSource)
        val violations = mutableListOf<String>()

        if (!TelemetryPolicyAllowlists.isAndroidLogAllowed(relativePath)) {
            if (ANDROID_LOG_REF_REGEX.containsMatchIn(stripped)) {
                violations += "$relativePath: forbidden ${TelemetryPolicyAllowlists.ANDROID_LOG} reference"
            }
            if (ANDROID_UTIL_WILDCARD_REGEX.containsMatchIn(stripped)) {
                violations += "$relativePath: forbidden import android.util.*"
            }
            if (ANDROID_LOG_TYPEALIAS_REGEX.containsMatchIn(stripped)) {
                violations += "$relativePath: forbidden ${TelemetryPolicyAllowlists.ANDROID_LOG} typealias"
            }
        }
        if (!TelemetryPolicyAllowlists.isCrashlyticsAllowed(relativePath) &&
            CRASHLYTICS_REF_REGEX.containsMatchIn(stripped)
        ) {
            violations += "$relativePath: forbidden ${TelemetryPolicyAllowlists.CRASHLYTICS_PREFIX} reference"
        }
        if (!TelemetryPolicyAllowlists.isOtelAllowed(relativePath) &&
            OTEL_REF_REGEX.containsMatchIn(stripped)
        ) {
            violations += "$relativePath: forbidden ${TelemetryPolicyAllowlists.OTEL_PREFIX} reference"
        }
        if (JUL_REF_REGEX.containsMatchIn(stripped)) {
            violations += "$relativePath: forbidden ${TelemetryPolicyAllowlists.JAVA_UTIL_LOGGING_PREFIX} reference"
        }
        if (PRINT_STACK_TRACE_REGEX.containsMatchIn(stripped)) {
            violations += "$relativePath: forbidden .printStackTrace() call"
        }
        if (KOTLIN_IO_PRINT_REGEX.containsMatchIn(stripped)) {
            violations += "$relativePath: forbidden kotlin.io print/println call"
        }
        if (SYSTEM_PRINT_REGEX.containsMatchIn(stripped)) {
            violations += "$relativePath: forbidden System.(out|err) print/println call"
        }
        val bodyWithoutPkg = PACKAGE_ANDROID_PRINT_REGEX.replace(stripped, "")
        STANDALONE_PRINT_REGEX.findAll(bodyWithoutPkg).forEach { match ->
            val prefixStart = (match.range.first - 10).coerceAtLeast(0)
            val prefix = bodyWithoutPkg.substring(prefixStart, match.range.first)
            if (!Regex("""\bfun\s+$""").containsMatchIn(prefix)) {
                violations += "$relativePath: forbidden standalone ${match.groupValues[1]}() call"
            }
        }
        return violations
    }

    private val CRASH_BOUNDARY_REF_REGEX =
        Regex(
            """\b${Regex.escape(TelemetryPolicyAllowlists.CRASH_BOUNDARY_PREFIX)}\b|\b${Regex.escape(TelemetryPolicyAllowlists.CRASH_BOUNDARY_NAME)}\b""",
        )

    /** Scans a domain or data source file for forbidden [CrashBoundary] references. */
    fun findCrashBoundaryViolations(
        relativePath: String,
        rawSource: String,
    ): List<String> {
        val stripped = ArchitectureTestSupport.stripCommentsAndStrings(rawSource)
        return if (CRASH_BOUNDARY_REF_REGEX.containsMatchIn(stripped)) {
            listOf("$relativePath: forbidden ${TelemetryPolicyAllowlists.CRASH_BOUNDARY_NAME} reference")
        } else {
            emptyList()
        }
    }
}
