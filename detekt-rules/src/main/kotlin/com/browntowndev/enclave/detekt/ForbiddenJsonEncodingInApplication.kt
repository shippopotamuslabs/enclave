package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces ARCHITECTURE_RULES wire-format ownership (ENC-710): adapters own
 * wire formats; `:core:application` returns plain typed values. JSON builder
 * entry points (`buildJsonObject`/`buildJsonArray`), the `JsonObject`/
 * `JsonArray` constructors, and `Json.encodeToJsonElement` belong in
 * infrastructure mappers, not use cases.
 *
 * ENC-781 hardening — coverage expanded in three directions:
 *  (a) JSON DECODING (`parseToJsonElement`, `decodeFromString`, and the
 *      `Json.`-qualified / receiver forms of both) is flagged in
 *      `:core:application` main alongside encoding.
 *  (b) Unsanctioned JSON encode/decode in `:core:domain` main is flagged
 *      outside the sanctioned domain-exception allowlist
 *      ([ALLOWLISTED_DOMAIN_FILE_SUFFIXES]): the domain-held contracts with
 *      `agent_core` (tool parameters and tool-result parsers) and the
 *      living-document schema/migration/gate policy (ENC-1096).
 *  (c) Wire JSON encode/decode in `:feature:*` main is flagged — features
 *      receive typed outcomes and must not shape or parse wire formats;
 *      wire protocols belong to their infrastructure adapters.
 *
 * Matching is name-based (no type resolution), tightened in ENC-712 so it
 * catches the constructor/encoder bypasses without flagging local helpers:
 * a bare callee name only matches when the file imports (or wildcard-imports)
 * the kotlinx.serialization.json member of that name, and `JsonObject`/
 * `JsonArray` type references, imports, and casts for read-side parsing are
 * never flagged — only constructor calls are.
 */
