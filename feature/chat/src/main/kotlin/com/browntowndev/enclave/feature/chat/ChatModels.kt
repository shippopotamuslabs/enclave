package com.browntowndev.enclave.feature.chat

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackPromptUi
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.feature.chat.delegates.SpeechNoticeState
import com.browntowndev.enclave.feature.chat.stats.ChatStatsSheetUiState
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsSheetUiState

enum class ChatModeUi(
    @param:StringRes val displayNameRes: Int,
    @param:DrawableRes val iconRes: Int,
) {
    DEFAULT(R.string.mode_default, R.drawable.bolt),
    COUNCIL(R.string.mode_council, R.drawable.merge),
    OTHER(R.string.mode_other, R.drawable.robot),
}

/**
 * Header source badge for the selected chat model (ENC-593): presentation
 * mirror of the domain routing source, so no domain type enters UiState.
 * PROVIDED reads as Enclave Cloud in user-facing copy; "Provided" stays
 * internal-only.
 */
enum class ChatModelSourceUi {
    /** On-device model (domain ON_DEVICE): green "Local" chip. */
    LOCAL,

    /** Buy-your-own-key API model (domain API): bare warning-tinted Key icon (ENC-1273). */
    BYOK,

    /** Enclave Cloud model (domain PROVIDED): no badge; the model name alone shows (ENC-1273). */
    ENCLAVE_CLOUD,
}

/**
 * Whether a chat model is configured. The reducer sets CONFIGURED or
 * UNCONFIGURED from its first emission. UNKNOWN means no emission has
 * returned yet, so the UI must not claim either state.
 */
enum class ChatModelConfigurationUi {
    /** No configuration emission has returned yet. */
    UNKNOWN,

    /** A default chat model or a selected override exists. */
    CONFIGURED,

    /** No default chat model and no selected override exists. */
    UNCONFIGURED,
}

enum class MessageRole {
    User,
    Assistant,
}

enum class ToolCallBannerKind {
    SEARCH,
    EXTRACT,
    IMAGE,
    MEMORY,
    X_SEARCH,
    MEDIA,
    GENERIC,
}

enum class ResponseHapticPhase {
    None,
    ThinkingPulse,
    GeneratingBuzz,
}

/** Presentation seat-picker state: which council seat the picker serves. */
@Immutable
data class CouncilSeatPickerUi(
    val seat: PipelineStepUi,
    val slotLabel: String,
)

/** Presentation make-default prompt state after a council seat pick. */
@Immutable
data class CouncilSeatDefaultPromptUi(
    val seat: PipelineStepUi,
    val seatLabel: String,
    val modelDisplayName: String,
)

/** Presentation make-default prompt state after a chat picker pick (ENC-633). */
@Immutable
data class ChatSwapDefaultPromptUi(
    val modelDisplayName: String,
)

/** One queued (not yet delivered) steer shown at the bottom of the chat (ENC-1355). */
@Immutable
data class QueuedSteerUi(
    val id: String,
    val text: String,
    val held: Boolean,
)

/**
 * The queued steer currently held for editing (ENC-1355): its queue id and
 * the edit draft, kept apart from the normal composer input.
 */
@Immutable
data class SteerEditUi(
    val steerId: String,
    val draft: String,
)

@Immutable
data class ToolCallBannerUi(
    val kind: ToolCallBannerKind,
    val label: String,
    val webSearchSources: List<WebSearchSourceUi> = emptyList(),
)

/** Presentation mirror of the domain tool icon slot (ENC-1197). */
enum class ToolIconUi {
    SEARCH,
    GLOBE,
    ALTERNATE_EMAIL,
    TERMINAL,
    DESCRIPTION,
    HISTORY,
    IMAGE,
    MOVIE,
    MUSIC_NOTE,
    IMAGE_SEARCH,
    LINK,
    EXTENSION,
    BUILD,
}

/** Presentation mirror of the domain tool tint slot (ENC-1197). */
enum class ToolTintUi {
    INDIGO,
    SKY,
    TEAL,
    GREEN,
    AMBER,
    VIOLET,
    ROSE,
    SLATE,
}

/** Presentation mirror of a captured tool-call status (ENC-1197). */
enum class ToolCallStatusUi {
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    INTERRUPTED,
}

