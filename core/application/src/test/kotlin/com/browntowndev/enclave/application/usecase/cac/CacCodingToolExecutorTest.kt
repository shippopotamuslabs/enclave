package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacFailureInfo
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.CodingSessionStatusParams
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ListCodingEnvironmentsParams
import com.browntowndev.enclave.domain.model.inference.ListProcessesParams
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

class CacCodingToolExecutorTest {
    private lateinit var sessionPort: FakeCacSessionPort
    private lateinit var bindingStore: FakeCacChatBindingStorePort
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var lifecyclePort: FakeCacSessionLifecyclePort
    private lateinit var entitlementPort: FakeEntitlementPort
    private lateinit var executor: CacCodingToolExecutor

    @BeforeEach
    fun setup() {
        sessionPort = FakeCacSessionPort()
        bindingStore = FakeCacChatBindingStorePort()
        settingsPort = FakeSettingsPort()
        lifecyclePort = FakeCacSessionLifecyclePort(bindingStore)
        lifecyclePort.nowEpochMs = TEST_NOW
        entitlementPort = FakeEntitlementPort()
        executor = CacCodingToolExecutor(sessionPort, bindingStore, settingsPort, lifecyclePort, entitlementPort)
    }

    private fun configure() {
        entitlementPort.setEntitlementState(
            com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled(),
        )
        settingsPort.seed(
            SettingsData(
                cacConfig = CacConfig(defaultEnvironment = "stratum", defaultProject = "enclave"),
            ),
        )
    }

