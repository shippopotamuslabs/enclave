package com.browntowndev.enclave.architecture

import com.browntowndev.enclave.detekt.TelemetryPolicyAllowlists

/**
 * Pure detection helpers for [TelemetryConsolidationKonsistTest] (ENC-1283),
 * kept independent of Konsist so synthetic unit tests can pin every loophole
 * directly.
 */
internal object TelemetryConsolidationDetector {
    /** Primitive/banned root types disallowed anywhere inside TelemetryEvent / SpanAttribute graphs. */
    private val FORBIDDEN_TYPE_NAMES: Set<String> =
        setOf(
            "String",
            "kotlin.String",
            "java.lang.String",
            "CharSequence",
            "kotlin.CharSequence",
            "java.lang.CharSequence",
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

    data class TypeDecl(
        val fqName: String,
        val isValueClass: Boolean,
        val isEnumClass: Boolean = false,
        val properties: List<PropertyDecl>,
        val superTypes: List<String> = emptyList(),
    )

    data class PropertyDecl(
        val name: String,
        val typeText: String,
    )

    data class AliasDecl(
        val fqName: String,
        val targetTypeText: String,
    )

    data class SchemaViolation(
        val ownerType: String,
        val propertyPath: String,
        val offendingType: String,
    )

    /**
     * Recursively inspects every property reachable from [rootSubtypes].
     * Value classes (e.g. `@JvmInline value class TelemetryEventId(val value: String)`)
     * are approved zero-cost identifier wrappers and terminate recursion.
     * Non-value classes, collections, maps, arrays, nullable types, and typealiases
     * are traversed exhaustively; any `String`, `CharSequence`, `Throwable` (or
     * subclass), or `Any` fails with zero allowlist.
     */
    fun findForbiddenSchemaProperties(
        rootSubtypes: List<TypeDecl>,
        allTypes: Map<String, TypeDecl>,
        aliases: Map<String, AliasDecl>,
    ): List<SchemaViolation> {
        val violations = mutableListOf<SchemaViolation>()
        val simpleToType: Map<String, TypeDecl> = allTypes.values.associateBy { it.fqName.substringAfterLast('.') }
        val simpleToAlias: Map<String, AliasDecl> = aliases.values.associateBy { it.fqName.substringAfterLast('.') }

        fun isThrowableSubtype(
            typeName: String,
            visited: Set<String>,
        ): Boolean {
            if (typeName in visited) return false
            if (typeName.endsWith("Throwable") || typeName.endsWith("Exception") || typeName.endsWith("Error")) {
                return true
            }
            val decl = allTypes[typeName] ?: simpleToType[typeName.substringAfterLast('.')] ?: return false
            val next = visited + typeName
            return decl.superTypes.any { parent ->
                val head = stripNullabilityAndArgs(parent)
                isThrowableSubtype(head, next)
            }
        }

        fun checkType(
            ownerType: String,
            path: String,
            rawTypeText: String,
            visitedTypes: Set<String>,
        ) {
            val cleaned = rawTypeText.trim().removeSuffix("?").trim()
            if (cleaned.isEmpty()) return

            // Function types or star projections are never allowed as data fields.
            if (cleaned.contains("->")) {
                violations += SchemaViolation(ownerType, path, cleaned)
                return
            }

            val head = stripNullabilityAndArgs(cleaned)
            val simpleHead = head.substringAfterLast('.')

            // Reject raw banned types directly.
            if (head in FORBIDDEN_TYPE_NAMES || simpleHead in FORBIDDEN_TYPE_NAMES) {
                violations += SchemaViolation(ownerType, path, head)
                return
            }

            // Expand typealiases transitively.
            val alias = aliases[head] ?: simpleToAlias[simpleHead]
            if (alias != null) {
                if (alias.fqName !in visitedTypes) {
                    checkType(ownerType, "$path(alias ${alias.fqName})", alias.targetTypeText, visitedTypes + alias.fqName)
                }
                return
            }

            // Recurse into generic type arguments (List<T>, Map<K, V>, Array<T>, etc.).
            val typeArgs = extractTypeArguments(cleaned)
            if (typeArgs.isNotEmpty() || simpleHead in TYPE_ARG_CONTAINER_NAMES) {
                if (typeArgs.isEmpty()) {
                    // Raw container without args is equivalent to Any.
                    violations += SchemaViolation(ownerType, path, cleaned)
                    return
                }
                typeArgs.forEachIndexed { idx, arg ->
                    checkType(ownerType, "$path[$idx]", arg, visitedTypes)
                }
                if (simpleHead in TYPE_ARG_CONTAINER_NAMES) {
                    return
                }
            }

            val decl = allTypes[head] ?: simpleToType[simpleHead]
            if (decl != null) {
                // Approved closed types: zero-cost @JvmInline value class wrappers
                // and finite enum classes (whose `code: String` values are compile-time bounded).
                if (decl.isValueClass || decl.isEnumClass) {
                    return
                }
                if (isThrowableSubtype(decl.fqName, emptySet())) {
                    violations += SchemaViolation(ownerType, path, decl.fqName)
                    return
                }
                if (decl.fqName !in visitedTypes) {
                    val nextVisited = visitedTypes + decl.fqName
                    decl.properties.forEach { nested ->
                        checkType(ownerType, "$path.${nested.name}", nested.typeText, nextVisited)
                    }
                }
            } else if (isThrowableSubtype(head, emptySet())) {
                violations += SchemaViolation(ownerType, path, head)
            }
        }

        rootSubtypes.forEach { subtype ->
            val visited = setOf(subtype.fqName)
            subtype.properties.forEach { prop ->
                checkType(subtype.fqName, prop.name, prop.typeText, visited)
            }
        }
        return violations
    }

    private fun stripNullabilityAndArgs(typeText: String): String =
        typeText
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

    private val ANDROID_LOG_REF_REGEX = Regex("""\bandroid\.util\.Log\b""")
    private val ANDROID_LOG_TYPEALIAS_REGEX = Regex("""\btypealias\s+[A-Za-z_][A-Za-z0-9_]*\s*=\s*android\.util\.Log\b""")
    private val CRASHLYTICS_REF_REGEX = Regex("""\bcom\.google\.firebase\.crashlytics\b""")
    private val OTEL_REF_REGEX = Regex("""\bio\.opentelemetry\b""")
    private val JUL_REF_REGEX = Regex("""\bjava\.util\.logging\b""")
    private val PRINT_STACK_TRACE_REGEX = Regex("""\.\s*printStackTrace\s*\(""")
    private val STANDALONE_PRINT_REGEX = Regex("""(?<![A-Za-z0-9_.])(println|print)\s*\(""")
    private val PACKAGE_ANDROID_PRINT_REGEX = Regex("""(?m)^\s*package\s+android\.print\b""")

    /**
     * Scans a single Kotlin file's raw source text for forbidden direct
     * logging/SDK imports, FQNs, aliases, standalone `print`/`println`, and
     * `.printStackTrace(`. Comments and string literals are stripped before
     * matching. Returns human-readable violation descriptions.
     */
    fun findDirectLoggingViolations(
        relativePath: String,
        rawSource: String,
    ): List<String> {
        val stripped = ArchitectureTestSupport.stripCommentsAndStrings(rawSource)
        val violations = mutableListOf<String>()

        if (!TelemetryPolicyAllowlists.isAndroidLogAllowed(relativePath)) {
            if (ANDROID_LOG_REF_REGEX.containsMatchIn(stripped)) {
                violations += "$relativePath: forbidden android.util.Log reference"
            }
            if (ANDROID_LOG_TYPEALIAS_REGEX.containsMatchIn(stripped)) {
                violations += "$relativePath: forbidden android.util.Log typealias"
            }
        }
        if (!TelemetryPolicyAllowlists.isCrashlyticsAllowed(relativePath) &&
            CRASHLYTICS_REF_REGEX.containsMatchIn(stripped)
        ) {
            violations += "$relativePath: forbidden com.google.firebase.crashlytics reference"
        }
        if (!TelemetryPolicyAllowlists.isOtelAllowed(relativePath) &&
            OTEL_REF_REGEX.containsMatchIn(stripped)
        ) {
            violations += "$relativePath: forbidden io.opentelemetry reference"
        }
        if (JUL_REF_REGEX.containsMatchIn(stripped)) {
            violations += "$relativePath: forbidden java.util.logging reference"
        }
        if (PRINT_STACK_TRACE_REGEX.containsMatchIn(stripped)) {
            violations += "$relativePath: forbidden .printStackTrace() call"
        }
        // Strip any `package android.print` line so package declarations never false-positive.
        val bodyWithoutPkg = PACKAGE_ANDROID_PRINT_REGEX.replace(stripped, "")
        STANDALONE_PRINT_REGEX.findAll(bodyWithoutPkg).forEach { match ->
            // Ignore function declarations (`fun print(...)`).
            val prefixStart = (match.range.first - 10).coerceAtLeast(0)
            val prefix = bodyWithoutPkg.substring(prefixStart, match.range.first)
            if (!Regex("""\bfun\s+$""").containsMatchIn(prefix)) {
                violations += "$relativePath: forbidden standalone ${match.groupValues[1]}() call"
            }
        }
        return violations
    }

    private val CRASH_BOUNDARY_REF_REGEX =
        Regex("""\bcom\.browntowndev\.enclave\.core\.crashboundary\b|\bCrashBoundary\b""")

    /** Scans a domain or data source file for forbidden [CrashBoundary] references. */
    fun findCrashBoundaryViolations(
        relativePath: String,
        rawSource: String,
    ): List<String> {
        val stripped = ArchitectureTestSupport.stripCommentsAndStrings(rawSource)
        return if (CRASH_BOUNDARY_REF_REGEX.containsMatchIn(stripped)) {
            listOf("$relativePath: forbidden CrashBoundary reference")
        } else {
            emptyList()
        }
    }
}