class ForbiddenJsonEncodingInApplication(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenJsonEncodingInApplication",
            severity = Severity.CodeSmell,
            description =
                "Application/domain/feature code must not build or parse JSON wire formats outside " +
                    "sanctioned boundaries. Return typed outcomes; infrastructure adapters encode and decode them.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val layer = jsonScopeLayer(importDirective) ?: return
        val imported = importDirective.importPath?.pathStr ?: return
        if (imported in FLAGGED_IMPORTS) {
            report(CodeSmell(issue, Entity.from(importDirective), "$layer main source must not import `$imported`. Encode/decode wire formats in infrastructure; return typed values here. See contracts/ARCHITECTURE_RULES.md."))
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val layer = jsonScopeLayer(expression) ?: return
        val callee = qualifiedCallee(expression) ?: return
        if (isJsonWireCall(callee, expression)) {
            report(CodeSmell(issue, Entity.from(expression), "$layer code must not call `$callee`. Return a typed outcome and encode/decode it in an infrastructure adapter instead."))
        }
    }

    /**
     * The callee name with any dot-qualified receiver reattached: for
     * `Json.encodeToJsonElement(...)` the call's own callee text is just
     * `encodeToJsonElement`, and the receiver lives on the parent
     * KtDotQualifiedExpression.
     */
    private fun qualifiedCallee(expression: KtCallExpression): String? {
        val callee = expression.calleeExpression?.text?.trim() ?: return null
        val parent = expression.parent
        return if (parent is org.jetbrains.kotlin.psi.KtDotQualifiedExpression &&
            parent.selectorExpression == expression
        ) {
            "${parent.receiverExpression.text.trim()}.$callee"
        } else {
            callee
        }
    }

    private fun isJsonWireCall(
        callee: String,
        expression: KtCallExpression,
    ): Boolean {
        // Fully qualified kotlinx forms always match.
        if (callee in JSON_WIRE_FQ_CALLEES) return true
        // Bare or receiver-qualified forms match only when the file imports
        // (or wildcard-imports) the kotlinx member, so a local helper or a
        // same-named local type is allowed.
        val member =
            when {
                callee in BARE_MEMBERS -> callee
                callee == "Json.encodeToJsonElement" ||
                    callee == "Json.parseToJsonElement" ||
                    callee == "Json.decodeFromString" -> "Json"
                callee.endsWith(".encodeToJsonElement") ||
                    callee.endsWith(".parseToJsonElement") ||
                    callee.endsWith(".decodeFromString") -> "Json"
                else -> return false
            }
        return importsJsonMember(expression, member)
    }

    private fun importsJsonMember(
        expression: KtCallExpression,
        member: String,
    ): Boolean = KotlinxJsonImports.importsMember(expression.containingKtFile, member)

    /**
     * Returns the layer label when [element] is in a JSON-scope source set,
     * or null when out of scope or allowlisted:
     *  - application-class main (`:core:application`, encoding + decoding)
     *  - `:core:domain` main outside the tool-parameter allowlist (ENC-781b)
     *  - `:feature:*` main outside the feature allowlist (ENC-781c)
     */
    private fun jsonScopeLayer(element: org.jetbrains.kotlin.psi.KtElement): String? {
        val path = element.containingKtFile.virtualFilePath ?: return null
        return when {
            EnclavePathFilters.isApplicationClassMain(path) &&
                !isApplicationAllowlisted(path) -> "Application"
            EnclavePathFilters.isDomainMain(path) && !isDomainAllowlisted(path) -> "Domain"
            EnclavePathFilters.isFeatureModule(path) && !isFeatureAllowlisted(path) -> "Feature"
            else -> null
        }
    }

    private fun isApplicationAllowlisted(path: String): Boolean =
        ALLOWLISTED_APPLICATION_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix, ignoreCase = true) }

    private fun isDomainAllowlisted(path: String): Boolean =
        ALLOWLISTED_DOMAIN_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix, ignoreCase = true) }

    private fun isFeatureAllowlisted(path: String): Boolean =
        ALLOWLISTED_FEATURE_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix, ignoreCase = true) }

    private companion object {
        val BARE_MEMBERS =
            setOf(
                "JsonObject",
                "JsonArray",
                "buildJsonObject",
                "buildJsonArray",
                "encodeToJsonElement",
                "parseToJsonElement",
                "decodeFromString",
            )

        val JSON_WIRE_FQ_CALLEES =
            setOf(
                "kotlinx.serialization.json.JsonObject",
                "kotlinx.serialization.json.JsonArray",
                "kotlinx.serialization.json.Json.encodeToJsonElement",
                "kotlinx.serialization.json.Json.parseToJsonElement",
                "kotlinx.serialization.json.Json.decodeFromString",
                "kotlinx.serialization.json.buildJsonObject",
                "kotlinx.serialization.json.buildJsonArray",
                "kotlinx.serialization.decodeFromString",
                "kotlinx.serialization.json.decodeFromString",
            )

        val FLAGGED_IMPORTS =
            setOf(
                "kotlinx.serialization.json.buildJsonObject",
                "kotlinx.serialization.json.buildJsonArray",
                "kotlinx.serialization.decodeFromString",
                "kotlinx.serialization.json.decodeFromString",
            )

        // Sanctioned domain exception (ARCHITECTURE_RULES, ENC-781b): the
        // domain-held tool contract with agent_core. Entries are files, not
        // types — additions need a per-file justification comment. Domain is
        // the only layer every current caller (application, feature,
        // infrastructure) can depend on, so the tool-result parsers/formatters
        // stay here until they move behind application ports (follow-up,
        // owner: inference/agent).
        val ALLOWLISTED_DOMAIN_FILE_SUFFIXES =
            listOf(
                // Tool-parameter JSON encoding: the named contract exception
                // (domain/model/inference/ToolParameters.kt at HEAD).
                "/ToolParameters.kt",
                // Reflective schema generation for tool params (ENC-1403):
                // ToolParamReflection, ToolSchemaClassSchema, and the property
                // builder extensions are the ToolParameters contract split by
                // responsibility.
                "/ToolParamReflection.kt",
                "/ToolSchemaClassSchema.kt",
                "/ToolSchemaPropertyBuilder.kt",
                // Related tool-definition types sharing the same contract
                // (domain/model/inference/ToolDefinition.kt at HEAD).
                "/ToolDefinition.kt",
                // Tool-argument schema normalization (tool-parameter contract).
                "/ToolArgumentsJsonNormalizer.kt",
                // Search tool-call arguments parse/build (tool-call contract).
                "/SearchToolsCallArgs.kt",
                // Append-only message digest payload (agent_core digest contract).
                "/AppendOnlyMessageDigest.kt",
                // append_blocks tool-result contract parser.
                "/AppendBlocksToolResultParser.kt",
                // Web-search tool-result contract parser.
                "/WebSearchResultParser.kt",
                // Media tool-result contract parser.
                "/MediaResultParser.kt",
                // Native tool-result formatting/truncation contract; also owns
                // live-voice tool error payloads (ENC-781 feature fix).
                "/NativeToolResultFormatter.kt",
                // Context compression over artifact/tool message JSON.
                "/ArtifactContextCompressor.kt",
                // Tool-result summary/detail shaping beside the parsers above (ENC-1195).
                "/ToolResultSummarizer.kt",
                // Structured detail parsing for captured tool-call cards, beside the summarizer (ENC-1197).
                "/ToolCallDetailParser.kt",
                "/ToolJsonHelpers.kt",
                // Living-document state schema extraction (ENC-1096): the
                // declared-schema contract is host-owned domain policy every
                // layer depends on (gate policy, ingest, CAC path); decoding
                // in infrastructure would split extraction from validation.
                "/CacStateSchema.kt",
                // Saved-state migration transform (ENC-1096, CAC-100 order):
                // pure domain policy beside the schema it validates against.
                "/CacSavedStateMigrator.kt",
                // Publish-gate policy (ENC-1096): key-loss/type validation
                // over migrated state, beside the transform it checks.
                "/LivingPublishGate.kt",
            )

        // ENC-781a census: the designated tool-envelope facade in application.
        // Encoding was already moved behind infrastructure ports (ENC-686/695);
        // the remaining parses are its tolerance fast-paths (direct field
        // extraction with regex fallback for partially streamed provider JSON
        // the Rust port cannot parse). Follow-up: move fast-path extraction
        // behind ToolEnvelopeParserPort (owner: inference/agent).
        val ALLOWLISTED_APPLICATION_FILE_SUFFIXES =
            listOf(
                "/ToolEnvelopeParser.kt",
            )

        // ENC-781c census entries (per-file justified) are added here when a
        // feature legitimately owns its wire shaping; empty means no feature
        // wire JSON is sanctioned.
        val ALLOWLISTED_FEATURE_FILE_SUFFIXES: List<String> = emptyList()
    }
}
