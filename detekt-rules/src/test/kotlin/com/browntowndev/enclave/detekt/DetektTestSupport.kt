package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Rule
import io.github.detekt.parser.KtCompiler
import org.jetbrains.kotlin.psi.KtFile
import java.nio.file.Files

/**
 * Shared test support for the per-rule test files (ENC-779): compiles a
 * code snippet at [relativePath] (the same compileSnippet approach the
 * monolith test class uses) and counts a rule's findings on it, so every
 * per-rule file asserts through one generic helper.
 */
internal fun compileSnippet(
    relativePath: String,
    code: String,
): KtFile {
    val dir = Files.createTempDirectory("enclave-detekt")
    val file = dir.resolve(relativePath)
    Files.createDirectories(file.parent)
    Files.writeString(file, code)
    return KtCompiler().compile(file.parent, file)
}

internal fun countFindings(
    rule: Rule,
    relativePath: String,
    code: String,
): Int {
    val ktFile = compileSnippet(relativePath, code)
    rule.visitFile(ktFile)
    return rule.findings.size
}
