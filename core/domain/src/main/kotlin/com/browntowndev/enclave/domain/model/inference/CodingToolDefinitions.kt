package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.cac.LivingDocumentContract

// ENC-1493: cohesive catalog table for the 13 coding tool definitions; splitting would scatter one tool family.
@Suppress("LargeClass")
internal object CodingToolDefinitions {
    val START_CODING_SESSION =
        ToolDefinition(
            name = "start_coding_session",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("list_coding_environments"),
            description =
                "Start a remote coding session in a sandbox environment on the user's configured coding daemon. " +
                    "Use this when the task needs to test something, " +
                    "run commands, or edit files in a remote workspace or repository project. " +
                    "The session is managed by the host for this chat; never supply a session id. " +
                    "Optional environment and project select the sandbox; omit them to use the user's configured defaults. " +
                    "For a brand-new project with no repo and no published environment, omit both values to start " +
                    "in the default workspace and bootstrap there; never invent an environment name — an " +
                    "unpublished environment cannot be created from chat. " +
                    "For deliverable files of any type (PDF, Word, Excel, slides, data, HTML), confirm a curated " +
                    "environment is published and place finished deliverables " +
                    "${LivingDocumentContract.OUTBOX_PLACEMENT_CLAUSE}. " +
                    "Read ${LivingDocumentContract.CONTRACT_PATH} in the session workspace for the deliverables " +
                    "rules and include them in the session task; before authoring HTML, also follow its " +
                    "living-HTML annex. " +
                    "Optional branch checks out that branch on a repo-bound environment. " +
                    "Optional checkpoint_id restores a saved session checkpoint directly (discover via " +
                    "list_session_checkpoints; there is no separate resume tool). " +
                    "Selection rules: 'resume branch X' picks the newest non-expired checkpoint for that " +
                    "environment and branch; a date reference (e.g. 'from Tuesday') picks the newest " +
                    "non-expired checkpoint at or before that date; on ties or ambiguity, ask the user " +
                    "instead of guessing. If an explicit checkpoint_id returns checkpoint_expired (with " +
                    "expiry date) or checkpoint_restore_failed, report the named error to the user and " +
                    "never silently start a fresh session.",
            parametersClass = StartCodingSessionParams::class,
            displayName = "Starting coding session...",
            catalogAliases =
                listOf(
                    "cloud_coding_environment",
                    "remote_coding_session",
                    "enclave_environment",
                    "sandbox_session",
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases =
                        listOf(
                            ToolParameterAlias(alias = "env", canonical = "environment"),
                            ToolParameterAlias(alias = "repo", canonical = "project"),
                            ToolParameterAlias(alias = "checkpointId", canonical = "checkpoint_id"),
                        ),
                ),
        )

    val LIST_CODING_ENVIRONMENTS =
        ToolDefinition(
            name = "list_coding_environments",
            categories = listOf(ToolCategory.CODING),
            description =
                "List the available coding environments on the user's configured coding daemon, with each " +
                    "environment's published status and version, plus the configured default environment and " +
                    "default project. Use to answer which coding environments or projects are available, and " +
                    "where a coding session would run, before starting one. A project may be an owner/repo " +
                    "slug passed directly to start_coding_session. If no published environment or known project " +
                    "fits new work, omit environment and project to start in the default workspace instead of " +
                    "inventing a name. Read-only: works before any coding " +
                    "session exists; no session is required or created.",
            parametersClass = ListCodingEnvironmentsParams::class,
            displayName = "Listing coding environments...",
            catalogAliases =
                listOf(
                    "list_coding_projects",
                    "available_coding_environments",
                    "which_coding_environments",
                ),
        )

