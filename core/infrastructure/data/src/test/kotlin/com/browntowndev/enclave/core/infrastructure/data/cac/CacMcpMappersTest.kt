package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CacMcpMappers")
class CacMcpMappersTest {
    // Realistic folded-state payload as the daemon pretty-prints it into the
    // tool text content, including fields Enclave deliberately does not model.
    private val foldedStateJson =
        """
        {
          "tenant_id": "tenant-1",
          "session_id": "session-1",
          "kind": "run",
          "status": "waiting",
          "environment": "stratum",
          "project": "cac-live-test",
          "provider": "sprites",
          "created_at": "2026-01-01T00:00:00.000Z",
          "last_activity_at": "2026-01-01T00:03:00.000Z",
          "todos": [
            { "text": "Build", "status": "in_progress" },
            { "text": "Test", "status": "pending" }
          ],
          "messages": [{ "ts": "2026-01-01T00:01:00.000Z", "text": "working" }],
          "tool_calls": [{ "call_id": "c1", "tool": "session.exec" }],
          "processes": [
            {
              "process_id": "p1",
              "command": "make test",
              "pid": 4242,
              "started_at": "2026-01-01T00:00:30.000Z",
              "exited_at": null,
              "exit_code": null
            },
            {
              "process_id": "p2",
              "command": "make build",
              "started_at": "2026-01-01T00:00:00.000Z",
              "exited_at": "2026-01-01T00:02:00.000Z",
              "exit_code": 0
            }
          ],
          "intent_notes": [],
          "waiting": { "question": "Ship to prod?", "since": "2026-01-01T00:02:30.000Z" },
          "completion": null,
          "failure": null,
          "archived": false,
          "archived_at": null,
          "last_seq": 42,
          "event_count": 17
        }
        """.trimIndent()

    @Test
    fun `folded state payload decodes to the domain projection`() {
        val state = cacMcpJson.decodeFromString<CacSessionStateDto>(foldedStateJson).toDomain()

        assertEquals("session-1", state.sessionId)
        assertEquals(CacSessionStatus.WAITING, state.status)
        assertEquals("stratum", state.environment)
        assertEquals("cac-live-test", state.project)
        assertEquals("sprites", state.provider)
        assertEquals("2026-01-01T00:03:00.000Z", state.lastActivityAt)
        assertEquals(2, state.todos.size)
        assertEquals("in_progress", state.todos[0].status)
        assertFalse(state.todos[0].isDone)
        assertEquals(2, state.processes.size)
        assertTrue(state.processes[0].isRunning)
        assertFalse(state.processes[1].isRunning)
        assertEquals(0, state.processes[1].exitCode)
        assertTrue(state.hasRunningProcess)
        assertEquals("Ship to prod?", state.waiting?.question)
        assertEquals("2026-01-01T00:02:30.000Z", state.waiting?.since)
        assertNull(state.completion)
        assertNull(state.failure)
    }

    @Test
    fun `idle status maps to IDLE and future statuses degrade to UNKNOWN`() {
        val idleJson = foldedStateJson.replace("\"waiting\"", "\"idle\"")
        val futureJson = foldedStateJson.replace("\"waiting\"", "\"paused-by-future-daemon\"")

        assertEquals(CacSessionStatus.IDLE, cacMcpJson.decodeFromString<CacSessionStateDto>(idleJson).toDomain().status)
        assertEquals(
            CacSessionStatus.UNKNOWN,
            cacMcpJson.decodeFromString<CacSessionStateDto>(futureJson).toDomain().status,
        )
    }

    @Test
    fun `todo without status normalizes to pending`() {
        val dto = Json.decodeFromString<CacTodoDto>("{\"text\":\"Write tests\"}")

        assertEquals("pending", dto.toDomain().status)
    }

