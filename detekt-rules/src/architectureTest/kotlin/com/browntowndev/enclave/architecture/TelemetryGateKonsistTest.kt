package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Telemetry-gate ratchet (ENC-1173 slice 3): no class, interface,
 * or top-level file property outside the gate module
 * (`:core:telemetry-gate`) may hold a `TelemetryEventPort`
 * dependency, so `emitOperationOutcome` stays reachable only through
 * `EmitOperationOutcomeUseCase` inside the gate (slice 2 sealed the
 * port method behind `OperationOutcomePass`; this guard stops new
 * holders from appearing outside it).
 *
 * Query shape (the ticket's definition): a class **constructor
 * parameter** (primary or secondary), or a **property** of a class,
 * object, companion object, or interface, or a **top-level file
 * property**, whose declared type resolves to
 * `TelemetryEventPort` (nullability and annotations ignored; every
 * type token in the declared type is inspected, including generic
 * arguments, and written names are resolved through the file's
 * imports and expanded through typealiases, so an import alias, a
 * typealias spelling, a generic-wrapped spelling such as
 * `Provider<TelemetryEventPort>`, or a fully-qualified spelling
 * counts too). A typealias expands by token-inspecting its target
 * text (generic arguments included, nullability stripped)
 * transitively, so `typealias P = Provider<TelemetryEventPort>` and
 * `typealias P = TelemetryEventPort?` count too. A property with no
 * declared type (inferred) is checked by token-inspecting its
 * initializer/delegate/getter text through the same import
 * resolution: a
 * token resolving to the port (casts and generic arguments
 * included), or a dotted token whose trailing segment is the port
 * name in a file that imports the port, counts. A top-level
 * property holder is keyed in the ratchet set by its qualified
 * name: the file's package plus the property name. Scope: every
 * production `src/main` source in the repo — the shared
 * [ArchitectureTestSupport.loadProductionScope] walk (app shell, every
 * core child/grandchild, every feature module) unioned, for this
 * census only, with `:local-image-gen-android` main sources via
 * [ArchitectureTestSupport.loadModuleScope] (the shared walk itself
 * is unchanged) — minus the gate module itself. Test sources are
 * out of scope: fakes and test doubles hold the port legitimately.
 * The text resolution lives in [TelemetryGateDetector]; this class
 * owns only scope loading and the census.
 *
 * Shapes that are NOT constructor/property dependencies, and so stay
 * out of this query by definition (census-backed at introduction):
 * - implementing the port: `TelemetryEventRepositoryImpl`
 *   (`:core:infrastructure:data`) and `FakeTelemetryEventPort`
 *   (`:core:support:testing`) declare it as a supertype;
 * - binding it: `DataModule.provideTelemetryEventPort`
 *   (`:core:infrastructure:data`) and
 *   `DataModule.bindTelemetryEventPort` (`:app`) declare it as a
 *   function return type;
 * - receiving it: the `TelemetryEventPort?.emitInferenceExecutionOutcome`
 *   extension (`InferenceOutcomeTelemetry`) and
 *   `TelemetryEventPort?.emitToolExecutionOutcome` extension
 *   (`ToolOutcomeTelemetry`) are extension receivers, and
 *   `emitProviderExecutionMetrics` takes it as a plain function
 *   parameter. None of these store the port in a class, interface,
 *   or top-level property. (Interfaces and top-level properties ARE
 *   in the query — a property declared on either counts — but no
 *   existing shape above is one, and the census at introduction
 *   found no interface or top-level holder in production sources.)
 *
 * Ratchet: the actual holder set must equal [EXPECTED_HOLDERS]
 * exactly. Adding a holder (e.g. injecting the port into a feature
 * class) fails until the list is updated deliberately with a reason;
 * removing or migrating a pinned holder also fails until its stale
 * entry is removed. Shrink the list as holders migrate to
 * `EmitOperationOutcomeUseCase` or another narrow port — never add
 * to it without a ticket.
 *
 * Deviation from the ticket's "exactly two exceptions" (the impl and
 * the `DataModule` binding): those two are supertype/return-type
 * shapes this query never flags. The census found five pre-existing
 * sanctioned constructor/property holders of the port's other
 * methods (`emitInferenceOutcome`, `emitToolOutcome`,
 * `emitProviderMetric`) in `:core:infrastructure:*`; they are pinned
 * below rather than refactored to fit two exceptions. No pinned
 * holder calls `emitOperationOutcome` (verified by census: only
 * `EmitOperationOutcomeUseCase` inside the gate calls it outside the
 * port implementations).
 */
