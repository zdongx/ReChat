package com.specktest.chat

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.prefs.AppPreferences
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.remote.ModelCompletionClient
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
    val calls = mutableListOf<List<ChatMessageDto>>()

    fun enqueue(flow: Flow<StreamEvent>) {
        queue.addLast(flow)
    }

    override fun stream(config: ModelConfig, messages: List<ChatMessageDto>): Flow<StreamEvent> {
        calls += messages
        return queue.removeFirstOrNull() ?: flowOf(StreamEvent.Completed)
    }
}


class ScriptedModelCompletionClient : ModelCompletionClient {
    private val queue = ArrayDeque<CompletionResult>()
    val calls = mutableListOf<List<ChatMessageDto>>()
    var handler: (suspend (ModelConfig, List<ChatMessageDto>) -> CompletionResult)? = null

    fun enqueue(result: CompletionResult) {
        queue.addLast(result)
    }

    override suspend fun complete(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
    ): CompletionResult {
        calls += messages
        handler?.let { return it(config, messages) }
        return queue.removeFirstOrNull() ?: CompletionResult.Success("较早对话摘要")
    }
}
