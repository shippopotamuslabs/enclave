package com.browntowndev.enclave.application.usecase.chat

import javax.inject.Inject

class ChatUseCasesImpl
    // ENC-1432 (LongParameterList): Hilt DI constructor: each parameter is a distinct injected port/use-case
    @Suppress("LongParameterList")
    @Inject
    constructor(
        override val createChatUseCase: CreateChatUseCase,
        override val createAssistantPlaceholderUseCase: CreateAssistantPlaceholderUseCase,
        override val submitPromptUseCase: SubmitPromptUseCase,
        override val mergeDbMessagesWithOptimisticUseCase: MergeDbMessagesWithOptimisticUseCase,
        override val generateChatResponseUseCase: GenerateChatResponseUseCase,
        override val getChatCapablePresetsUseCase: GetChatCapablePresetsUseCase,
        override val generateChatTitleUseCase: GenerateChatTitleUseCase,
        override val getChatUseCase: GetChatUseCase,
        override val mergeMessagesUseCase: MergeMessagesUseCase,
        override val listenToSpeechUseCase: ListenToSpeechUseCase,
        override val processFileAttachmentUseCase: ProcessFileAttachmentUseCase,
    ) : ChatUseCases