class TelemetryGateKonsistTest {
    @Test
    fun `only pinned holders outside the telemetry gate declare a TelemetryEventPort dependency`() {
        // Test-local union (ENC-1173 slice 3 review): the shared
        // production walk covers app/core/feature only, so the
        // `:local-image-gen-android` main sources join this census
        // through its own module scope. The shared walk is unchanged,
        // so sibling gates keep their exact blast radius; the module
        // depends only on `:core:domain`, so the pinned set below
        // must stay the same five holders.
        val scope =
            ArchitectureTestSupport.loadProductionScope() +
                ArchitectureTestSupport.loadModuleScope("local-image-gen-android", includeTestSources = false)
        val allDecls = ArchitectureTestSupport.allDeclarations(scope)
        val declaredFqNames = ArchitectureTestSupport.declaredFqNames(scope, allDecls)
        // Sanity: the census really loaded, gate module included, so an
        // empty holder set below can never pass by accident.
        assertTrue(
            TelemetryGateDetector.PORT_FQ_NAME in declaredFqNames,
            "Expected TelemetryEventPort in the production scope",
        )
        assertTrue(
            scope.files.any { file ->
                ArchitectureTestSupport.relativePath(file).startsWith("local-image-gen-android/src/main/")
            },
            "Expected :local-image-gen-android main sources in the census scope",
        )
        assertTrue(
            allDecls.any { decl -> decl.name == "EmitOperationOutcomeUseCase" },
            "Expected EmitOperationOutcomeUseCase in the production scope " +
                "(the gate module must be part of the loaded census)",
        )

        val aliasTargets = ArchitectureTestSupport.typeAliasTargets(scope)
        fun outsideGate(file: KoFileDeclaration): Boolean =
            !ArchitectureTestSupport.relativePath(file).startsWith(GATE_MODULE_PREFIX)

        val classHolders =
            scope
                .classes()
                .filter { decl -> outsideGate(decl.containingFile) }
                .filter { decl -> decl.declaresTelemetryEventPortDependency(declaredFqNames, aliasTargets) }
                .map { decl -> ArchitectureTestSupport.fqNameOf(decl) }
        // Objects and companion objects have no constructors; a
        // TelemetryEventPort property on either is a holder too.
        val objectHolders =
            (scope.objects() + scope.companionObjects())
                .filter { decl -> outsideGate(decl.containingFile) }
                .filter { decl ->
                    decl.declaresTelemetryEventPortProperty(
                        resolutionContext(decl.containingFile, declaredFqNames, aliasTargets),
                    )
                }
                .map { decl -> decl.fullyQualifiedName ?: decl.name }
        // An interface outside the gate that declares a
        // TelemetryEventPort property is a holder too, keyed by the
        // interface's fully-qualified name like a class.
        val interfaceHolders =
            scope
                .interfaces()
                .filter { decl -> outsideGate(decl.containingFile) }
                .filter { decl ->
                    decl.declaresTelemetryEventPortProperty(
                        resolutionContext(decl.containingFile, declaredFqNames, aliasTargets),
                    )
                }
                .map { decl -> ArchitectureTestSupport.fqNameOf(decl) }
        // A top-level (file) property storing the port is a holder
        // too, keyed by its qualified name (file package + property
        // name), since a file property has no containing declaration
        // to name it after.
        val topLevelPropertyHolders =
            scope
                .files
                .filter { file -> outsideGate(file) }
                .flatMap { file ->
                    val context = resolutionContext(file, declaredFqNames, aliasTargets)
                    file
                        .properties(includeNested = false)
                        .filter { it.isTopLevel }
                        .filter { property -> propertyResolvesToPort(property, context) }
                }
                .map { property -> topLevelPropertyKey(property) }
        val holders = (classHolders + objectHolders + interfaceHolders + topLevelPropertyHolders).distinct().sorted()

        assertEquals(
            EXPECTED_HOLDERS.sorted(),
            holders,
            "Classes, interfaces, and top-level properties outside `:core:telemetry-gate` " +
                "declaring a `TelemetryEventPort` constructor-parameter/property dependency " +
                "in `src/main` must equal the " +
                "ratcheted set exactly: a new entry means a new holder landed outside the " +
                "gate (route through `EmitOperationOutcomeUseCase`, or pin it in " +
                "`EXPECTED_HOLDERS` with a reason and a ticket); a missing entry means a " +
                "pinned holder was removed or migrated (delete its stale entry).",
        )
    }