    @Test
    fun `created session payload carries workdir`() {
        val json =
            """
            {
              "session_id": "session-9",
              "environment": "stratum",
              "project": "cac-live-test",
              "provider": "local",
              "workdir": "/workspace/cac-live-test",
              "status": "provisioning",
              "vault_bootstrap_file": null,
              "outbox_dir": "outbox",
              "outbox_guidance": "Leave finished deliverables in outbox/."
            }
            """.trimIndent()

        val created = cacMcpJson.decodeFromString<CacCreatedSessionDto>(json).toDomain()

        assertEquals("session-9", created.sessionId)
        assertEquals("/workspace/cac-live-test", created.workdir)
        assertEquals(CacSessionStatus.PROVISIONING, created.status)
        assertEquals("outbox", created.outboxDir)
        assertEquals("Leave finished deliverables in outbox/.", created.outboxGuidance)
    }

    @Test
    fun `created session payload decodes omitted and explicit-null outbox fields as empty`() {
        val omitted =
            """
            {"session_id":"s-1","environment":"e","project":"p","provider":"local","workdir":"/w","status":"running"}
            """.trimIndent()
        val explicitNull =
            """
            {"session_id":"s-2","environment":"e","project":"p","provider":"local","workdir":"/w","status":"running","outbox_dir":null,"outbox_guidance":null}
            """.trimIndent()

        val fromOmitted = cacMcpJson.decodeFromString<CacCreatedSessionDto>(omitted).toDomain()
        val fromNull = cacMcpJson.decodeFromString<CacCreatedSessionDto>(explicitNull).toDomain()

        assertEquals("", fromOmitted.outboxDir)
        assertEquals("", fromOmitted.outboxGuidance)
        assertEquals("", fromNull.outboxDir)
        assertEquals("", fromNull.outboxGuidance)
    }

    @Test
    fun `exec payload maps to Completed or Background by process_id presence`() {
        val completedDto =
            cacMcpJson.decodeFromString<CacExecResultDto>(
                "{\"stdout\":\"out\",\"stderr\":\"warn\",\"exit_code\":3}",
            )
        val backgroundDto =
            cacMcpJson.decodeFromString<CacExecResultDto>(
                "{\"stdout\":\"\",\"stderr\":\"\",\"exit_code\":0,\"process_id\":\"p-7\",\"pid\":4242}",
            )
        val completed = completedDto.toDomain()
        val background = backgroundDto.toDomain()

        assertEquals(CacExecOutcome.Completed(stdout = "out", stderr = "warn", exitCode = 3), completed)
        assertEquals(CacExecOutcome.Background(processId = "p-7"), background)
    }

    @Test
    fun `environment payload maps status with UNKNOWN fallback`() {
        val published = cacMcpJson.decodeFromString<CacEnvironmentDto>("{\"name\":\"stratum\",\"status\":\"published\",\"version\":2}")
        val future = cacMcpJson.decodeFromString<CacEnvironmentDto>("{\"name\":\"next\",\"status\":\"archived\",\"version\":0}")

        assertEquals(CacEnvironmentStatus.PUBLISHED, published.toDomain().status)
        assertEquals(2, published.toDomain().version)
        assertEquals(CacEnvironmentStatus.UNKNOWN, future.toDomain().status)
    }

    @Test
    fun `environment payload maps bound repo and published checkpoint`() {
        val dto =
            cacMcpJson.decodeFromString<CacEnvironmentDto>(
                "{\"name\":\"enclave\",\"status\":\"published\",\"version\":3," +
                    "\"repo\":\"shippopotamuslabs/enclave\"," +
                    "\"checkpoint_ref\":\"ckpt-current\"," +
                    "\"published_checkpoint_ref\":\"ckpt-published\"}",
            )
        val unbound =
            cacMcpJson.decodeFromString<CacEnvironmentDto>(
                "{\"name\":\"default\",\"status\":\"published\",\"version\":1}",
            )

        assertEquals("shippopotamuslabs/enclave", dto.toDomain().repoSlug)
        assertEquals("ckpt-published", dto.toDomain().checkpointRef)
        assertEquals("", unbound.toDomain().repoSlug)
        assertEquals(null, unbound.toDomain().checkpointRef)
    }
}
