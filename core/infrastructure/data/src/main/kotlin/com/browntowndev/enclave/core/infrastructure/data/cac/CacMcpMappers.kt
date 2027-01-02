package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import com.browntowndev.enclave.domain.model.cac.CacCompletionInfo
import com.browntowndev.enclave.domain.model.cac.CacCreatedSession
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacFailureInfo
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacWaitingInfo
import kotlinx.serialization.SerializationException

/**
 * Wire DTO -> domain mapping for CAC MCP payloads (ENC-386). Status strings
 * go through the domain `fromWire` mapping, so unrecognized daemon values
 * degrade to `UNKNOWN` instead of failing the decode.
 */
internal fun CacSessionStateDto.toDomain(): CacSessionState =
    CacSessionState(
        sessionId = sessionId,
        status = CacSessionStatus.fromWire(status),
        environment = environment,
        project = project,
        provider = provider,
        createdAt = createdAt,
        lastActivityAt = lastActivityAt,
        todos = todos.map { it.toDomain() },
        processes = processes.map { it.toDomain() },
        waiting = waiting?.let { CacWaitingInfo(question = it.question, since = it.since) },
        completion = completion?.let { CacCompletionInfo(summary = it.summary, at = it.at) },
        failure = failure?.let { CacFailureInfo(error = it.error, at = it.at) },
    )

internal fun CacTodoDto.toDomain(): CacTodoItem = CacTodoItem.normalized(text = text, status = status)

internal fun CacProcessDto.toDomain(): CacProcessInfo =
    CacProcessInfo(
        processId = processId,
        command = command,
        startedAt = startedAt,
        pid = pid,
        exitedAt = exitedAt,
        exitCode = exitCode,
    )

internal fun CacCreatedSessionDto.toDomain(): CacCreatedSession =
    CacCreatedSession(
        sessionId = sessionId,
        environment = environment,
        project = project,
        provider = provider,
        workdir = workdir,
        status = CacSessionStatus.fromWire(status),
        outboxDir = outboxDir.orEmpty(),
        outboxGuidance = outboxGuidance.orEmpty(),
    )

internal fun CacExecResultDto.toDomain(): CacExecOutcome =
    processId?.takeIf { it.isNotBlank() }?.let { CacExecOutcome.Background(processId = it) }
        ?: CacExecOutcome.Completed(stdout = stdout, stderr = stderr, exitCode = exitCode)

internal fun CacEnvironmentDto.toDomain(): CacEnvironmentInfo =
    CacEnvironmentInfo(
        name = name,
        status = CacEnvironmentStatus.fromWire(status),
        version = version,
        repoSlug = repo?.trim().orEmpty(),
        checkpointRef =
            (publishedCheckpointRef ?: checkpointRef)
                ?.takeIf { it.isNotBlank() },
    )

internal fun CacStopSessionDto.toDomain(): CacCheckpointStopResult =
    CacCheckpointStopResult(
        checkpointId = checkpointId?.takeIf { it.isNotBlank() },
        expiresAt = expiresAt?.takeIf { it.isNotBlank() },
    )

internal fun CacSessionCheckpointDto.toDomain(): CacSessionCheckpoint =
    CacSessionCheckpoint(
        checkpointId = checkpointId,
        environment = environment,
        repo = repo,
        branch = branch,
        headCommit = headCommit,
        title = title,
        takenAt = takenAt,
        lastActivityAt = lastActivityAt,
        expiresAt = expiresAt,
        dirtyAtCapture = dirtyAtCapture,
    )

/**
 * Shared CAC payload decode for infrastructure adapters (ENC-387): extracted
 * from CacSessionPortImpl so the connection tester decodes env.list through
 * the same [cacMcpJson] configuration. Malformed payloads surface as
 * [CacRemoteException.TransportIo], matching session-op behavior.
 */
internal inline fun <reified T> decodeCacPayload(text: String): T =
    try {
        cacMcpJson.decodeFromString<T>(text)
    } catch (error: SerializationException) {
        throw CacRemoteException.TransportIo(error)
    }
