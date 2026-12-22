package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Port-to-Fake ratchet (ENC-904 slice 3): every outbound port in
 * `:core:application` must have a matching fake in `:core:support:testing`.
 *
 * Definitions (census-backed at introduction: 147 ports, 115 faked):
 * - Port: a top-level, non-sealed interface in `:core:application`
 *   `src/main` whose simple name ends with `Port`. Nested interfaces
 *   (callbacks such as `FileDownloaderPort.ProgressCallback`) and sealed
 *   interfaces (event/state payload hierarchies, never outbound service
 *   contracts) stay out of scope — the same definition
 *   `CoreArchitectureKonsistTest` uses for its `application/port/` slice;
 *   today every `*Port` interface lives under `port/`, so the census is
 *   identical either way.
 * - Matching fake: a top-level class **or object** in
 *   `:core:support:testing` `src/main` whose simple name starts with
 *   `Fake` and which directly lists the port as a supertype (resolved
 *   through the file's imports, so `FakeAuthManager : AuthManagerPort`
 *   counts even though the fake drops the `Port` suffix). Indirect
 *   implementation (through another fake or a delegating wrapper) and
 *   constructor delegation do not count. Multiple fakes for one port are
 *   allowed. Fakes in test sources or other modules' test doubles do not
 *   count: this gate pins the shared `:core:support:testing` fake as the
 *   contract every port must ship, and several currently-pinned gaps have
 *   only module-local test doubles today.
 *
 * Ratchet: [ALLOWED_MISSING_PORTS] is the exact set of ports with no
 * matching fake, keyed by fully-qualified port name. Adding a port
 * without a fake fails; giving a pinned port a fake (or deleting/renaming
 * it) also fails until the stale entry is removed. Shrink the allowlist
 * as fakes land — never add to it without a ticket.
 */
class PortToFakeKonsistTest {
    private val applicationScope: KoScope by lazy {
        ArchitectureTestSupport.loadModuleScope("core/application", includeTestSources = false)
    }
    private val testingScope: KoScope by lazy {
        ArchitectureTestSupport.loadModuleScope("core/support/testing", includeTestSources = false)
    }

    @Test
    fun `every outbound port has a matching fake in core support testing`() {
        val ports =
            applicationScope
                .interfaces(includeNested = false)
                .filter { iface -> iface.isTopLevel && !iface.hasSealedModifier }
                .filter { iface -> iface.name.endsWith("Port") }
        assertTrue(
            ports.size >= 100,
            "Expected the outbound-port census to load, found ${ports.size}",
        )
        assertTrue(
            ports.any { iface -> iface.name == "ChatPort" },
            "Expected ChatPort among outbound ports",
        )
        val portFqs = ports.map { iface -> ArchitectureTestSupport.fqNameOf(iface) }.toSet()

        val declaredFqNames =
            portFqs +
                testingScope
                    .classesAndObjects(includeNested = false, includeLocal = false)
                    .mapNotNull { decl -> decl.fullyQualifiedName }
                    .toSet()
        val fakedPortFqs =
            testingScope
                .classesAndObjects(includeNested = false, includeLocal = false)
                .filter { decl -> decl.isTopLevel && decl.name.startsWith("Fake") }
                .flatMap { decl -> parentFqNamesOf(decl, declaredFqNames) }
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

    private fun parentFqNamesOf(
        decl: KoClassAndInterfaceAndObjectDeclaration,
        declaredFqNames: Set<String>,
    ): List<String> {
        val packageName = decl.containingFile.packagee?.name.orEmpty()
        val imports = ArchitectureTestSupport.cachedFileImports(decl.containingFile)
        return decl.parents().mapNotNull { parent ->
            val raw =
                parent.text
                    .substringBefore('(')
                    .substringBefore('<')
                    .trim()
                    .split(Regex("\\s+"))
                    .firstOrNull()
                    .orEmpty()
            if (raw.isEmpty()) {
                null
            } else {
                ArchitectureTestSupport.resolveTypeToken(raw, packageName, imports, declaredFqNames)
            }
        }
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
                "com.browntowndev.enclave.application.port.download.HashingPort",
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
                "com.browntowndev.enclave.application.port.security.BiometricCipherPort",
                "com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort",
            )
    }
}