/** One labeled expanded field on a tool-call card (ENC-1197). */
@Immutable
data class ToolCallDetailFieldUi(
    val label: String,
    val value: String,
)

/**
 * One list row inside a tool-call card detail (ENC-1197), e.g. a web result
 * title and domain. [titleLabel] / [valueLabel] sentence-case the tabular
 * source keys for the output-table header (ENC-1197 mockup pass).
 */
@Immutable
data class ToolCallDetailRowUi(
    val title: String,
    val subtitle: String? = null,
    val titleLabel: String? = null,
    val valueLabel: String? = null,
)

/**
 * Presentation model for one captured tool call (ENC-1197): everything the
 * summary row and bottom sheet show, mapped from the domain record in the
 * feature layer so no domain type reaches a composable.
 */
@Immutable
data class ToolCallCardUi(
    val callId: String,
    val toolName: String,
    val title: String,
    val iconToken: ToolIconUi,
    val tintToken: ToolTintUi,
    val status: ToolCallStatusUi,
    val summary: String,
    val durationText: String? = null,
    /** Raw duration so the sheet header can total the wave (ENC-1197 mockup pass). */
    val durationMs: Long? = null,
    val fields: List<ToolCallDetailFieldUi> = emptyList(),
    val rows: List<ToolCallDetailRowUi> = emptyList(),
    val previewText: String? = null,
    val argumentsJson: String = "",
    val argumentsTruncated: Boolean = false,
    val resultJson: String? = null,
    val resultTruncated: Boolean = false,
    /**
     * Workspace path this call touched, set only for the file-writing tools
     * (ENC-1446): the structured source for files-touched counts, derived in
     * the mapper from the raw parser key before label formatting.
     */
    val touchedFilePath: String? = null,
)

@Immutable
sealed class TranscriptSegmentUi {
    abstract val ordinal: Int

    @Immutable
    data class ThinkingBlock(
        override val ordinal: Int,
        val text: String,
        val durationSeconds: Long?,
        val thinkingStartTimeMs: Long? = null,
        val isStreaming: Boolean = false,
    ) : TranscriptSegmentUi()

    @Immutable
    data class AnswerBlock(
        override val ordinal: Int,
        val text: String,
        val isStreaming: Boolean = false,
        /** True when a consumed user steer closed this partial (ENC-1210). */
        val interrupted: Boolean = false,
    ) : TranscriptSegmentUi()

    /** One tool-call wave (ENC-1197): the quiet summary row, opening the sheet for this wave only. */
    @Immutable
    data class ToolCallsRow(
        override val ordinal: Int,
        val label: String,
        val isRunning: Boolean,
        val calls: List<ToolCallCardUi>,
        /** Failed calls in this wave; drives the row's "M failed" chip on mixed waves (ENC-1197 golden review). */
        val failedCount: Int = 0,
    ) : TranscriptSegmentUi()

    /** A consumed mid-turn user steer (ENC-1210): the user's verbatim text, shown in place. */
    @Immutable
    data class UserSteer(
        override val ordinal: Int,
        val verbatim: String,
    ) : TranscriptSegmentUi()
}

@Immutable
data class ChatMessage(
    val id: String,
    val chatId: String,
    val role: MessageRole,
    val content: ContentUi,
    val formattedTimestamp: String,
    val indicatorState: IndicatorState? = null,
    val modelDisplayName: String = "",
    val webSearchSources: List<WebSearchSourceUi> = emptyList(),
    val transcriptSegments: List<TranscriptSegmentUi> = emptyList(),
)

