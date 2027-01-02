package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Agent-facing JSON encoding of [CacToolOutcome] (ENC-394 review).
 *
 * The application use case returns typed domain outcomes only; this
 * infrastructure mapper owns the wire format the model sees, mirroring
 * how ToolArgumentsCodec owns argument decoding at the same boundary.
 * The daemon session id never appears in encoded output.
 */
internal fun CacToolOutcome.toResultJson(): String =
    when (this) {
        is CacToolOutcome.SoftFailure -> softFailureJson()
        is CacToolOutcome.CommandCompleted -> commandCompletedJson()
        is CacToolOutcome.CommandBackground -> commandBackgroundJson()
        is CacToolOutcome.FileRead -> fileReadJson()
        is CacToolOutcome.FileWritten -> fileWrittenJson()
        is CacToolOutcome.EnvironmentList -> environmentListJson()
        is CacToolOutcome.CheckpointList -> checkpointListJson()
        is CacToolOutcome.ProcessList -> processListJson()
        is CacToolOutcome.ProcessLog -> processLogJson()
        is CacToolOutcome.ProcessKilled -> processKilledJson()
        is CacToolOutcome.TodosUpdated -> todosUpdatedJson()
        is CacToolOutcome.SessionStatusView -> sessionStatusJson()
    }.toString()

private fun CacToolOutcome.SoftFailure.softFailureJson(): JsonObject =
    buildJsonObject {
        put("error", failure.code.code)
        put("message", failure.message)
    }

private fun CacToolOutcome.CommandCompleted.commandCompletedJson(): JsonObject =
    buildJsonObject {
        put("exit_code", exitCode)
        put("stdout", stdout)
        put("stderr", stderr)
        put("truncated", truncated)
        put("omitted_chars", omittedChars)
    }

private fun CacToolOutcome.CommandBackground.commandBackgroundJson(): JsonObject =
    buildJsonObject {
        put("background", true)
        put("process_id", processId)
    }

private fun CacToolOutcome.FileRead.fileReadJson(): JsonObject =
    buildJsonObject {
        put("path", path)
        put("content", content)
        put("start_line", startLine)
        put("total_lines", totalLines)
        put("truncated", truncated)
    }

private fun CacToolOutcome.FileWritten.fileWrittenJson(): JsonObject =
    buildJsonObject {
        put("ok", true)
        put("path", path)
    }

private fun CacToolOutcome.EnvironmentList.environmentListJson(): JsonObject =
    buildJsonObject {
        put(
            "environments",
            buildJsonArray {
                environments.forEach { env ->
                    add(
                        buildJsonObject {
                            put("name", env.name)
                            put("status", env.status.name.lowercase())
                            put("version", env.version)
                        },
                    )
                }
            },
        )
        put("default_environment", defaultEnvironment)
        put("default_project", defaultProject)
        put(
            "known_projects",
            buildJsonArray { knownProjects.forEach { add(JsonPrimitive(it)) } },
        )
        put(
            "project_note",
            "Only the configured default project is known on-device. A project may also be an " +
                "owner/repo slug passed directly to start_coding_session. For brand-new work with no repo " +
                "and no published environment, omit environment and project to start in the default " +
                "workspace; never invent an environment name.",
        )
    }

private fun CacToolOutcome.CheckpointList.checkpointListJson(): JsonObject =
    buildJsonObject {
        put(
            "checkpoints",
            buildJsonArray {
                checkpoints.forEach { ckpt ->
                    add(
                        buildJsonObject {
                            put("checkpoint_id", ckpt.checkpointId)
                            ckpt.environment?.let { put("environment", it) }
                            ckpt.branch?.let { put("branch", it) }
                            ckpt.headCommit?.let { put("head_commit", it) }
                            ckpt.title?.let { put("title", it) }
                            put("taken_at", ckpt.takenAt)
                            ckpt.lastActivityAt?.let { put("last_activity_at", it) }
                            put("expires_at", ckpt.expiresAt)
                            put("dirty_at_capture", ckpt.dirtyAtCapture)
                        },
                    )
                }
            },
        )
    }
