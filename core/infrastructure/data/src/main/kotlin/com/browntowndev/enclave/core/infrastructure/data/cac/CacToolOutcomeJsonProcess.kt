package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun CacToolOutcome.ProcessList.processListJson(): JsonObject =
    buildJsonObject {
        put(
            "processes",
            buildJsonArray { processes.forEach { add(processJson(it)) } },
        )
    }

internal fun CacToolOutcome.ProcessLog.processLogJson(): JsonObject =
    buildJsonObject {
        put("process_id", processId)
        put("log", log)
        put("truncated", truncated)
        put("omitted_chars", omittedChars)
    }

internal fun CacToolOutcome.ProcessKilled.processKilledJson(): JsonObject =
    buildJsonObject {
        put("ok", true)
        put("process_id", processId)
        put("killed", true)
    }

internal fun CacToolOutcome.TodosUpdated.todosUpdatedJson(): JsonObject =
    buildJsonObject {
        put("ok", true)
        put("count", count)
    }

internal fun CacToolOutcome.SessionStatusView.sessionStatusJson(): JsonObject =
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

internal fun processJson(process: CacProcessInfo): JsonObject =
    buildJsonObject {
        put("process_id", process.processId)
        put("command", process.command)
        put("running", process.isRunning)
        put("started_at", process.startedAt)
        process.pid?.let { put("pid", it) }
        process.exitedAt?.let { put("exited_at", it) }
        process.exitCode?.let { put("exit_code", it) }
    }