    private fun configureWithDefaults(
        defaultEnvironment: String = "stratum",
        defaultProject: String = "enclave",
    ) {
        entitlementPort.setEntitlementState(
            com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled(),
        )
        settingsPort.seed(
            SettingsData(
                cacConfig =
                    CacConfig(
                        defaultEnvironment = defaultEnvironment,
                        defaultProject = defaultProject,
                    ),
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
            modelType = ModelType.DEFAULT,
            chatId = ChatId(CHAT_ID),
            parameters = params,
        )

    private fun CacToolOutcome.failure(): CacToolSoftFailure = (this as CacToolOutcome.SoftFailure).failure

    private fun CacToolOutcome.failureCode(): String = failure().code.code

    private fun CacToolOutcome.completed(): CacToolOutcome.CommandCompleted = this as CacToolOutcome.CommandCompleted

    private fun CacToolOutcome.fileRead(): CacToolOutcome.FileRead = this as CacToolOutcome.FileRead

    private fun CacToolOutcome.backgroundProcessId(): String = (this as CacToolOutcome.CommandBackground).processId

    private fun CacToolOutcome.processList(): List<CacProcessInfo> = (this as CacToolOutcome.ProcessList).processes

    private fun CacToolOutcome.todosUpdated(): CacToolOutcome.TodosUpdated = this as CacToolOutcome.TodosUpdated

    private fun CacToolOutcome.environmentList(): CacToolOutcome.EnvironmentList = this as CacToolOutcome.EnvironmentList

    @Test
    fun `run_command completed shapes exit code and streams`() =
        runTest {
            configure()
            bindActive()
            sessionPort.execOutcomes.addLast(CacExecOutcome.Completed(stdout = "hello\n", stderr = "", exitCode = 0))
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            val completed = result.completed()
            assertEquals(0, completed.exitCode)
            assertEquals("hello\n", completed.stdout)
            assertEquals(false, completed.truncated)
            assertEquals(0, completed.omittedChars)
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
        }

    @Test
    fun `run_command non-zero exit is data not an error`() =
        runTest {
            configure()
            bindActive()
            sessionPort.execOutcomes.addLast(CacExecOutcome.Completed(stdout = "", stderr = "boom", exitCode = 3))
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "false")))
            val completed = result.completed()
            assertEquals(3, completed.exitCode)
            assertEquals("boom", completed.stderr)
            assertTrue(result is CacToolOutcome.CommandCompleted)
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
            assertTrue(result.backgroundProcessId().startsWith("fake-process"), result.toString())
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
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
            val completed = result.completed()
            val stdout = completed.stdout
            assertEquals(true, completed.truncated)
            assertEquals(2_000, completed.omittedChars)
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
            val read = result.fileRead()
            assertEquals("line3\nline4", read.content)
            assertEquals(3, read.startLine)
            assertEquals(10, read.totalLines)
            assertEquals(true, read.truncated)
        }

    @Test
    fun `read_file small file returns whole content untruncated`() =
        runTest {
            configure()
            bindActive()
            sessionPort.seedFile(SESSION_ID, "notes.txt", "a\nb")
            val result = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = "notes.txt")))
            val read = result.fileRead()
            assertEquals("a\nb", read.content)
            assertEquals(2, read.totalLines)
            assertEquals(false, read.truncated)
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
            assertEquals("src/main.txt", (write as CacToolOutcome.FileWritten).path)
            val read = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = "src/main.txt")))
            assertEquals("hello", read.fileRead().content)
            val edit =
                executor.execute(
                    request(
                        ToolDefinition.EDIT_FILE.name,
                        EditFileParams(path = "src/main.txt", old_text = "hello", new_text = "world"),
                    ),
                )
            assertEquals("src/main.txt", (edit as CacToolOutcome.FileWritten).path)
            sessionPort.execOutcomes.addLast(CacExecOutcome.Completed(stdout = "world", stderr = "", exitCode = 0))
            val run =
                executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "cat src/main.txt")))
            assertEquals("world", run.completed().stdout)
            assertEquals(0, run.completed().exitCode)
            assertFalse(run.toString().contains(SESSION_ID), run.toString())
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
            assertEquals("coding_daemon_error", result.failureCode())
            assertTrue(result.failure().message.contains("Text not found"), result.toString())
        }

    @Test
    fun `read of missing file soft-fails as daemon error`() =
        runTest {
            configure()
            bindActive()
            val result = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = "nope.txt")))
            assertEquals("coding_daemon_error", result.failureCode())
            assertTrue(result.failure().message.contains("No such file"), result.toString())
        }

    @Test
    fun `path escapes are rejected before the port is called`() =
        runTest {
            configure()
            bindActive()
            val badPaths = listOf("/etc/passwd", "../secret", "a/../../b", "a\\..\\b", "C:\\win\\x", "")
            badPaths.forEach { path ->
                val result = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = path)))
                assertEquals("invalid_path", result.failureCode(), "path: " + path)
            }
            val writeResult =
                executor.execute(
                    request(ToolDefinition.WRITE_FILE.name, WriteFileParams(path = "../evil", content = "x")),
                )
            assertEquals("invalid_path", writeResult.failureCode())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `no binding soft-fails without calling the port`() =
        runTest {
            configure()
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("no_active_coding_session", result.failureCode())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `provisioning binding soft-fails retryably`() =
        runTest {
            configure()
            bindActive(CacSessionStatus.PROVISIONING)
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("coding_session_provisioning", result.failureCode())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `terminal binding soft-fails as no active session`() =
        runTest {
            configure()
            bindActive(CacSessionStatus.DONE)
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("no_active_coding_session", result.failureCode())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `session gone maps to no active session soft failure`() =
        runTest {
            configure()
            bindActive()
            sessionPort.executeFailure = CacRemoteException.SessionGone(SESSION_ID)
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("no_active_coding_session", result.failureCode())
            assertTrue(result.failure().message.contains("no longer exists"), result.toString())
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
        }

    @Test
    fun `unauthorized maps to cac unauthorized with settings hint`() =
        runTest {
            configure()
            bindActive()
            sessionPort.executeFailure = CacRemoteException.Unauthorized
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("cac_unauthorized", result.failureCode())
            assertTrue(result.failure().message.contains("rejected the app's session"), result.toString())
        }

    @Test
    fun `unentitled access soft-fails without calling the port`() =
        runTest {
            bindActive()
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("cac_not_configured", result.failureCode())
            assertTrue(result.failure().message.contains("sign in"), result.toString())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `blank command soft-fails as invalid argument`() =
        runTest {
            configure()
            bindActive()
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "  ")))
            assertEquals("invalid_argument", result.failureCode())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `set_coding_todos maps strings to pending todos and returns count`() =
        runTest {
            configure()
            bindActive()
            val result =
                executor.execute(
                    request(
                        ToolDefinition.SET_CODING_TODOS.name,
                        SetCodingTodosParams(todos = listOf("write tests", "ship it")),
                    ),
                )
            assertEquals(2, result.todosUpdated().count)
            assertEquals(listOf("setTodos"), sessionPort.toolCalls)
            assertEquals(
                listOf(CacTodoItem.normalized("write tests"), CacTodoItem.normalized("ship it")),
                sessionPort.getState(SESSION_ID).todos,
            )
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
        }

    @Test
    fun `set_coding_todos with blank entry soft-fails as invalid argument without port call`() =
        runTest {
            configure()
            bindActive()
            val result =
                executor.execute(
                    request(
                        ToolDefinition.SET_CODING_TODOS.name,
                        SetCodingTodosParams(todos = listOf("ok", "  ")),
                    ),
                )
            assertEquals("invalid_argument", result.failureCode())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `set_coding_todos with empty list clears todos`() =
        runTest {
            configure()
            bindActive()
            executor.execute(
                request(ToolDefinition.SET_CODING_TODOS.name, SetCodingTodosParams(todos = listOf("one"))),
            )
            val cleared =
                executor.execute(
                    request(ToolDefinition.SET_CODING_TODOS.name, SetCodingTodosParams(todos = emptyList())),
                )
            assertEquals(0, cleared.todosUpdated().count)
            assertEquals(emptyList<CacTodoItem>(), sessionPort.getState(SESSION_ID).todos)
        }

    @Test
    fun `unreachable maps to cac unreachable`() =
        runTest {
            configure()
            bindActive()
            sessionPort.executeFailure = CacRemoteException.Unreachable()
            val result = executor.execute(request(ToolDefinition.RUN_COMMAND.name, RunCommandParams(command = "ls")))
            assertEquals("cac_unreachable", result.failureCode())
        }

    @Test
    fun `list_session_checkpoints runs without a binding and filters results`() =
        runTest {
            configure()
            sessionPort.checkpoints =
                listOf(
                    com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint(
                        checkpointId = "chk-1",
                        sessionId = "session-secret",
                        environment = "stratum",
                        branch = "feat/a",
                        headCommit = "deadbeef",
                        title = "Work A",
                        takenAt = "2027-01-01T10:00:00Z",
                        lastActivityAt = "2027-01-01T10:05:00Z",
                        expiresAt = "2027-01-31T10:00:00Z",
                        dirtyAtCapture = true,
                    ),
                    com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint(
                        checkpointId = "chk-2",
                        sessionId = "session-other",
                        environment = "other",
                        branch = "main",
                        takenAt = "2027-01-01T09:00:00Z",
                        expiresAt = "2027-01-31T09:00:00Z",
                    ),
                )

            val result =
                executor.execute(
                    request(
                        ToolDefinition.LIST_SESSION_CHECKPOINTS.name,
                        com.browntowndev.enclave.domain.model.inference.ListSessionCheckpointsParams(
                            environment = "stratum",
                            branch = "feat/a",
                        ),
                    ),
                ) as CacToolOutcome.CheckpointList

            assertEquals(1, result.checkpoints.size)
            assertEquals("chk-1", result.checkpoints.single().checkpointId)
            assertEquals(listOf("listSessionCheckpoints"), sessionPort.toolCalls)

            sessionPort.listSessionCheckpointsFailure = CacRemoteException.Unreachable()
            val failed =
                executor.execute(
                    request(
                        ToolDefinition.LIST_SESSION_CHECKPOINTS.name,
                        com.browntowndev.enclave.domain.model.inference.ListSessionCheckpointsParams(),
                    ),
                )
            assertEquals("cac_unreachable", failed.failureCode())
        }

    @Test
    fun `invalid daemon url maps to cac invalid configuration`() =
        runTest {
            configure()
            bindActive()
            sessionPort.readFileFailure = CacRemoteException.InvalidUrl
            val result = executor.execute(request(ToolDefinition.READ_FILE.name, ReadFileParams(path = "a.txt")))
            assertEquals("cac_invalid_configuration", result.failureCode())
            assertTrue(result.failure().message.contains("try again later"), result.toString())
        }

    @Test
    fun `list_processes returns empty array when nothing is running`() =
        runTest {
            configure()
            bindActive()
            val result = executor.execute(request(ToolDefinition.LIST_PROCESSES.name, ListProcessesParams()))
            assertEquals(0, result.processList().size)
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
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
            val processId = started.backgroundProcessId()
            val result = executor.execute(request(ToolDefinition.LIST_PROCESSES.name, ListProcessesParams()))
            val processes = result.processList()
            assertEquals(1, processes.size)
            val process = processes.first()
            assertEquals(processId, process.processId)
            assertEquals("sleep 5", process.command)
            assertEquals(true, process.isRunning)
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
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
            val processId = started.backgroundProcessId()
            sessionPort.seedProcessLog(processId, "line1\nline2\nline3")
            val result =
                executor.execute(
                    request(
                        ToolDefinition.READ_PROCESS_LOG.name,
                        ReadProcessLogParams(process_id = processId, lines = 2),
                    ),
                )
            val log = result as CacToolOutcome.ProcessLog
            assertEquals("line2\nline3", log.log)
            assertEquals(processId, log.processId)
            assertEquals(false, log.truncated)
            assertTrue(sessionPort.toolCalls.contains("readProcessLog:$processId:2"), sessionPort.toolCalls.toString())
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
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
            val processId = started.backgroundProcessId()
            sessionPort.seedProcessLog(processId, "a".repeat(4_000) + "b".repeat(4_000))
            val result =
                executor.execute(
                    request(ToolDefinition.READ_PROCESS_LOG.name, ReadProcessLogParams(process_id = processId)),
                )
            val log = result as CacToolOutcome.ProcessLog
            assertEquals(true, log.truncated)
            assertEquals(2_000, log.omittedChars)
            assertTrue(log.log.contains("[... 2000 characters omitted ...]"), log.log.take(120))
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
            assertEquals("coding_daemon_error", result.failureCode())
            assertTrue(result.failure().message.contains("No such process"), result.toString())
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
            val processId = started.backgroundProcessId()
            val result =
                executor.execute(request(ToolDefinition.KILL_PROCESS.name, KillProcessParams(process_id = processId)))
            val killed = result as CacToolOutcome.ProcessKilled
            assertEquals(processId, killed.processId)
            val listed = executor.execute(request(ToolDefinition.LIST_PROCESSES.name, ListProcessesParams()))
            val process = listed.processList().first()
            assertEquals(false, process.isRunning)
            assertEquals(-1, process.exitCode)
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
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
            assertEquals("invalid_argument", logResult.failureCode())
            val killResult =
                executor.execute(request(ToolDefinition.KILL_PROCESS.name, KillProcessParams(process_id = "")))
            assertEquals("invalid_argument", killResult.failureCode())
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
            val view = result as CacToolOutcome.SessionStatusView
            assertEquals(CacSessionStatus.RUNNING, view.status)
            assertEquals("stratum", view.environment)
            assertEquals("enclave", view.project)
            assertEquals("/workspace/proj", view.workdir)
            assertEquals("2026-01-01T00:00:00Z", view.createdAt)
            assertEquals("2026-01-02T00:00:00Z", view.lastActivityAt)
            assertEquals(2, view.todos.size)
            assertEquals("ship it", view.todos.first().text)
            assertEquals("done", view.todos.first().status)
            assertFalse(result.toString().contains(SESSION_ID), result.toString())
        }

    @Test
    fun `coding_session_status during provisioning returns live state and writes it back`() =
        runTest {
            configure()
            bindActive(CacSessionStatus.PROVISIONING)
            // The daemon has finished provisioning even though the stored
            // binding is still PROVISIONING (ENC-973).
            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.RUNNING,
                    environment = "stratum",
                    project = "enclave",
                ),
            )

            val result =
                executor.execute(request(ToolDefinition.CODING_SESSION_STATUS.name, CodingSessionStatusParams()))

            val view = result as CacToolOutcome.SessionStatusView
            assertEquals(CacSessionStatus.RUNNING, view.status)
            assertEquals(null, view.error)
            val stored = bindingStore.stored(CHAT_ID)!!
            assertEquals(CacSessionStatus.RUNNING, stored.status)
            assertEquals("stratum", stored.environment)
            assertEquals(TEST_NOW, stored.updatedAtEpochMs)
        }

    @Test
    fun `coding_session_status with blank daemon placement retains binding values in view and store`() =
        runTest {
            configure()
            bindActive()
            // Daemon reports blank placement: the view and the stored binding
            // must both retain the binding's values (ENC-973 finding 3).
            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.RUNNING,
                    environment = "",
                    project = "  ",
                ),
            )

            val result =
                executor.execute(request(ToolDefinition.CODING_SESSION_STATUS.name, CodingSessionStatusParams()))

            val view = result as CacToolOutcome.SessionStatusView
            assertEquals("default", view.environment)
            assertEquals("default", view.project)
            val stored = bindingStore.stored(CHAT_ID)!!
            assertEquals("default", stored.environment)
            assertEquals("default", stored.project)
        }

    @Test
    fun `coding_session_status surfaces daemon failure error and writes FAILED back`() =
        runTest {
            configure()
            bindActive()
            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.FAILED,
                    environment = "default",
                    project = "default",
                    failure = CacFailureInfo(error = "environment build broke"),
                ),
            )

            val result =
                executor.execute(request(ToolDefinition.CODING_SESSION_STATUS.name, CodingSessionStatusParams()))

            val view = result as CacToolOutcome.SessionStatusView
            assertEquals(CacSessionStatus.FAILED, view.status)
            assertEquals("environment build broke", view.error)
            assertEquals(CacSessionStatus.FAILED, bindingStore.stored(CHAT_ID)!!.status)
        }

    @Test
    fun `coding_session_status does not resurrect a pendingStop binding`() =
        runTest {
            configure()
            bindActive()
            bindingStore.upsert(bindingStore.get(CHAT_ID)!!.copy(pendingStop = true))

            val result =
                executor.execute(request(ToolDefinition.CODING_SESSION_STATUS.name, CodingSessionStatusParams()))

            assertEquals("no_active_coding_session", result.failureCode())
            val stored = bindingStore.stored(CHAT_ID)!!
            assertEquals(CacSessionStatus.RUNNING, stored.status)
            assertEquals(true, stored.pendingStop)
            assertEquals(0L, stored.updatedAtEpochMs)
        }

    @Test
    fun `coding_session_status with a terminal binding soft-fails and writes nothing`() =
        runTest {
            configure()
            bindActive(CacSessionStatus.DONE)

            val result =
                executor.execute(request(ToolDefinition.CODING_SESSION_STATUS.name, CodingSessionStatusParams()))

            assertEquals("no_active_coding_session", result.failureCode())
            assertEquals(CacSessionStatus.DONE, bindingStore.stored(CHAT_ID)!!.status)
            assertEquals(0L, bindingStore.stored(CHAT_ID)!!.updatedAtEpochMs)
        }

    @Test
    fun `list_coding_environments succeeds with no binding and reports defaults verbatim`() =
        runTest {
            configureWithDefaults()
            val result =
                executor.execute(
                    request(ToolDefinition.LIST_CODING_ENVIRONMENTS.name, ListCodingEnvironmentsParams()),
                )
            val list = result.environmentList()
            assertEquals(sessionPort.environments, list.environments)
            assertEquals("stratum", list.defaultEnvironment)
            assertEquals("enclave", list.defaultProject)
            assertEquals(listOf("enclave"), list.knownProjects)
            assertEquals(listOf("listEnvironments"), sessionPort.toolCalls)
        }

    @Test
    fun `list_coding_environments succeeds while binding is provisioning`() =
        runTest {
            configureWithDefaults()
            bindActive(CacSessionStatus.PROVISIONING)
            val result =
                executor.execute(
                    request(ToolDefinition.LIST_CODING_ENVIRONMENTS.name, ListCodingEnvironmentsParams()),
                )
            assertEquals(sessionPort.environments, result.environmentList().environments)
            assertEquals(listOf("listEnvironments"), sessionPort.toolCalls)
        }

    @Test
    fun `list_coding_environments succeeds with a terminal binding`() =
        runTest {
            configureWithDefaults()
            bindActive(CacSessionStatus.DONE)
            val result =
                executor.execute(
                    request(ToolDefinition.LIST_CODING_ENVIRONMENTS.name, ListCodingEnvironmentsParams()),
                )
            assertEquals(sessionPort.environments, result.environmentList().environments)
            assertEquals(listOf("listEnvironments"), sessionPort.toolCalls)
        }

    @Test
    fun `list_coding_environments succeeds with a pending stop binding`() =
        runTest {
            configureWithDefaults()
            bindActive()
            bindingStore.upsert(bindingStore.get(CHAT_ID)!!.copy(pendingStop = true))
            val result =
                executor.execute(
                    request(ToolDefinition.LIST_CODING_ENVIRONMENTS.name, ListCodingEnvironmentsParams()),
                )
            assertEquals(sessionPort.environments, result.environmentList().environments)
        }

    @Test
    fun `list_coding_environments with blank default project knows no projects`() =
        runTest {
            configureWithDefaults(defaultProject = "")
            val result =
                executor.execute(
                    request(ToolDefinition.LIST_CODING_ENVIRONMENTS.name, ListCodingEnvironmentsParams()),
                )
            val list = result.environmentList()
            assertEquals("", list.defaultProject)
            assertEquals(emptyList<String>(), list.knownProjects)
        }

    @Test
    fun `list_coding_environments unconfigured soft-fails without calling the port`() =
        runTest {
            val result =
                executor.execute(
                    request(ToolDefinition.LIST_CODING_ENVIRONMENTS.name, ListCodingEnvironmentsParams()),
                )
            assertEquals("cac_not_configured", result.failureCode())
            assertEquals(emptyList<String>(), sessionPort.toolCalls)
        }

    @Test
    fun `list_coding_environments daemon failure maps to the typed soft failure`() =
        runTest {
            configureWithDefaults()
            sessionPort.listEnvironmentsFailure = CacRemoteException.Unauthorized
            val result =
                executor.execute(
                    request(ToolDefinition.LIST_CODING_ENVIRONMENTS.name, ListCodingEnvironmentsParams()),
                )
            assertEquals("cac_unauthorized", result.failureCode())
            assertTrue(result.failure().message.contains("rejected the app's session"), result.toString())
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
        const val TEST_NOW = 42_000L
    }
}
