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
    // Environment vocabulary needs a coding anchor, either order:
    // (coding|enclave) near (environment|session|workspace|sandbox), e.g.
    // "cloud coding environment", "session in the Enclave environment".
    // (remote|cloud) near (coding|session|workspace|sandbox) also fires, but
    // bare (remote|cloud) near "environment" does not, so "remote work
    // environment policy" and "explain cloud environment security" stay
    // quiet. A bare "sandbox" never fires: it needs a coding/session/
    // workspace anchor or a run/build/test/start action near it, so "what
    // is a sandbox in Kubernetes" and "the sandbox at the playground" stay
    // quiet. Session-near-environment alone is not enough ("therapy session
    // and the office environment").
    private val environmentPatterns =
        listOf(
            Regex(
                """\b(coding|enclave)\b.{0,40}\b(environment|session|workspace|sandbox)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(environment|session|workspace|sandbox)\b.{0,40}\b(coding|enclave)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(remote|cloud)\b.{0,40}\b(coding|session|workspace|sandbox)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(coding|session|workspace|sandbox)\b.{0,40}\b(remote|cloud)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(run|runs|running|build|builds|building|test|tests|testing|""" +
                    """start|starts|starting)\b.{0,40}\bsandbox\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\bsandbox\b.{0,40}\b(run|runs|running|build|builds|building|""" +
                    """test|tests|testing|start|starts|starting)\b""",
                RegexOption.IGNORE_CASE,
            ),
        )

    // Action verb near a coding artifact ("run the tests in my repository",
    // "execute the script in the workspace"). Both sides must be present, so
    // a bare "test" or a non-coding object ("spreadsheet", "theory",
    // "store") never fires. "project" is deliberately absent here (see the
    // dedicated project patterns below) and bare "code" is absent (see
    // workingPatterns) so everyday project/code talk stays quiet.
    private val actionPatterns =
        listOf(
            Regex(
                """\b(run|runs|running|build|builds|building|""" +
                    """test|tests|testing|execute|executes|executing|""" +
                    """compile|compiles|compiling)\b.{0,60}\b(script|scripts|command|commands|shell|terminal|""" +
                    """build|builds|test|tests|repo|repository|repositories|workspace|codebase)\b""",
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

    // "project" fires only as the target of a coding action: a test/build/run
    // verb, an optional change/code/script/command/tests/build object, then
    // "in/on (my|the|this|our) project" ("test this change in my project"),
    // or the verb near a possessive "(my|this|our) project". A project
    // followed by plan/meeting/status/manager/management/deadline is
    // business talk, not a coding target ("build a project plan",
    // "run a project status meeting").
    private val projectPatterns =
        listOf(
            Regex(
                """\b(test|tests|testing|build|builds|building|run|runs|running|""" +
                    """execute|executes|executing)\b.{0,60}\b(change|changes|code|script|scripts|""" +
                    """command|commands|tests?|build)\b(?!\s+of\b).{0,40}\b(in|on)\s+""" +
                    """(my|the|this|our)\s+projects?\b""" +
                    """(?!\s+(plan|meeting|status|manager|management|deadline)\b)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(test|tests|testing|build|builds|building|run|runs|running|""" +
                    """execute|executes|executing)\b.{0,60}\b(my|this|our)\s+projects?\b""" +
                    """(?!\s+(plan|meeting|status|manager|management|deadline)\b)""",
                RegexOption.IGNORE_CASE,
            ),
        )

    // Working directly on code ("working on a code project", "fix the code
    // in this repository", "debug the code"). Bare "code" fires only with
    // the unambiguous dev verbs debug/refactor, as "code project/repository/
    // repo/codebase", or as "source code" -- never as "code of conduct" or
    // "dress code". fix/develop/working-on require a repo/repository/
    // codebase object (a "code project" fires via the first pattern).
    private val workingPatterns =
        listOf(
            Regex(
                """\bcode\s+(project|repository|repo|codebase)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\bsource\s+code\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\bworking on\b.{0,50}\b(repo|repository|repositories|codebase)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(fix|fixes|fixing|develop|develops|developing|debug|debugging|""" +
                    """refactor|refactors|refactoring)\b.{0,50}\b(repo|repository|repositories|codebase)\b""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """\b(debug|debugging|refactor|refactors|refactoring)\b.{0,50}(?<!dress )\bcode\b""" +
                    """(?!\s+of\b)""",
                RegexOption.IGNORE_CASE,
            ),
        )

    fun needsCodingTools(prompt: String): Boolean {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return false
        return (environmentPatterns + actionPatterns + projectPatterns + workingPatterns).any {
            it.containsMatchIn(trimmed)
        }
    }
}
