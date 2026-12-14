package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces the telemetry-router doctrine (ENC-281,
 * `contracts/gospel/reference/observability.md`): the telemetry router
 * in `:core:infrastructure:data` is the only code referencing the
 * Crashlytics SDK or the OpenTelemetry exporter in main sources, so
 * scrubbing, consent and correlation are applied in exactly one place.
 * The single bootstrap exception is `OtelSdkInitializer` in `:app`,
 * which initializes the OTel SDK and touches no emission surface.
 * Test sources are skipped: tests may stub the SDK boundary directly.
 * Syntax-only (imports), like `ForbiddenDomainLogging`.
 */
class ForbiddenTelemetrySdkOutsideRouter(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenTelemetrySdkOutsideRouter",
            severity = Severity.CodeSmell,
            description =
                "Telemetry SDK imports (Crashlytics/OpenTelemetry) belong only inside " +
                    "the telemetry router in :core:infrastructure:data (plus OTel SDK " +
                    "bootstrap in OtelSdkInitializer). Declare facts through the " +
                    "layer facades instead.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (TestPathFilters.isTestSource(path)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (isAllowlisted(path, imported)) return
        if (imported.startsWith(FORBIDDEN_CRASHLYTICS_PREFIX) ||
            imported.startsWith(FORBIDDEN_OTEL_PREFIX)
        ) {
            report(CodeSmell(issue, Entity.from(importDirective), "Main source outside the telemetry router must not import `$imported`. Route the fact through LoggingPort / TelemetryEventPort / ExceptionalFailurePort instead. See contracts/TELEMETRY_POLICY.md."))
        }
    }

    /**
     * Exact-file allowlist keyed by SDK (ENC-281): Crashlytics only in the
     * router file; OpenTelemetry only in the emitter file and the app-shell
     * bootstrap file. Any other file — including siblings in the same
     * packages — is flagged for either prefix.
     */
    private fun isAllowlisted(
        path: String,
        imported: String,
    ): Boolean {
        val normalized = path.replace('\\', '/')
        return when {
            imported.startsWith(FORBIDDEN_CRASHLYTICS_PREFIX) ->
                normalized.endsWith(CRASHLYTICS_FILE_SUFFIX, ignoreCase = true)

            imported.startsWith(FORBIDDEN_OTEL_PREFIX) ->
                normalized.endsWith(OTEL_EMITTER_FILE_SUFFIX, ignoreCase = true) ||
                    normalized.endsWith(BOOTSTRAP_FILE_SUFFIX, ignoreCase = true)

            else -> false
        }
    }

    private companion object {
        const val FORBIDDEN_CRASHLYTICS_PREFIX = "com.google.firebase.crashlytics"
        const val FORBIDDEN_OTEL_PREFIX = "io.opentelemetry"

        const val CRASHLYTICS_FILE_SUFFIX =
            "/core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/telemetry/TelemetryRouter.kt"
        const val OTEL_EMITTER_FILE_SUFFIX =
            "/core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/remote/telemetry/OtelTelemetryEmitter.kt"

        // OTel SDK bootstrap only (app shell); emission stays in :data.
        const val BOOTSTRAP_FILE_SUFFIX = "/app/src/main/kotlin/com/browntowndev/enclave/app/telemetry/OtelSdkInitializer.kt"
    }
}
