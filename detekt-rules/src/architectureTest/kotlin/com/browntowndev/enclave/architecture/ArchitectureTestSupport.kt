package com.browntowndev.enclave.architecture

import com.browntowndev.enclave.detekt.EnclavePathFilters
import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoInterfaceDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceDeclaration
import java.io.File

/**
 * Shared Konsist-test scaffolding for the architecture gates
 * (`CoreArchitectureKonsistTest`, `PresentationArchitectureKonsistTest`):
 * repo-root/scope loading, repo-relative paths, import parsing, and
 * comment/string stripping. Absolute paths go through the
 * external-directory entry point: plain `scopeFromDirectory` prepends
 * Konsist's own cwd-derived project path (doubling absolute paths and
 * making loading depend on the test JVM working directory).
 */
internal object ArchitectureTestSupport {

    internal data class FileImports(
        val localNameToFqName: Map<String, String>,
        val wildcardPackages: Set<String>,
    )

    /**
     * Application-class module directories (ENC-1173):
     * `:core:application` plus `:core:telemetry-gate`, which holds
     * application-class code (packages unchanged). Points at the
     * single-source list in `EnclavePathFilters.APPLICATION_CLASS_MODULE_DIRS`;
     * gates that scope to application-class sources load it through
     * [loadModuleScopes].
     */
    val APPLICATION_CLASS_MODULES: List<String> = EnclavePathFilters.APPLICATION_CLASS_MODULE_DIRS

    /**
     * Gradle-style label for [APPLICATION_CLASS_MODULES], derived from
     * that list so assertion messages name the modules from the single
     * source: `:core:application plus :core:telemetry-gate` today.
     */
    val APPLICATION_CLASS_MODULE_LABEL: String =
        APPLICATION_CLASS_MODULES.joinToString(separator = " plus ") { moduleDir ->
            ":${moduleDir.replace('/', ':')}"
        }

    /**
     * The union of the scopes of [modules], built on
     * [moduleSourceDirs] plus [loadScopes]; [loadModuleScope] delegates
     * here with a singleton list. An empty module list fails a
     * [require], and each module must contribute at least one source
     * directory: a missing or renamed module directory fails loudly
     * per module.
     */
    fun loadModuleScopes(
        modules: List<String>,
        includeTestSources: Boolean,
    ): KoScope {
        require(modules.isNotEmpty()) { "No modules given for module scopes" }
        val root = repoRoot()
        val dirs =
            modules.flatMap { moduleDir ->
                val moduleDirs = moduleSourceDirs(root, moduleDir, includeTestSources)
                require(moduleDirs.isNotEmpty()) {
                    "No source directories found for module $moduleDir under ${root.absolutePath}"
                }
                moduleDirs
            }
        return loadScopes(dirs)
    }

    fun repoRoot(): File = File(System.getProperty("enclave.repoRoot") ?: ".").absoluteFile

    fun loadScope(relativeDir: String): KoScope {
        val dir = File(repoRoot(), relativeDir)
        require(dir.isDirectory) { "No source directory found at ${dir.absolutePath}" }
        return Konsist.scopeFromExternalDirectory(dir.absolutePath)
    }

    fun loadScopes(directories: List<File>): KoScope =
        directories
            .map { dir -> Konsist.scopeFromExternalDirectory(dir.absolutePath) }
            .reduce { acc, scope -> acc + scope }

    fun normalizedPath(path: String): String = path.replace('\\', '/')

    fun relativePath(file: KoFileDeclaration): String {
        val filePath = normalizedPath(file.path)
        val rootPath = normalizedPath(repoRoot().absolutePath)
        return if (filePath.startsWith("$rootPath/")) {
            filePath.removePrefix("$rootPath/")
        } else {
            filePath
        }
    }

    fun importFqNames(file: KoFileDeclaration): List<String> =
        file.imports.map { imp ->
            imp.text.trim().removePrefix("import ").trim().substringBefore(" as ").trim()
        }

    private val fileImportsByPath = mutableMapOf<String, FileImports>()