@Immutable
data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val speechState: ChatSpeechStateUi = ChatSpeechStateUi.Idle,
    val dictationNotices: SpeechNoticeState = SpeechNoticeState(),
    val selectedImageUris: List<String> = emptyList(),
    val selectedFileName: String? = null,
    val isPhotoAttachmentEnabled: Boolean = false,
    val photoAttachmentMaxItems: Int = 1,
    val photoAttachmentDisabledReason: String? = null,
    val selectedMode: ChatModeUi = ChatModeUi.DEFAULT,
    val isGlobalInferenceBlocked: Boolean = false,
    val shieldReason: String? = null,
    val hapticResponse: Boolean = false,
    val responseHapticPhase: ResponseHapticPhase = ResponseHapticPhase.None,
    val chatId: String? = null,
    val isGenerating: Boolean = false,
    val canStop: Boolean = true,
    val hasActiveIndicator: Boolean = false,
    val activeIndicatorMessageId: String? = null,
    val backgroundInferenceEnabled: Boolean = true,
    val hasTtsProviderAssigned: Boolean = false,
    val liveVoiceState: LiveVoiceUiState = LiveVoiceUiState.Idle,
    val selectedModeModelName: String? = null,
    /** Header source badge for [selectedModeModelName] (ENC-593); null = no badge. */
    val selectedModeSource: ChatModelSourceUi? = null,
    val modeModelNames: Map<ChatModeUi, String?> = emptyMap(),
    val chatModelConfiguration: ChatModelConfigurationUi = ChatModelConfigurationUi.UNKNOWN,
    val hasLiveVoiceProviderAssigned: Boolean = false,
    val isPlayingTts: Boolean = false,
    val isLoadingTts: Boolean = false,
    val isPausedTts: Boolean = false,
    val shareState: ShareState = ShareState.Idle,
    val isReadOnly: Boolean = false,
    val isModelOverrideSheetVisible: Boolean = false,
    val modelOverrideSheetLocalAssets: List<com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi> = emptyList(),
    val modelOverrideSheetApiAssets: List<com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi> = emptyList(),
    val modelOverrideSheetProvidedAssets: List<com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi> = emptyList(),
    val modelOverrideSheetSelectedSelection: com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection? = null,
    val responseStatsSheet: ResponseStatsSheetUiState = ResponseStatsSheetUiState(),
    val chatStatsSheet: ChatStatsSheetUiState = ChatStatsSheetUiState(),
    val cacSession: CacSessionUiState = CacSessionUiState(),
    val optionalPackPrompt: InFeatureOptionalPackPromptUi? = null,
    val councilSeatPicker: CouncilSeatPickerUi? = null,
    val pendingSeatDefaultPrompt: CouncilSeatDefaultPromptUi? = null,
    val pendingSwapDefaultPrompt: ChatSwapDefaultPromptUi? = null,
    /** ENC-1073: queued chat-level failure notices for the snackbar host, in arrival order. */
    val pendingNotices: List<ChatNotice> = emptyList(),
    /** Queued steers waiting on the active turn, in FIFO order (ENC-1355). Empty once delivered, retracted, or degraded. */
    val queuedSteers: List<QueuedSteerUi> = emptyList(),
    /** The queued steer held for editing, with its draft; null in the normal composer state. */
    val steerEdit: SteerEditUi? = null,
) {
    val codingEnvironmentMenu: CodingEnvironmentMenuUi?
        get() = if (isReadOnly) null else cacSession.codingEnvironmentMenu
}

@Immutable
sealed interface ShareState {
    data object Idle : ShareState

    data object ShowingSheet : ShareState

    data object Loading : ShareState

    @Immutable
    data class Success(
        val shareUrl: String,
    ) : ShareState

    @Immutable
    data class Error(
        val message: String,
    ) : ShareState

    @Immutable
    data class PendingImportConfirmation(
        val messageCount: Int,
        val isImporting: Boolean = false,
    ) : ShareState
}

sealed interface ShareUiEvent {
    data class OpenShareSheet(
        val shareUrl: String,
    ) : ShareUiEvent

    data class ImportedChat(
        val chatId: String,
    ) : ShareUiEvent
}

/**
 * Used in previews - various indicator states.
 */
