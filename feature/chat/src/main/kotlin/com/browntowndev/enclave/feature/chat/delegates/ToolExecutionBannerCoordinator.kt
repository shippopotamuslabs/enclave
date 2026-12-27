package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.ToolCallBannerKind
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.mapping.toolBannerUiFor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * LiveVoice overlay tool-banner feed (ENC-1197): the narrowed survivor of
 * the former chat banner coordinator. Chat tool calls render in the
 * transcript now, so this holder only carries the banner the voice
 * overlay shows while a voice tool runs. Banner data derives from
 * ToolVisuals; there is no chat event feed, no artifact attach duty, and
 * no web-search source parsing here.
 */
class ToolExecutionBannerCoordinator
    @Inject
    constructor() {
        private val _activeToolCallBanner = MutableStateFlow<ToolCallBannerUi?>(null)
        val activeToolCallBanner: StateFlow<ToolCallBannerUi?> = _activeToolCallBanner.asStateFlow()

        fun showStarted(toolName: String) {
            _activeToolCallBanner.value = toolBannerUiFor(toolName)
        }

        fun showExtracting(url: String) {
            _activeToolCallBanner.value =
                ToolCallBannerUi(
                    kind = ToolCallBannerKind.EXTRACT,
                    label = "Reading $url",
                )
        }

        fun clearBanner() {
            _activeToolCallBanner.value = null
        }
    }