    /**
     * [collectFileImports] cached by file path: annotation and type
     * resolution query a file's imports once per declaration, so the
     * parse is shared across every gate instead of repeated (or copied
     * into each test class).
     */
    fun cachedFileImports(file: KoFileDeclaration): FileImports =
        fileImportsByPath.getOrPut(file.path) { collectFileImports(file) }

    fun collectFileImports(file: KoFileDeclaration): FileImports {
        val localNameToFqName = mutableMapOf<String, String>()
        val wildcardPackages = mutableSetOf<String>()
        file.imports.forEach { imp ->
            val directiveText = imp.text.trim().removePrefix("import ").trim()
            val fqName = directiveText.substringBefore(" as ").trim()
            if (fqName.endsWith(".*")) {
                wildcardPackages += fqName.removeSuffix(".*")
                return@forEach
            }
            val alias = directiveText.substringAfter(" as ", "").trim().takeIf { it.isNotEmpty() }
            val localName = alias ?: fqName.substringAfterLast('.')
            localNameToFqName[localName] = fqName
        }
        return FileImports(localNameToFqName, wildcardPackages)
    }

    /**
     * The single classes-plus-interfaces declaration query shared by the
     * architecture gates: every class and interface declaration in the
     * scope, as the common [KoClassAndInterfaceDeclaration] type (which
     * carries annotations, functions, parents, and type parameters).
     * Callers derive fully-qualified names and repo-relative paths from
     * the declarations themselves instead of re-querying per check.
     */
    fun allDeclarations(scope: KoScope): List<KoClassAndInterfaceDeclaration> =
        buildList {
            addAll(scope.classes())
            addAll(scope.interfaces())
        }

    private enum class ModuleRoot { APP, CORE, FEATURE }

    /**
     * Production source directories for the full walk: the `app` shell,
     * every `core` child and grandchild module, and every `feature`
     * module, each under both `src/main/kotlin` and `src/main/java`
     * layouts (Kotlin sources may legally live in either; a `java` tree
     * holding no `.kt` files contributes nothing and is skipped).
     * This is the single definition of the production scope; the
     * `architectureTest` Gradle inputs mirror these patterns.
     */
    fun productionSourceDirs(root: File): List<File> =
        sourceDirs(root, setOf(ModuleRoot.APP, ModuleRoot.CORE, ModuleRoot.FEATURE), listOf("kotlin", "java"))

    /**
     * Presentation source directories: exactly the `app` shell and the
     * `feature` modules under `src/main/kotlin` only — the set
     * `PresentationArchitectureKonsistTest` has always loaded. The
     * shared walk is parameterized so this scope is unchanged.
     */
    fun presentationSourceDirs(root: File): List<File> =
        sourceDirs(root, setOf(ModuleRoot.APP, ModuleRoot.FEATURE), listOf("kotlin"))

    fun loadProductionScope(): KoScope {
        val root = repoRoot()
        val dirs = productionSourceDirs(root)
        require(dirs.isNotEmpty()) { "No production source directories found under ${root.absolutePath}" }
        return loadScopes(dirs)
    }

    fun loadPresentationScope(): KoScope {
        val root = repoRoot()
        val dirs = presentationSourceDirs(root)
        require(dirs.isNotEmpty()) { "No presentation source directories found under ${root.absolutePath}" }
        return loadScopes(dirs)
    }

    /**
     * Source directories of one module: `src/main` plus, when
     * [includeTestSources] is set, `src/test`, each under both the
     * `kotlin` and `java` layouts (same layout rule as [sourceDirs]).
     * This is the single definition of a module scope; the
     * `architectureTest` Gradle inputs mirror these patterns.
     */
    fun moduleSourceDirs(
        root: File,
        moduleDir: String,
        includeTestSources: Boolean,
    ): List<File> {
        val module = File(root, moduleDir)
        val sourceSets = if (includeTestSources) listOf("main", "test") else listOf("main")
        return sourceSets.flatMap { sourceSet ->
            listOf("kotlin", "java").mapNotNull { layout ->
                val dir = File(module, "src/$sourceSet/$layout")
                if (dir.isDirectory && (layout == "kotlin" || dir.walkTopDown().any { it.extension == "kt" })) {
                    dir
                } else {
                    null
                }
            }
        }
    }

