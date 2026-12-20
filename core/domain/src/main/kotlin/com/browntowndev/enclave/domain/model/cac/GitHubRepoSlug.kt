package com.browntowndev.enclave.domain.model.cac

private val REPO_SLUG_REGEX =
    Regex("^[A-Za-z0-9](?:[A-Za-z0-9_.-]*[A-Za-z0-9])?/[A-Za-z0-9](?:[A-Za-z0-9_.-]*[A-Za-z0-9])?$")

/** Shared GitHub `owner/repo` slug grammar for CAC environment drafts and PR refs. */
fun isValidGitHubRepoSlug(repoSlug: String): Boolean = REPO_SLUG_REGEX.matches(repoSlug.trim())
