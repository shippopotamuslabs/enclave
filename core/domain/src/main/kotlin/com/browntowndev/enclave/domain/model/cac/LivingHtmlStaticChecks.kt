package com.browntowndev.enclave.domain.model.cac

/** One publish-gate rejection reason (ENC-1096). [key] names the offending state key when relevant. */
enum class PublishGateFailureReason {
    SCHEMA_MISSING,
    SCHEMA_INVALID,
    FORBIDDEN_STORAGE_API,
    EXTERNAL_REFERENCE,
    BRIDGE_NOT_REFERENCED,
    UNMIGRATED_STATE_KEY,
    UNKNOWN_STATE_KEY,
    STATE_TYPE_MISMATCH,
    STATE_NOT_OBJECT,
    STATE_WRITE_REJECTED,
    LOAD_ERROR,
    LOAD_TIMEOUT,
}

/**
 * Transient reasons (ENC-1096): a retry can succeed (busy device, slow
 * load, a user edit racing the publish timestamp), so the CAC path
 * leaves the artifact unacked instead of consuming it.
 */
val TRANSIENT_GATE_REASONS: Set<PublishGateFailureReason> =
    setOf(
        PublishGateFailureReason.LOAD_ERROR,
        PublishGateFailureReason.LOAD_TIMEOUT,
        PublishGateFailureReason.STATE_WRITE_REJECTED,
    )

/** True when every reason is transient and a later pull may pass. */
fun List<PublishGateFailure>.isTransientRefusal(): Boolean = isNotEmpty() && all { it.reason in TRANSIENT_GATE_REASONS }

/** One typed publish-gate failure with optional state key and human detail. */
data class PublishGateFailure(
    val reason: PublishGateFailureReason,
    val key: String? = null,
    val detail: String = "",
)

/**
 * Pure single-file checks over staged HTML text (ENC-1096).
 *
 * Forbidden storage APIs are searched inside executable script bodies
 * only, with word-boundary patterns, so visible copy, comments, and
 * code samples that merely mention an API name do not refuse a good
 * document. String literals inside scripts remain a known
 * false-positive source.
 *
 * External references cover quoted and unquoted `src`/`href`,
 * `srcset` candidates, and CSS `url(...)` values. Scheme comparison
 * is case-insensitive; `data:`, `blob:`, and `#` fragments pass.
 * Not covered: JS-constructed URLs, `<object data>`, and form
 * actions. The WebView load test backstops network loads at runtime
 * by refusing non-data/blob subresources.
 */
object LivingHtmlStaticChecks {
    private val forbiddenPatterns =
        listOf(
            "localStorage" to "\\blocalStorage\\b",
            "sessionStorage" to "\\bsessionStorage\\b",
            "indexedDB" to "\\bindexedDB\\b",
            "openDatabase" to "\\bopenDatabase\\b",
            "document.cookie" to "\\bdocument\\.cookie\\b",
            "caches." to "\\bcaches\\s*\\.",
        ).map { (name, pattern) -> name to Regex(pattern) }

    private val scriptRegex = Regex("<script\\b([^>]*)>([\\s\\S]*?)</script\\s*>", RegexOption.IGNORE_CASE)

    private val referenceRegex =
        Regex(
            """\b(?:src|href)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
            RegexOption.IGNORE_CASE,
        )
    private val srcsetRegex = Regex("""\bsrcset\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
    private val cssUrlRegex = Regex("""url\(\s*(?:"([^"]*)"|'([^']*)'|([^)]*?))\s*\)""", RegexOption.IGNORE_CASE)

    private val allowedPrefixes = listOf("data:", "blob:", "#")

    fun check(html: String): List<PublishGateFailure> =
        forbiddenStorageFailures(html) + externalReferenceFailures(html)

    private fun forbiddenStorageFailures(html: String): List<PublishGateFailure> {
        val scripts = executableScriptBodies(html)
        return forbiddenPatterns
            .filter { (_, pattern) -> scripts.any { pattern.containsMatchIn(it) } }
            .map { (name, _) ->
                PublishGateFailure(PublishGateFailureReason.FORBIDDEN_STORAGE_API, detail = name)
            }
    }

    private fun executableScriptBodies(html: String): List<String> =
        scriptRegex.findAll(html)
            .filter { match -> !match.groupValues[1].contains("application/json", ignoreCase = true) }
            .map { it.groupValues[2] }
            .toList()

    private fun externalReferenceFailures(html: String): List<PublishGateFailure> {
        val values = mutableListOf<String>()
        values += attributeValues(html)
        values += srcsetValues(html)
        values += cssUrlValues(html)
        return values
            .filter { value -> value.isNotBlank() && !isAllowedReference(value) }
            .map { value -> PublishGateFailure(PublishGateFailureReason.EXTERNAL_REFERENCE, detail = value.trim()) }
    }

    private fun isAllowedReference(value: String): Boolean {
        val normalized = value.trim().lowercase()
        return allowedPrefixes.any { normalized.startsWith(it) }
    }

    private fun attributeValues(html: String): List<String> =
        referenceRegex.findAll(html).map { match ->
            match.groupValues[1].ifEmpty { match.groupValues[2].ifEmpty { match.groupValues[3] } }
        }.toList()

    private fun srcsetValues(html: String): List<String> =
        srcsetRegex.findAll(html)
            .flatMap { match ->
                val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
                raw.split(',').map { candidate -> candidate.trim().split(Regex("\\s+")).firstOrNull().orEmpty() }
            }.toList()

    private fun cssUrlValues(html: String): List<String> =
        cssUrlRegex.findAll(html).map { match ->
            match.groupValues[1].ifEmpty { match.groupValues[2].ifEmpty { match.groupValues[3] } }
        }.toList()
}
