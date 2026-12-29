package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
import com.browntowndev.enclave.core.testing.FakeLivingPublishGatePort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.cac.CacStateMigrations
import com.browntowndev.enclave.domain.model.cac.PublishGateFailureReason
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Witcher scenario (ENC-1096): v1 living doc with saved checkbox state,
 * v2 renames the state key. Only a declared migration publishes.
 */
class IngestLibraryItemPublishGateTest {
    private val itemPort = FakeLibraryItemPort()
    private val statePort = FakeLibraryItemStatePort()
    private val gatePort = FakeLivingPublishGatePort()
    private val useCase = IngestLibraryItemUseCase(itemPort, TestClock(NOW), gatePort, statePort)

    init {
        itemPort.atomicStatePort = statePort
    }

    @Test
    fun invokeWithOutcome_renameWithDeclaredMigrationPublishesRenamedState() =
        runTest {
            seedV1()
            val outcome =
                useCase.invokeWithOutcome(
                    v2Request(migrations = CacStateMigrations(renames = mapOf("discovered" to "met"))),
                )

            assertTrue(outcome is LibraryIngestOutcome.Kept, outcome.toString())
            val kept = (outcome as LibraryIngestOutcome.Kept).item
            assertEquals(V1_ID, kept.id)
            assertEquals("file:///v2.html", kept.localUri)
            assertEquals(2, kept.schemaVersion)
            assertTrue(kept.stateSchemaJson?.contains("\"met\"") == true)
            assertEquals("""{"level":1,"met":true,"name":"Ciri"}""", canonical(statePort.getState(V1_ID)?.stateJson))
        }

    @Test
    fun invokeWithOutcome_renameWithoutMigrationFailsAndLeavesV1Untouched() =
        runTest {
            seedV1()
            val outcome = useCase.invokeWithOutcome(v2Request(migrations = null))

            assertTrue(outcome is LibraryIngestOutcome.GateFailed, outcome.toString())
            val failed = outcome as LibraryIngestOutcome.GateFailed
            assertEquals(V1_ID, failed.existingItemId)
            assertTrue(failed.reasons.any { it.reason == PublishGateFailureReason.UNMIGRATED_STATE_KEY }, failed.toString())
            assertEquals(v1Item(), itemPort.getItemById(V1_ID))
            assertEquals(V1_STATE, statePort.getState(V1_ID)?.stateJson)
        }

    @Test
    fun invokeWithOutcome_loadErrorFailsAndLeavesV1Untouched() =
        runTest {
            seedV1()
            gatePort.loadErrors = listOf("TypeError: broken")
            val outcome =
                useCase.invokeWithOutcome(
                    v2Request(migrations = CacStateMigrations(renames = mapOf("discovered" to "met"))),
                )

            assertTrue(outcome is LibraryIngestOutcome.GateFailed, outcome.toString())
            val failed = outcome as LibraryIngestOutcome.GateFailed
            assertTrue(failed.reasons.any { it.reason == PublishGateFailureReason.LOAD_ERROR }, failed.toString())
            assertEquals(v1Item(), itemPort.getItemById(V1_ID))
            assertEquals(V1_STATE, statePort.getState(V1_ID)?.stateJson)
        }

    @Test
    fun invokeWithOutcome_newLivingDocSeedsStateFromSchemaDefaults() =
        runTest {
            val outcome = useCase.invokeWithOutcome(v2Request(migrations = null, replacesId = null))

            assertTrue(outcome is LibraryIngestOutcome.Kept, outcome.toString())
            val kept = (outcome as LibraryIngestOutcome.Kept).item
            assertEquals("""{"level":1,"met":false,"name":""}""", canonical(statePort.getState(kept.id)?.stateJson))
            assertEquals(2, kept.schemaVersion)
        }