    val LIST_SESSION_CHECKPOINTS =
        ToolDefinition(
            name = "list_session_checkpoints",
            categories = listOf(ToolCategory.CODING),
            description =
                "List saved coding session checkpoints for repository environments from the user's coding daemon, " +
                    "newest first, optionally " +
                    "filtered by environment and branch. Returns checkpoint_id, environment, branch, " +
                    "head_commit, title, taken_at, last_activity_at, expires_at, and dirty_at_capture. " +
                    "Selection rules: 'resume branch X' picks the newest non-expired checkpoint for that " +
                    "environment and branch; a date reference (e.g. 'from Tuesday') picks the newest " +
                    "non-expired checkpoint at or before that date; on ties or ambiguity, ask the user " +
                    "instead of guessing. Pass the chosen checkpoint_id to start_coding_session; never " +
                    "silently start a fresh session when checkpoint_expired or checkpoint_restore_failed " +
                    "is returned. Read-only: works before any coding session exists; no session is " +
                    "required or created.",
            parametersClass = ListSessionCheckpointsParams::class,
            displayName = "Listing session checkpoints...",
            catalogAliases =
                listOf(
                    "session_checkpoints",
                    "saved_coding_sessions",
                    "list_saved_sessions",
                ),
        )

    val RUN_COMMAND =
        ToolDefinition(
            name = "run_command",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Run a shell command in the sandbox workspace of the remote coding session and return stdout, " +
                    "stderr, and the exit code. Use for a build, to test code, run a script, or run a terminal " +
                    "command in the remote repository workspace on the coding daemon: build the project, run " +
                    "the test suite. Requires an active coding session. " +
                    "Put finished deliverables ${LivingDocumentContract.OUTBOX_PLACEMENT_CLAUSE}; " +
                    "files elsewhere in the workspace are scratch and are removed when the " +
                    "session ends. " +
                    "Set background=true for long-running commands to detach them and receive a process_id " +
                    "for list_processes, read_process_log, and kill_process.",
            parametersClass = RunCommandParams::class,
            displayName = "Running command...",
            catalogAliases =
                listOf(
                    "shell_command",
                    "terminal_command",
                    "run_shell_command",
                    "sandbox_shell",
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases =
                        listOf(
                            ToolParameterAlias(alias = "timeout", canonical = "timeout_ms"),
                            ToolParameterAlias(alias = "timeoutMs", canonical = "timeout_ms"),
                        ),
                ),
            resultPolicy = ToolResultPolicy(spillStoredCopyOnly = true),
        )

    val READ_FILE =
        ToolDefinition(
            name = "read_file",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Read a text (code) file from the remote coding session workspace by relative path. " +
                    "Open source files in the remote repository project to inspect code before editing it. " +
                    "Requires an active coding session.",
            parametersClass = ReadFileParams::class,
            displayName = "Reading file...",
            catalogAliases =
                listOf(
                    "read_workspace_file",
                    "open_source_file",
                    "inspect_file",
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases =
                        listOf(
                            ToolParameterAlias(alias = "file_path", canonical = "path"),
                            ToolParameterAlias(alias = "startLine", canonical = "start_line"),
                            ToolParameterAlias(alias = "maxLines", canonical = "max_lines"),
                        ),
                ),
            resultPolicy = ToolResultPolicy(spillStoredCopyOnly = true),
        )

    val WRITE_FILE =
        ToolDefinition(
            name = "write_file",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Write a text file in the remote coding session workspace, creating it or replacing its contents. " +
                    "Create new source (code) files in the remote repository project workspace. " +
                    "Text files only: binary deliverables (docx, xlsx, pdf) cannot be written this way — " +
                    "produce them by running a script in the session (for example python-docx), then place " +
                    "the finished file in the session outbox. " +
                    "Put every file the user should keep in outbox/ in the session workspace: at session " +
                    "end everything there transfers to the user, and files left outside outbox/ are removed. " +
                    "The path is relative to the workspace. Requires an active coding session.",
            parametersClass = WriteFileParams::class,
            displayName = "Writing file...",
            catalogAliases =
                listOf(
                    "create_workspace_file",
                    "write_source_file",
                    "create_file",
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases = listOf(ToolParameterAlias(alias = "file_path", canonical = "path")),
                ),
        )