val fakeLongMessages =
    listOf(
        // Message with Processing indicator
        ChatMessage(
            id = "1",
            chatId = "1",
            role = MessageRole.Assistant,
            content = ContentUi(text = ""),
            formattedTimestamp = "10:30 AM",
            indicatorState = IndicatorState.Processing,
            modelDisplayName = "Qwen 3 8B",
        ),
        // Message with Thinking indicator (streaming)
        ChatMessage(
            id = "2",
            chatId = "1",
            role = MessageRole.Assistant,
            content = ContentUi(text = ""),
            formattedTimestamp = "10:29 AM",
            indicatorState =
                IndicatorState.Thinking(
                    thinkingRaw =
                        "# Analysis in Progress\n\n" +
                            "Let me break down this problem step by step:\n\n" +
                            "1. First, I need to understand the core requirements\n" +
                            "2. Then analyze the existing codebase structure\n" +
                            "3. Finally, design an optimal solution\n\n" +
                            "```kotlin\n" +
                            "fun solve() {\n" +
                            "    val problem = analyze()\n" +
                            "    val solution = design(problem)\n" +
                            "    return implement(solution)\n" +
                            "}\n" +
                            "```",
                    thinkingDurationSeconds = 42,
                ),
            modelDisplayName = "Qwen 3 8B",
        ),
        // User message
        ChatMessage(
            id = "3",
            chatId = "1",
            role = MessageRole.User,
            content = ContentUi(text = "Can you explain how coroutines work in Kotlin?"),
            formattedTimestamp = "10:28 AM",
        ),
        // Message with Generating indicator (with thinking data)
        ChatMessage(
            id = "4",
            chatId = "1",
            role = MessageRole.Assistant,
            content = ContentUi(text = "Message with Generating indicator (with thinking data)"),
            formattedTimestamp = "10:27 AM",
            indicatorState =
                IndicatorState.Generating(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 15,
                            thinkingRaw =
                                "Kotlin coroutines are like lightweight threads. They allow you to write " +
                                    "asynchronous code in a sequential manner. Key concepts: **suspend functions**, " +
                                    "**Dispatchers**, and **Scopes**.\n\n- `launch` for fire-and-forget\n" +
                                    "- `async` for results\n- `flow` for streams",
                        ),
                ),
            modelDisplayName = "Qwen 3 8B",
        ),
        // Message with Complete indicator (with thinking data)
        ChatMessage(
            id = "5",
            chatId = "1",
            role = MessageRole.Assistant,
            content = ContentUi(text = "Message with Complete indicator (with thinking data)"),
            formattedTimestamp = "10:26 AM",
            indicatorState =
                IndicatorState.Complete(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 8,
                            thinkingRaw =
                                "Let me think about this more carefully...\n\n" +
                                    "## Key Points\n\n" +
                                    "1. **Simplicity** - Compose reduces boilerplate\n" +
                                    "2. **Declarative** - Describe UI, not steps\n" +
                                    "3. **Reactive** - Automatic recomposition",
                        ),
                ),
            modelDisplayName = "Qwen 3 8B",
        ),
        // Completed message with response
        ChatMessage(
            id = "6",
            chatId = "1",
            role = MessageRole.Assistant,
            content =
                ContentUi(
                    text =
                        "Jetpack Compose is Android's modern UI toolkit. It replaces XML layouts with declarative Kotlin code.\n\n" +
                            "**Key Benefits:**\n" +
                            "- Less boilerplate\n" +
                            "- Declarative syntax\n" +
                            "- Built-in state management\n\n" +
                            "```kotlin\n" +
                            "@Composable\n" +
                            "fun Greeting(name: String) {\n" +
                            "    Text(\"Hello, \$name!\")\n" +
                            "}\n" +
                            "```",
                ),
            formattedTimestamp = "10:25 AM",
            indicatorState = IndicatorState.Complete(thinkingData = null),
            modelDisplayName = "Qwen 3 8B",
        ),
        // User message
        ChatMessage(
            id = "7",
            chatId = "1",
            role = MessageRole.User,
            content = ContentUi(text = "Show me a code example"),
            formattedTimestamp = "10:24 AM",
        ),
        // Simple completed message
        ChatMessage(
            id = "8",
            chatId = "1",
            role = MessageRole.Assistant,
            content =
                ContentUi(
                    text = "Here's a complete example in Kotlin:\n\n```kotlin\nfun main() {\n    println(\"Hello, World!\")\n}\n```",
                ),
            formattedTimestamp = "10:23 AM",
            modelDisplayName = "Qwen 3 8B",
        ),
    )

/**
 * Focused sample for the Message List typography preview: user sans, Thought-for chrome, serif markdown body.
 */
