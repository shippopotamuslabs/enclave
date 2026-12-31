package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.cac.IngestCacSessionArtifactsUseCase
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus

/** Assistant [Message] carrying one completed tool call (ENC-1357 turn-end pull fixtures). */
fun assistantMessageWithToolCall(
    id: String = "msg-1",
    chatId: String = "chat-1",
    toolName: String = "run_command",
    messageState: MessageState = MessageState.COMPLETE,
    failureKind: String? = null,
): Message =
    Message(
        id = MessageId(id),
        chatId = ChatId(chatId),
        content = Content(text = "done"),
        role = Role.ASSISTANT,
        messageState = messageState,
        failureKind = failureKind,
        transcriptSegments =
            listOf(
                MessageTranscriptSegment.ToolCalls(
                    ordinal = 0,
                    calls =
                        listOf(
                            ToolCallRecord(
                                callId = "call-1",
                                toolName = toolName,
                                status = ToolCallStatus.COMPLETED,
                            ),
                        ),
                ),
            ),
    )

/**
 * Real [IngestCacSessionArtifactsUseCase] over fakes (ENC-1357): the one
 * construction lifecycle and worker tests share instead of hand-rolling.
 */
fun fakeIngestCacSessionArtifactsUseCase(
    messagePort: MessagePort = FakeMessagePort(),
    artifactPort: FakeCacArtifactPort = FakeCacArtifactPort(),
    itemPort: FakeLibraryItemPort = FakeLibraryItemPort(),
): IngestCacSessionArtifactsUseCase =
    IngestCacSessionArtifactsUseCase(
        artifactPort,
        IngestLibraryItemUseCase(
            itemPort,
            TestClock(0L),
            FakeLivingPublishGatePort(),
            FakeLibraryItemStatePort(),
        ),
        FakeLibraryFileStorePort(),
        FakeLibraryItemTitlePort(),
        messagePort,
    )