    fun loadModuleScope(
        moduleDir: String,
        includeTestSources: Boolean = true,
    ): KoScope = loadModuleScopes(listOf(moduleDir), includeTestSources)

    /** Text of a repo-relative file, with existence checked. */
    fun repoFileText(repoRelativePath: String): String {
        val file = File(repoRoot(), repoRelativePath)
        require(file.isFile) { "Expected file at $repoRelativePath" }
        return file.readText()
    }

    private fun sourceDirs(
        root: File,
        roots: Set<ModuleRoot>,
        layouts: List<String>,
    ): List<File> {
        val dirs = mutableListOf<File>()
        fun addModule(moduleDir: File) {
            layouts.forEach { layout ->
                val dir = File(moduleDir, "src/main/$layout")
                if (dir.isDirectory && (layout == "kotlin" || dir.walkTopDown().any { it.extension == "kt" })) {
                    dirs += dir
                }
            }
        }
        if (ModuleRoot.APP in roots) addModule(File(root, "app"))
        if (ModuleRoot.CORE in roots) {
            File(root, "core")
                .listFiles { file -> file.isDirectory }
                ?.sortedBy { it.name }
                ?.forEach { child ->
                    addModule(child)
                    child
                        .listFiles { file -> file.isDirectory }
                        ?.sortedBy { it.name }
                        ?.forEach { grandChild -> addModule(grandChild) }
                }
        }
        if (ModuleRoot.FEATURE in roots) {
            File(root, "feature")
                .listFiles { file -> file.isDirectory }
                ?.sortedBy { it.name }
                ?.forEach { moduleDir -> addModule(moduleDir) }
        }
        return dirs
    }

    private val TYPE_TOKEN_REGEX = Regex("""[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*""")

    /** Every identifier (dotted paths kept whole) appearing in [text]. */
    fun typeTokens(text: String): List<String> = TYPE_TOKEN_REGEX.findAll(text).map { it.value }.toList()

    /**
     * Resolves one type token to its single winning fully-qualified name
     * using Kotlin shadowing precedence: an explicit import (or import
     * alias) wins first, then a same-package declaration, then wildcard
     * imports (the first wildcard candidate declared in
     * [declaredFqNames] wins). The first candidate that resolves to any
     * declared type decides — callers test only the winner, never
     * "any candidate". Dotted tokens expand an imported first segment
     * (package or type alias) and are otherwise taken as written
     * (fully-qualified). Returns `null` only for an empty token with
     * nothing to fall back on.
     */
    fun resolveTypeToken(
        token: String,
        packageName: String,
        imports: FileImports,
        declaredFqNames: Set<String>,
    ): String? {
        if ('.' in token) {
            val firstSegment = token.substringBefore('.')
            val importedPrefix = imports.localNameToFqName[firstSegment]
            return if (importedPrefix != null) {
                importedPrefix + token.substring(firstSegment.length)
            } else {
                token
            }
        }
        imports.localNameToFqName[token]?.let { return it }
        val samePackage = if (packageName.isNotEmpty()) "$packageName.$token" else null
        if (samePackage != null && samePackage in declaredFqNames) return samePackage
        var firstWildcard: String? = null
        imports.wildcardPackages.forEach { pkg ->
            val candidate = "$pkg.$token"
            if (firstWildcard == null) firstWildcard = candidate
            if (candidate in declaredFqNames) return candidate
        }
        // Nothing declared matches. An undeclared same-package candidate
        // must not shadow a wildcard candidate: library types reached
        // only through a wildcard import (e.g. `@Dao` via
        // `import androidx.room.*`) are never in [declaredFqNames],
        // which is built from in-scope declarations only, so the
        // wildcard spelling is the intended referent there. Prefer it
        // whenever one exists; fall back to the same-package spelling
        // only when no wildcard import could have supplied the token.
        return firstWildcard ?: samePackage
    }

