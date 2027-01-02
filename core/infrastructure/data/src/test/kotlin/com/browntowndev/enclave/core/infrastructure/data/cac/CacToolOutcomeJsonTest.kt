package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Wire-format pinning for [CacToolOutcome.toResultJson] (ENC-394 review):
 * the application layer returns typed outcomes; the agent-facing JSON
 * shapes are owned here at the infrastructure boundary.
 */
class CacToolOutcomeJsonTest {
    private fun encoded(outcome: CacToolOutcome) = Json.parseToJsonElement(outcome.toResultJson()).jsonObject

    private fun CacToolOutcome.jsonString(name: String): String? = encoded(this)[name]?.jsonPrimitive?.contentOrNull

    @Test
    fun `soft failure encodes error code and message`() {
        val json =
            CacToolOutcome
                .SoftFailure(CacToolSoftFailure(CacToolErrorCode.INVALID_ARGUMENT, "bad arg"))
                .jsonString("error")
        assertEquals("invalid_argument", json)
    }

    @Test
    fun `command completed and background encode model fields`() {
        val completed =
            encoded(CacToolOutcome.CommandCompleted(exitCode = 3, stdout = "out", stderr = "err", truncated = true, omittedChars = 12))
        assertEquals(3, completed["exit_code"]?.jsonPrimitive?.intOrNull)
        assertEquals("out", completed["stdout"]?.jsonPrimitive?.contentOrNull)
        assertEquals(true, completed["truncated"]?.jsonPrimitive?.contentOrNull?.toBoolean())
        assertEquals(12, completed["omitted_chars"]?.jsonPrimitive?.intOrNull)

        val background = encoded(CacToolOutcome.CommandBackground(processId = "proc-1"))
        assertEquals("proc-1", background["process_id"]?.jsonPrimitive?.contentOrNull)
        assertEquals(true, background["background"]?.jsonPrimitive?.contentOrNull?.toBoolean())
    }

    @Test
    fun `file outcomes encode path and window fields`() {
        val read =
            encoded(
                CacToolOutcome.FileRead(path = "a.txt", content = "hi", startLine = 3, totalLines = 9, truncated = true),
            )
        assertEquals("hi", read["content"]?.jsonPrimitive?.contentOrNull)
        assertEquals(3, read["start_line"]?.jsonPrimitive?.intOrNull)
        assertEquals(9, read["total_lines"]?.jsonPrimitive?.intOrNull)

        val written = encoded(CacToolOutcome.FileWritten(path = "a.txt"))
        assertEquals(true, written["ok"]?.jsonPrimitive?.contentOrNull?.toBoolean())
        assertEquals("a.txt", written["path"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun `process list omits absent exit fields and kill encodes ok flags`() {
        val list =
            encoded(
                CacToolOutcome.ProcessList(
                    processes =
                        listOf(
                            CacProcessInfo(processId = "p1", command = "sleep 5", startedAt = "2026-01-01T00:00:00Z"),
                            CacProcessInfo(
                                processId = "p2",
                                command = "false",
                                startedAt = "2026-01-01T00:00:00Z",
                                exitedAt = "2026-01-01T00:01:00Z",
                                exitCode = 1,
                            ),
                        ),
                ),
            )
        val processes = list["processes"]?.jsonArray
        assertEquals(2, processes?.size)
        assertEquals(
            true,
            processes
                ?.first()
                ?.jsonObject
                ?.get("running")
                ?.jsonPrimitive
                ?.contentOrNull
                ?.toBoolean(),
        )
        assertNull(processes?.first()?.jsonObject?.get("exit_code"))
        assertEquals(
            false,
            processes
                ?.last()
                ?.jsonObject
                ?.get("running")
                ?.jsonPrimitive
                ?.contentOrNull
                ?.toBoolean(),
        )
        assertEquals(
            1,
            processes
                ?.last()
                ?.jsonObject
                ?.get("exit_code")
                ?.jsonPrimitive
                ?.intOrNull,
        )

        val killed = encoded(CacToolOutcome.ProcessKilled(processId = "p1"))
        assertEquals(true, killed["killed"]?.jsonPrimitive?.contentOrNull?.toBoolean())
        assertEquals("p1", killed["process_id"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun `todos updated encodes ok and count`() {
        val json = encoded(CacToolOutcome.TodosUpdated(count = 3))

        assertEquals(true, json["ok"]?.jsonPrimitive?.contentOrNull?.toBoolean())
        assertEquals(3, json["count"]?.jsonPrimitive?.intOrNull)
    }

    @Test
    fun `checkpoint list encodes expected fields and never emits session_id`() {
        val json =
            encoded(
                CacToolOutcome.CheckpointList(
                    listOf(
                        com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint(
                            checkpointId = "chk-1",
                            sessionId = "secret-session-id",
                            environment = "stratum",
                            branch = "feat/checkpoints",
                            headCommit = "abc1234",
                            title = "Saved work",
                            takenAt = "2027-01-01T10:00:00Z",
                            lastActivityAt = "2027-01-01T10:05:00Z",
                            expiresAt = "2027-01-31T10:00:00Z",
                            dirtyAtCapture = true,
                        ),
                    ),
                ),
            )
        val raw = json.toString()
        assertTrue(!raw.contains("secret-session-id") && !raw.contains("session_id"))
        assertTrue(raw.contains("\"checkpoint_id\":\"chk-1\""))
        assertTrue(raw.contains("\"branch\":\"feat/checkpoints\""))
        assertTrue(raw.contains("\"head_commit\":\"abc1234\""))
        assertTrue(raw.contains("\"dirty_at_capture\":true"))
        assertTrue(raw.contains("\"expires_at\":\"2027-01-31T10:00:00Z\""))
    }

    @Test
    fun `configuration failures encode exact codes and sign-in guidance`() {
        val unauthorized =
            encoded(CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.CAC_UNAUTHORIZED)))
        assertEquals("cac_unauthorized", unauthorized["error"]?.jsonPrimitive?.contentOrNull)
        assertTrue(
            unauthorized["message"]
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
                .contains("rejected the app's session"),
        )

        val unreachable =
            encoded(CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.CAC_UNREACHABLE)))
        assertEquals("cac_unreachable", unreachable["error"]?.jsonPrimitive?.contentOrNull)

        val invalidConfig =
            encoded(CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.CAC_INVALID_CONFIGURATION)))
        assertEquals("cac_invalid_configuration", invalidConfig["error"]?.jsonPrimitive?.contentOrNull)
        assertTrue(
            invalidConfig["message"]
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
                .contains("try again later"),
        )
    }

