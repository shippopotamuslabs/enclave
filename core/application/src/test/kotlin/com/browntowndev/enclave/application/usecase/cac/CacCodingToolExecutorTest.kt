package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.CodingSessionStatusParams
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ListProcessesParams
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CacCodingToolExecutorTest {
    private lateinit var sessionPort: FakeCacSessionPort
    private lateinit var bindingStore: FakeCacChatBindingStorePort
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var executor: CacCodingToolExecutor

    @BeforeEach
    fun setup() {
        sessionPort = FakeCacSessionPort()
        bindingStore = FakeCacChatBindingStorePort()
        settingsPort = FakeSettingsPort()
        executor = CacCodingToolExecutor(sessionPort, bindingStore, settingsPort)
    }

    private fun configure() {
        settingsPort.seed(
            SettingsData(
                cacConfig = CacConfig(daemonUrl = "https://daemon.example.com"),
                cacPasswordPresent = true,
            ),
        )
    }

    private suspend fun bindActive(status: CacSessionStatus = CacSessionStatus.RUNNING) {
        sessionPort.seedState(
            CacSessionState(
                sessionId = SESSION_ID,
                status = status,
                environment = "default",
                project = "default",
                provider = "local",
            ),
        )
        bindingStore.upsert(
            CacChatBinding(
                chatId = CHAT_ID,
                sessionId = SESSION_ID,
                daemonUrl = "https://daemon.example.com",
                environment = "default",
                project = "default",
                status = status,
            ),
        )
    }

    private fun request(
        toolName: String,
        params: ToolParameters?,
    ): ToolCallRequest =
        ToolCallRequest(
            toolName = toolName,
            argumentsJson = "{}",
            provider = "test",
            modelType = ModelType.FAST,
            chatId = ChatId(CHAT_ID),
            parameters = params,
        )

    private fun jsonOf(resultJson: String): JsonObject = Json.parseToJsonElement(resultJson).jsonObject

    private fun JsonObject.string(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.int(name: String): Int? = this[name]?.jsonPrimitive?.intOrNull

    private fun JsonObject.bool(name: String): Boolean? = this[name]?.jsonPrimitive?.contentOrNull?.toBoolean()

    @Test
    fun `run_command completed shapes exit code and streams`() =
        runTest {
            configure()
            bindActive()
            sessionPort.execOutcomes.addLast(CacExecOutcome.Completed(stdout = "hello\n", stderr = "", exitCode = 0))
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            val json = jsonOf(result.resultJson)
            assertEquals(0, json.int("exit_code"))
            assertEquals("hello\n", json.string("stdout"))
            assertEquals(false, json.bool("truncated"))
            assertEquals(0, json.int("omitted_chars"))
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `run_command non-zero exit is data not an error`() =
        runTest {
            configure()
            bindActive()
            sessionPort.execOutcomes.addLast(CacExecOutcome.Completed(stdout = "", stderr = "boom", exitCode = 3))
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "false")))
            val json = jsonOf(result.resultJson)
            assertEquals(3, json.int("exit_code"))
            assertEquals("boom", json.string("stderr"))
            assertEquals(null, json.string("error"))
        }

    @Test
    fun `run_command background returns process id only`() =
        runTest {
            configure()
            bindActive()
            val result =
                executor.execute(
                    request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "sleep 5", background = true)),
                )
            val json = jsonOf(result.resultJson)
            assertEquals(true, json.bool("background"))
            assertTrue(json.string("process_id")?.startsWith("fake-process") == true, result.resultJson)
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `run_command caps long output head and tail with marker`() =
        runTest {
            configure()
            bindActive()
            sessionPort.execOutcomes.addLast(
                CacExecOutcome.Completed(stdout = "a".repeat(4_000) + "b".repeat(4_000), stderr = "", exitCode = 0),
            )
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "big")))
            val json = jsonOf(result.resultJson)
            val stdout = json.string("stdout").orEmpty()
            assertEquals(true, json.bool("truncated"))
            assertEquals(2_000, json.int("omitted_chars"))
            assertTrue(stdout.contains("[... 2000 characters omitted ...]"), stdout.take(80))
            assertTrue(stdout.startsWith("aaaa"), stdout.take(80))
            assertTrue(stdout.endsWith("bbbb"), stdout.takeLast(80))
        }

    @Test
    fun `read_file slices line window with total count`() =
        runTest {
            configure()
            bindActive()
            val content = (1..10).joinToString("\n") { "line" + it }
            sessionPort.seedFile(SESSION_ID, "f.txt", content)
            val result =
                executor.execute(
                    request(
                        ToolDefinition.READ_FILE.name,
                        ReadFileParams(path = "f.txt", start_line = 3, max_lines = 2),
                    ),
                )
            val json = jsonOf(result.resultJson)
            assertEquals("line3\nline4", json.string("content"))
            assertEquals(3, json.int("start_line"))
            assertEquals(10, json.int("total_lines"))
            assertEquals(true, json.bool("truncated"))
        }

    @Test
    fun `read_file small file returns whole content untruncated`() =
        runTest {
            configure()
            bindActive()
            sessionPort.seedFile(SESSION_ID, "notes.txt", "a\nb")
            val result = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = "notes.txt")))
            val json = jsonOf(result.resultJson)
            assertEquals("a\nb", json.string("content"))
            assertEquals(2, json.int("total_lines"))
            assertEquals(false, json.bool("truncated"))
        }

    @Test
    fun `write read edit run flow against one session`() =
        runTest {
            configure()
            bindActive()
            val write =
                executor.execute(
                    request(
                        ToolDefinition.WRITE_FILE.name,
                        WriteFileParams(path = "src/main.txt", content = "hello"),
                    ),
                )
            assertEquals(true, jsonOf(write.resultJson).bool("ok"))
            val read = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = "src/main.txt")))
            assertEquals("hello", jsonOf(read.resultJson).string("content"))
            val edit =
                executor.execute(
                    request(
                        ToolDefinition.EDIT_FILE.name,
                        EditFileParams(path = "src/main.txt", old_text = "hello", new_text = "world"),
                    ),
                )
            assertEquals(true, jsonOf(edit.resultJson).bool("ok"))
            sessionPort.execOutcomes.addLast(CacExecOutcome.Completed(stdout = "world", stderr = "", exitCode = 0))
            val run =
                executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "cat src/main.txt")))
            val runJson = jsonOf(run.resultJson)
            assertEquals("world", runJson.string("stdout"))
            assertEquals(0, runJson.int("exit_code"))
            assertFalse(run.resultJson.contains(SESSION_ID), run.resultJson)
        }

    @Test
    fun `edit with missing old text soft-fails as daemon error`() =
        runTest {
            configure()
            bindActive()
            sessionPort.seedFile(SESSION_ID, "f.txt", "abc")
            val result =
                executor.execute(
                    request(
                        ToolDefinition.EDIT_FILE.name,
                        EditFileParams(path = "f.txt", old_text = "zzz", new_text = "q"),
                    ),
                )
            val json = jsonOf(result.resultJson)
            assertEquals("coding_daemon_error", json.string("error"))
            assertTrue(json.string("message")?.contains("Text not found") == true, result.resultJson)
        }

    @Test
    fun `read of missing file soft-fails as daemon error`() =
        runTest {
            configure()
            bindActive()
            val result = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = "nope.txt")))
            val json = jsonOf(result.resultJson)
            assertEquals("coding_daemon_error", json.string("error"))
            assertTrue(json.string("message")?.contains("No such file") == true, result.resultJson)
        }

    @Test
    fun `path escapes are rejected before the port is called`() =
        runTest {
            configure()
            bindActive()
            val badPaths = listOf("/etc/passwd", "../secret", "a/../../b", "a\\..\\b", "C:\\win\\x", "")
            badPaths.forEach { path ->
                val result = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = path)))
                assertEquals("invalid_path", jsonOf(result.resultJson).string("error"), "path: " + path)
            }
            val writeResult =
                executor.execute(
                    request(ToolDefinition.WRITE_FILE.name, WriteFileParams(path = "../evil", content = "x")),
                )
            assertEquals("invalid_path", jsonOf(writeResult.resultJson).string("error"))
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `no binding soft-fails without calling the port`() =
        runTest {
            configure()
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("no_active_coding_session", jsonOf(result.resultJson).string("error"))
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `provisioning binding soft-fails retryably`() =
        runTest {
            configure()
            bindActive(CacSessionStatus.PROVISIONING)
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("coding_session_provisioning", jsonOf(result.resultJson).string("error"))
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `terminal binding soft-fails as no active session`() =
        runTest {
            configure()
            bindActive(CacSessionStatus.DONE)
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("no_active_coding_session", jsonOf(result.resultJson).string("error"))
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `session gone maps to no active session soft failure`() =
        runTest {
            configure()
            bindActive()
            sessionPort.executeFailure = CacRemoteException.SessionGone(SESSION_ID)
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            val json = jsonOf(result.resultJson)
            assertEquals("no_active_coding_session", json.string("error"))
            assertTrue(json.string("message")?.contains("no longer exists") == true, result.resultJson)
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `unauthorized maps to daemon error with settings hint`() =
        runTest {
            configure()
            bindActive()
            sessionPort.executeFailure = CacRemoteException.Unauthorized
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            val json = jsonOf(result.resultJson)
            assertEquals("coding_daemon_error", json.string("error"))
            assertTrue(json.string("message")?.contains("rejected") == true, result.resultJson)
        }

    @Test
    fun `unconfigured settings soft-fail without calling the port`() =
        runTest {
            bindActive()
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            val json = jsonOf(result.resultJson)
            assertEquals("cac_not_configured", json.string("error"))
            assertTrue(json.string("message")?.contains("not configured") == true, result.resultJson)
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `blank command soft-fails as invalid argument`() =
        runTest {
            configure()
            bindActive()
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "  ")))
            val json = jsonOf(result.resultJson)
            assertEquals("invalid_argument", json.string("error"))
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `list_processes returns empty array when nothing is running`() =
        runTest {
            configure()
            bindActive()
            val result = executor.execute(request(ToolDefinition.LIST_PROCESSES.name, ListProcessesParams()))
            val json = jsonOf(result.resultJson)
            assertEquals(0, json["processes"]?.jsonArray?.size)
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `list_processes projects the background process started by run_command`() =
        runTest {
            configure()
            bindActive()
            val started =
                executor.execute(
                    request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "sleep 5", background = true)),
                )
            val processId = jsonOf(started.resultJson).string("process_id").orEmpty()
            val result = executor.execute(request(ToolDefinition.LIST_PROCESSES.name, ListProcessesParams()))
            val processes = jsonOf(result.resultJson)["processes"]?.jsonArray
            assertEquals(1, processes?.size)
            val process = processes?.first()?.jsonObject
            assertEquals(processId, process?.string("process_id"))
            assertEquals("sleep 5", process?.string("command"))
            assertEquals(true, process?.bool("running"))
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `read_process_log tails the seeded log with the requested line count`() =
        runTest {
            configure()
            bindActive()
            val started =
                executor.execute(
                    request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "build", background = true)),
                )
            val processId = jsonOf(started.resultJson).string("process_id").orEmpty()
            sessionPort.seedProcessLog(processId, "line1\nline2\nline3")
            val result =
                executor.execute(
                    request(
                        ToolDefinition.READ_PROCESS_LOG.name,
                        ReadProcessLogParams(process_id = processId, lines = 2),
                    ),
                )
            val json = jsonOf(result.resultJson)
            assertEquals("line2\nline3", json.string("log"))
            assertEquals(processId, json.string("process_id"))
            assertEquals(false, json.bool("truncated"))
            assertTrue(sessionPort.toolCalls.contains("readProcessLog:$processId:2"), sessionPort.toolCalls.toString())
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `read_process_log caps long logs with omitted marker`() =
        runTest {
            configure()
            bindActive()
            val started =
                executor.execute(
                    request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "build", background = true)),
                )
            val processId = jsonOf(started.resultJson).string("process_id").orEmpty()
            sessionPort.seedProcessLog(processId, "a".repeat(4_000) + "b".repeat(4_000))
            val result =
                executor.execute(
                    request(ToolDefinition.READ_PROCESS_LOG.name, ReadProcessLogParams(process_id = processId)),
                )
            val json = jsonOf(result.resultJson)
            assertEquals(true, json.bool("truncated"))
            assertEquals(2_000, json.int("omitted_chars"))
            assertTrue(json.string("log")?.contains("[... 2000 characters omitted ...]") == true, result.resultJson.take(120))
        }

    @Test
    fun `read_process_log unknown process maps daemon error`() =
        runTest {
            configure()
            bindActive()
            val result =
                executor.execute(
                    request(ToolDefinition.READ_PROCESS_LOG.name, ReadProcessLogParams(process_id = "nope")),
                )
            val json = jsonOf(result.resultJson)
            assertEquals("coding_daemon_error", json.string("error"))
            assertTrue(json.string("message")?.contains("No such process") == true, result.resultJson)
        }

    @Test
    fun `kill_process terminates the background process`() =
        runTest {
            configure()
            bindActive()
            val started =
                executor.execute(
                    request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "sleep 30", background = true)),
                )
            val processId = jsonOf(started.resultJson).string("process_id").orEmpty()
            val result =
                executor.execute(request(ToolDefinition.KILL_PROCESS.name, KillProcessParams(process_id = processId)))
            val json = jsonOf(result.resultJson)
            assertEquals(true, json.bool("ok"))
            assertEquals(true, json.bool("killed"))
            assertEquals(processId, json.string("process_id"))
            val listed = executor.execute(request(ToolDefinition.LIST_PROCESSES.name, ListProcessesParams()))
            val process = jsonOf(listed.resultJson)["processes"]?.jsonArray?.first()?.jsonObject
            assertEquals(false, process?.bool("running"))
            assertEquals(-1, process?.int("exit_code"))
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `blank process id soft-fails as invalid argument without port calls`() =
        runTest {
            configure()
            bindActive()
            val logResult =
                executor.execute(
                    request(ToolDefinition.READ_PROCESS_LOG.name, ReadProcessLogParams(process_id = "  ")),
                )
            assertEquals("invalid_argument", jsonOf(logResult.resultJson).string("error"))
            val killResult =
                executor.execute(request(ToolDefinition.KILL_PROCESS.name, KillProcessParams(process_id = "")))
            assertEquals("invalid_argument", jsonOf(killResult.resultJson).string("error"))
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `coding_session_status projects folded state with binding workdir`() =
        runTest {
            configure()
            bindActive()
            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.RUNNING,
                    environment = "stratum",
                    project = "enclave",
                    provider = "local",
                    createdAt = "2026-01-01T00:00:00Z",
                    lastActivityAt = "2026-01-02T00:00:00Z",
                    todos = listOf(CacTodoItem(text = "ship it", status = "done"), CacTodoItem(text = "test")),
                ),
            )
            bindingStore.upsert(bindingStore.get(CHAT_ID)!!.copy(workdir = "/workspace/proj"))
            val result =
                executor.execute(request(ToolDefinition.CODING_SESSION_STATUS.name, CodingSessionStatusParams()))
            val json = jsonOf(result.resultJson)
            assertEquals("running", json.string("status"))
            assertEquals("stratum", json.string("environment"))
            assertEquals("enclave", json.string("project"))
            assertEquals("/workspace/proj", json.string("workdir"))
            assertEquals("2026-01-01T00:00:00Z", json.string("created_at"))
            assertEquals("2026-01-02T00:00:00Z", json.string("last_activity_at"))
            val todos = json["todos"]?.jsonArray
            assertEquals(2, todos?.size)
            assertEquals("ship it", todos?.first()?.jsonObject?.string("text"))
            assertEquals("done", todos?.first()?.jsonObject?.string("status"))
            assertEquals(null, json["processes"])
            assertFalse(result.resultJson.contains(SESSION_ID), result.resultJson)
        }

    @Test
    fun `missing decoded parameters fail loud`() =
        runTest {
            configure()
            var thrown = false
            try {
                executor.execute(request(ToolDefinition.RUN_COMMAND.name, null))
            } catch (error: IllegalStateException) {
                thrown = true
            }
            assertTrue(thrown)
        }

    private companion object {
        const val CHAT_ID = "chat-1"
        const val SESSION_ID = "session-1"
    }
}