    /**
     * Resolves an annotation's written name (its source text, e.g.
     * `@RoomEntity`, `@Entity(...)`, `@androidx.room.Entity`) to a
     * fully-qualified name with the same precedence as
     * [resolveTypeToken]: explicit import (aliases included) first,
     * then a declared same-package type, then wildcard imports.
     * Callers compare the result against the target FQ name (e.g.
     * `androidx.room.Entity`), so aliased Room annotations match and
     * unrelated same-named annotations do not.
     */
    fun resolveAnnotationFqName(
        annotationText: String,
        packageName: String,
        imports: FileImports,
        declaredFqNames: Set<String>,
    ): String? {
        val raw =
            annotationText
                .trim()
                .removePrefix("@")
                .substringBefore('(')
                .trim()
                .split(Regex("\\s+"))
                .firstOrNull()
                ?.trimEnd(',')
                ?: return null
        if (raw.isEmpty()) return null
        return resolveTypeToken(raw, packageName, imports, declaredFqNames)
    }

    private val WHITESPACE_REGEX = Regex("""\s+""")

    /**
     * Type text with annotations removed and whitespace squashed away:
     * the canonical normalization shared by the architecture gates that
     * key signatures on type text (Modifier-last, DAO dispatch).
     */
    fun normalizeTypeText(text: String): String = stripAnnotations(text).replace(WHITESPACE_REGEX, "")