    @Test
    fun invokeWithOutcome_rejectedStateWritePublishesNothing() =
        runTest {
            seedV1()
            itemPort.stateWriteRejected = true
            val outcome =
                useCase.invokeWithOutcome(
                    v2Request(migrations = CacStateMigrations(renames = mapOf("discovered" to "met"))),
                )

            assertTrue(outcome is LibraryIngestOutcome.GateFailed, outcome.toString())
            val failed = outcome as LibraryIngestOutcome.GateFailed
            assertTrue(
                failed.reasons.any { it.reason == PublishGateFailureReason.STATE_WRITE_REJECTED },
                failed.toString(),
            )
            assertEquals(v1Item(), itemPort.getItemById(V1_ID))
            assertEquals(V1_STATE, statePort.getState(V1_ID)?.stateJson)
        }

    @Test
    fun invokeWithOutcome_docgenReplaceOfLivingDocWithoutHtmlFailsClosed() =
        runTest {
            seedV1()
            val outcome =
                useCase.invokeWithOutcome(
                    LibraryIngestRequest(
                        id = "docgen-1",
                        replacesItemId = V1_ID,
                        title = "Witcher Journal",
                        mimeType = "text/html",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
                        documentJson = """{"title":"Witcher Journal"}""",
                    ),
                )

            assertTrue(outcome is LibraryIngestOutcome.GateFailed, outcome.toString())
            val failed = outcome as LibraryIngestOutcome.GateFailed
            assertTrue(failed.reasons.any { it.reason == PublishGateFailureReason.SCHEMA_MISSING }, failed.toString())
            assertEquals(v1Item(), itemPort.getItemById(V1_ID))
            assertEquals(V1_STATE, statePort.getState(V1_ID)?.stateJson)
        }

    private suspend fun seedV1() {
        itemPort.seed(v1Item())
        statePort.saveState(LibraryItemState(V1_ID, V1_STATE, updatedAtMillis = 100L))
    }

    private fun v1Item(): LibraryItem =
        LibraryItem(
            id = V1_ID,
            title = "Witcher Journal",
            mimeType = "text/html",
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 10L,
            modifiedAt = 20L,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "sess-1"),
            localUri = "file:///v1.html",
            stateSchemaJson = V1_SCHEMA,
            schemaVersion = 1,
            schemaHash = "v1-hash",
        )

    private fun v2Request(
        migrations: CacStateMigrations?,
        replacesId: String? = V1_ID,
    ): LibraryIngestRequest =
        LibraryIngestRequest(
            id = replacesId,
            replacesItemId = replacesId,
            title = "Witcher Journal",
            mimeType = "text/html",
            segment = LibrarySegment.DOCUMENTS,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "sess-2"),
            localUri = "file:///v2.html",
            contentHash = "v2-hash",
            schemaVersion = 2,
            htmlText = V2_HTML,
            stateMigrations = migrations,
        )

    private fun canonical(stateJson: String?): String {
        val element = kotlinx.serialization.json.Json.parseToJsonElement(stateJson.orEmpty())
        val obj = element as kotlinx.serialization.json.JsonObject
        return obj.entries.sortedBy { it.key }.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
    }

    private companion object {
        const val NOW: Long = 5_000L
        const val V1_ID: String = "witcher-doc"
        const val V1_STATE: String = """{"discovered":true,"name":"Ciri"}"""
        const val V1_SCHEMA: String =
            """{"version":1,"keys":{"discovered":{"type":"boolean","default":false},"name":{"type":"string","default":""}}}"""
        const val V2_HTML: String =
            "<!DOCTYPE html><html><head>" +
                "<script type=\"application/json\" data-cac-state-schema>" +
                "{\"version\":2,\"keys\":{\"met\":{\"type\":\"boolean\",\"default\":false}," +
                "\"name\":{\"type\":\"string\",\"default\":\"\"},\"level\":{\"type\":\"number\",\"default\":1}}}" +
                "</script></head><body><script>const s = window.CACBridge.getState();" +
                "document.title = s.name;</script></body></html>"
    }
}
