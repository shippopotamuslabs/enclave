package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Enforces structured concurrency in production sources (ENC-780):
 * `runBlocking` blocks a thread on suspend work and a hand-built
 * `CoroutineScope(...)` detaches work from the caller's lifecycle, so
 * handwritten `src/main` code must launch work in a scope it is given
 * (an injected `@ApplicationScope` scope, `viewModelScope`, a service
 * scope provided by DI) instead of building its own.
 *
 * Sanctioned exceptions, all encoded here or at the site:
 * - `CoroutineScope(coroutineContext)` re-scopes the *caller's own*
 *   context inside a suspend function; it preserves structured
 *   concurrency and is never flagged.
 * - `CoroutineScope(...)` inside a `@Provides` function is a DI provider
 *   module constructing the scope it hands out (e.g. DataModule's
 *   `provideApplicationScope`); never flagged.
 * - `rememberCoroutineScope()` is a different callee (Compose-owned
 *   scope) and is never flagged.
 * - Genuine synchronous bridges over suspend APIs and legitimate
 *   long-lived scope owners are sanctioned INSIDE this rule, not by a
 *   site `@Suppress` and not by broadening
 *   [ForbiddenBlanketSuppression]'s allowlist (AGENTS.md §3 /
 *   CODE_STYLE_RULES.md: never broaden a suppression to hide debt).
 *   [SANCTIONED_FILE_SUFFIXES] lists exactly those files, mirroring how
 *   [ForbiddenDirectAndroidLog] allowlists its bootstrap adapters, and
 *   this rule reports nothing in them (neither the import check nor
 *   the call check). The sanctioned categories are:
 *   - Synchronous bridges over suspend APIs: ExoPlayer's synchronous
 *     `DataSource.open` (`TtsDataSource`), the LiteRT native toolset
 *     callbacks (`LiteRtNativeToolsets`), and the committed prompt
 *     store's synchronous port (`RoomCommittedInferencePromptStore`).
 *   - Lifecycle-owned scopes: Android Services and long-lived
 *     singletons whose scope IS the lifecycle (`ChatInferenceService`,
 *     `CacSessionProgressService`, the moa `InferenceService`,
 *     `MultimediaGenerationService`, `TtsPlaybackController`,
 *     `FirebaseIdTokenCache`, `StudioRepositoryImpl`, `ApiKeyManager`,
 *     `SearchToolSettingsSyncQueue`, `ActiveChatTurnStore`,
 *     `LiveVoiceCoordinator`). Their scope is cancelled with the
 *     service / owner lifetime, so it does not detach work from a
 *     caller lifecycle the way an ad-hoc scope in ordinary code does.
 *   Any other production file must not use `runBlocking` or build a
 *   raw scope, and must not suppress this rule to do so.
 *
 * Test sources are out of scope: tests may block and build scopes
 * freely. Matching is syntax-only (imports + call names), mirroring
 * [ForbiddenDirectAndroidLog].
 */
