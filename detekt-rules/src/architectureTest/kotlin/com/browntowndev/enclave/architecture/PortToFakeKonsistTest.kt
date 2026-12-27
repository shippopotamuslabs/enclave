package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Port-to-Fake ratchet (ENC-904 slice 3): every outbound port in
 * the application-class modules (`:core:application` plus
 * `:core:telemetry-gate`) must have a matching fake in
 * `:core:support:testing`.
 *
 * Definitions (census-backed at introduction: 147 ports, 115 faked):
 * - Port: a top-level, non-sealed interface in the application-class
 *   modules (`:core:application` plus `:core:telemetry-gate`)
 *   `src/main` whose simple name ends with `Port` — the shared
 *   `ArchitectureTestSupport.isOutboundPort` definition
 *   `CoreArchitectureKonsistTest` also consumes for its
 *   `application/port/` slice (which still flags non-`Port` interfaces
 *   there). Nested interfaces (callbacks such as
 *   `FileDownloaderPort.ProgressCallback`) and sealed interfaces
 *   (event/state payload hierarchies, never outbound service
 *   contracts) stay out of scope; today every `*Port` interface lives
 *   under `port/`, so the census is identical either way.
 * - Matching fake: a top-level class **or object** in
 *   `:core:support:testing` `src/main` whose simple name starts with
 *   `Fake` and which directly lists the port as a supertype (resolved
 *   through the file's imports, so `FakeAuthManager : AuthManagerPort`
 *   counts even though the fake drops the `Port` suffix). A typealias
 *   supertype expands transitively to its port target. Indirect
 *   implementation (through another fake or a delegating wrapper) and
 *   constructor delegation do not count: a delegated supertype
 *   (`FakeFoo(delegate) : FooPort by delegate`) forwards to another
 *   implementation rather than providing a fake, so it is excluded via
 *   the shared `ArchitectureTestSupport.parentFqNamesOf`. Multiple
 *   fakes for one port are allowed. Fakes in test sources or other
 *   modules' test doubles do not count: this gate pins the shared
 *   `:core:support:testing` fake as the contract every port must ship,
 *   and several currently-pinned gaps have only module-local test
 *   doubles today.
 *
 * Ratchet: [ALLOWED_MISSING_PORTS] is the exact set of ports with no
 * matching fake, keyed by fully-qualified port name. Adding a port
 * without a fake fails; giving a pinned port a fake (or deleting/renaming
 * it) also fails until the stale entry is removed. Shrink the allowlist
 * as fakes land — never add to it without a ticket.
 */
class PortToFakeKonsistTest {
    // ENC-1173: TelemetryEventPort moved to :core:telemetry-gate, so the
    // port census covers both application-class modules (see
    // ArchitectureTestSupport.APPLICATION_CLASS_MODULES).
    private val applicationScope: KoScope by lazy {
        ArchitectureTestSupport.loadModuleScopes(
            ArchitectureTestSupport.APPLICATION_CLASS_MODULES,
            includeTestSources = false,
        )
    }
    private val testingScope: KoScope by lazy {
        ArchitectureTestSupport.loadModuleScope("core/support/testing", includeTestSources = false)
    }

