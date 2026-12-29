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
    LOAD_ERROR,
    LOAD_TIMEOUT,
}

/** One typed publish-gate failure with optional state key and human detail. */
data class PublishGateFailure(
    val reason: PublishGateFailureReason,
    val key: String? = null,
    val detail: String = "",
)

/**
 * Pure single-file checks over staged HTML text (ENC-1096): no forbidden
 * storage APIs (the living contract bans them because nothing persists
 * there) and no external or relative `src`/`href` references except
 * `data:`, `blob:`, and `#` fragments.
 */
object LivingHtmlStaticChecks {
    private val forbiddenApis =
        listOf(
            "localStorage",
            "sessionStorage",
            "indexedDB",
            "openDatabase",
            "document.cookie",
            "caches.",
        )

    private val referenceRegex = Regex("""\b(?:src|href)\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)

    private val allowedPrefixes = listOf("data:", "blob:", "#")

    fun check(html: String): List<PublishGateFailure> =
        forbiddenStorageFailures(html) + externalReferenceFailures(html)

    private fun forbiddenStorageFailures(html: String): List<PublishGateFailure> =
        forbiddenApis.filter { it in html }.map { api ->
            PublishGateFailure(PublishGateFailureReason.FORBIDDEN_STORAGE_API, detail = api)
        }

    private fun externalReferenceFailures(html: String): List<PublishGateFailure> =
        referenceRegex.findAll(html)
            .map { match -> match.groupValues[1].ifEmpty { match.groupValues[2] } }
            .filter { value -> value.isNotEmpty() && allowedPrefixes.none { value.startsWith(it) } }
            .map { value -> PublishGateFailure(PublishGateFailureReason.EXTERNAL_REFERENCE, detail = value) }
            .toList()
}
