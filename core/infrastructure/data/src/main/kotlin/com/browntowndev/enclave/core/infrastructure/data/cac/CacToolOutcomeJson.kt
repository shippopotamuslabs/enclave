package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import kotlinx.serialization.json.JsonObject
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
        is CacToolOutcome.SoftFailure ->
            buildJsonObject {
                put("error", failure.code.code)
                put("message", failure.message)
            }
        is CacToolOutcome.CommandCompleted ->
            buildJsonObject {
                put("exit_code", exitCode)
                put("stdout", stdout)
                put("stderr", stderr)
                put("truncated", truncated)
                put("omitted_chars", omittedChars)
            }
        is CacToolOutcome.CommandBackground ->
            buildJsonObject {
                put("background", true)
                put("process_id", processId)
            }
        is CacToolOutcome.FileRead ->
            buildJsonObject {
                put("path", path)
                put("content", content)
                put("start_line", startLine)
                put("total_lines", totalLines)
                put("truncated", truncated)
            }
        is CacToolOutcome.FileWritten ->
            buildJsonObject {
                put("ok", true)
                put("path", path)
            }
        is CacToolOutcome.ProcessList ->
            buildJsonObject {
                put(
                    "processes",
                    buildJsonArray { processes.forEach { add(processJson(it)) } },
                )
            }
        is CacToolOutcome.ProcessLog ->
            buildJsonObject {
                put("process_id", processId)
                put("log", log)
                put("truncated", truncated)
                put("omitted_chars", omittedChars)
            }
        is CacToolOutcome.ProcessKilled ->
            buildJsonObject {
                put("ok", true)
                put("process_id", processId)
                put("killed", true)
            }
        is CacToolOutcome.TodosUpdated ->
            buildJsonObject {
                put("ok", true)
                put("count", count)
            }
        is CacToolOutcome.SessionStatusView ->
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
    }.toString()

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
