package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock

/** Single source for the steering tests' default turn key parts. */
internal val defaultChatId = ChatId("chat")
internal val defaultAssistantMessageId = MessageId("assistant")
internal val defaultTurnKey = ActiveChatTurnKey(defaultChatId, defaultAssistantMessageId)

/** Shared [TurnSession] factory for the steering tests; callers invoke `TurnSession.start()`. */
internal fun started(
    steerPort: TurnSteerPort,
    chatPort: FakeChatPort = FakeChatPort(),
    messagePort: FakeMessagePort = FakeMessagePort(),
    mode: Mode = Mode.DEFAULT,
    primaryModelType: ModelType = ModelType.DEFAULT,
    turnKey: ActiveChatTurnKey = defaultTurnKey,
): TurnSession {
    val factory =
        TurnSessionFactory(
            chatPort = chatPort,
            snapshotPort = FakeActiveChatTurnSnapshotPort(),
            clock = SystemClock(),
            embeddingEngine = FakeEmbeddingEngine(),
            messagePort = messagePort,
            extractedUrlTracker = FakeExtractedUrlTracker(),
        )
    factory.steerPort = steerPort
    return factory.start(
        mode = mode,
        key = turnKey,
        userMessageId = MessageId("user"),
        primaryModelType = primaryModelType,
    )
}