val typographyPreviewMessages =
    listOf(
        ChatMessage(
            id = "typo-user",
            chatId = "1",
            role = MessageRole.User,
            content =
                ContentUi(
                    text =
                        "Explain how structured concurrency keeps cancellation safe when many " +
                            "child jobs are running.",
                ),
            formattedTimestamp = "10:31 AM",
        ),
        ChatMessage(
            id = "typo-assistant",
            chatId = "1",
            role = MessageRole.Assistant,
            content =
                ContentUi(
                    text =
                        """
                        ## Structured concurrency

                        Structured concurrency ties every child coroutine to a parent **scope** so nothing outlives the work you started. When the scope is cancelled, every child receives cancellation promptly.

                        ### Why it matters

                        1. **No leaked jobs** after a screen closes
                        2. **Predictable teardown** for streaming inference
                        3. **Easier debugging** — failure surfaces in one place

                        ```kotlin
                        suspend fun loadModel(path: String) = coroutineScope {
                            val weights = async { readWeights(path) }
                            val vocab = async { readVocab(path) }
                            Model(weights.await(), vocab.await())
                        }
                        ```

                        > Use `coroutineScope` or `supervisorScope` at feature boundaries; avoid `GlobalScope` in UI code.
                        """.trimIndent(),
                ),
            formattedTimestamp = "10:32 AM",
            indicatorState =
                IndicatorState.Complete(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 18,
                            thinkingRaw =
                                "Break down structured concurrency: parent scope, cancellation propagation, " +
                                    "and how it applies to streaming chat.",
                        ),
                ),
            modelDisplayName = "Qwen 3 8B",
        ),
    )

/**
 * Presentation model for the deterministic coding environment entry in the chat
 * top bar overflow menu (ENC-815). Null keeps general chats free of coding chrome.
 */
@Immutable
data class CodingEnvironmentMenuUi(
    val activeEnvironment: String? = null,
    val enabled: Boolean = true,
)

/**
 * CAC remote-coding session state for chat (ENC-384). Plain UI types only:
 * the domain binding is mapped onto these by the session coordinator, and
 * the daemon session id never reaches the UI layer.
 */
enum class CacAccessUi {
    Hidden,
    Paywall,
    Live,
}

internal fun CacAccess.toUi(): CacAccessUi =
    when (this) {
        CacAccess.Hidden -> CacAccessUi.Hidden
        CacAccess.Paywall -> CacAccessUi.Paywall
        CacAccess.Live -> CacAccessUi.Live
    }

internal fun CacEnvironmentStatus.toReviewStatusUi(): CacEnvironmentReviewStatusUi =
    when (this) {
        CacEnvironmentStatus.DRAFT -> CacEnvironmentReviewStatusUi.Draft
        CacEnvironmentStatus.PENDING_APPROVAL -> CacEnvironmentReviewStatusUi.PendingApproval
        CacEnvironmentStatus.APPROVED -> CacEnvironmentReviewStatusUi.Approved
        CacEnvironmentStatus.PUBLISHING -> CacEnvironmentReviewStatusUi.Publishing
        CacEnvironmentStatus.PUBLISHED -> CacEnvironmentReviewStatusUi.Published
        CacEnvironmentStatus.UNKNOWN -> CacEnvironmentReviewStatusUi.Unknown
    }

@Immutable
data class CacSessionUiState(
    val isStarting: Boolean = false,
    val isPendingStop: Boolean = false,
    val banner: CacSessionBannerUi? = null,
    val chooser: CacSessionChooserUiState? = null,
    val pendingPaywall: Boolean = false,
    val providerAuthCard: ProviderAuthCardUiState? = null,
    val pendingEnvironmentApproval: CacEnvironmentApprovalPromptUiState? = null,
    val stepsSheet: CacStepsSheetUiState = CacStepsSheetUiState(),
    val changesSheet: CacChangesSheetUiState = CacChangesSheetUiState(),
    val prSheet: CacPrSheetUiState = CacPrSheetUiState(),
    val access: CacAccessUi = CacAccessUi.Hidden,
) {
    val isConfigured: Boolean
        get() = access == CacAccessUi.Live

    val codingEnvironmentMenu: CodingEnvironmentMenuUi?
        get() =
            if (access != CacAccessUi.Hidden) {
                CodingEnvironmentMenuUi(
                    activeEnvironment = banner?.environment,
                    enabled = !isStarting && !isPendingStop && (banner == null || banner.phase.isTerminalPhase()),
                )
            } else {
                null
            }
}

enum class CacSessionPhaseUi {
    STARTING,
    RUNNING,
    UNKNOWN,
    COMPLETE,
    FAILED,
    STOPPED,
}

