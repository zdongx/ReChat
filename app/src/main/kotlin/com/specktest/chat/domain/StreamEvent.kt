package com.specktest.chat.domain

import com.specktest.chat.domain.tools.ToolCall

sealed interface StreamEvent {
    data class Delta(val text: String) : StreamEvent
    data object Compacting : StreamEvent
    data object Completed : StreamEvent
    data class Failed(val error: StreamFailure) : StreamEvent
    data class ToolCallDelta(
        val index: Int,
        val id: String?,
        val name: String?,
        val argumentsDelta: String?,
    ) : StreamEvent

    data class ToolCallsReady(val calls: List<ToolCall>) : StreamEvent
}

sealed interface StreamFailure {
    data object MissingConfig : StreamFailure
    data object NetworkUnavailable : StreamFailure
    data object Timeout : StreamFailure
    data class HttpError(val code: Int) : StreamFailure
    data object StreamError : StreamFailure
    data object ContextTooLong : StreamFailure
    data object ToolUnsupported : StreamFailure
    data object ToolStepLimit : StreamFailure
}
