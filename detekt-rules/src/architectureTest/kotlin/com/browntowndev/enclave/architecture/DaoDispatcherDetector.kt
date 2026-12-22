package com.browntowndev.enclave.architecture

/**
 * Per-file resolution inputs for [DaoDispatcherDetector]: the file's
 * package and imports plus the scope-wide declared/@Dao/accessor sets.
 * Built once per file by the caller and threaded through every
 * detector call for that file.
 *
 * [daoAccessors] maps an accessor function name (e.g. `cleanupDao`)
 * to the fully-qualified names of the types declaring it with an
 * `@Dao` return type, so an accessor chain only counts when its
 * receiver actually resolves to one of those owner types.
 */
internal data class DaoResolutionContext(
    val packageName: String,
    val imports: ArchitectureTestSupport.FileImports,
    val declaredFqNames: Set<String>,
    val daoFqNames: Set<String>,
    val daoAccessors: Map<String, Set<String>>,
)

/** One DAO call found textually inside a `withContext(Dispatchers.IO)` block. */
internal data class IoBlockViolation(
    val daoMethod: String,
    val enclosingFunction: String,
    val enclosingClass: String = "",
)

/**
 * Structured identity of a violation site, used for census exemptions:
 * the repo-relative file path, the enclosing class and function
 * signatures, and the DAO method called. Formatting for messages is
 * [toString] only; identity never depends on it.
 */
internal data class ViolationIdentity(
    val relativePath: String,
    val enclosingClass: String,
    val enclosingFunction: String,
    val daoMethod: String,
) {
    override fun toString(): String =
        "$relativePath#$enclosingFunction:$daoMethod enclosingClass=$enclosingClass"
}

/**
 * Pure textual detector for ENC-785 slice 1: DAO calls wrapped in
 * `withContext(Dispatchers.IO)`. Kept separate from
 * `DaoDispatcherKonsistTest`, which owns Konsist scope loading, the
 * integration gate, and the exemption census; this object owns only
 * the scanning logic, so synthetic sources can exercise it directly.
 *
 * Receiver resolution scope: a typed declaration (property, parameter,
 * or local) only resolves calls inside the brace range that declares
 * it — its enclosing function for parameters and locals, its
 * enclosing class for members and constructor properties, the whole
 * file for top-level declarations. A same-named non-DAO declaration
 * in a sibling class therefore never resolves (or masks) a call in
 * another class. Enclosing functions are attributed by the innermost
 * named-function brace range containing the block, never by textual
 * proximity to a preceding `fun`.
 */
internal object DaoDispatcherDetector {

    /** [IoBlockViolation.enclosingFunction] when no named function contains the block. */
    internal const val NON_FUNCTION_MARKER = "<non-function>"

    private const val KOTLINX_DISPATCHERS_FQ = "kotlinx.coroutines.Dispatchers"

    private data class BraceRange(val start: Int, val end: Int) {
        fun contains(position: Int): Boolean = position in start..end
        val length: Int get() = end - start
    }

    private data class NamedFunction(val signature: String, val range: BraceRange)

    private data class EnclosingClass(val name: String, val range: BraceRange)

    /** A typed declaration; [range] is null for file-scope declarations. */
    private data class ScopedTypedVar(val name: String, val resolvedType: String, val range: BraceRange?)

    /** A DAO-typed local inferred from an accessor initializer. */
    private data class ScopedDaoVar(val name: String, val range: BraceRange?)

