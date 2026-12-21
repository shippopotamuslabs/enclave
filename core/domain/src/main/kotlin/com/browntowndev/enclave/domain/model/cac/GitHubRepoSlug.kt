package com.browntowndev.enclave.domain.model.cac

private val OWNER_SEGMENT_REGEX = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?$")
private val REPO_SEGMENT_REGEX = Regex("^[A-Za-z0-9._-]+$")

/**
 * Shared GitHub `owner/repo` slug grammar for CAC environment drafts and PR refs.
 * Aligned with GitHub and the daemon's repo-binding validation: exactly one `/`,
 * an owner of letters/digits/hyphens that neither starts nor ends with a hyphen,
 * and a repo of letters/digits/`.`/`_`/`-` that is never empty, `.`, `..`, or
 * containing `..` (leading dots such as `.github` and trailing `.`/`-`/`_` pass).
 */
fun isValidGitHubRepoSlug(repoSlug: String): Boolean {
    val parts = repoSlug.trim().split('/')
    if (parts.size != 2) return false
    val owner = parts[0]
    val repo = parts[1]
    if (owner.isEmpty() || repo.isEmpty()) return false
    if (repo == "." || repo == ".." || repo.contains("..")) return false
    return OWNER_SEGMENT_REGEX.matches(owner) && REPO_SEGMENT_REGEX.matches(repo)
}