internal fun CacSessionPhaseUi.isTerminalPhase(): Boolean =
    this == CacSessionPhaseUi.COMPLETE ||
        this == CacSessionPhaseUi.FAILED ||
        this == CacSessionPhaseUi.STOPPED

@Immutable
sealed interface CacDockStopStateUi {
    data object Idle : CacDockStopStateUi

    data object Saving : CacDockStopStateUi

    data object Failed : CacDockStopStateUi

    @Immutable
    data class Saved(
        val branch: String?,
        val dateLabel: String,
    ) : CacDockStopStateUi
}

@Immutable
data class CacSessionBannerUi(
    val phase: CacSessionPhaseUi,
    val environment: String,
    val project: String,
    val branch: String? = null,
    val changes: CacDockChangesUi? = null,
    val steps: CacDockStepsUi? = null,
    val pullRequests: CacDockPullRequestsUi? = null,
    val stopState: CacDockStopStateUi = CacDockStopStateUi.Idle,
)

/** Dock changes pill counts (ENC-1425): presentation-only totals; clean diff is 0/0. */
@Immutable
data class CacDockChangesUi(
    val additions: Int,
    val deletions: Int,
)

/** Dock steps pill (ENC-1425): done of total current-branch todos. */
@Immutable
data class CacDockStepsUi(
    val done: Int,
    val total: Int,
)

/** Dock PRs pill (ENC-1425): total session-linked PRs and the open subset. */
@Immutable
data class CacDockPullRequestsUi(
    val total: Int,
    val open: Int,
)

/** Presentation kind of one steps-sheet row (ENC-1426): derived once in the dock controller from the daemon todo status. */
enum class CacStepKindUi {
    DONE,
    IN_PROGRESS,
    PENDING,
}

/** One steps-sheet row (ENC-1426): text plus its derived kind; no domain status reaches the sheet. */
@Immutable
data class CacStepRowUi(
    val text: String,
    val kind: CacStepKindUi,
)

/** Steps bottom-sheet state (ENC-1426): owned by CacSessionDockController; rows follow the dock branch snapshot rule. */
@Immutable
data class CacStepsSheetUiState(
    val visible: Boolean = false,
    val branch: String? = null,
    val rows: List<CacStepRowUi> = emptyList(),
) {
    val done: Int
        get() = rows.count { it.kind == CacStepKindUi.DONE }

    val total: Int
        get() = rows.size
}

/** One changes-sheet row (ENC-1427): presentation fields only; no domain type reaches the sheet. */
@Immutable
data class CacChangeRowUi(
    val path: String,
    val fileName: String,
    val directory: String? = null,
    val additions: Int,
    val deletions: Int,
)

/**
 * Changes bottom-sheet state (ENC-1427): owned by CacSessionDockController;
 * rows and totals come from the same fetch as the dock Changes pill.
 * [clean] is true only after a successful empty diff.
 */
@Immutable
data class CacChangesSheetUiState(
    val visible: Boolean = false,
    val rows: List<CacChangeRowUi> = emptyList(),
    val clean: Boolean = false,
) {
    val additions: Int
        get() = rows.sumOf { it.additions }

    val deletions: Int
        get() = rows.sumOf { it.deletions }
}

/** Presentation kind of one PR-sheet row (ENC-1428): derived once in the dock controller; draft is an open draft PR. */
enum class CacPrStateKindUi {
    OPEN,
    DRAFT,
    MERGED,
    CLOSED,
}

/** PR list filter tab (ENC-1428): derived from the retained rows, never a second fetch. [stateKind] is null only for ALL. */
enum class CacPrTabUi(val stateKind: CacPrStateKindUi?) {
    ALL(null),
    OPEN(CacPrStateKindUi.OPEN),
    DRAFT(CacPrStateKindUi.DRAFT),
    MERGED(CacPrStateKindUi.MERGED),
    CLOSED(CacPrStateKindUi.CLOSED),
}

/** One PR-sheet row (ENC-1428): presentation fields only; no domain type reaches the sheet. */
@Immutable
data class CacPrRowUi(
    val number: Int,
    val title: String,
    val stateKind: CacPrStateKindUi,
    val additions: Int,
    val deletions: Int,
)

