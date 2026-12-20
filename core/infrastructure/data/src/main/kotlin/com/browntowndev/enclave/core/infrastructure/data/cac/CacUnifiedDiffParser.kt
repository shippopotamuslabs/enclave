package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.GitHubDiffHunk
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLine
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLineKind

private val HUNK_HEADER = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@""")

/** Parses a unified diff into hunks for the Slice 2 diff viewer (ENC-1070). */
internal fun parseUnifiedDiff(diff: String): List<GitHubDiffHunk> {
    if (diff.isBlank()) return emptyList()
    val hunks = mutableListOf<GitHubDiffHunk>()
    var header: String? = null
    var lines = mutableListOf<GitHubDiffLine>()
    var oldLine = 0
    var newLine = 0

    fun flush() {
        val current = header ?: return
        hunks += GitHubDiffHunk(current, lines.toList())
        header = null
        lines = mutableListOf()
    }

    diff.lineSequence().forEach { raw ->
        val match = HUNK_HEADER.find(raw)
        when {
            match != null -> {
                flush()
                header = raw
                oldLine = match.groupValues[1].toInt()
                newLine = match.groupValues[2].toInt()
            }
            header == null -> Unit
            raw.startsWith("\\") -> Unit
            raw.startsWith("+") -> {
                lines += GitHubDiffLine(GitHubDiffLineKind.ADDED, raw.drop(1), newLineNumber = newLine)
                newLine++
            }
            raw.startsWith("-") -> {
                lines += GitHubDiffLine(GitHubDiffLineKind.REMOVED, raw.drop(1), oldLineNumber = oldLine)
                oldLine++
            }
            raw.startsWith(" ") -> {
                lines += GitHubDiffLine(GitHubDiffLineKind.CONTEXT, raw.drop(1), oldLine, newLine)
                oldLine++
                newLine++
            }
        }
    }
    flush()
    return hunks
}
