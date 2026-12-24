package com.specktest.chat

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.local.ContextSummaryDao
import com.specktest.chat.data.local.ConversationDao
import com.specktest.chat.data.local.MessageDao
import com.specktest.chat.data.local.TaskPlanDao
import com.specktest.chat.data.local.TaskStepDao
import com.specktest.chat.data.local.ToolInvocationDao
import com.specktest.chat.data.local.TransactionRunner
import com.specktest.chat.data.local.entities.ContextSummaryEntity
import com.specktest.chat.data.local.entities.ConversationEntity
import com.specktest.chat.data.local.entities.ConversationWithPreview
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.local.entities.TaskPlanEntity
import com.specktest.chat.data.local.entities.TaskStepEntity
import com.specktest.chat.data.local.entities.ToolInvocationEntity
import com.specktest.chat.data.prefs.AppPreferences
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.remote.ModelCompletionClient
import com.specktest.chat.data.remote.ModelStreamClient
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.repository.SendMessageResult
import com.specktest.chat.domain.tasks.TaskPlanDraft
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskPlanner
import com.specktest.chat.domain.tasks.TaskPlanningRequest
import com.specktest.chat.domain.tasks.TaskPlanningResult
import com.specktest.chat.domain.tasks.TaskReplanContext
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

object NoopLogger : AppLogger {
    override fun event(name: String, fields: Map<String, Any?>) = Unit

    override fun error(name: String, throwable: Throwable?, fields: Map<String, Any?>) = Unit
}

class RecordingLogger : AppLogger {
    data class Event(val name: String, val fields: Map<String, Any?>)

    data class ErrorEvent(
        val name: String,
        val throwable: Throwable?,
        val fields: Map<String, Any?>,
    )

    val events = mutableListOf<Event>()
    val errors = mutableListOf<ErrorEvent>()

    override fun event(name: String, fields: Map<String, Any?>) {
        events += Event(name, fields)
    }