    @Test
    fun `every outbound port has a matching fake in core support testing`() {
        val ports =
            applicationScope
                .interfaces(includeNested = false)
                .filter { iface -> ArchitectureTestSupport.isOutboundPort(iface) }
        assertTrue(
            ports.size >= 100,
            "Expected the outbound-port census to load, found ${ports.size}",
        )
        assertTrue(
            ports.any { iface -> iface.name == "ChatPort" },
            "Expected ChatPort among outbound ports",
        )
        assertTrue(
            ports.any { iface ->
                ArchitectureTestSupport.fqNameOf(iface) ==
                    "com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort"
            },
            "Expected TelemetryEventPort among outbound ports " +
                "(application-class census must include " +
                "${ArchitectureTestSupport.APPLICATION_CLASS_MODULE_LABEL})",
        )
        val portFqs = ports.map { iface -> ArchitectureTestSupport.fqNameOf(iface) }.toSet()

        val parentAliasTargets =
            ArchitectureTestSupport.parentTypeAliasTargets(applicationScope) +
                ArchitectureTestSupport.parentTypeAliasTargets(testingScope)
        val declaredFqNames =
            portFqs +
                parentAliasTargets.keys +
                testingScope
                    .classesAndObjects(includeNested = false, includeLocal = false)
                    .mapNotNull { decl -> decl.fullyQualifiedName }
                    .toSet()
        val fakedPortFqs =
            testingScope
                .classesAndObjects(includeNested = false, includeLocal = false)
                .filter { decl -> decl.isTopLevel && decl.name.startsWith("Fake") }
                .flatMap { decl ->
                    ArchitectureTestSupport.parentFqNamesOf(
                        decl = decl,
                        declaredFqNames = declaredFqNames,
                        aliasTargets = parentAliasTargets,
                        includeDelegatedParents = false,
                    )
                }
                .filter { fqName -> fqName in portFqs }
                .toSet()

        val missing = (portFqs - fakedPortFqs).sorted()
        assertEquals(
            ALLOWED_MISSING_PORTS.sorted(),
            missing,
            "Ports without a matching `Fake*` in `:core:support:testing` `src/main` " +
                "must equal the ratcheted allowlist exactly: a new entry means a new port " +
                "landed without a fake (add the fake, or pin it here with a ticket); a " +
                "missing entry means a pinned port gained a fake or disappeared (remove " +
                "the stale allowlist entry).",
        )
    }

    @Test
    fun `delegated supertypes are excluded while direct supertypes count`() {
        // Direct, generic, and constructor-call class supertypes count.
        assertTrue(!ArchitectureTestSupport.isDelegatedParentText("FooPort"))
        assertTrue(!ArchitectureTestSupport.isDelegatedParentText("FooPort<String>"))
        assertTrue(!ArchitectureTestSupport.isDelegatedParentText("BaseClass(\"a by b\")"))
        assertTrue(!ArchitectureTestSupport.isDelegatedParentText("Wrapper<Handler>(\"x\")"))
        // Delegation at depth zero does not count as a fake.
        assertTrue(ArchitectureTestSupport.isDelegatedParentText("FooPort by delegate"))
        assertTrue(ArchitectureTestSupport.isDelegatedParentText("FooPort<String> by delegate"))
        assertTrue(ArchitectureTestSupport.isDelegatedParentText("FooPort  by  delegate()"))
        // `by` inside a generic argument or a longer word is not delegation.
        assertTrue(!ArchitectureTestSupport.isDelegatedParentText("FooPort<ByThing>"))
        assertTrue(!ArchitectureTestSupport.isDelegatedParentText("FooPort bypass"))
        // Token extraction feeding resolution keeps the head type only.
        assertEquals("FooPort", ArchitectureTestSupport.parentTypeToken("FooPort by delegate"))
        assertEquals("FooPort", ArchitectureTestSupport.parentTypeToken("FooPort<String>("))
        assertEquals("BaseClass", ArchitectureTestSupport.parentTypeToken("BaseClass(1, 2)"))
        assertEquals("pkg.FooPort", ArchitectureTestSupport.parentTypeToken("pkg.FooPort"))
    }

