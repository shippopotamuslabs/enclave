package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import com.browntowndev.enclave.domain.util.capHeadTail

internal class CacFileToolHandlers(
    private val cacSessionPort: CacSessionPort,
) {
    internal suspend fun readFile(
        sessionId: String,
        params: ReadFileParams,
    ): CacToolOutcome {
        val invalid = invalidPathOutcome(params.path)
        val outcome =
            if (invalid != null) {
                invalid
            } else {
                readWindow(sessionId, params)
            }
        return outcome
    }

    internal suspend fun readWindow(
        sessionId: String,
        params: ReadFileParams,
    ): CacToolOutcome.FileRead {
        val content = cacSessionPort.readFile(sessionId, params.path)
        val lines = if (content.isEmpty()) emptyList() else content.lines()
        val startLine = params.start_line.coerceAtLeast(1)
        val maxLines = (params.max_lines ?: DEFAULT_MAX_LINES).coerceIn(1, MAX_MAX_LINES)
        val from = minOf(startLine - 1, lines.size)
        val to = minOf(from + maxLines, lines.size)
        val capped = capHeadTail(lines.subList(from, to).joinToString("\n"), MAX_READ_CHARS)
        val truncated = capped.omittedChars > 0 || to < lines.size
        return CacToolOutcome.FileRead(
            path = params.path,
            content = capped.text,
            startLine = startLine,
            totalLines = lines.size,
            truncated = truncated,
        )
    }

    internal suspend fun writeFile(
        sessionId: String,
        params: WriteFileParams,
    ): CacToolOutcome {
        val invalid = invalidPathOutcome(params.path)
        val outcome =
            if (invalid != null) {
                invalid
            } else {
                cacSessionPort.writeFile(sessionId, params.path, params.content)
                CacToolOutcome.FileWritten(path = params.path)
            }
        return outcome
    }

    internal suspend fun editFile(
        sessionId: String,
        params: EditFileParams,
    ): CacToolOutcome {
        val invalid = invalidPathOutcome(params.path)
        val outcome =
            if (invalid != null) {
                invalid
            } else {
                cacSessionPort.editFile(sessionId, params.path, params.old_text, params.new_text)
                CacToolOutcome.FileWritten(path = params.path)
            }
        return outcome
    }
}
