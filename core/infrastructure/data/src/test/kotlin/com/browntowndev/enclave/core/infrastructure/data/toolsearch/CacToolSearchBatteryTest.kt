package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * ENC-396 discovery battery: fixed capability queries through the real
 * ToolSearchResolverCore over a coding-family catalog built from the actual
 * ToolDefinition descriptions (the same entries the preparer ships). Every
 * query must activate its expected tool at the shipped thresholds
 * (TAU_BM25 1.5 / TAU_EMBED 0.55, domain ToolSearchThresholds) — a threshold
 * change requires before/after scores recorded on ENC-396. Resolution and
 * assertion plumbing live in [ToolSearchBatteryHarness].
 */
class CacToolSearchBatteryTest {
    private val harness =
        ToolSearchBatteryHarness(
            ToolDefinition.ALL_TOOLS.filter { it.name in CODING_NAMES },
        )

    @Test
    fun `bm25 battery queries activate the expected coding tool`() =
        runTest {
            harness.assertBm25Cases(BM25_CASES)
        }

    @Test
    fun `embedding battery queries activate the expected coding tool via fallback`() =
        runTest {
            harness.assertEmbeddingCases(EMBEDDING_CASES)
        }

    private companion object {
        val CODING_NAMES = ToolDefinition.CODING_TOOL_NAME_SET

        val BM25_CASES =
            listOf(
                // ENC-974 named discovery query, shared with the prompt hint via
                // ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY — the hint sends
                // the model here first.
                ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY to ToolDefinition.START_CODING_SESSION.name,
                "run a shell command return stdout stderr exit code" to ToolDefinition.RUN_COMMAND.name,
                "read a text file from the workspace relative path" to ToolDefinition.READ_FILE.name,
                "write a text file creating or replacing its contents" to ToolDefinition.WRITE_FILE.name,
                "replace old_text with new_text exact match in a file" to ToolDefinition.EDIT_FILE.name,
                "list background processes process ids status" to ToolDefinition.LIST_PROCESSES.name,
                "read the captured output log of a background process" to ToolDefinition.READ_PROCESS_LOG.name,
                "terminate a background process by process_id" to ToolDefinition.KILL_PROCESS.name,
                "current coding session status recover after context loss" to ToolDefinition.CODING_SESSION_STATUS.name,
                "set the todo list full replacement task strings" to ToolDefinition.SET_CODING_TODOS.name,
                "stop the remote coding session tear down the sandbox" to ToolDefinition.STOP_CODING_SESSION.name,
                // ENC-971 natural phrasings (user vocabulary, BM25 at shipped thresholds)
                "use the cloud coding environment to test something" to ToolDefinition.START_CODING_SESSION.name,
                "start a session in the Enclave environment" to ToolDefinition.START_CODING_SESSION.name,
                "run a build in a sandbox" to ToolDefinition.RUN_COMMAND.name,
                "check on my remote coding session" to ToolDefinition.CODING_SESSION_STATUS.name,
                "what environments do I have" to ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
                "list my coding projects" to ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
                "list coding environments" to ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
            )

        val EMBEDDING_CASES =
            listOf(
                "execute instructions distantly" to ToolDefinition.RUN_COMMAND.name,
                "view a document inside the repository" to ToolDefinition.READ_FILE.name,
                "checklist items pending" to ToolDefinition.SET_CODING_TODOS.name,
            )
    }
}
