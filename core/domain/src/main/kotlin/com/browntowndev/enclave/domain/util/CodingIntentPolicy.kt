package com.browntowndev.enclave.domain.util

/**
 * Host-side heuristic for CAC remote-coding tool activation (ENC-971).
 *
 * Mirrors [ArtifactIntentPolicy]: explicit coding-environment statements and
 * action+artifact near-combinations fire; everyday near-misses (building a
 * spreadsheet, testing a theory, running to the store, a bare "test" or
 * "project") do not.
 */
object CodingIntentPolicy {
    // Environment vocabulary paired with coding/remote/cloud context, either order:
    // "cloud coding environment", "remote coding session", "Enclave environment",
    // "session in the Enclave environment", "environment for the coding session".
    private val environmentPatterns =
        listOf(
            Regex(
                """\b(coding|cloud|remote|enclave)\b.{0,40}\b(environment|session|workspace|sandbox)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(session|environment|workspace|sandbox)\b.{0,40}\b(coding|cloud|remote|enclave)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\bsession\b.{0,40}\benvironment\b""",
                RegexOption.IGNORE_CASE,
            ),
            // A bare "sandbox" names the coding environment in this product.
            Regex(
                """\bsandbox\b""",
                RegexOption.IGNORE_CASE,
            ),
        )

    // Action verb near a coding artifact ("test this change in my project",
    // "run the tests in my repository"). Both sides must be present, so a bare
    // "test"/"project" or a non-coding object ("spreadsheet", "theory",
    // "store") never fires.
    private val actionPatterns =
        listOf(
            Regex(
                """\b(run|runs|running|build|builds|building|""" +
                    """test|tests|testing|execute|executes|executing|""" +
                    """compile|compiles|compiling)\b.{0,60}\b(script|scripts|command|commands|shell|terminal|""" +
                    """build|builds|test|tests|repo|repository|repositories|project|projects|workspace|codebase|code)\b""",
                RegexOption.IGNORE_CASE,
            ),
            // Reverse order with the stronger code nouns only ("in my repository, run ..."):
            // "project" is excluded here so everyday project+test talk stays quiet.
            Regex(
                """\b(repo|repository|repositories|codebase|workspace)\b.{0,60}\b(run|runs|build|builds|test|tests|""" +
                    """execute|executes|compile|compiles)\b""",
                RegexOption.IGNORE_CASE,
            ),
        )

    // Working directly on code ("working on a code project", "fix the repository").
    private val workingPatterns =
        listOf(
            Regex(
                """\bcode\s+(project|repository|repo|codebase)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\bworking on\b.{0,50}\b(code|repo|repository|codebase)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(fix|debug|refactor|develop|developing)\b.{0,50}\b(code|repo|repository|codebase)\b""",
                RegexOption.IGNORE_CASE,
            ),
        )

    fun needsCodingTools(prompt: String): Boolean {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return false
        return (environmentPatterns + actionPatterns + workingPatterns).any { it.containsMatchIn(trimmed) }
    }
}
