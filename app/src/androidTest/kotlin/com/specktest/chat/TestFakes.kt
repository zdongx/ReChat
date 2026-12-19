package com.specktest.chat

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.prefs.AppPreferences
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.ModelStreamClient
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

object TestLogger : AppLogger {
    override fun event(name: String, fields: Map<String, Any?>) = Unit

    override fun error(name: String, throwable: Throwable?, fields: Map<String, Any?>) = Unit
}

class InMemoryPreferences(initial: Long? = null) : AppPreferences {
    private val state = MutableStateFlow(initial)
    override val lastActiveConversationId: Flow<Long?> = state

    override suspend fun setLastActiveConversationId(conversationId: Long) {
        state.value = conversationId
    }
}

class ScriptedModelStreamClient : ModelStreamClient {
    private val queue = ArrayDeque<Flow<StreamEvent>>()

    fun enqueue(flow: Flow<StreamEvent>) {
        queue.addLast(flow)
    }

    override fun stream(config: ModelConfig, messages: List<ChatMessageDto>): Flow<StreamEvent> =
        queue.removeFirstOrNull() ?: flowOf(StreamEvent.Completed)
}