    private val CHAIN_CALL_REGEX =
        Regex("""[A-Za-z_]\w*(?:\s*\(\s*\))?(?:\s*(?:\?\.\s*|\.\s*)[A-Za-z_]\w*(?:\s*\(\s*\))?)+\s*\(""")
    private val IDENTIFIER_REGEX = Regex("""[A-Za-z_]\w*""")
    private val VAL_VAR_TYPE_REGEX = Regex("""(?:val|var)\s+(\w+)\s*:\s*([A-Za-z_][\w.]*)""")
    private val PARAM_TYPE_REGEX =
        Regex("""[(,]\s*(?:@[\w.]+(?:\([^()]*\))?\s*)*(?:val\s+|var\s+)?(\w+)\s*:\s*([A-Za-z_][\w.]*)""")
    private val ACCESSOR_INIT_REGEX =
        Regex(
            """(?:val|var)\s+(\w+)\s*=\s*""" +
                """(?:(this(?:@\w+)?|[A-Za-z_]\w*(?:\s*(?:\?\.\s*|\.\s*)[A-Za-z_]\w*)*)\s*(?:\?\.\s*|\.\s*)\s*)?""" +
                """(\w+)\s*\(\s*\)""",
        )
    private val FUN_REGEX = Regex("""fun\s+(?:<[^>]*>\s*)?([\w.]+)\s*\(([^()]*)\)""")
    private val CLASS_DECL_REGEX = Regex("""\b(?:class|interface)\s+(\w+)""")
    private val OBJECT_DECL_REGEX = Regex("""\bobject(?:\s+(\w+))?\s*(?::|\{)""")
    private val ANNOTATION_REGEX = Regex("""@[\w.]+(?:\([^()]*\))?\s*""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun countIoBlocks(sourceText: String, context: DaoResolutionContext): Int =
        ArchitectureTestSupport.stripCommentsAndStrings(sourceText).let { stripped ->
            ioBlockRegex(context).findAll(stripped).count()
        }

    /**
     * DAO calls textually inside `withContext(Dispatchers.IO) { ... }`
     * blocks in [sourceText] (safe-call segments included). Fully
     * qualified (`kotlinx.coroutines.Dispatchers.IO`) and
     * import-aliased dispatcher spellings count as IO blocks too.
     * Pure: receiver names resolve from explicit type annotations or a
     * DAO-accessor initializer in the same text, scoped to their
     * declaring class/function range; accessor owners come from
     * [context].
     */
    fun findDaoCallsInIoBlocks(
        sourceText: String,
        context: DaoResolutionContext,
    ): List<IoBlockViolation> {
        val stripped = ArchitectureTestSupport.stripCommentsAndStrings(sourceText)
        val classes = enclosingClasses(stripped)
        val functions = namedFunctions(stripped, classes)
        val typedVars = scopedTypedVars(stripped, context, classes, functions)
        val accessorVars = scopedAccessorDaoVars(stripped, context, classes, functions, typedVars)
        val violations = mutableListOf<IoBlockViolation>()
        ioBlockRegex(context).findAll(stripped).forEach { match ->
            val openBrace = match.value.lastIndexOf('{')
            val bodyStart = match.range.first + openBrace + 1
            val bodyEnd = matchingBraceEnd(stripped, bodyStart - 1) ?: return@forEach
            val body = stripped.substring(bodyStart, bodyEnd)
            val blockPosition = match.range.first
            val enclosingFunction =
                functions.filter { it.range.contains(blockPosition) }.minByOrNull { it.range.length }?.signature
                    ?: NON_FUNCTION_MARKER
            val enclosingClass =
                classes.filter { it.range.contains(blockPosition) }.minByOrNull { it.range.length }?.name.orEmpty()
            val applicableTypedVars = typedVars.filter { it.range == null || it.range.contains(blockPosition) }
            val applicableDaoNames =
                applicableTypedVars
                    .filter { it.resolvedType in context.daoFqNames }
                    .map { it.name }
                    .toSet() +
                    accessorVars
                        .filter { it.range == null || it.range.contains(blockPosition) }
                        .map { it.name }
                        .toSet()
            CHAIN_CALL_REGEX.findAll(body).forEach { call ->
                val segments = receiverSegments(call.value)
                if (segments.size < 2) return@forEach
                val receiverIsDaoVar = segments.first() in applicableDaoNames
                val receiverIsDaoAccessor =
                    isAccessorChain(segments, enclosingClass, applicableTypedVars, context)
                if (receiverIsDaoVar || receiverIsDaoAccessor) {
                    violations +=
                        IoBlockViolation(
                            daoMethod = segments.last(),
                            enclosingFunction = enclosingFunction,
                            enclosingClass = enclosingClass,
                        )
                }
            }
        }
        return violations
    }

    /**
     * Identifiers of a chain call with a leading `this.`/`this@Label.`
     * segment stripped (the property behind it is the real receiver).
     */
    private fun receiverSegments(chainText: String): List<String> {
        val identifiers = IDENTIFIER_REGEX.findAll(chainText).map { it.value }.toList()
        if (identifiers.firstOrNull() != "this") return identifiers
        val rest = identifiers.drop(1)
        return if (chainText.trimStart().startsWith("this@") && rest.isNotEmpty()) rest.drop(1) else rest
    }

    /**
     * True when a non-final chain segment is a DAO accessor whose
     * owner type matches the receiver: the root segment's declared
     * type must be an accessor owner, or — for a bare/`this.` accessor
     * call — the enclosing class must be one.
     */
    private fun isAccessorChain(
        segments: List<String>,
        enclosingClass: String,
        applicableTypedVars: List<ScopedTypedVar>,
        context: DaoResolutionContext,
    ): Boolean {
        val accessorIndex = segments.dropLast(1).indexOfFirst { it in context.daoAccessors }
        if (accessorIndex < 0) return false
        val owners = context.daoAccessors.getValue(segments[accessorIndex])
        if (accessorIndex == 0) {
            return owners.any { it.substringAfterLast('.') == enclosingClass }
        }
        val rootType = applicableTypedVars.firstOrNull { it.name == segments.first() }?.resolvedType
            ?: return false
        return owners.any { owner ->
            owner == rootType || owner.substringAfterLast('.') == rootType.substringAfterLast('.')
        }
    }

    private fun scopedTypedVars(
        stripped: String,
        context: DaoResolutionContext,
        classes: List<EnclosingClass>,
        functions: List<NamedFunction>,
    ): List<ScopedTypedVar> {
        fun consider(name: String, typeToken: String, position: Int): ScopedTypedVar =
            ScopedTypedVar(
                name = name,
                resolvedType =
                    ArchitectureTestSupport.resolveTypeToken(
                        typeToken,
                        context.packageName,
                        context.imports,
                        context.declaredFqNames,
                    ).orEmpty(),
                range = declarationScope(position, classes, functions),
            )
        return buildList {
            VAL_VAR_TYPE_REGEX.findAll(stripped).forEach { match ->
                add(consider(match.groupValues[1], match.groupValues[2], match.range.first))
            }
            PARAM_TYPE_REGEX.findAll(stripped).forEach { match ->
                add(consider(match.groupValues[1], match.groupValues[2], match.range.first))
            }
        }
    }

    private fun scopedAccessorDaoVars(
        stripped: String,
        context: DaoResolutionContext,
        classes: List<EnclosingClass>,
        functions: List<NamedFunction>,
        typedVars: List<ScopedTypedVar>,
    ): List<ScopedDaoVar> {
        fun rootTypeAt(rootText: String, position: Int): String? {
            val rootName =
                IDENTIFIER_REGEX.findAll(rootText).map { it.value }.toList().let { ids ->
                    when {
                        ids.firstOrNull() != "this" -> ids.firstOrNull()
                        rootText.trimStart().startsWith("this@") -> ids.drop(2).firstOrNull()
                        else -> ids.drop(1).firstOrNull()
                    }
                } ?: return null
            return typedVars
                .filter { it.name == rootName && (it.range == null || it.range.contains(position)) }
                .firstOrNull()
                ?.resolvedType
        }
        fun ownerMatches(owners: Set<String>, resolvedType: String?): Boolean =
            resolvedType != null &&
                owners.any { owner ->
                    owner == resolvedType || owner.substringAfterLast('.') == resolvedType.substringAfterLast('.')
                }
        val result = mutableListOf<ScopedDaoVar>()
        ACCESSOR_INIT_REGEX.findAll(stripped).forEach { match ->
            val accessor = match.groupValues[3]
            val owners = context.daoAccessors[accessor] ?: return@forEach
            val root = match.groupValues[2]
            val position = match.range.first
            val enclosingClass =
                classes.filter { it.range.contains(position) }.minByOrNull { it.range.length }?.name.orEmpty()
            val bareThis = root == "this" || Regex("""this@\w+""").matches(root)
            val qualifies =
                if (root.isEmpty() || bareThis) {
                    owners.any { it.substringAfterLast('.') == enclosingClass }
                } else {
                    ownerMatches(owners, rootTypeAt(root, position))
                }
            if (qualifies) {
                result += ScopedDaoVar(match.groupValues[1], declarationScope(position, classes, functions))
            }
        }
        return result
    }

    /** Innermost named-function range containing [position], else innermost class range, else null (file scope). */
    private fun declarationScope(
        position: Int,
        classes: List<EnclosingClass>,
        functions: List<NamedFunction>,
    ): BraceRange? =
        functions.filter { it.range.contains(position) }.minByOrNull { it.range.length }?.range
            ?: classes.filter { it.range.contains(position) }.minByOrNull { it.range.length }?.range

    private fun enclosingClasses(text: String): List<EnclosingClass> {
        fun rangeOf(matchStart: Int): BraceRange? {
            val openBrace = text.indexOf('{', matchStart)
            if (openBrace < 0) return null
            return BraceRange(matchStart, matchingBraceEnd(text, openBrace) ?: text.length)
        }
        val fromClasses =
            CLASS_DECL_REGEX.findAll(text).mapNotNull { match ->
                rangeOf(match.range.first)?.let { EnclosingClass(match.groupValues[1], it) }
            }
        val fromObjects =
            OBJECT_DECL_REGEX.findAll(text).mapNotNull { match ->
                rangeOf(match.range.first)?.let {
                    EnclosingClass(match.groupValues[1].ifEmpty { "object" }, it)
                }
            }
        return (fromClasses + fromObjects).toList()
    }

    private fun namedFunctions(text: String, classes: List<EnclosingClass>): List<NamedFunction> {
        val matches = FUN_REGEX.findAll(text).toList()
        return matches.mapIndexed { index, match ->
            val start = match.range.first
            val openBrace = text.indexOf('{', match.range.last + 1)
            val end =
                if (openBrace >= 0) {
                    matchingBraceEnd(text, openBrace) ?: text.length
                } else {
                    val nextFunStart = matches.getOrNull(index + 1)?.range?.first
                    val classEnd =
                        classes.filter { it.range.contains(start) }.minByOrNull { it.range.length }?.range?.end
                    listOfNotNull(nextFunStart?.minus(1), classEnd, text.length).min().coerceAtLeast(start)
                }
            NamedFunction(signatureOf(match), BraceRange(start, end))
        }
    }

    private fun signatureOf(match: MatchResult): String {
        val name = match.groupValues[1].substringAfterLast('.')
        val params =
            match.groupValues[2]
                .split(',')
                .map { raw ->
                    raw
                        .substringBefore('=')
                        .substringAfter(':', "")
                        .replace(ANNOTATION_REGEX, "")
                        .trim()
                        .replace(WHITESPACE_REGEX, "")
                }.filter { it.isNotEmpty() }
                .joinToString(",")
        return "$name($params)"
    }

    internal fun matchingBraceEnd(text: String, openBraceIndex: Int): Int? {
        var depth = 0
        for (index in openBraceIndex until text.length) {
            when (text[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return index
                }
            }
        }
        return null
    }

    /**
     * `withContext(<dispatcher>.IO) {` for the plain `Dispatchers`
     * spelling, any dotted prefix (fully qualified
     * `kotlinx.coroutines.Dispatchers.IO`), and any import alias of
     * `kotlinx.coroutines.Dispatchers` declared in [context].
     */
    private fun ioBlockRegex(context: DaoResolutionContext): Regex {
        val names =
            buildSet {
                add("Dispatchers")
                context.imports.localNameToFqName
                    .filterValues { it == KOTLINX_DISPATCHERS_FQ }
                    .keys
                    .forEach { add(it) }
            }.sortedByDescending { it.length }
                .joinToString("|") { Regex.escape(it) }
        return Regex(
            """\bwithContext\s*\(\s*(?:[A-Za-z_]\w*(?:\s*\.\s*[A-Za-z_]\w*)*\s*\.\s*)?""" +
                """(?:$names)\s*\.\s*IO\s*\)\s*\{""",
        )
    }
}
