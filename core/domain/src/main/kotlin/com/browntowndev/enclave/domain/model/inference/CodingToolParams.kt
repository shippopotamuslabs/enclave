package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.Serializable

/**
 * Model-facing parameters for the remote coding tool family (ENC-379/391).
 * No params class declares a session or chat identifier: the host resolves
 * the chat's bound session itself, so a hallucinated session_id argument is
 * dropped at decode (unknown keys are ignored).
 */

@Serializable
data class StartCodingSessionParams(
    @ToolParam(
        description =
            "Optional sandbox environment name for the signed-in coding session. " +
                "Omit to use the configured default environment.",
        required = false,
    )
    val environment: String? = null,
    @ToolParam(
        description =
            "Optional project name inside the environment; accepts an owner/repo slug. " +
                "Omit to use the configured default project.",
        required = false,
    )
    val project: String? = null,
    @ToolParam(
        description =
            "Optional git branch name to check out on a fresh or branch start for a repo-bound environment.",
        required = false,
    )
    val branch: String? = null,
    @ToolParam(
        description =
            "Optional session checkpoint_id from list_session_checkpoints to restore directly. " +
                "Never silently falls back to fresh on expiry or restore failure.",
        required = false,
    )
    val checkpoint_id: String? = null,
) : ToolParameters

@Serializable
data class RunCommandParams(
    @ToolParam(description = "Shell command to run in the coding session workspace.")
    val command: String,
    @ToolParam(
        description = "Timeout in milliseconds for a foreground command. Defaults to 120000 when omitted.",
        required = false,
    )
    val timeout_ms: Long? = null,
    @ToolParam(
        description =
            "Run detached in the background and return a process_id immediately " +
                "(for list_processes, read_process_log, kill_process). Defaults to false.",
        required = false,
    )
    val background: Boolean = false,
) : ToolParameters

@Serializable
data class ReadFileParams(
    @ToolParam(description = "Path of the file to read, relative to the coding session workspace.")
    val path: String,
    @ToolParam(
        description = "1-based line number to start reading from. Defaults to 1.",
        required = false,
    )
    val start_line: Int = 1,
    @ToolParam(
        description = "Maximum number of lines to return from start_line. Defaults to 200 when omitted (at most 2000).",
        required = false,
    )
    val max_lines: Int? = null,
) : ToolParameters

@Serializable
data class WriteFileParams(
    @ToolParam(description = "Path of the file to write, relative to the coding session workspace.")
    val path: String,
    @ToolParam(description = "Full new contents of the file. Text only; binary deliverables are produced by a script instead.")
    val content: String,
) : ToolParameters

@Serializable
data class EditFileParams(
    @ToolParam(description = "Path of the file to edit, relative to the coding session workspace.")
    val path: String,
    @ToolParam(description = "The exact existing text to replace. Only the first exact occurrence is replaced.")
    val old_text: String,
    @ToolParam(description = "The text to replace old_text with.")
    val new_text: String,
) : ToolParameters

@Serializable
class ListCodingEnvironmentsParams : ToolParameters

@Serializable
data class ListSessionCheckpointsParams(
    @ToolParam(
        description = "Optional environment name to filter checkpoints.",
        required = false,
    )
    val environment: String? = null,
    @ToolParam(
        description = "Optional git branch name to filter checkpoints.",
        required = false,
    )
    val branch: String? = null,
) : ToolParameters

@Serializable
class ListProcessesParams : ToolParameters

@Serializable
data class ReadProcessLogParams(
    @ToolParam(description = "The process_id returned when the background command was started.")
    val process_id: String,
    @ToolParam(
        description = "Optional number of trailing log lines to return. Omit for the default tail.",
        required = false,
    )
    val lines: Int? = null,
) : ToolParameters

@Serializable
data class KillProcessParams(
    @ToolParam(description = "The process_id of the background process to terminate.")
    val process_id: String,
) : ToolParameters

@Serializable
class CodingSessionStatusParams : ToolParameters

@Serializable
data class SetCodingTodosParams(
    @ToolParam(
        description = "The full replacement todo list for the coding session, as task strings in order.",
    )
    val todos: List<String>,
) : ToolParameters

@Serializable
class StopCodingSessionParams : ToolParameters
