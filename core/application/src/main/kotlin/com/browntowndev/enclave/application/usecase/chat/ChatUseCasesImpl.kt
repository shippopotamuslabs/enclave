package com.browntowndev.enclave.application.usecase.chat

import javax.inject.Inject

class ChatUseCasesImpl
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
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