/**
 * PR bottom-sheet state (ENC-1428): owned by CacSessionDockController; rows
 * come from the same fetch as the dock PRs pill. [filteredRows] derives
 * from [rows] and [selectedTab] in the UI state, so tab taps never refetch.
 */
@Immutable
data class CacPrSheetUiState(
    val visible: Boolean = false,
    val selectedTab: CacPrTabUi = CacPrTabUi.ALL,
    val rows: List<CacPrRowUi> = emptyList(),
) {
    val filteredRows: List<CacPrRowUi>
        get() = filteredRowsForTab(rows, selectedTab)
}

internal fun filteredRowsForTab(
    rows: List<CacPrRowUi>,
    tab: CacPrTabUi,
): List<CacPrRowUi> =
    tab.stateKind?.let { kind -> rows.filter { it.stateKind == kind } } ?: rows

/** One environment row in the chooser and Setup list (ENC-1130/ENC-1132): presentation fields only. */
@Immutable
data class WorkbenchEnvironmentRowUi(
    val name: String,
    val repoSlug: String = "",
    val status: CacEnvironmentReviewStatusUi = CacEnvironmentReviewStatusUi.Unknown,
    val version: Int? = null,
    val checkpointRef: String? = null,
    val publishError: String? = null,
    val isLocalDraft: Boolean = false,
)

/** Maps a domain summary to one Setup/chooser environment row (ENC-1130/ENC-1132): presentation fields only. */
internal fun CacEnvironmentApprovalSummary.toEnvironmentRowUi(): WorkbenchEnvironmentRowUi =
    when (this) {
        is CacEnvironmentApprovalSummary.Daemon ->
            WorkbenchEnvironmentRowUi(
                name = name,
                repoSlug = repoSlug,
                status = status.toReviewStatusUi(),
                version = version,
                checkpointRef = checkpointRef,
                publishError = publishError,
                isLocalDraft = false,
            )
        is CacEnvironmentApprovalSummary.LocalDraft ->
            WorkbenchEnvironmentRowUi(
                name = name,
                repoSlug = repoSlug,
                status = CacEnvironmentReviewStatusUi.Draft,
                isLocalDraft = true,
            )
    }

/** Whole-sheet chooser search (ENC-1130): blank query passes through; otherwise name/repoSlug contains, ignoreCase. */
internal fun List<WorkbenchEnvironmentRowUi>.filteredByChooserQuery(query: String): List<WorkbenchEnvironmentRowUi> {
    if (query.isBlank()) return this
    val trimmed = query.trim()
    return filter { environment ->
        environment.name.contains(trimmed, ignoreCase = true) ||
            environment.repoSlug.contains(trimmed, ignoreCase = true)
    }
}

/**
 * Chooser step state (ENC-1130): each step owns its search query and the
 * picker step owns its bind state, so invalid combinations (binding while
 * browsing, a picker query on the browse step) are unrepresentable.
 */
@Immutable
sealed interface CacChooserStepUi {
    @Immutable
    data class Browse(
        val searchQuery: String = "",
    ) : CacChooserStepUi

    @Immutable
    data class RepoPicker(
        val searchQuery: String = "",
        val binding: BindState = BindState.Idle,
    ) : CacChooserStepUi {
        @Immutable
        sealed interface BindState {
            data object Idle : BindState

            data object Binding : BindState

            data object Failed : BindState
        }
    }

    @Immutable
    data class EnvironmentDetail(
        val environmentName: String,
        val mode: CacChooserModeUi = CacChooserModeUi.FRESH,
        val branchSearchQuery: String = "",
        val selectedBranch: String? = null,
        val selectedCheckpointId: String? = null,
        val branchesState: CacBranchesLoadStateUi = CacBranchesLoadStateUi.Idle,
        val checkpointsState: CacCheckpointsLoadStateUi = CacCheckpointsLoadStateUi.Idle,
        val restoreState: CacRestoreStateUi = CacRestoreStateUi.Idle,
    ) : CacChooserStepUi
}

