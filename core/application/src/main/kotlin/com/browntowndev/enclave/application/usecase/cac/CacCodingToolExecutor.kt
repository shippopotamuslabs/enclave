package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Use case executing CAC coding tools (ENC-393): one specific unit of
 * orchestrated work — run a model-issued command/file tool against the
 * chat's bound daemon session. It consumes outbound ports only
 * ([CacSessionPort], [CacChatBindingStorePort], [SettingsPort]) and domain
 * types; it implements no port. The infrastructure adapter
 * (CompositeToolExecutor in :core:infrastructure:data) decodes wire
 * arguments through its codec and delegates here with typed parameters.
 *
 * The daemon session id never appears in results. Daemon and transport
 * failures become typed soft failures ([CacToolSoftFailure]) the model can
 * react to; a missing configuration fails loud like the search tools.
 */
@Singleton
class CacCodingToolExecutor
    @Inject
    constructor(
        private val cacSessionPort: CacSessionPort,
        private val bindingStore: CacChatBindingStorePort,
        private val settingsPort: SettingsPort,
    ) {
        suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            val (params, chatId) = decodedParamsAndChatId(request)
            val settings = settingsPort.settingsFlow.first()
            if (!settings.isCacConfigured) {
                throw IllegalStateException("CAC remote coding is not configured in settings")
            }
            val resultJson = codingResultJson(params, chatId)
            return ToolExecutionResult(request.toolName, resultJson)
        }

        private fun decodedParamsAndChatId(request: ToolCallRequest): Pair<ToolParameters, ChatId> {
            val params =
                request.parameters
                    ?: throw IllegalStateException(
                        "${request.toolName} parameters must be decoded by the adapter before delegation",
                    )
            val chatId =
                request.chatId
                    ?: throw IllegalStateException("${request.toolName} requires a chat id")
            return params to chatId
        }

        private suspend fun codingResultJson(
            params: ToolParameters,
            chatId: ChatId,
        ): String {
            val binding = bindingStore.get(chatId.value)
            val resultJson =
                when {
                    binding == null || binding.pendingStop || binding.status.isTerminal ->
                        softFailureJson(CacToolSoftFailure(CacToolErrorCode.NO_ACTIVE_CODING_SESSION))
                    binding.status == CacSessionStatus.PROVISIONING ->
                        softFailureJson(CacToolSoftFailure(CacToolErrorCode.CODING_SESSION_PROVISIONING))
                    else -> executeValid(params, binding.sessionId)
                }
            return resultJson
        }

        private suspend fun executeValid(
            params: ToolParameters,
            sessionId: String,
        ): String {
            val resultJson =
                try {
                    when (params) {
                        is RunCommandParams -> runCommand(sessionId, params)
                        is ReadFileParams -> readFile(sessionId, params)
                        is WriteFileParams -> writeFile(sessionId, params)
                        is EditFileParams -> editFile(sessionId, params)
                        else -> throw IllegalStateException("Unsupported coding tool parameters: ${params::class.simpleName}")
                    }
                } catch (error: CacRemoteException) {
                    softFailureJson(mapFailure(error))
                }
            return resultJson
        }

        private suspend fun runCommand(
            sessionId: String,
            params: RunCommandParams,
        ): String {
            require(params.command.isNotBlank()) { "Tool argument 'command' is required" }
            val outcome = cacSessionPort.execute(sessionId, params.command, params.timeout_ms, params.background)
            val resultJson =
                when (outcome) {
                    is CacExecOutcome.Completed -> completedJson(outcome)
                    is CacExecOutcome.Background ->
                        buildJsonObject {
                            put("background", true)
                            put("process_id", outcome.processId)
                        }.toString()
                }
            return resultJson
        }

        private fun completedJson(outcome: CacExecOutcome.Completed): String {
            val stdout = capHeadTail(outcome.stdout, MAX_STREAM_CHARS)
            val stderr = capHeadTail(outcome.stderr, MAX_STREAM_CHARS)
            val omitted = stdout.second + stderr.second
            val json =
                buildJsonObject {
                    put("exit_code", outcome.exitCode)
                    put("stdout", stdout.first)
                    put("stderr", stderr.first)
                    put("truncated", omitted > 0)
                    put("omitted_chars", omitted)
                }
            return json.toString()
        }

        private suspend fun readFile(
            sessionId: String,
            params: ReadFileParams,
        ): String {
            val invalid = invalidPathResult(params.path)
            val resultJson =
                if (invalid != null) {
                    invalid
                } else {
                    readWindow(sessionId, params)
                }
            return resultJson
        }

        private suspend fun readWindow(
            sessionId: String,
            params: ReadFileParams,
        ): String {
            val content = cacSessionPort.readFile(sessionId, params.path)
            val lines = if (content.isEmpty()) emptyList() else content.lines()
            val startLine = params.start_line.coerceAtLeast(1)
            val maxLines = (params.max_lines ?: DEFAULT_MAX_LINES).coerceIn(1, MAX_MAX_LINES)
            val from = minOf(startLine - 1, lines.size)
            val to = minOf(from + maxLines, lines.size)
            val capped = capHeadTail(lines.subList(from, to).joinToString("\n"), MAX_READ_CHARS)
            val truncated = capped.second > 0 || to < lines.size
            val json =
                buildJsonObject {
                    put("path", params.path)
                    put("content", capped.first)
                    put("start_line", startLine)
                    put("total_lines", lines.size)
                    put("truncated", truncated)
                }
            return json.toString()
        }

        private suspend fun writeFile(
            sessionId: String,
            params: WriteFileParams,
        ): String {
            val invalid = invalidPathResult(params.path)
            val resultJson =
                if (invalid != null) {
                    invalid
                } else {
                    cacSessionPort.writeFile(sessionId, params.path, params.content)
                    okJson(params.path)
                }
            return resultJson
        }

        private suspend fun editFile(
            sessionId: String,
            params: EditFileParams,
        ): String {
            val invalid = invalidPathResult(params.path)
            val resultJson =
                if (invalid != null) {
                    invalid
                } else {
                    cacSessionPort.editFile(sessionId, params.path, params.old_text, params.new_text)
                    okJson(params.path)
                }
            return resultJson
        }

        private fun invalidPathResult(path: String): String? {
            val reason =
                when {
                    path.isBlank() -> "path must not be blank"
                    isAbsolutePath(path) -> "absolute paths are not allowed"
                    path.split('/', '\\').any { it == ".." } -> "paths must not contain '..' segments"
                    else -> null
                }
            val result =
                reason?.let {
                    softFailureJson(
                        CacToolSoftFailure(
                            CacToolErrorCode.INVALID_PATH,
                            "Invalid path '$path': $it. Paths must be relative to the coding session workspace.",
                        ),
                    )
                }
            return result
        }

        private fun isAbsolutePath(path: String): Boolean =
            path.startsWith("/") || path.startsWith("\\") || ABSOLUTE_WINDOWS_PATH.containsMatchIn(path)

        /** Keeps head and tail of [text] within [cap] chars, marking the omitted middle. */
        private fun capHeadTail(
            text: String,
            cap: Int,
        ): Pair<String, Int> {
            val capped =
                if (text.length <= cap) {
                    text to 0
                } else {
                    val headLength = cap * 2 / 3
                    val tailLength = cap - headLength
                    val omitted = text.length - headLength - tailLength
                    val marker = "\n[... $omitted characters omitted ...]\n"
                    (text.substring(0, headLength) + marker + text.substring(text.length - tailLength)) to omitted
                }
            return capped
        }

        private fun okJson(path: String): String =
            buildJsonObject {
                put("ok", true)
                put("path", path)
            }.toString()

        private fun softFailureJson(failure: CacToolSoftFailure): String =
            buildJsonObject {
                put("error", failure.code.code)
                put("message", failure.message)
            }.toString()

        private fun mapFailure(error: CacRemoteException): CacToolSoftFailure =
            when (error) {
                is CacRemoteException.SessionGone ->
                    CacToolSoftFailure(
                        CacToolErrorCode.NO_ACTIVE_CODING_SESSION,
                        "The coding session no longer exists. Call start_coding_session to create a new one.",
                    )
                is CacRemoteException.DaemonError ->
                    CacToolSoftFailure(CacToolErrorCode.CODING_DAEMON_ERROR, error.errorMessage)
                else ->
                    CacToolSoftFailure(
                        CacToolErrorCode.CODING_DAEMON_ERROR,
                        error.message ?: CacToolErrorCode.CODING_DAEMON_ERROR.defaultMessage,
                    )
            }

        private companion object {
            const val MAX_STREAM_CHARS = 6_000
            const val MAX_READ_CHARS = 12_000
            const val DEFAULT_MAX_LINES = 200
            const val MAX_MAX_LINES = 2_000
            val ABSOLUTE_WINDOWS_PATH = Regex("^[A-Za-z]:[\\\\/]")
        }
    }