    /**
     * [text] with every annotation removed. An annotation's argument
     * list is skipped with balanced parentheses, honouring string,
     * raw-string, and char literals inside it, so nested calls or a
     * paren inside a string argument cannot leave residue behind.
     * Only a `(` immediately after the annotation name opens an
     * argument list: `@Composable () -> Unit` keeps its function type.
     */
    fun stripAnnotations(text: String): String {
        val out = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            when (val char = text[index]) {
                '"' -> {
                    val end =
                        if (text.startsWith("\"\"\"", index)) {
                            rawStringEnd(text, index)
                        } else {
                            quotedEnd(text, index, '"')
                        }
                    out.append(text, index, end)
                    index = end
                }
                '@' -> {
                    var end = index + 1
                    end = annotationNameEnd(text, end)
                    if (end == index + 1) {
                        out.append(char)
                        index++
                    } else {
                        // Use-site target (`@get:Name`): the annotation
                        // name continues after the colon.
                        if (end < text.length && text[end] == ':') {
                            end = annotationNameEnd(text, end + 1)
                        }
                        if (end < text.length && text[end] == '(') {
                            end = balancedParenEnd(text, end)
                        }
                        index = end
                    }
                }
                else -> {
                    out.append(char)
                    index++
                }
            }
        }
        return out.toString()
    }

    private fun annotationNameEnd(text: String, start: Int): Int {
        var end = start
        while (end < text.length && (text[end].isLetterOrDigit() || text[end] == '_' || text[end] == '.')) {
            end++
        }
        return end
    }

    private fun rawStringEnd(text: String, start: Int): Int {
        val close = text.indexOf("\"\"\"", start + 3)
        return if (close < 0) text.length else close + 3
    }

    /** Index just past the closing quote of the literal at [start]; escapes honoured. */
    private fun quotedEnd(text: String, start: Int, quote: Char): Int {
        var index = start + 1
        while (index < text.length) {
            when (text[index]) {
                '\\' -> index++
                quote -> return index + 1
            }
            index++
        }
        return text.length
    }

    /** Index just past the `)` matching the `(` at [start]; nesting and literals honoured. */
    private fun balancedParenEnd(text: String, start: Int): Int {
        var depth = 0
        var index = start
        while (index < text.length) {
            when (text[index]) {
                '"' -> {
                    index =
                        if (text.startsWith("\"\"\"", index)) {
                            rawStringEnd(text, index)
                        } else {
                            quotedEnd(text, index, '"')
                        }
                        continue
                }
                '\'' -> {
                    index = quotedEnd(text, index, '\'')
                    continue
                }
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return index + 1
                }
            }
            index++
        }
        return text.length
    }

    /** Resolution inputs of one in-scope type alias, for alias expansion. */
    internal data class TypeAliasTarget(
        val targetText: String,
        val packageName: String,
        val imports: FileImports,
    )

    /**
     * Every type alias declared in [scope], by fully-qualified name,
     * with its target type text (the text after the first `=`) and the
     * package/imports of the file declaring it, so a caller can resolve
     * the target in its own context and expand alias chains such as
     * `typealias MyModifier = Modifier`.
     */
    fun typeAliasTargets(scope: KoScope): Map<String, TypeAliasTarget> =
        scope.typeAliases.associate { alias ->
            val pkg = alias.containingFile.packagee?.name.orEmpty()
            val fqName = alias.fullyQualifiedName ?: if (pkg.isEmpty()) alias.name else "$pkg.${alias.name}"
            val targetText = extractTypeAliasTargetText(alias.text).orEmpty()
            fqName to TypeAliasTarget(targetText, pkg, cachedFileImports(alias.containingFile))
        }

    /** Fully-qualified name of a declaration, falling back to its simple name. */
    fun fqNameOf(decl: KoClassAndInterfaceDeclaration): String = decl.fullyQualifiedName ?: decl.name

    /**
     * Declarations in [allDecls] carrying an annotation that resolves to
     * [annotationFqName] (aliases included, via [resolveAnnotationFqName]).
     * File imports come from [cachedFileImports], so the per-declaration
     * query does not re-parse a file's imports for every declaration.
     * This is the single annotation-resolution query shared by every
     * architecture gate.
     */
    fun declarationsWithAnnotation(
        allDecls: List<KoClassAndInterfaceDeclaration>,
        annotationFqName: String,
        declaredFqNames: Set<String>,
    ): List<KoClassAndInterfaceDeclaration> =
        allDecls.filter { decl ->
            val packageName = decl.containingFile.packagee?.name.orEmpty()
            val imports = cachedFileImports(decl.containingFile)
            decl.annotations.any { annotation ->
                resolveAnnotationFqName(annotation.text, packageName, imports, declaredFqNames) == annotationFqName
            }
        }

    /** Fully-qualified names of every type alias declared in [scope]. */
    fun typeAliasFqNames(scope: KoScope): Set<String> =
        scope.typeAliases.mapNotNull { alias ->
            alias.fullyQualifiedName
                ?: alias.containingFile.packagee?.name?.let { pkg -> "$pkg.${alias.name}" }
        }.toSet()

    /**
     * Every declared type name in [scope]: the fully-qualified names of
     * [allDecls] plus the scope's type aliases — the set type-token
     * resolution checks same-package and wildcard candidates against.
     */
    fun declaredFqNames(
        scope: KoScope,
        allDecls: List<KoClassAndInterfaceDeclaration>,
    ): Set<String> =
        allDecls.mapNotNull { it.fullyQualifiedName }.toSet() + typeAliasFqNames(scope)

    fun bodyTextWithoutImports(file: KoFileDeclaration): String =
        stripCommentsAndStrings(file.text)
            .lineSequence()
            .map { line -> if (line.trimStart().startsWith("import ")) "" else line }
            .joinToString("\n")

    private sealed interface Frame {
        class Code(
            var braceDepth: Int = 0,
            val interpolation: Boolean = false,
        ) : Frame

        data object LineComment : Frame

        class BlockComment(
            var depth: Int = 1,
        ) : Frame

        data object StringLiteral : Frame

        data object RawStringLiteral : Frame

        data object CharLiteral : Frame
    }

    /**
     * Blanks out comments and string/char literal contents (preserving
     * newlines and offsets) so textual scanning cannot be fooled by
     * mentions inside comments or plain string text. Code inside
     * `${...}` template interpolations is preserved — including nested
     * strings, chars, comments, and braces — so fully-qualified
     * references there still match, while a nested literal inside an
     * interpolation stays blanked. Simple `$name` templates stay
     * blanked with the surrounding literal text.
     */
    fun stripCommentsAndStrings(code: String): String {
        val out = StringBuilder(code.length)
        val stack = ArrayDeque<Frame>()
        stack.addLast(Frame.Code())
        var index = 0

        fun blank(char: Char) {
            out.append(if (char == '\n') '\n' else ' ')
        }

        while (index < code.length) {
            val char = code[index]
            val next = code.getOrNull(index + 1)
            when (val frame = stack.last()) {
                is Frame.Code ->
                    when {
                        char == '/' && next == '/' -> {
                            out.append("  ")
                            index += 2
                            stack.addLast(Frame.LineComment)
                        }
                        char == '/' && next == '*' -> {
                            out.append("  ")
                            index += 2
                            stack.addLast(Frame.BlockComment())
                        }
                        char == '"' && next == '"' && code.getOrNull(index + 2) == '"' -> {
                            out.append("   ")
                            index += 3
                            stack.addLast(Frame.RawStringLiteral)
                        }
                        char == '"' -> {
                            out.append(' ')
                            index++
                            stack.addLast(Frame.StringLiteral)
                        }
                        char == '\'' -> {
                            out.append(' ')
                            index++
                            stack.addLast(Frame.CharLiteral)
                        }
                        char == '{' -> {
                            if (frame.interpolation) frame.braceDepth++
                            out.append(char)
                            index++
                        }
                        char == '}' && frame.interpolation -> {
                            frame.braceDepth--
                            if (frame.braceDepth == 0) {
                                out.append(' ')
                                stack.removeLast()
                            } else {
                                out.append(char)
                            }
                            index++
                        }
                        else -> {
                            out.append(char)
                            index++
                        }
                    }
                Frame.LineComment -> {
                    if (char == '\n') {
                        stack.removeLast()
                        out.append('\n')
                    } else {
                        out.append(' ')
                    }
                    index++
                }
                is Frame.BlockComment ->
                    when {
                        char == '/' && next == '*' -> {
                            frame.depth++
                            out.append("  ")
                            index += 2
                        }
                        char == '*' && next == '/' -> {
                            frame.depth--
                            out.append("  ")
                            index += 2
                            if (frame.depth == 0) stack.removeLast()
                        }
                        else -> {
                            blank(char)
                            index++
                        }
                    }
                Frame.StringLiteral ->
                    when {
                        char == '\\' -> {
                            out.append("  ")
                            index += 2
                        }
                        char == '$' && next == '{' -> {
                            out.append("  ")
                            index += 2
                            stack.addLast(Frame.Code(braceDepth = 1, interpolation = true))
                        }
                        char == '"' -> {
                            out.append(' ')
                            index++
                            stack.removeLast()
                        }
                        else -> {
                            blank(char)
                            index++
                        }
                    }
                Frame.RawStringLiteral ->
                    when {
                        char == '$' && next == '{' -> {
                            out.append("  ")
                            index += 2
                            stack.addLast(Frame.Code(braceDepth = 1, interpolation = true))
                        }
                        char == '"' && next == '"' && code.getOrNull(index + 2) == '"' -> {
                            out.append("   ")
                            index += 3
                            stack.removeLast()
                        }
                        else -> {
                            blank(char)
                            index++
                        }
                    }
                Frame.CharLiteral ->
                    when {
                        char == '\\' -> {
                            out.append("  ")
                            index += 2
                        }
                        char == '\'' -> {
                            out.append(' ')
                            index++
                            stack.removeLast()
                        }
                        else -> {
                            blank(char)
                            index++
                        }
                    }
            }
        }
        return out.toString()
    }

    /**
     * The shared top-level/non-sealed interface predicate: sealed
     * interfaces are event/state payload hierarchies, never outbound
     * service contracts, and nested types (callbacks) stay out of scope.
     * Single owner for every architecture gate that slices interfaces.
     */
    fun isTopLevelNonSealedInterface(iface: KoInterfaceDeclaration): Boolean =
        iface.isTopLevel && !iface.hasSealedModifier

    /**
     * Pure core of [isTopLevelNonSealedInterface] plus the `*Port`
     * suffix rule, over plain values so gates can pin the definition
     * with synthetic tests.
     */
    fun isOutboundPortName(
        simpleName: String,
        isTopLevel: Boolean,
        hasSealedModifier: Boolean,
    ): Boolean = isTopLevel && !hasSealedModifier && simpleName.endsWith("Port")

    /** An outbound port: top-level, non-sealed, name ending in `Port`. */
    fun isOutboundPort(iface: KoInterfaceDeclaration): Boolean =
        isOutboundPortName(iface.name, iface.isTopLevel, iface.hasSealedModifier)

    /**
     * The written supertype token of a parent declaration text: the
     * head before any constructor-call `(` or type-argument `<`,
     * squashed to its first whitespace-delimited word. Pure so the
     * extraction every gate shares can be pinned synthetically.
     */
    fun parentTypeToken(parentText: String): String =
        parentText
            .substringBefore('(')
            .substringBefore('<')
            .trim()
            .split(Regex("\\s+"))
            .firstOrNull()
            .orEmpty()

    /**
     * Whether [parentText] delegates (`FooPort by delegate`,
     * `FooPort<T> by delegate`) rather than directly implementing the
     * supertype. Only a whitespace-bounded `by` at nesting depth zero
     * counts, so a constructor-call supertype such as
     * `Foo("a by b")` or a generic argument mentioning `by` never
     * reads as delegation. Pure for synthetic tests.
     */
    fun isDelegatedParentText(parentText: String): Boolean {
        var parenDepth = 0
        var angleDepth = 0
        var index = 0
        while (index < parentText.length) {
            when (parentText[index]) {
                '(' -> parenDepth++
                ')' -> parenDepth = (parenDepth - 1).coerceAtLeast(0)
                '<' -> angleDepth++
                '>' -> angleDepth = (angleDepth - 1).coerceAtLeast(0)
            }
            if (parenDepth == 0 && angleDepth == 0 && parentText[index].isWhitespace()) {
                var wordStart = index + 1
                while (wordStart < parentText.length && parentText[wordStart].isWhitespace()) wordStart++
                if (
                    parentText.startsWith("by", wordStart) &&
                    (wordStart + 2 == parentText.length || parentText[wordStart + 2].isWhitespace())
                ) {
                    return true
                }
            }
            index++
        }
        return false
    }

    /**
     * Target type text of a `typealias Name = Target` declaration:
     * everything after the first `=`, trimmed. Pure for synthetic tests.
     */
    fun extractTypeAliasTargetText(declarationText: String): String? =
        Regex("""=\s*(.+)$""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(declarationText)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.trimEnd(';')

    /**
     * Expands a resolved typealias fully-qualified name transitively
     * to its ultimate target (e.g. a port behind
     * `typealias MyPort = RealPort`), resolving each target head in
     * its alias file's own package/import context. Bounded and
     * cycle-guarded: a cycle stops at the last name before the repeat.
     * Non-alias names pass through unchanged. Pure for synthetic tests.
     */
    fun expandParentTypeAlias(
        resolvedFqName: String?,
        aliasTargets: Map<String, TypeAliasTarget>,
        declaredFqNames: Set<String>,
    ): String? {
        var resolved = resolvedFqName ?: return null
        val seen = mutableSetOf<String>()
        var hops = 0
        while (resolved in aliasTargets && seen.add(resolved) && hops < MAX_PARENT_ALIAS_HOPS) {
            hops++
            val target = aliasTargets.getValue(resolved)
            val head = parentTypeToken(target.targetText)
            if (head.isEmpty()) break
            resolved = resolveTypeToken(head, target.packageName, target.imports, declaredFqNames) ?: break
        }
        return resolved
    }

    private const val MAX_PARENT_ALIAS_HOPS = 16

    /**
     * True when [token] resolves to any fully-qualified name in
     * [targetFqNames], expanding a typealias by token-inspecting its
     * whole target text (generic arguments included, nullability
     * stripped by the token regex) in the alias file's own
     * package/import context, transitively. The cycle guard lives in
     * the private helper and never appears on this public signature.
     * This is the shared any-token alias expansion every architecture
     * gate keys on ("does this token resolve, through aliases, to a
     * target?"); the head-only [expandParentTypeAlias] chain above
     * stays the parent-resolution owner. Pure for synthetic tests
     * (plain values only).
     */
    fun tokenResolvesToAnyTarget(
        token: String,
        packageName: String,
        imports: FileImports,
        declaredFqNames: Set<String>,
        aliasTargets: Map<String, TypeAliasTarget>,
        targetFqNames: Set<String>,
    ): Boolean =
        tokenResolvesToAnyTargetInternal(
            token,
            packageName,
            imports,
            declaredFqNames,
            aliasTargets,
            targetFqNames,
            visited = emptySet(),
        )

    /** [visited] guards alias cycles: a name already on the expansion path never resolves through the repeat. */
    private fun tokenResolvesToAnyTargetInternal(
        token: String,
        packageName: String,
        imports: FileImports,
        declaredFqNames: Set<String>,
        aliasTargets: Map<String, TypeAliasTarget>,
        targetFqNames: Set<String>,
        visited: Set<String>,
    ): Boolean {
        val resolved = resolveTypeToken(token, packageName, imports, declaredFqNames) ?: return false
        if (resolved in targetFqNames) return true
        if (resolved in visited) return false
        val target = aliasTargets[resolved] ?: return false
        val nextVisited = visited + resolved
        val normalizedTarget = normalizeTypeText(stripCommentsAndStrings(target.targetText))
        return typeTokens(normalizedTarget).any { targetToken ->
            tokenResolvesToAnyTargetInternal(
                targetToken,
                target.packageName,
                target.imports,
                declaredFqNames,
                aliasTargets,
                targetFqNames,
                nextVisited,
            )
        }
    }

    /**
     * True when any token of [typeText] (comments/strings stripped,
     * annotations removed, whitespace squashed) resolves to a target
     * in [targetFqNames] via [tokenResolvesToAnyTarget]. Pure for
     * synthetic tests (plain values only).
     */
    fun typeTextResolvesToAnyTarget(
        typeText: String,
        packageName: String,
        imports: FileImports,
        declaredFqNames: Set<String>,
        aliasTargets: Map<String, TypeAliasTarget>,
        targetFqNames: Set<String>,
    ): Boolean {
        val normalized = normalizeTypeText(stripCommentsAndStrings(typeText))
        return typeTokens(normalized).any { token ->
            tokenResolvesToAnyTarget(token, packageName, imports, declaredFqNames, aliasTargets, targetFqNames)
        }
    }

    /**
     * Fully-qualified names of [decl]'s direct supertypes, resolved
     * through its file's imports (see [resolveTypeToken]) and expanded
     * through [aliasTargets]. This is the single parent-resolution
     * owner for every architecture gate. Pass
     * `includeDelegatedParents = false` to drop delegated supertypes
     * (`FooPort by delegate`): a delegating wrapper forwards to
     * another implementation instead of providing one, so gates that
     * pin a real implementation (port-to-fake) must exclude them,
     * while traversal gates that only need the inherited contract
     * keep the default.
     */
    fun parentFqNamesOf(
        decl: KoClassAndInterfaceAndObjectDeclaration,
        declaredFqNames: Set<String>,
        aliasTargets: Map<String, TypeAliasTarget> = emptyMap(),
        includeDelegatedParents: Boolean = true,
    ): List<String> {
        val packageName = decl.containingFile.packagee?.name.orEmpty()
        val imports = cachedFileImports(decl.containingFile)
        return decl.parents().mapNotNull { parent ->
            if (!includeDelegatedParents && isDelegatedParentText(parent.text)) {
                null
            } else {
                val raw = parentTypeToken(parent.text)
                if (raw.isEmpty()) {
                    null
                } else {
                    val resolved = resolveTypeToken(raw, packageName, imports, declaredFqNames)
                    expandParentTypeAlias(resolved, aliasTargets, declaredFqNames)
                }
            }
        }
    }
}