class ForbiddenProductionRunBlockingAndRawScope(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Production code must not call runBlocking or construct a raw CoroutineScope. " +
                    "Launch in an injected or lifecycle-owned scope instead; genuine synchronous " +
                    "bridges and long-lived scope owners are sanctioned inside this rule.",
            debt = Debt.TEN_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (!isProductionMain(path)) return
        if (isSanctionedFile(path)) return
        // Resolve via importedFqName first (alias-free), falling back to
        // the alias-stripped import path, so an aliased import such as
        // `import kotlinx.coroutines.runBlocking as rb` is still flagged
        // (same import-resolution hardening as the Dispatchers rule, ENC-780).
        val imported =
            importDirective.importedFqName?.asString()
                ?: importDirective.importPath?.pathStr?.substringBefore(" as ")?.trim()
                ?: return
        if (imported != RUN_BLOCKING_IMPORT && !imported.startsWith("$RUN_BLOCKING_IMPORT.")) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(importDirective),
                message =
                    "Production source must not import `$imported`. Blocking a thread on suspend " +
                        "work breaks structured concurrency (ENC-780); use an injected or " +
                        "lifecycle-owned scope.",
            ),
        )
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val path = expression.containingKtFile.virtualFilePath ?: return
        if (!isProductionMain(path)) return
        if (isSanctionedFile(path)) return
        val callee = qualifiedCallee(expression) ?: return
        when {
            callee == RUN_BLOCKING || callee == RUN_BLOCKING_FQ ->
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(expression),
                        message =
                            "Forbidden `runBlocking` in production code. It blocks the calling thread " +
                                "on suspend work (ENC-780); launch in an injected or lifecycle-owned " +
                                "scope.",
                    ),
                )
            callee == COROUTINE_SCOPE || callee == COROUTINE_SCOPE_FQ -> {
                if (isRescopingCallersContext(expression)) return
                if (isInsideProvidesFunction(expression)) return
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(expression),
                        message =
                            "Forbidden raw `CoroutineScope(...)` construction in production code. It " +
                                "detaches work from the caller's lifecycle (ENC-780); use an injected " +
                                "@ApplicationScope or lifecycle-owned scope.",
                    ),
                )
            }
        }
    }

    /**
     * `CoroutineScope(coroutineContext)` inside a suspend function
     * re-scopes the caller's own context: the new scope inherits the
     * caller's job and dispatcher, so structured concurrency is kept.
     */
    private fun isRescopingCallersContext(expression: KtCallExpression): Boolean {
        val arguments = expression.valueArguments
        return arguments.size == 1 &&
            arguments.single().getArgumentExpression()?.text?.trim() == CALLER_CONTEXT_ARGUMENT
    }

    /** DI provider modules construct the scopes they hand out. */
    private fun isInsideProvidesFunction(expression: KtCallExpression): Boolean =
        expression.parents.any { parent ->
            parent is KtFunction &&
                parent.annotationEntries.any { entry ->
                    entry.shortName?.asString() == PROVIDES_ANNOTATION
                }
        }

    private fun isSanctionedFile(path: String): Boolean =
        SANCTIONED_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix, ignoreCase = true) }

    /**
     * The callee name with any dot-qualified receiver reattached (the
     * [ForbiddenSystemClockInCore] reconstruction): for
     * `kotlinx.coroutines.runBlocking { ... }` the call's own callee text
     * is just `runBlocking` and the receiver lives on the parent
     * KtDotQualifiedExpression.
     */
    private fun qualifiedCallee(expression: KtCallExpression): String? {
        val callee = expression.calleeExpression?.text?.trim() ?: return null
        val parent = expression.parent
        return if (parent is KtDotQualifiedExpression && parent.selectorExpression == expression) {
            "${parent.receiverExpression.text.trim()}.$callee"
        } else {
            callee
        }
    }

    private fun isProductionMain(path: String): Boolean =
        EnclavePathFilters.isMainSource(path) && !TestPathFilters.isTestSource(path) &&
            !EnclavePathFilters.isDetektRulesSource(path)

    private companion object {
        const val RULE_ID = "ForbiddenProductionRunBlockingAndRawScope"
        const val RUN_BLOCKING = "runBlocking"
        const val RUN_BLOCKING_FQ = "kotlinx.coroutines.runBlocking"
        const val RUN_BLOCKING_IMPORT = "kotlinx.coroutines.runBlocking"
        const val COROUTINE_SCOPE = "CoroutineScope"
        const val COROUTINE_SCOPE_FQ = "kotlinx.coroutines.CoroutineScope"
        const val CALLER_CONTEXT_ARGUMENT = "coroutineContext"
        const val PROVIDES_ANNOTATION = "Provides"

        // Sanctioned files (ENC-780): synchronous bridges over suspend
        // APIs and lifecycle-owned scopes, recorded in
        // contracts/CODE_STYLE_RULES.md. No @Suppress is carried at
        // these sites and ForbiddenBlanketSuppression is not broadened.
        val SANCTIONED_FILE_SUFFIXES =
            listOf(
                // Synchronous bridges
                "/tts/TtsDataSource.kt",
                "/inference/RoomCommittedInferencePromptStore.kt",
                "/conversation/LiteRtNativeToolsets.kt",
                // Lifecycle-owned scopes
                "/tts/TtsPlaybackController.kt",
                "/telemetry/FirebaseIdTokenCache.kt",
                "/repository/StudioRepositoryImpl.kt",
                "/security/ApiKeyManager.kt",
                "/sync/SearchToolSettingsSyncQueue.kt",
                "/inference/ActiveChatTurnStore.kt",
                "/service/ChatInferenceService.kt",
                "/service/CacSessionProgressService.kt",
                "/moa/service/InferenceService.kt",
                "/service/MultimediaGenerationService.kt",
                "/delegates/LiveVoiceCoordinator.kt",
            )
    }
}