    /** Resolution inputs of [file], built once per file/class at this Konsist boundary. */
    private fun resolutionContext(
        file: KoFileDeclaration,
        declaredFqNames: Set<String>,
        aliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget>,
    ): TelemetryResolutionContext =
        TelemetryResolutionContext(
            packageName = file.packagee?.name.orEmpty(),
            imports = ArchitectureTestSupport.cachedFileImports(file),
            declaredFqNames = declaredFqNames,
            aliasTargets = aliasTargets,
        )

    private fun KoClassDeclaration.declaresTelemetryEventPortDependency(
        declaredFqNames: Set<String>,
        aliasTargets: Map<String, ArchitectureTestSupport.TypeAliasTarget>,
    ): Boolean {
        val context = resolutionContext(containingFile, declaredFqNames, aliasTargets)
        val constructorParamTypes = constructors.flatMap { ctor -> ctor.parameters }
        if (
            constructorParamTypes.any { param ->
                TelemetryGateDetector.typeResolvesToPort(param.type.text, context)
            }
        ) {
            return true
        }
        return declaresTelemetryEventPortProperty(context)
    }

    private fun KoClassAndInterfaceAndObjectDeclaration.declaresTelemetryEventPortProperty(
        context: TelemetryResolutionContext,
    ): Boolean {
        // includeNested = false: a nested class/object/companion is
        // censused under its own name, not its outer declaration.
        return properties(includeNested = false).any { property ->
            propertyResolvesToPort(property, context)
        }
    }

    /**
     * Extracts [property]'s plain texts and delegates the resolution
     * to [TelemetryGateDetector.propertyResolvesToPort]: an extension
     * property never counts through its receiver type, a
     * declared-type property also counts through an anonymous object
     * in its initializer/getter/delegate, and a property with no
     * declared type (extension properties included) falls back to
     * the initializer token scan.
     */
    private fun propertyResolvesToPort(
        property: KoPropertyDeclaration,
        context: TelemetryResolutionContext,
    ): Boolean {
        return TelemetryGateDetector.propertyResolvesToPort(
            texts =
                TelemetryGateDetector.PropertyTexts(
                    propertyName = property.name,
                    isExtension = property.isExtension,
                    fullText = property.text,
                    valueText = property.value,
                    getterText = if (property.hasGetter) property.getter?.text else null,
                    hasDelegate = property.delegateName != null,
                    receiverText = property.receiverType?.text,
                    declaredTypeText = property.type?.text,
                ),
            context = context,
        )
    }

    /** Qualified name of a top-level property: file package + property name. */
    private fun topLevelPropertyKey(property: KoPropertyDeclaration): String {
        val packageName = property.containingFile.packagee?.name.orEmpty()
        return if (packageName.isEmpty()) property.name else "$packageName.${property.name}"
    }

    private companion object {
        /** Repo-relative prefix of the gate module's main sources. */
        private const val GATE_MODULE_PREFIX = "core/telemetry-gate/src/main/"

        /**
         * Exact-set ratchet of the holders outside
         * `:core:telemetry-gate` (classes, interfaces, objects, and
         * top-level properties) that declare a `TelemetryEventPort`
         * constructor-parameter/property dependency in `src/main`
         * (5 at the ENC-1173 slice 3 census). Each entry names the
         * port methods the holder reaches and why it must keep the
         * port directly. None of them calls `emitOperationOutcome`.
         */
        private val EXPECTED_HOLDERS: Set<String> =
            setOf(
                // Forwards the port into RustLoopWrapperFactory, which
                // hands it to RustLoopInferenceService for
                // emitInferenceOutcome/emitProviderMetric; operation
                // outcomes go through EmitOperationOutcomeUseCase.
                "com.browntowndev.enclave.core.infrastructure.inference.InferenceFactoryImpl",
                // Passes the port into RustLoopInferenceService (same
                // inference/provider-metric path as above).
                "com.browntowndev.enclave.core.infrastructure.inference.RustLoopWrapperFactory",
                // Calls the emitInferenceExecutionOutcome extension
                // (emitInferenceOutcome + emitProviderMetric) for each
                // Rust-loop inference execution.
                "com.browntowndev.enclave.core.infrastructure.inference.RustLoopInferenceService",
                // Calls the emitToolExecutionOutcome extension
                // (emitToolOutcome) for composite tool executions.
                "com.browntowndev.enclave.core.infrastructure.data.repository.CompositeToolExecutor",
                // Calls the emitToolExecutionOutcome extension
                // (emitToolOutcome) for web-search tool executions.
                "com.browntowndev.enclave.core.infrastructure.data.repository.SearchToolExecutorImpl",
            )
    }
}
