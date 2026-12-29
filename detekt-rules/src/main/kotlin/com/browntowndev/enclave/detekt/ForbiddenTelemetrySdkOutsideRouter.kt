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
 * Enforces the telemetry-router doctrine (ENC-281, ENC-1283): Crashlytics and
 * OpenTelemetry SDK imports belong only inside their allowlisted files,
 * single-sourced in [TelemetryPolicyAllowlists].
 */
class ForbiddenTelemetrySdkOutsideRouter(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenTelemetrySdkOutsideRouter",
            severity = Severity.CodeSmell,
            description =
                "Telemetry SDK imports (Crashlytics/OpenTelemetry) belong only inside " +
                    "CrashBoundaryImpl in :app (legacy TelemetryRouter pending ENC-1289), " +
                    "OtelTelemetryEmitter in :core:infrastructure:data, and OtelSdkInitializer " +
                    "bootstrap in :app. Declare facts through the layer facades instead.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (TestPathFilters.isTestSource(path)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (isAllowlisted(path, imported)) return
        if (imported.startsWith(TelemetryPolicyAllowlists.CRASHLYTICS_PREFIX) ||
            imported.startsWith(TelemetryPolicyAllowlists.OTEL_PREFIX)
        ) {
            report(
                CodeSmell(
                    issue,
                    Entity.from(importDirective),
                    "Main source outside the telemetry SDK allowlist must not import `$imported`. Outer boundaries use CrashBoundary; infrastructure modules emit bounded outcomes via Telemetry and must never reference CrashBoundary. See contracts/TELEMETRY_POLICY.md.",
                ),
            )
        }
    }

    private fun isAllowlisted(
        path: String,
        imported: String,
    ): Boolean =
        when {
            imported.startsWith(TelemetryPolicyAllowlists.CRASHLYTICS_PREFIX) ->
                TelemetryPolicyAllowlists.isCrashlyticsAllowed(path)

            imported.startsWith(TelemetryPolicyAllowlists.OTEL_PREFIX) ->
                TelemetryPolicyAllowlists.isOtelAllowed(path)

            else -> false
        }
}