    val EDIT_FILE =
        ToolDefinition(
            name = "edit_file",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Replace the first exact occurrence of old_text with new_text in a file in the remote coding " +
                    "session workspace. Edit or modify a source file in the remote repository project; " +
                    "old_text must match the file contents exactly at that first occurrence. " +
                    "Requires an active coding session.",
            parametersClass = EditFileParams::class,
            displayName = "Editing file...",
            catalogAliases =
                listOf(
                    "edit_source_file",
                    "replace_file_text",
                    "modify_file",
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases =
                        listOf(
                            ToolParameterAlias(alias = "file_path", canonical = "path"),
                            ToolParameterAlias(alias = "oldText", canonical = "old_text"),
                            ToolParameterAlias(alias = "newText", canonical = "new_text"),
                        ),
                ),
        )

    val LIST_PROCESSES =
        ToolDefinition(
            name = "list_processes",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "List the background processes (jobs) running in the coding session sandbox workspace, " +
                    "with process ids and status. Use to see running builds, tests, and shell jobs in the " +
                    "remote workspace. Requires an active coding session.",
            parametersClass = ListProcessesParams::class,
            displayName = "Listing processes...",
            catalogAliases =
                listOf(
                    "list_background_processes",
                    "show_running_processes",
                    "background_processes",
                ),
        )

    val READ_PROCESS_LOG =
        ToolDefinition(
            name = "read_process_log",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Read the captured output log of a background process in the coding session by process_id. " +
                    "Use for build output, test logs, and shell output from the remote workspace sandbox. " +
                    "Requires an active coding session.",
            parametersClass = ReadProcessLogParams::class,
            displayName = "Reading process log...",
            catalogAliases =
                listOf(
                    "read_background_log",
                    "process_output_log",
                    "background_process_output",
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases = listOf(ToolParameterAlias(alias = "processId", canonical = "process_id")),
                ),
            resultPolicy = ToolResultPolicy(spillStoredCopyOnly = true),
        )

    val KILL_PROCESS =
        ToolDefinition(
            name = "kill_process",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Terminate a background process in the coding session by process_id: stop or kill a running " +
                    "shell job, build, or test process in the remote sandbox workspace. " +
                    "Requires an active coding session.",
            parametersClass = KillProcessParams::class,
            displayName = "Stopping process...",
            catalogAliases =
                listOf(
                    "stop_background_process",
                    "terminate_process",
                    "kill_background_process",
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases = listOf(ToolParameterAlias(alias = "processId", canonical = "process_id")),
                ),
        )

    val CODING_SESSION_STATUS =
        ToolDefinition(
            name = "coding_session_status",
            categories = listOf(ToolCategory.CODING),
            description =
                "Check on the current remote coding session status for this chat: provisioning, running, waiting, " +
                    "done, failed, or stopped, plus environment, project, workdir, and todos. " +
                    "Use list_processes to inspect background processes. " +
                    "Use to get the session state or recover it after context loss. Returns no active session " +
                    "when none has been started for this chat.",
            parametersClass = CodingSessionStatusParams::class,
            displayName = "Checking coding session...",
            catalogAliases =
                listOf(
                    "remote_session_status",
                    "check_coding_session",
                    "session_status_check",
                ),
        )

    val SET_CODING_TODOS =
        ToolDefinition(
            name = "set_coding_todos",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Set the todo list for the coding session: the session task list and plan. Provide the full " +
                    "replacement list of task strings in order. Requires an active coding session in the " +
                    "remote workspace.",
            parametersClass = SetCodingTodosParams::class,
            displayName = "Updating todos...",
            catalogAliases =
                listOf(
                    "coding_todos",
                    "set_task_list",
                    "session_todo_list",
                ),
        )

    val STOP_CODING_SESSION =
        ToolDefinition(
            name = "stop_coding_session",
            categories = listOf(ToolCategory.CODING),
            prerequisites = setOf("start_coding_session"),
            description =
                "Stop (end) the remote coding session for this chat and tear down its sandbox. " +
                    "Use when the coding task is finished. The chat can start a fresh session afterwards " +
                    "in the remote workspace.",
            parametersClass = StopCodingSessionParams::class,
            displayName = "Stopping coding session...",
            catalogAliases =
                listOf(
                    "stop_remote_session",
                    "end_coding_session",
                    "teardown_sandbox",
                ),
        )
}