    override fun error(name: String, throwable: Throwable?, fields: Map<String, Any?>) {
        errors += ErrorEvent(name, throwable, fields)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

class FakeConversationDao(
    private val messages: FakeMessageDao? = null,
) : ConversationDao {
    private val state = MutableStateFlow<List<ConversationEntity>>(emptyList())
    private var nextId = 1L

    private fun update(transform: (List<ConversationEntity>) -> List<ConversationEntity>) {
        state.value = transform(state.value)
    }

    override fun observeConversationsWithPreview(): Flow<List<ConversationWithPreview>> {
        val sorted = state.map { list ->
            list.sortedWith(
                compareByDescending<ConversationEntity> { it.updatedAt }.thenByDescending { it.id },
            )
        }
        val messageFlow = messages?.observeAll() ?: return sorted.map { list ->
            list.map { ConversationWithPreview(it, null) }
        }
        return kotlinx.coroutines.flow.combine(sorted, messageFlow) { conversations, allMessages ->
            conversations.map { conversation ->
                val preview = allMessages
                    .filter { it.conversationId == conversation.id && it.content.isNotEmpty() }
                    .maxByOrNull { it.id }
                    ?.content
                    ?.take(200)
                ConversationWithPreview(conversation, preview)
            }
        }
    }

    override suspend fun getById(id: Long): ConversationEntity? =
        state.value.firstOrNull { it.id == id }

    override fun observeById(id: Long): Flow<ConversationEntity?> =
        state.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun insert(entity: ConversationEntity): Long {
        val id = if (entity.id != 0L) entity.id else nextId
        if (id >= nextId) nextId = id + 1
        val stored = entity.copy(id = id)
        update { list -> list.filterNot { it.id == id } + stored }
        return id
    }

    override suspend fun updateTitleAndUpdatedAt(id: Long, title: String, updatedAt: Long) {
        update { list ->
            list.map { if (it.id == id) it.copy(title = title, updatedAt = updatedAt) else it }
        }
    }

    override suspend fun updateUpdatedAt(id: Long, updatedAt: Long) {
        update { list ->
            list.map { if (it.id == id) it.copy(updatedAt = updatedAt) else it }
        }
    }
}

class FakeMessageDao : MessageDao {
    private val state = MutableStateFlow<List<MessageEntity>>(emptyList())
    private var nextId = 1L

    private fun update(transform: (List<MessageEntity>) -> List<MessageEntity>) {
        state.value = transform(state.value)
    }

    override fun observeMessages(conversationId: Long): Flow<List<MessageEntity>> =
        state.map { list ->
            list.filter { it.conversationId == conversationId }.sortedBy { it.id }
        }

    override suspend fun getMessages(conversationId: Long): List<MessageEntity> =
        state.value.filter { it.conversationId == conversationId }.sortedBy { it.id }

    override suspend fun getById(id: Long): MessageEntity? =
        state.value.firstOrNull { it.id == id }

    override suspend fun getLastMessage(conversationId: Long): MessageEntity? =
        state.value.filter { it.conversationId == conversationId }.maxByOrNull { it.id }

    override suspend fun insert(entity: MessageEntity): Long {
        val id = if (entity.id != 0L) entity.id else nextId
        if (id >= nextId) nextId = id + 1
        val stored = entity.copy(id = id)
        update { list -> list.filterNot { it.id == id } + stored }
        return id
    }

    override suspend fun updateContentAndStatus(
        id: Long,
        content: String,
        status: MessageStatus?,
        updatedAt: Long,
    ) {
        update { list ->
            list.map {
                if (it.id == id) it.copy(content = content, status = status, updatedAt = updatedAt) else it
            }
        }
    }

    override suspend fun updateStatus(id: Long, status: MessageStatus, updatedAt: Long) {
        update { list ->
            list.map { if (it.id == id) it.copy(status = status, updatedAt = updatedAt) else it }
        }
    }

    override suspend fun deleteById(id: Long) {
        update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun markGeneratingAsInterrupted(now: Long): Int {
        var count = 0
        update { list ->
            list.map {
                if (it.status == MessageStatus.GENERATING) {
                    count++
                    it.copy(status = MessageStatus.INTERRUPTED, updatedAt = now)
                } else {
                    it
                }
            }
        }
        return count
    }

    fun observeAll(): Flow<List<MessageEntity>> = state

    fun snapshot(): List<MessageEntity> = state.value
}


class FakeToolInvocationDao : ToolInvocationDao {
    private val state = MutableStateFlow<List<ToolInvocationEntity>>(emptyList())
    private var nextId = 1L

    override fun observeByConversation(conversationId: Long): Flow<List<ToolInvocationEntity>> =
        state.map { list ->
            list.filter { it.conversationId == conversationId }
                .sortedWith(compareBy({ it.messageId }, { it.stepIndex }, { it.callOrder }, { it.id }))
        }

    override suspend fun getByConversation(conversationId: Long): List<ToolInvocationEntity> =
        state.value.filter { it.conversationId == conversationId }
            .sortedWith(compareBy({ it.messageId }, { it.stepIndex }, { it.callOrder }, { it.id }))

    override suspend fun getByMessage(messageId: Long): List<ToolInvocationEntity> =
        state.value.filter { it.messageId == messageId }
            .sortedWith(compareBy({ it.stepIndex }, { it.callOrder }, { it.id }))

    override suspend fun insert(entity: ToolInvocationEntity): Long {
        val id = if (entity.id != 0L) entity.id else nextId
        if (id >= nextId) nextId = id + 1
        val stored = entity.copy(id = id)
        state.value = state.value.filterNot { it.id == id } + stored
        return id
    }

    override suspend fun updateResult(
        id: Long,
        status: ToolInvocationStatus,
        resultContent: String?,
        resultSummary: String?,
        sourcesJson: String?,
        errorMessage: String?,
        updatedAt: Long,
    ) {
        state.value = state.value.map {
            if (it.id == id) {
                it.copy(
                    status = status,
                    resultContent = resultContent,
                    resultSummary = resultSummary,
                    sourcesJson = sourcesJson,
                    errorMessage = errorMessage,
                    updatedAt = updatedAt,
                )
            } else {
                it
            }
        }
    }

    override suspend fun updateRunningStatusForMessage(
        messageId: Long,
        status: ToolInvocationStatus,
        updatedAt: Long,
    ): Int {
        var count = 0
        state.value = state.value.map {
            if (it.messageId == messageId && it.status == ToolInvocationStatus.RUNNING) {
                count++
                it.copy(status = status, updatedAt = updatedAt)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun markRunningAsCancelled(now: Long): Int {
        var count = 0
        state.value = state.value.map {
            if (it.status == ToolInvocationStatus.RUNNING) {
                count++
                it.copy(status = ToolInvocationStatus.CANCELLED, updatedAt = now)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun deleteByMessageId(messageId: Long) {
        state.value = state.value.filterNot { it.messageId == messageId }
    }

    override suspend fun deleteByIds(ids: List<Long>): Int {
        if (ids.isEmpty()) return 0
        val before = state.value.size
        state.value = state.value.filterNot { it.id in ids }
        return before - state.value.size
    }

    fun snapshot(): List<ToolInvocationEntity> = state.value
}

class FakeTaskPlanDao : TaskPlanDao {
    private val state = MutableStateFlow<List<TaskPlanEntity>>(emptyList())
    private var nextId = 1L

    override fun observeByConversation(conversationId: Long): Flow<List<TaskPlanEntity>> =
        state.map { list ->
            list.filter { it.conversationId == conversationId }
                .sortedWith(compareBy({ it.messageId }, { it.id }))
        }

    override suspend fun getByConversation(conversationId: Long): List<TaskPlanEntity> =
        state.value.filter { it.conversationId == conversationId }
            .sortedWith(compareBy({ it.messageId }, { it.id }))

    override suspend fun getByMessage(messageId: Long): TaskPlanEntity? =
        state.value.filter { it.messageId == messageId }.maxByOrNull { it.id }

    override suspend fun insert(entity: TaskPlanEntity): Long {
        val id = if (entity.id != 0L) entity.id else nextId
        if (id >= nextId) nextId = id + 1
        val stored = entity.copy(id = id)
        state.value = state.value.filterNot { it.id == id } + stored
        return id
    }

    override suspend fun updateStatus(
        id: Long,
        status: TaskPlanStatus,
        replanCount: Int,
        updatedAt: Long,
    ) {
        state.value = state.value.map {
            if (it.id == id) it.copy(status = status, replanCount = replanCount, updatedAt = updatedAt) else it
        }
    }

    override suspend fun cancelActiveForMessage(messageId: Long, now: Long): Int {
        var count = 0
        state.value = state.value.map {
            if (it.messageId == messageId &&
                (it.status == TaskPlanStatus.PLANNING || it.status == TaskPlanStatus.EXECUTING)
            ) {
                count++
                it.copy(status = TaskPlanStatus.CANCELLED, updatedAt = now)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun markActiveAsCancelled(now: Long): Int {
        var count = 0
        state.value = state.value.map {
            if (it.status == TaskPlanStatus.PLANNING || it.status == TaskPlanStatus.EXECUTING) {
                count++
                it.copy(status = TaskPlanStatus.CANCELLED, updatedAt = now)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun deleteByMessageId(messageId: Long) {
        state.value = state.value.filterNot { it.messageId == messageId }
    }

    fun snapshot(): List<TaskPlanEntity> = state.value
}

class FakeTaskStepDao : TaskStepDao {
    private val state = MutableStateFlow<List<TaskStepEntity>>(emptyList())
    private var nextId = 1L

    override fun observeByConversation(conversationId: Long): Flow<List<TaskStepEntity>> =
        state.map { list ->
            list.filter { it.conversationId == conversationId }
                .sortedWith(compareBy({ it.planId }, { it.stepOrder }, { it.id }))
        }

    override suspend fun getByConversation(conversationId: Long): List<TaskStepEntity> =
        state.value.filter { it.conversationId == conversationId }
            .sortedWith(compareBy({ it.planId }, { it.stepOrder }, { it.id }))

    override suspend fun getByPlan(planId: Long): List<TaskStepEntity> =
        state.value.filter { it.planId == planId }
            .sortedWith(compareBy({ it.stepOrder }, { it.id }))

    override suspend fun insert(entity: TaskStepEntity): Long {
        val id = if (entity.id != 0L) entity.id else nextId
        if (id >= nextId) nextId = id + 1
        val stored = entity.copy(id = id)
        state.value = state.value.filterNot { it.id == id } + stored
        return id
    }

    override suspend fun updateExecution(
        id: Long,
        status: TaskStatus,
        resolvedArgumentsJson: String?,
        resultContent: String?,
        resultSummary: String?,
        errorMessage: String?,
        toolInvocationId: Long?,
        updatedAt: Long,
    ) {
        state.value = state.value.map {
            if (it.id == id) {
                it.copy(
                    status = status,
                    resolvedArgumentsJson = resolvedArgumentsJson,
                    resultContent = resultContent,
                    resultSummary = resultSummary,
                    errorMessage = errorMessage,
                    toolInvocationId = toolInvocationId ?: it.toolInvocationId,
                    updatedAt = updatedAt,
                )
            } else {
                it
            }
        }
    }

    override suspend fun cancelRunningForMessage(messageId: Long, now: Long): Int {
        var count = 0
        state.value = state.value.map {
            if (it.messageId == messageId && it.status == TaskStatus.RUNNING) {
                count++
                it.copy(status = TaskStatus.CANCELLED, updatedAt = now)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun skipPendingForMessage(messageId: Long, now: Long): Int {
        var count = 0
        state.value = state.value.map {
            if (it.messageId == messageId && it.status == TaskStatus.PENDING) {
                count++
                it.copy(status = TaskStatus.SKIPPED, updatedAt = now)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun markRunningAsCancelled(now: Long): Int {
        var count = 0
        state.value = state.value.map {
            if (it.status == TaskStatus.RUNNING) {
                count++
                it.copy(status = TaskStatus.CANCELLED, updatedAt = now)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun markPendingAsSkipped(now: Long): Int {
        var count = 0
        state.value = state.value.map {
            if (it.status == TaskStatus.PENDING) {
                count++
                it.copy(status = TaskStatus.SKIPPED, updatedAt = now)
            } else {
                it
            }
        }
        return count
    }

    override suspend fun deleteByMessageId(messageId: Long) {
        state.value = state.value.filterNot { it.messageId == messageId }
    }

    override suspend fun deleteNonSuccessByPlan(planId: Long) {
        state.value = state.value.filterNot { it.planId == planId && it.status != TaskStatus.SUCCESS }
    }

    fun snapshot(): List<TaskStepEntity> = state.value
}

class FakeAppPreferences(
    initial: Long? = null,
    initialWebSearchEnabled: Boolean = false,
) : AppPreferences {
    private val state = MutableStateFlow(initial)
    override val lastActiveConversationId: Flow<Long?> = state
    var lastValue: Long? = initial
        private set
    private val webSearchState = MutableStateFlow(initialWebSearchEnabled)
    override val webSearchEnabled: Flow<Boolean> = webSearchState
    var webSearchEnabledValue: Boolean = initialWebSearchEnabled
        private set

    override suspend fun setLastActiveConversationId(conversationId: Long) {
        lastValue = conversationId
        state.value = conversationId
    }

    override suspend fun setWebSearchEnabled(enabled: Boolean) {
        webSearchEnabledValue = enabled
        webSearchState.value = enabled
    }
}

class ImmediateTransactionRunner : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = block()
}

class FakeModelStreamClient(
    var streamHandler: (ModelConfig, List<ChatMessageDto>) -> Flow<StreamEvent> = { _, _ ->
        flowOf(StreamEvent.Completed)
    },
) : ModelStreamClient {
    var lastConfig: ModelConfig? = null
    var lastMessages: List<ChatMessageDto>? = null
    var lastTools: List<com.specktest.chat.data.remote.ToolDefinitionDto>? = null
    var lastToolChoice: kotlinx.serialization.json.JsonElement? = null
    var callCount = 0

    override fun stream(config: ModelConfig, messages: List<ChatMessageDto>): Flow<StreamEvent> =
        stream(config, messages, tools = null, toolChoice = null)

    override fun stream(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
        tools: List<com.specktest.chat.data.remote.ToolDefinitionDto>?,
        toolChoice: kotlinx.serialization.json.JsonElement?,
    ): Flow<StreamEvent> {
        callCount++
        lastConfig = config
        lastMessages = messages
        lastTools = tools
        lastToolChoice = toolChoice
        return streamHandler(config, messages)
    }
}

class FakeChatRepository : ChatRepository {
    val conversationsFlow = MutableStateFlow<List<Conversation>>(emptyList())
    val activeIdFlow = MutableStateFlow<Long?>(null)
    val messagesByConversation = MutableStateFlow<Map<Long, List<Message>>>(emptyMap())
    private var nextConversationId = 1L
    private var nextMessageId = 1L
    private val streamQueue = ArrayDeque<Flow<StreamEvent>>()

    var defaultStream: Flow<StreamEvent> = flowOf(StreamEvent.Completed)
    var createConversationError: Throwable? = null
    var sendHandler: ((Long, String) -> SendMessageOutcome?)? = null
    var retryResult: Boolean = true
    var stopHandler: (suspend (Long, Long, String) -> Unit)? = null
    val contextUsageByConversation = MutableStateFlow<Map<Long, ContextUsage>>(emptyMap())
    val webSearchEnabledFlow = MutableStateFlow(false)
    var compactHandler: (suspend (Long) -> ManualCompactionOutcome)? = null
    var compactOutcome: ManualCompactionOutcome = ManualCompactionOutcome.Completed

    val sentMessages = mutableListOf<Pair<Long, String>>()
    val stopCalls = mutableListOf<Triple<Long, Long, String>>()
    val retryCalls = mutableListOf<Pair<Long, Long>>()
    val streamCalls = mutableListOf<Pair<Long, Long>>()
    val compactCalls = mutableListOf<Long>()
    var createConversationCalls = 0
    var sendCalls = 0

    fun enqueueStream(flow: Flow<StreamEvent>) {
        streamQueue.addLast(flow)
    }

    override fun observeConversations(): Flow<List<Conversation>> =
        conversationsFlow.map { list ->
            list.sortedWith(
                compareByDescending<Conversation> { it.updatedAt }.thenByDescending { it.id },
            )
        }

    override fun observeConversation(conversationId: Long): Flow<Conversation?> =
        conversationsFlow.map { list -> list.firstOrNull { it.id == conversationId } }

    override fun observeMessages(conversationId: Long): Flow<List<Message>> =
        messagesByConversation.map { map -> map[conversationId].orEmpty().sortedBy { it.id } }

    override fun observeLastActiveConversationId(): Flow<Long?> = activeIdFlow

    override suspend fun getLastActiveConversationId(): Long? = activeIdFlow.value

    override suspend fun setLastActiveConversationId(conversationId: Long) {
        activeIdFlow.value = conversationId
    }

    override suspend fun getConversation(conversationId: Long): Conversation? =
        conversationsFlow.value.firstOrNull { it.id == conversationId }

    override suspend fun createConversation(): Long {
        createConversationCalls++
        createConversationError?.let { throw it }
        val id = nextConversationId++
        val now = maxOf(
            1_000L + id,
            (conversationsFlow.value.maxOfOrNull { it.updatedAt } ?: 0L) + 1_000L,
        )
        conversationsFlow.value = conversationsFlow.value + Conversation(
            id = id,
            title = DEFAULT_CONVERSATION_TITLE,
            createdAt = now,
            updatedAt = now,
        )
        return id
    }

    override suspend fun markGeneratingAsInterrupted(): Int {
        var count = 0
        messagesByConversation.value = messagesByConversation.value.mapValues { (_, list) ->
            list.map { message ->
                if (message.status == MessageStatus.GENERATING) {
                    count++
                    message.copy(status = MessageStatus.INTERRUPTED)
                } else {
                    message
                }
            }
        }
        return count
    }

    override suspend fun sendMessage(conversationId: Long, text: String): SendMessageOutcome {
        sendCalls++
        if (text.isBlank()) return SendMessageOutcome.Ignored
        sendHandler?.let { handler -> return handler(conversationId, text) ?: SendMessageOutcome.Ignored }
        if (conversationsFlow.value.none { it.id == conversationId }) return SendMessageOutcome.Ignored

        val now = 2_000L + nextMessageId
        val userId = nextMessageId++
        val assistantId = nextMessageId++
        val user = Message(
            id = userId,
            conversationId = conversationId,
            role = MessageRole.USER,
            content = text,
            status = null,
            createdAt = now,
            updatedAt = now,
        )
        val assistant = Message(
            id = assistantId,
            conversationId = conversationId,
            role = MessageRole.ASSISTANT,
            content = "",
            status = MessageStatus.GENERATING,
            createdAt = now + 1,
            updatedAt = now + 1,
        )
        val existing = messagesByConversation.value[conversationId].orEmpty()
        messagesByConversation.value = messagesByConversation.value +
            (conversationId to existing + user + assistant)
        conversationsFlow.value = conversationsFlow.value.map {
            if (it.id == conversationId) {
                val title = if (it.title == DEFAULT_CONVERSATION_TITLE) {
                    val normalized = text.trim().replace(Regex("\\s+"), " ")
                    if (normalized.length <= 20) normalized else normalized.take(20) + "…"
                } else {
                    it.title
                }
                it.copy(title = title, updatedAt = now + 1)
            } else {
                it
            }
        }
        sentMessages += conversationId to text
        return SendMessageOutcome.Sent(SendMessageResult(user, assistant))
    }

    override fun streamAssistantReply(conversationId: Long, assistantMessageId: Long): Flow<StreamEvent> {
        streamCalls += conversationId to assistantMessageId
        val source = streamQueue.removeFirstOrNull() ?: defaultStream
        return kotlinx.coroutines.flow.flow {
            val content = StringBuilder()
            var terminal = false
            source.collect { event ->
                when (event) {
                    is StreamEvent.Delta -> {
                        content.append(event.text)
                        emit(event)
                    }

                    StreamEvent.Compacting -> emit(event)

                    is StreamEvent.ToolCallDelta, is StreamEvent.ToolCallsReady -> emit(event)

                    StreamEvent.Completed -> {
                        updateMessage(conversationId, assistantMessageId) {
                            it.copy(content = content.toString(), status = MessageStatus.COMPLETED)
                        }
                        terminal = true
                        emit(event)
                    }

                    is StreamEvent.Failed -> {
                        updateMessage(conversationId, assistantMessageId) {
                            it.copy(content = content.toString(), status = MessageStatus.FAILED)
                        }
                        terminal = true
                        emit(event)
                    }
                }
            }
            if (!terminal) {
                updateMessage(conversationId, assistantMessageId) {
                    it.copy(content = content.toString(), status = MessageStatus.FAILED)
                }
                emit(StreamEvent.Failed(com.specktest.chat.domain.StreamFailure.StreamError))
            }
        }
    }

    private fun updateMessage(
        conversationId: Long,
        messageId: Long,
        transform: (Message) -> Message,
    ) {
        val map = messagesByConversation.value
        val list = map[conversationId] ?: return
        messagesByConversation.value = map + (conversationId to list.map { if (it.id == messageId) transform(it) else it })
    }

    override suspend fun stopGeneration(
        conversationId: Long,
        assistantMessageId: Long,
        partialContent: String,
    ) {
        stopCalls += Triple(conversationId, assistantMessageId, partialContent)
        stopHandler?.invoke(conversationId, assistantMessageId, partialContent)
        if (stopHandler == null) {
            messagesByConversation.value = messagesByConversation.value.mapValues { (_, list) ->
                if (partialContent.isEmpty()) {
                    list.filterNot { it.id == assistantMessageId }
                } else {
                    list.map {
                        if (it.id == assistantMessageId) {
                            it.copy(content = partialContent, status = MessageStatus.STOPPED)
                        } else {
                            it
                        }
                    }
                }
            }
        }
    }

    override suspend fun retryMessage(conversationId: Long, assistantMessageId: Long): Boolean {
        retryCalls += conversationId to assistantMessageId
        if (!retryResult) return false
        val list = messagesByConversation.value[conversationId].orEmpty().sortedBy { it.id }
        val last = list.lastOrNull() ?: return false
        if (last.id != assistantMessageId) return false
        if (last.role != MessageRole.ASSISTANT) return false
        if (last.status?.isRetryable != true) return false
        messagesByConversation.value = messagesByConversation.value +
            (conversationId to list.map {
                if (it.id == assistantMessageId) {
                    it.copy(content = "", status = MessageStatus.GENERATING, taskPlan = null)
                } else {
                    it
                }
            })
        return true
    }

    override fun observeContextUsage(conversationId: Long): Flow<ContextUsage> =
        contextUsageByConversation.map { usages ->
            usages[conversationId] ?: ContextUsage(usagePercent = 0, isCompacted = false, canCompact = false)
        }

    override suspend fun compactContext(conversationId: Long): ManualCompactionOutcome {
        compactCalls += conversationId
        compactHandler?.let { return it(conversationId) }
        return compactOutcome
    }

    override fun observeWebSearchEnabled(): Flow<Boolean> = webSearchEnabledFlow

    override suspend fun setWebSearchEnabled(enabled: Boolean) {
        webSearchEnabledFlow.value = enabled
    }

    fun setContextUsage(conversationId: Long, usage: ContextUsage) {
        contextUsageByConversation.value =
            contextUsageByConversation.value + (conversationId to usage)
    }

    fun addConversation(conversation: Conversation) {
        if (conversation.id >= nextConversationId) nextConversationId = conversation.id + 1
        conversationsFlow.value = conversationsFlow.value + conversation
    }

    fun setMessages(conversationId: Long, messages: List<Message>) {
        val maxId = messages.maxOfOrNull { it.id } ?: 0L
        if (maxId >= nextMessageId) nextMessageId = maxId + 1
        messagesByConversation.value = messagesByConversation.value + (conversationId to messages)
    }
}


class FakeContextSummaryDao : ContextSummaryDao {
    private val state = MutableStateFlow<Map<Long, ContextSummaryEntity>>(emptyMap())

    override fun observeSummary(conversationId: Long): Flow<ContextSummaryEntity?> =
        state.map { it[conversationId] }

    override suspend fun getSummary(conversationId: Long): ContextSummaryEntity? =
        state.value[conversationId]

    override suspend fun upsert(entity: ContextSummaryEntity) {
        state.value = state.value + (entity.conversationId to entity)
    }

    fun snapshot(): List<ContextSummaryEntity> = state.value.values.toList()

    fun clear() {
        state.value = emptyMap()
    }
}

class FakeModelCompletionClient(
    var handler: suspend (ModelConfig, List<ChatMessageDto>) -> CompletionResult = { _, _ ->
        CompletionResult.Success("较早对话摘要")
    },
) : ModelCompletionClient {
    val calls = mutableListOf<Pair<ModelConfig, List<ChatMessageDto>>>()
    val toolCalls = mutableListOf<Triple<ModelConfig, List<ChatMessageDto>, List<com.specktest.chat.data.remote.ToolDefinitionDto>>>()
    var toolsHandler: (suspend (
        ModelConfig,
        List<ChatMessageDto>,
        List<com.specktest.chat.data.remote.ToolDefinitionDto>,
        kotlinx.serialization.json.JsonElement?,
    ) -> CompletionResult)? = null
    var lastToolChoice: kotlinx.serialization.json.JsonElement? = null

    val callCount: Int
        get() = calls.size + toolCalls.size

    val lastMessages: List<ChatMessageDto>?
        get() = toolCalls.lastOrNull()?.second ?: calls.lastOrNull()?.second

    override suspend fun complete(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
    ): CompletionResult {
        calls += config to messages
        return handler(config, messages)
    }

    override suspend fun completeWithTools(
        config: ModelConfig,
        messages: List<ChatMessageDto>,
        tools: List<com.specktest.chat.data.remote.ToolDefinitionDto>,
        toolChoice: kotlinx.serialization.json.JsonElement?,
    ): CompletionResult {
        toolCalls += Triple(config, messages, tools)
        lastToolChoice = toolChoice
        return toolsHandler?.invoke(config, messages, tools, toolChoice)
            ?: complete(config, messages)
    }
}


class FakeTaskPlanner(
    var planHandler: suspend (TaskPlanningRequest) -> TaskPlanningResult = { request ->
        TaskPlanningResult.Success(TaskPlanDraft(tasks = emptyList()))
    },
    var replanHandler: (suspend (TaskPlanningRequest, TaskReplanContext) -> TaskPlanningResult)? = null,
) : TaskPlanner {
    val planRequests = mutableListOf<TaskPlanningRequest>()
    val replanRequests = mutableListOf<TaskReplanContext>()

    override suspend fun plan(request: TaskPlanningRequest): TaskPlanningResult {
        planRequests += request
        return planHandler(request)
    }

    override suspend fun replan(
        request: TaskPlanningRequest,
        context: TaskReplanContext,
    ): TaskPlanningResult {
        replanRequests += context
        val handler = replanHandler ?: return TaskPlanningResult.Failed("no replan")
        return handler(request, context)
    }
}
