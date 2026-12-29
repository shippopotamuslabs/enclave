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
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces ENC-777: raw `android.util.Log` bypasses `TelemetryPiiScrubber`
 * (PII escapes to Logcat unsanitised) and ENC-271's local-only contract.
 * App code logs through `LoggingPort` instead; the only sanctioned direct
 * users are the bootstrap adapters (`AndroidLoggingAdapter`,
 * `GlobalErrorHandler`) that implement the scrubbed boundary themselves.
 * Test sources are skipped: tests may use Logcat directly.
 * Syntax-only (imports + calls), like `ForbiddenTelemetrySdkOutsideRouter`.
 */
class ForbiddenDirectAndroidLog(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenDirectAndroidLog",
            severity = Severity.CodeSmell,
            description =
                "Direct android.util.Log calls belong only inside the bootstrap " +
                    "adapters (AndroidLoggingAdapter, GlobalErrorHandler). Log through " +
                    "LoggingPort so messages and throwables are scrubbed.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (TestPathFilters.isTestSource(path)) return
        if (isAllowlisted(path)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (imported == ANDROID_LOG || imported.startsWith("$ANDROID_LOG.")) {
            report(CodeSmell(issue, Entity.from(importDirective), "Main source outside the bootstrap adapters must not import `$imported`. Log through LoggingPort instead. See contracts/TELEMETRY_POLICY.md."))
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val path = expression.containingKtFile.virtualFilePath ?: return
        if (TestPathFilters.isTestSource(path)) return
        if (isAllowlisted(path)) return
        val callee = androidLogCallee(expression) ?: return
        report(CodeSmell(issue, Entity.from(expression), "Main source outside the bootstrap adapters must not call `$callee`. Log through LoggingPort instead. See contracts/TELEMETRY_POLICY.md."))
    }

    // `Log.d(...)` parses as a qualified expression whose selector is the
    // call, so the receiver (`Log` / `android.util.Log`) sits on the parent.
    private fun androidLogCallee(expression: KtCallExpression): String? {
        val qualified = expression.parent as? KtDotQualifiedExpression ?: return null
        val receiver = qualified.receiverExpression?.text ?: return null
        if (receiver != "Log" && receiver != ANDROID_LOG) return null
        val method = expression.calleeExpression?.text ?: return null
        return if (method in LOG_METHODS) "$receiver.$method" else null
    }

    private fun isAllowlisted(path: String): Boolean = ALLOWLISTED_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix, ignoreCase = true) }

    private companion object {
        const val ANDROID_LOG = "android.util.Log"

        val LOG_METHODS = setOf("v", "d", "i", "w", "e", "wtf", "println")

        // Bootstrap adapters that own the scrubbed Logcat boundary.
        // ENC-781 census (pre-existing ENC-777 findings): the standalone
        // :local-image-gen-android native wrapper has no LoggingPort in its
        // module graph (standalone per ARCHITECTURE_RULES); its JNI entry and
        // QNN runtime bootstrap are its Logcat boundary, like the adapters above.
        val ALLOWLISTED_FILE_SUFFIXES =
            listOf(
                "/inference/AndroidLoggingAdapter.kt",
                "/error/GlobalErrorHandler.kt",
                "/localimagegen/LocalImageGenNative.kt",
                "/localimagegen/QnnRuntimeBootstrap.kt",
                "/debuglog/DebugLog.kt",
            )
    }
}