    @Test
    fun `status view lowercases status and omits absent timestamps`() {
        val withoutTimestamps =
            encoded(
                CacToolOutcome.SessionStatusView(
                    status = CacSessionStatus.RUNNING,
                    environment = "stratum",
                    project = "enclave",
                    workdir = "/workspace/proj",
                    todos = listOf(CacTodoItem(text = "ship it", status = "done")),
                    createdAt = null,
                    lastActivityAt = "2026-01-02T00:00:00Z",
                ),
            )
        assertEquals("running", withoutTimestamps["status"]?.jsonPrimitive?.contentOrNull)
        assertEquals("/workspace/proj", withoutTimestamps["workdir"]?.jsonPrimitive?.contentOrNull)
        assertNull(withoutTimestamps["created_at"])
        assertEquals("2026-01-02T00:00:00Z", withoutTimestamps["last_activity_at"]?.jsonPrimitive?.contentOrNull)
        val todos = withoutTimestamps["todos"]?.jsonArray
        assertEquals(
            "ship it",
            todos
                ?.first()
                ?.jsonObject
                ?.get("text")
                ?.jsonPrimitive
                ?.contentOrNull,
        )
        assertEquals(
            "done",
            todos
                ?.first()
                ?.jsonObject
                ?.get("status")
                ?.jsonPrimitive
                ?.contentOrNull,
        )
        assertTrue(withoutTimestamps["processes"] == null)
        assertNull(withoutTimestamps["error"])
    }

    @Test
    fun `environment list encodes environments defaults known projects and note`() {
        val json =
            encoded(
                CacToolOutcome.EnvironmentList(
                    environments =
                        listOf(
                            CacEnvironmentInfo(name = "stratum", status = CacEnvironmentStatus.PUBLISHED, version = 3),
                            CacEnvironmentInfo(name = "drafty", status = CacEnvironmentStatus.DRAFT, version = 1),
                        ),
                    defaultEnvironment = "stratum",
                    defaultProject = "enclave",
                ),
            )
        val environments = json["environments"]?.jsonArray
        assertEquals(2, environments?.size)
        assertEquals(
            "stratum",
            environments
                ?.first()
                ?.jsonObject
                ?.get("name")
                ?.jsonPrimitive
                ?.contentOrNull,
        )
        assertEquals(
            "published",
            environments
                ?.first()
                ?.jsonObject
                ?.get("status")
                ?.jsonPrimitive
                ?.contentOrNull,
        )
        assertEquals(
            3,
            environments
                ?.first()
                ?.jsonObject
                ?.get("version")
                ?.jsonPrimitive
                ?.intOrNull,
        )
        assertEquals(
            "draft",
            environments
                ?.last()
                ?.jsonObject
                ?.get("status")
                ?.jsonPrimitive
                ?.contentOrNull,
        )
        assertEquals("stratum", json["default_environment"]?.jsonPrimitive?.contentOrNull)
        assertEquals("enclave", json["default_project"]?.jsonPrimitive?.contentOrNull)
        assertEquals(
            "enclave",
            json["known_projects"]
                ?.jsonArray
                ?.first()
                ?.jsonPrimitive
                ?.contentOrNull,
        )
        assertTrue(
            json["project_note"]
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
                .contains("owner/repo slug"),
            json.toString(),
        )
        assertTrue(
            json["project_note"]
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
                .contains("never invent an environment name"),
            json.toString(),
        )
    }

    @Test
    fun `status view with error encodes the daemon failure`() {
        val failed =
            encoded(
                CacToolOutcome.SessionStatusView(
                    status = CacSessionStatus.FAILED,
                    environment = "stratum",
                    project = "enclave",
                    workdir = "/workspace/proj",
                    todos = emptyList(),
                    createdAt = "2026-01-01T00:00:00Z",
                    lastActivityAt = "2026-01-02T00:00:00Z",
                    error = "environment build broke",
                ),
            )
        assertEquals("failed", failed["status"]?.jsonPrimitive?.contentOrNull)
        assertEquals("environment build broke", failed["error"]?.jsonPrimitive?.contentOrNull)
    }
}
