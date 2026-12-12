package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCallFormat
import com.browntowndev.enclave.domain.model.inference.ToolStreamGateFinish
import com.browntowndev.enclave.domain.model.inference.ToolStreamGateHandle
import com.browntowndev.enclave.domain.model.inference.ToolStreamGatePushResult
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * UniFFI adapter for Rust `tool_stream_gate` (TOOL-PARSE-002).
 */
@Singleton
class RustToolStreamGate
    @Inject
    constructor() : ToolStreamGatePort {
        internal var createDelegate: (Boolean, FfiToolCallFormat) -> FfiToolStreamGate = ::createToolStreamGate

        override fun create(
            allowToolCall: Boolean,
            toolCallFormat: AgentLoopToolCallFormat,
        ): ToolStreamGateHandle =
            ToolStreamGateHandle(nativeHandle = createDelegate(allowToolCall, toolCallFormat.toFfi()))

        override fun reset(handle: ToolStreamGateHandle) {
            ffi(handle).reset()
        }

        override fun push(
            handle: ToolStreamGateHandle,
            chunk: String,
        ): ToolStreamGatePushResult {
            val result = ffi(handle).push(chunk)
            return ToolStreamGatePushResult(emittedPrefix = result.emittedPrefix)
        }

        override fun finish(
            handle: ToolStreamGateHandle,
            hasNativeToolCalls: Boolean,
        ): ToolStreamGateFinish {
            val result = ffi(handle).finish(hasNativeToolCalls)
            return ToolStreamGateFinish(
                trailingFlush = result.trailingFlush,
                hasToolMarker = result.hasToolMarker,
            )
        }

        override fun bufferedText(handle: ToolStreamGateHandle): String = ffi(handle).bufferedText()

        override fun hasToolMarkup(handle: ToolStreamGateHandle): Boolean = ffi(handle).hasToolMarkup()

        private fun ffi(handle: ToolStreamGateHandle): FfiToolStreamGate = handle.nativeHandle as FfiToolStreamGate
    }

internal fun AgentLoopToolCallFormat.toFfi(): FfiToolCallFormat =
    when (this) {
        AgentLoopToolCallFormat.STRUCTURED -> FfiToolCallFormat.STRUCTURED
        AgentLoopToolCallFormat.DSML -> FfiToolCallFormat.DSML
        AgentLoopToolCallFormat.CDATA -> FfiToolCallFormat.CDATA
        AgentLoopToolCallFormat.BRACKET_ARRAY -> FfiToolCallFormat.BRACKET_ARRAY
        AgentLoopToolCallFormat.XML_TOOL_CALL -> FfiToolCallFormat.XML_TOOL_CALL
        AgentLoopToolCallFormat.RAW_JSON -> FfiToolCallFormat.RAW_JSON
        AgentLoopToolCallFormat.CALL_BRACE -> FfiToolCallFormat.CALL_BRACE
    }
