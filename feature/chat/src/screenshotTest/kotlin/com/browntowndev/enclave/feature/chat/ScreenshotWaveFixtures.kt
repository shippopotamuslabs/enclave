package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.feature.chat.mapping.ToolCallUiMapper

/**
 * The one wave builder for the screenshot fixtures (ENC-1446 correction):
 * label, running flag, cards, and failed count come from the production
 * mapper, exactly as the transcript assembles them.
 */
internal fun screenshotWave(
    ordinal: Int = 0,
    vararg records: ToolCallRecord,
): TranscriptSegmentUi.ToolCallsRow =
    TranscriptSegmentUi.ToolCallsRow(
        ordinal = ordinal,
        label = ToolCallUiMapper.waveLabel(records.toList()),
        isRunning = records.any { it.status == ToolCallStatus.RUNNING },
        calls = records.map { ToolCallUiMapper.toCardUi(it) },
        failedCount = ToolCallUiMapper.waveFailedCount(records.toList()),
    )
