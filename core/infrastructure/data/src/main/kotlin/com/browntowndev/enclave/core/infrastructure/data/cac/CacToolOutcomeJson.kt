package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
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
                "owner/repo slug passed directly to start_coding_session.",
        )
    }

private fun CacToolOutcome.ProcessList.processListJson(): JsonObject =
    buildJsonObject {
        put(
            "processes",
            buildJsonArray { processes.forEach { add(processJson(it)) } },
        )
    }

private fun CacToolOutcome.ProcessLog.processLogJson(): JsonObject =
    buildJsonObject {
        put("process_id", processId)
        put("log", log)
        put("truncated", truncated)
        put("omitted_chars", omittedChars)
    }

private fun CacToolOutcome.ProcessKilled.processKilledJson(): JsonObject =
    buildJsonObject {
        put("ok", true)
        put("process_id", processId)
        put("killed", true)
    }

private fun CacToolOutcome.TodosUpdated.todosUpdatedJson(): JsonObject =
    buildJsonObject {
        put("ok", true)
        put("count", count)
    }

private fun CacToolOutcome.SessionStatusView.sessionStatusJson(): JsonObject =
    buildJsonObject {
        put("status", status.name.lowercase())
        put("environment", environment)
        put("project", project)
        put("workdir", workdir)
        put(
            "todos",
            buildJsonArray {
                todos.forEach { todo ->
                    add(
                        buildJsonObject {
                            put("text", todo.text)
                            put("status", todo.status)
                        },
                    )
                }
            },
        )
        createdAt?.let { put("created_at", it) }
        lastActivityAt?.let { put("last_activity_at", it) }
        error?.let { put("error", it) }
    }

private fun processJson(process: CacProcessInfo): JsonObject =
    buildJsonObject {
        put("process_id", process.processId)
        put("command", process.command)
        put("running", process.isRunning)
        put("started_at", process.startedAt)
        process.pid?.let { put("pid", it) }
        process.exitedAt?.let { put("exited_at", it) }
        process.exitCode?.let { put("exit_code", it) }
    }
