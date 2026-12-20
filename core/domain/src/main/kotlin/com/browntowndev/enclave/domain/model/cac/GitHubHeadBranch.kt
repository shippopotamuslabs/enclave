package com.browntowndev.enclave.domain.model.cac

private val INVALID_REF_CHARS = setOf('~', '^', ':', '?', '*', '[', '\\')

/** Git `check-ref-format` subset for a PR head branch name. */
fun isValidGitHubHeadBranch(headBranch: String): Boolean {
    val branch = headBranch.trim()
    if (branch.isEmpty() || branch == "@") return false
    if (hasInvalidRefEdges(branch) || hasInvalidRefTokens(branch)) return false
    if (hasInvalidRefChars(branch)) return false
    return branch.split('/').none { component -> component.isEmpty() || component.startsWith('.') }
}

private fun hasInvalidRefEdges(branch: String): Boolean {
    if (branch.startsWith("-") || branch.startsWith("/")) return true
    return branch.endsWith("/") || branch.endsWith(".")
}

private fun hasInvalidRefTokens(branch: String): Boolean {
    if (branch.endsWith(".lock") || ".." in branch) return true
    return "@{" in branch || "//" in branch
}

private fun hasInvalidRefChars(branch: String): Boolean =
    branch.any { ch -> ch.isWhitespace() || ch.isISOControl() || ch in INVALID_REF_CHARS }
