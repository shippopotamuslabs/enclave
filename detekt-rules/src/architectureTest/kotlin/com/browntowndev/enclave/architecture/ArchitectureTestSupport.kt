package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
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
}
