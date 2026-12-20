package com.specktest.chat.domain

sealed interface StreamEvent {
    data class Delta(val text: String) : StreamEvent
    data object Compacting : StreamEvent
    data object Completed : StreamEvent
    data class Failed(val error: StreamFailure) : StreamEvent
}

sealed interface StreamFailure {
    data object MissingConfig : StreamFailure
    data object NetworkUnavailable : StreamFailure
    data object Timeout : StreamFailure
    data class HttpError(val code: Int) : StreamFailure
    data object StreamError : StreamFailure
    data object ContextTooLong : StreamFailure
}
