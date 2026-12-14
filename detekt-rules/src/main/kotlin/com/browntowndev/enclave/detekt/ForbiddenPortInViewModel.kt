package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Enforces [contracts/ARCHITECTURE_RULES.md] §4.4 — feature/app classes depend on use cases, not ports.
 *
 * Id and class name kept (config references them); scope broadened in ENC-651 from
 * *ViewModel classes to EVERY class in enforced paths (/feature/, /app/) — delegates and
 * coordinators that take *Port constructor params escaped the old *ViewModel-only check.
 *
 * ENC-781 hardening: also inspects `@Inject`-annotated member PROPERTIES (field
 * injection), which bypassed the constructor-only check, and legacy non-`*Port`
 * dependency names ([LEGACY_FORBIDDEN_TYPES]) that predate the `*Port` suffix
 * convention.
 */
class ForbiddenPortInViewModel(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenPortInViewModel",
            severity = Severity.CodeSmell,
            description =
                "Feature/app classes must not take *Port constructor parameters or @Inject *Port properties. " +
                    "Inject *UseCase from :core:application instead.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)

        val path = klass.containingKtFile.virtualFilePath ?: return
        if (!EnclavePathFilters.isEnforced(path) || isAllowlistedFile(path)) {
            return
        }

        val className = klass.name ?: return

        val constructor = klass.primaryConstructor ?: return
        constructor.valueParameters.forEach { parameter ->
            val typeText = parameter.typeReference?.text ?: return@forEach
            if (!isForbiddenType(typeText)) {
                return@forEach
            }

            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(parameter),
                    message =
                        "Class `$className` must not depend on `$typeText`. " +
                            "Inject a *UseCase from :core:application instead. See contracts/ARCHITECTURE_RULES.md §4.4.",
                ),
            )
        }
    }

    // ENC-781: field injection (@Inject lateinit var) bypassed the
    // constructor-only check. Only member properties are visited here because
    // primary-constructor properties are KtParameters, not KtProperties, so
    // constructor injection is never double-reported. Local variables cannot
    // carry @Inject in idiomatic Kotlin and are ignored by requiring a class
    // parent via the enclosing declaration check below.
    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        if (property.parent !is org.jetbrains.kotlin.psi.KtClassBody) {
            return
        }
        if (!property.hasInjectAnnotation()) {
            return
        }
        val path = property.containingKtFile.virtualFilePath ?: return
        if (!EnclavePathFilters.isEnforced(path) || isAllowlistedFile(path)) {
            return
        }
        val typeText = property.typeReference?.text ?: return
        if (!isForbiddenType(typeText)) {
            return
        }
        val ownerName = (property.parent.parent as? KtClass)?.name ?: "Enclosing"
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(property),
                message =
                    "Class `$ownerName` must not field-inject `$typeText`. " +
                        "Inject a *UseCase from :core:application instead. See contracts/ARCHITECTURE_RULES.md §4.4.",
            ),
        )
    }

    private fun isAllowlistedFile(path: String): Boolean =
        ALLOWLISTED_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix, ignoreCase = true) }

    private fun isForbiddenType(typeText: String): Boolean {
        val simpleName = simpleTypeName(typeText)
        // Exempt infrastructure ports (ENC-22): logging is cross-cutting
        // telemetry, and the download orchestrator is the assisted,
        // session-scoped runtime its ViewModel exists to drive (ENC-21).
        // Neither is a repository/data-source port. ExceptionalFailurePort
        // joins them in ENC-281: telemetry emission facades are app-shell
        // mechanisms owned by the boundary, not outbound ports/use cases
        // (gospel observability profile), same family as LoggingPort.
        // LocalLoggingPort is the local-only half of LoggingPort (ENC-281
        // cycle break): same cross-cutting logging family, exempt for the
        // same reason.
        if (simpleName in EXEMPT_PORTS) {
            return false
        }
        return simpleName.endsWith(PORT_SUFFIX) || simpleName in LEGACY_FORBIDDEN_TYPES
    }

    private fun simpleTypeName(typeText: String): String =
        typeText
            .substringBefore('<')
            .trim()
            .trimEnd('?')
            .trim()
            .substringAfterLast('.')

    private fun KtProperty.hasInjectAnnotation(): Boolean =
        annotationEntries.any { entry ->
            entry.shortName?.asString() == "Inject" ||
                entry.typeReference?.text?.endsWith("Inject") == true
        }

    companion object {
        private const val PORT_SUFFIX = "Port"

        val EXEMPT_PORTS: Set<String> = setOf("LoggingPort", "LocalLoggingPort", "ModelDownloadOrchestratorPort", "ExceptionalFailurePort")

        // ENC-781 census: sanctioned app-shell files exempted by file (never
        // by type, so the legacy/*Port names stay forbidden everywhere else):
        //  - EnclaveApplication.kt: @HiltAndroidApp Application subclass is the
        //    :app composition root; Android cannot constructor-inject an
        //    Application, so Hilt field injection is its only mechanism and
        //    :app wiring ports is sanctioned by ARCHITECTURE_RULES.
        //  - OtelSdkInitializer.kt: app telemetry bootstrap; its
        //    AutomaticErrorTrackingGate is an ENC-281-family app-shell consent
        //    gate (same family as exempt ExceptionalFailurePort), consumed
        //    only here in :app.
        val ALLOWLISTED_FILE_SUFFIXES =
            listOf(
                "/EnclaveApplication.kt",
                "/OtelSdkInitializer.kt",
            )

        // ENC-781: legacy outbound-dependency types that predate the *Port
        // suffix convention; feature/app classes must route through use cases.
        val LEGACY_FORBIDDEN_TYPES: Set<String> =
            setOf(
                "AuthManager",
                "LiveVoiceSession",
                "SyncOrchestrator",
                "TransactionProvider",
                "ModelConfigProvider",
                "OnDeviceConversation",
                "PipelineStateSerializer",
                "ConversationExportParser",
                "AutomaticErrorTrackingGate",
            )
    }
}