    @Test
    fun `typealias supertypes expand transitively to their port`() {
        val portFq = "com.example.port.RealPort"
        val aliasFq = "com.example.port.PortAlias"
        val chainedFq = "com.example.fake.ChainedAlias"
        val declared = setOf(portFq, aliasFq, chainedFq)
        val noImports = ArchitectureTestSupport.FileImports(emptyMap(), emptySet())
        fun alias(fqName: String, targetText: String) =
            ArchitectureTestSupport.ParentTypeAliasTarget(
                targetText = targetText,
                packageName = fqName.substringBeforeLast('.'),
                imports = noImports,
            )
        val aliasTargets =
            mapOf(
                aliasFq to alias(aliasFq, "RealPort"),
                chainedFq to alias(chainedFq, "com.example.port.PortAlias<String>"),
            )
        // One hop, chained hop through a generic target, and pass-through.
        assertEquals(
            portFq,
            ArchitectureTestSupport.expandParentTypeAlias(aliasFq, aliasTargets, declared),
        )
        assertEquals(
            portFq,
            ArchitectureTestSupport.expandParentTypeAlias(chainedFq, aliasTargets, declared),
        )
        assertEquals(
            portFq,
            ArchitectureTestSupport.expandParentTypeAlias(portFq, aliasTargets, declared),
        )
        assertEquals(
            null,
            ArchitectureTestSupport.expandParentTypeAlias(null, aliasTargets, declared),
        )
        // A cycle terminates instead of looping, stopping at the repeat.
        val cyclic =
            mapOf(
                "com.example.A" to alias("com.example.A", "B"),
                "com.example.B" to alias("com.example.B", "A"),
            )
        assertEquals(
            "com.example.A",
            ArchitectureTestSupport.expandParentTypeAlias("com.example.A", cyclic, declared + cyclic.keys),
        )
        // Alias target extraction mirrors `typealias Name = Target`.
        assertEquals(
            "RealPort<String>",
            ArchitectureTestSupport.extractTypeAliasTargetText("typealias P = RealPort<String>"),
        )
        assertEquals(
            null,
            ArchitectureTestSupport.extractTypeAliasTargetText("class FakePort"),
        )
    }

    @Test
    fun `outbound port definition requires top level non sealed Port suffix`() {
        assertTrue(ArchitectureTestSupport.isOutboundPortName("ChatPort", isTopLevel = true, hasSealedModifier = false))
        // Nested callbacks and sealed payloads stay out of scope.
        assertTrue(!ArchitectureTestSupport.isOutboundPortName("ProgressCallback", isTopLevel = false, hasSealedModifier = false))
        assertTrue(!ArchitectureTestSupport.isOutboundPortName("SealedPort", isTopLevel = true, hasSealedModifier = true))
        // Non-Port support types under port/ are Core's slice, not ports here.
        assertTrue(!ArchitectureTestSupport.isOutboundPortName("StudioMediaId", isTopLevel = true, hasSealedModifier = false))
    }

    private companion object {
        /**
         * Exact-set ratcheted allowlist of ports with no matching
         * `Fake*` in `:core:support:testing` `src/main` (32 at ENC-904
         * slice 3 census: 115 of 147 ports faked). Several gaps have
         * module-local test doubles today; those still count as gaps
         * here until the shared fake lands.
         */
        private val ALLOWED_MISSING_PORTS: Set<String> =
            setOf(
                "com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort",
                "com.browntowndev.enclave.application.port.cloud.CloudStoragePort",
                "com.browntowndev.enclave.application.port.docgen.DocumentGeneratorPort",
                "com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort",
                "com.browntowndev.enclave.application.port.download.FileDownloaderPort",
                "com.browntowndev.enclave.application.port.download.ModelUrlProviderPort",
                "com.browntowndev.enclave.application.port.inference.AgentLoopPort",
                "com.browntowndev.enclave.application.port.inference.AgentPolicyPort",
                "com.browntowndev.enclave.application.port.inference.ArtifactToolExecutorPort",
                "com.browntowndev.enclave.application.port.inference.ChatTitleGeneratorPort",
                "com.browntowndev.enclave.application.port.inference.ConversationManagerPort",
                "com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort",
                "com.browntowndev.enclave.application.port.inference.LlamaEnginePort",
                "com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort",
                "com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort",
                "com.browntowndev.enclave.application.port.inference.PipelineExecutorPort",
                "com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort",
                "com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort",
                "com.browntowndev.enclave.application.port.inference.ToolStreamGatePort",
                "com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort",
                "com.browntowndev.enclave.application.port.media.LiveVoicePort",
                "com.browntowndev.enclave.application.port.media.LiveVoiceSessionPort",
                "com.browntowndev.enclave.application.port.media.RealtimeAudioCapturePort",
                "com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort",
                "com.browntowndev.enclave.application.port.media.StudioGenerationDispatcherPort",
                "com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort",
                "com.browntowndev.enclave.application.port.profile.ProfileExportStoragePort",
                "com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort",
                "com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort",
                "com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort",
            )
    }
}