@Immutable
data class CacSessionChooserUiState(
    val isLoadingEnvironments: Boolean = false,
    val environments: List<WorkbenchEnvironmentRowUi> = emptyList(),
    val selectedEnvironment: String = "",
    val project: String = "",
    val envLoadFailed: Boolean = false,
    val repoPicker: GitHubRepoPickerUiState = GitHubRepoPickerUiState.Hidden,
    val step: CacChooserStepUi = CacChooserStepUi.Browse(),
    val justAddedEnvironment: String? = null,
) {
    /**
     * True when the selected row exists but is not published yet (ENC-1130):
     * the daemon rejects named-env sessions until PUBLISHED, so starting
     * stays blocked locally. Published/Unknown/no-row stay unblocked and the
     * daemon remains the authority (Unknown covers saved fallbacks).
     */
    val isStartBlocked: Boolean
        get() =
            environments.firstOrNull { it.name == selectedEnvironment }?.status in
                setOf(
                    CacEnvironmentReviewStatusUi.Draft,
                    CacEnvironmentReviewStatusUi.PendingApproval,
                    CacEnvironmentReviewStatusUi.Approved,
                    CacEnvironmentReviewStatusUi.Publishing,
                )

    val selectedEnvironmentRow: WorkbenchEnvironmentRowUi?
        get() = environments.firstOrNull { it.name == selectedEnvironment }

    /**
     * Start gate across Browse and EnvironmentDetail (ENC-1360 / ENC-1494).
     * Explicit Resume requires an active (non-expired) selected checkpoint and
     * never starts when a restore is in flight or failed.
     */
    val canStart: Boolean
        get() {
            if (isLoadingEnvironments || isStartBlocked || selectedEnvironment.isBlank()) return false
            return when (val currentStep = step) {
                is CacChooserStepUi.Browse -> true
                is CacChooserStepUi.RepoPicker -> false
                is CacChooserStepUi.EnvironmentDetail -> currentStep.canStartDetail()
            }
        }
}

private fun CacChooserStepUi.EnvironmentDetail.canStartDetail(): Boolean {
    if (restoreState !is CacRestoreStateUi.Idle) return false
    return when (mode) {
        CacChooserModeUi.FRESH -> true
        CacChooserModeUi.BRANCH ->
            branchesState is CacBranchesLoadStateUi.Loaded && !selectedBranch.isNullOrBlank()
        CacChooserModeUi.RESUME ->
            checkpointsState is CacCheckpointsLoadStateUi.Loaded &&
                checkpointsState.hasActiveCheckpoint(selectedCheckpointId)
    }
}

/**
 * CAC remote-session callbacks for ChatScreen (ENC-384 review): one holder
 * instead of loose parameters threaded Route -> Screen -> components.
 */
data class CacSessionActions(
    val onRemoteSessionClick: () -> Unit = {},
    val onSessionStopClick: () -> Unit = {},
    val onSessionBannerDismiss: () -> Unit = {},
    val onChangesClick: () -> Unit = {},
    val onChangesSheetDismiss: () -> Unit = {},
    val onChangesSheetFileClick: () -> Unit = {},
    /** Dock PRs pill tap (ENC-1428): the coordinator routes sheet vs numbered detail. */
    val onPrsClick: () -> Unit = {},
    /** PR-sheet row tap (ENC-1428): dismisses the sheet, then navigates to that PR number. */
    val onPrSheetRowClick: (Int) -> Unit = {},
    val onPrSheetDismiss: () -> Unit = {},
    val onPrSheetTabSelected: (CacPrTabUi) -> Unit = {},
    val onStepsClick: () -> Unit = {},
    val onStepsSheetDismiss: () -> Unit = {},
    val onChooserEnvironmentSelected: (String) -> Unit = {},
    val onChooserSearchQueryChange: (String) -> Unit = {},
    val onFromGitHubClick: () -> Unit = {},
    val onRepoPickerBack: () -> Unit = {},
    val onRepoPickerContinueClick: () -> Unit = {},
    val onManualEnvironmentClick: () -> Unit = {},
    val repoPickerActions: GitHubRepoPickerActions = GitHubRepoPickerActions(),
    val onChooserStartClick: () -> Unit = {},
    val onChooserDismiss: () -> Unit = {},
    val onChooserResume: () -> Unit = {},
    val onChooserRetryEnvironmentsLoad: () -> Unit = {},
    val onEnvironmentApprovalClick: (String) -> Unit = {},
    val drillDownActions: CacChooserDrillDownActions = CacChooserDrillDownActions(),
)
