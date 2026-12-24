package com.specktest.chat.data.repository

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
import com.specktest.chat.data.remote.FunctionCallDto
import com.specktest.chat.data.remote.FunctionDefinitionDto
import com.specktest.chat.data.remote.ModelStreamClient
import com.specktest.chat.data.remote.ToolCallDto
import com.specktest.chat.data.remote.ToolDefinitionDto
import com.specktest.chat.domain.StreamEvent
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.context.ContextPlan
import com.specktest.chat.domain.context.ContextPlanner
import com.specktest.chat.domain.context.ContextRequestMessage
import com.specktest.chat.domain.context.ContextWindowPolicy
import com.specktest.chat.domain.context.TokenEstimator
import com.specktest.chat.domain.models.ContextSummary
import com.specktest.chat.domain.models.ContextUsage
import com.specktest.chat.domain.models.Conversation
import com.specktest.chat.domain.models.DEFAULT_CONVERSATION_TITLE
import com.specktest.chat.domain.models.Message
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocation
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.repository.ChatRepository
import com.specktest.chat.domain.repository.ManualCompactionOutcome
import com.specktest.chat.domain.repository.SendMessageOutcome
import com.specktest.chat.domain.repository.SendMessageResult
import com.specktest.chat.domain.tools.SearchSource
import com.specktest.chat.domain.tools.ToolCall
import com.specktest.chat.domain.tools.ToolDefinition
import com.specktest.chat.domain.tools.ToolExecutionResult
import com.specktest.chat.domain.tools.ToolLimits
import com.specktest.chat.domain.tools.ToolRegistry
import com.specktest.chat.domain.tools.ToolResultFormatter
import com.specktest.chat.domain.tasks.OpenAiTaskPlanner
import com.specktest.chat.domain.tasks.RuntimeEnvironmentInfo
import com.specktest.chat.domain.tasks.TaskDraft
import com.specktest.chat.domain.tasks.TaskExecutionBudget
import com.specktest.chat.domain.tasks.TaskJson
import com.specktest.chat.domain.tasks.TaskPlan
import com.specktest.chat.domain.tasks.TaskPlanDraft
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskPlanValidationResult
import com.specktest.chat.domain.tasks.TaskPlanValidator
import com.specktest.chat.domain.tasks.TaskPlanner
import com.specktest.chat.domain.tasks.TaskPlanningRequest
import com.specktest.chat.domain.tasks.TaskPlanningResult
import com.specktest.chat.domain.tasks.TaskReplanContext
import com.specktest.chat.domain.tasks.TaskScheduleResult
import com.specktest.chat.domain.tasks.TaskScheduler
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tasks.TaskStep
import com.specktest.chat.domain.tasks.TaskToolExecution
import com.specktest.chat.domain.tasks.TaskToolExecutor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.specktest.chat.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal fun deriveConversationTitle(text: String): String {
    val normalized = text.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty()) return DEFAULT_CONVERSATION_TITLE
    return if (normalized.length <= 20) normalized else normalized.take(20) + "…"
}

private fun ConversationEntity.toDomain(): Conversation = Conversation(
    id = id,
    title = title,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun ConversationWithPreview.toDomain(): Conversation = conversation.toDomain().copy(
    lastMessagePreview = lastPreview,
)

private val persistenceJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private fun ToolInvocationEntity.toDomain(): ToolInvocation {
    val sources = sourcesJson
        ?.takeIf { it.isNotBlank() }
        ?.let { raw ->
            runCatching {
                persistenceJson.decodeFromString(
                    ListSerializer(SearchSource.serializer()),
                    raw,
                )
            }.getOrDefault(emptyList())
        }
        .orEmpty()
    return ToolInvocation(
        id = id,
        conversationId = conversationId,
        messageId = messageId,
        callId = callId,
        toolName = toolName,
        argumentsJson = argumentsJson,
        status = status,
        resultContent = resultContent,
        resultSummary = resultSummary,
        sources = sources,
        errorMessage = errorMessage,
        stepIndex = stepIndex,
        callOrder = callOrder,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private fun TaskPlanEntity.toDomain(steps: List<TaskStep> = emptyList()): TaskPlan = TaskPlan(
    id = id,
    conversationId = conversationId,
    messageId = messageId,
    goal = goal,
    status = status,
    replanCount = replanCount,
    createdAt = createdAt,
    updatedAt = updatedAt,
    steps = steps,
)

private fun TaskStepEntity.toDomain(): TaskStep = TaskStep(
    id = id,
    planId = planId,
    conversationId = conversationId,
    messageId = messageId,
    taskKey = taskKey,
    title = title,
    toolName = toolName,
    argumentsTemplateJson = argumentsTemplateJson,
    resolvedArgumentsJson = resolvedArgumentsJson,
    dependsOn = TaskJson.decodeDependsOn(dependsOnJson),
    status = status,
    resultContent = resultContent,
    resultSummary = resultSummary,
    errorMessage = errorMessage,
    toolInvocationId = toolInvocationId,
    stepOrder = stepOrder,
    parallelizable = parallelizable,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun encodeSourcesJson(sources: List<SearchSource>): String? =
    sources.takeIf { it.isNotEmpty() }?.let {
        persistenceJson.encodeToString(ListSerializer(SearchSource.serializer()), it)
    }

private fun MessageEntity.toDomain(
    toolInvocations: List<ToolInvocation> = emptyList(),
    taskPlan: TaskPlan? = null,
): Message = Message(
    id = id,
    conversationId = conversationId,
    role = role,
    content = content,
    status = status,
    createdAt = createdAt,
    updatedAt = updatedAt,
    toolInvocations = toolInvocations,
    taskPlan = taskPlan,
)

private fun ContextSummaryEntity.toDomain(): ContextSummary = ContextSummary(
    conversationId = conversationId,
    content = content,
    coveredThroughMessageId = coveredThroughMessageId,
    updatedAt = updatedAt,
)

private fun List<ContextRequestMessage>.toDtos(): List<ChatMessageDto> = map { message ->
    ChatMessageDto(
        role = message.role,
        content = message.content,
        toolCalls = message.toolCalls?.map { call ->
            ToolCallDto(
                id = call.id,
                function = FunctionCallDto(name = call.name, arguments = call.argumentsJson),
            )
        },
        toolCallId = message.toolCallId,
    )
}

private fun StreamFailure.logName(): String = when (this) {
    StreamFailure.MissingConfig -> "MissingConfig"
    StreamFailure.NetworkUnavailable -> "NetworkUnavailable"
    StreamFailure.Timeout -> "Timeout"
    StreamFailure.StreamError -> "StreamError"
    StreamFailure.ContextTooLong -> "ContextTooLong"
    StreamFailure.ToolUnsupported -> "ToolUnsupported"
    StreamFailure.ToolStepLimit -> "ToolStepLimit"
    is StreamFailure.HttpError -> "HttpError"
}

private fun ToolDefinition.toDto(): ToolDefinitionDto = ToolDefinitionDto(
    type = "function",
    function = FunctionDefinitionDto(
        name = name,
        description = description,
        parameters = parameters,
    ),
)

private class StreamTerminatedException : Exception()

private sealed interface PreparedContext {
    data class Ready(val messages: List<ChatMessageDto>, val estimatedTokens: Int) : PreparedContext
    data object TooLong : PreparedContext
}

private sealed interface OrchestrationOutcome {
    data class Finished(val failure: StreamFailure?) : OrchestrationOutcome
    data object FallbackToolLoop : OrchestrationOutcome
    data object PlainAnswer : OrchestrationOutcome
}

class ChatRepositoryImpl(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val preferences: AppPreferences,
    private val modelConfig: ModelConfig,
    private val streamClient: ModelStreamClient,
    private val transactionRunner: TransactionRunner,
    private val logger: AppLogger,
    private val summaryDao: ContextSummaryDao,
    private val summaryGenerator: ContextSummaryGenerator,
    private val toolInvocationDao: ToolInvocationDao? = null,
    private val toolRegistry: ToolRegistry? = null,
    private val taskPlanDao: TaskPlanDao? = null,
    private val taskStepDao: TaskStepDao? = null,
    private val taskPlanner: TaskPlanner? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val runtimeEnvironmentProvider: () -> RuntimeEnvironmentInfo = {
        RuntimeEnvironmentInfo.default(clock)
    },
) : ChatRepository {

    private val compactionMutex = Mutex()

    override fun observeConversations(): Flow<List<Conversation>> =
        conversationDao.observeConversationsWithPreview().map { rows -> rows.map { it.toDomain() } }

    override fun observeConversation(conversationId: Long): Flow<Conversation?> =
        conversationDao.observeById(conversationId).map { it?.toDomain() }

    override fun observeMessages(conversationId: Long): Flow<List<Message>> {
        val dao = toolInvocationDao
        val planDao = taskPlanDao
        val stepDao = taskStepDao
        return when {
            dao != null && planDao != null && stepDao != null -> combine(
                messageDao.observeMessages(conversationId),
                dao.observeByConversation(conversationId),
                planDao.observeByConversation(conversationId),
                stepDao.observeByConversation(conversationId),
            ) { entities, invocations, plans, steps ->
                val groupedInvocations = invocations.groupBy { it.messageId }
                val stepsByPlan = steps.groupBy { it.planId }
                val plansByMessage = plans
                    .sortedBy { it.id }
                    .groupBy { it.messageId }
                    .mapValues { (_, messagePlans) ->
                        val latest = messagePlans.last()
                        latest.toDomain(stepsByPlan[latest.id].orEmpty().map { it.toDomain() })
                    }
                entities.map { entity ->
                    entity.toDomain(
                        toolInvocations = groupedInvocations[entity.id].orEmpty().map { it.toDomain() },
                        taskPlan = plansByMessage[entity.id],
                    )
                }
            }

            dao != null -> combine(
                messageDao.observeMessages(conversationId),
                dao.observeByConversation(conversationId),
            ) { entities, invocations ->
                val grouped = invocations.groupBy { it.messageId }
                entities.map { entity ->
                    entity.toDomain(
                        grouped[entity.id].orEmpty().map { it.toDomain() },
                    )
                }
            }

            else -> messageDao.observeMessages(conversationId).map { entities ->
                entities.map { it.toDomain() }
            }
        }
    }

    override fun observeLastActiveConversationId(): Flow<Long?> =
        preferences.lastActiveConversationId

    override suspend fun getLastActiveConversationId(): Long? =
        preferences.lastActiveConversationId.first()

    override suspend fun setLastActiveConversationId(conversationId: Long) {
        preferences.setLastActiveConversationId(conversationId)
    }

    override fun observeWebSearchEnabled(): Flow<Boolean> = preferences.webSearchEnabled

    override suspend fun setWebSearchEnabled(enabled: Boolean) {
        preferences.setWebSearchEnabled(enabled)
    }

    override suspend fun getConversation(conversationId: Long): Conversation? =
        conversationDao.getById(conversationId)?.toDomain()

    override suspend fun createConversation(): Long {
        val now = clock()
        val id = conversationDao.insert(
            ConversationEntity(
                title = DEFAULT_CONVERSATION_TITLE,
                createdAt = now,
                updatedAt = now,
            ),
        )
        logger.event("conversation_created", mapOf("conversationId" to id))
        return id
    }

    override suspend fun markGeneratingAsInterrupted(): Int {
        val now = clock()
        val count = messageDao.markGeneratingAsInterrupted(now)
        toolInvocationDao?.markRunningAsCancelled(now)
        taskStepDao?.markRunningAsCancelled(now)
        taskStepDao?.markPendingAsSkipped(now)
        taskPlanDao?.markActiveAsCancelled(now)
        if (count > 0) {
            logger.event("messages_marked_interrupted", mapOf("source" to count))
        }
        return count
    }

    override suspend fun sendMessage(
        conversationId: Long,
        text: String,
    ): SendMessageOutcome {
        if (text.isBlank()) return SendMessageOutcome.Ignored
        val conversation = conversationDao.getById(conversationId)
            ?: return SendMessageOutcome.Ignored
        val policy = policy()
        if (ContextPlanner.isMessageTooLong(text, policy)) {
            logger.event("context_too_long_rejected", mapOf("conversationId" to conversationId))
            return SendMessageOutcome.TooLong
        }
        val now = clock()

        return transactionRunner.run {
            val userEntity = MessageEntity(
                conversationId = conversationId,
                role = MessageRole.USER,
                content = text,
                status = null,
                createdAt = now,
                updatedAt = now,
            )
            val userId = messageDao.insert(userEntity)

            val assistantEntity = MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT,
                content = "",
                status = MessageStatus.GENERATING,
                createdAt = now,
                updatedAt = now,
            )
            val assistantId = messageDao.insert(assistantEntity)

            val title = if (conversation.title.isBlank() || conversation.title == DEFAULT_CONVERSATION_TITLE) {
                deriveConversationTitle(text)
            } else {
                conversation.title
            }
            conversationDao.updateTitleAndUpdatedAt(conversationId, title, now)

            SendMessageOutcome.Sent(
                SendMessageResult(
                    userMessage = userEntity.copy(id = userId).toDomain(),
                    assistantMessage = assistantEntity.copy(id = assistantId).toDomain(),
                ),
            )
        }
    }

    override fun streamAssistantReply(
        conversationId: Long,
        assistantMessageId: Long,
    ): Flow<StreamEvent> = flow {
        val policy = policy()
        val accumulated = StringBuilder()
        var terminal = false
        var streamingStarted = false
        var compactionInProgress = false

        logger.event(
            "stream_requested",
            mapOf("conversationId" to conversationId, "messageId" to assistantMessageId),
        )

        try {
            val webSearchEnabled = preferences.webSearchEnabled.first()
            val activeToolDefinitions = toolRegistry
                ?.definitionsFor(webSearchEnabled)
                .orEmpty()
            val activeToolDtos = activeToolDefinitions.map { it.toDto() }
            val activeToolChoice = if (activeToolDtos.isNotEmpty()) JsonPrimitive("auto") else null
            val planningPotential = activeToolDefinitions.isNotEmpty() && taskPlanner != null
            val allowedToolNames = activeToolDefinitions.map { it.name }.toSet()
            val runtimeEnvironment = runtimeEnvironmentProvider()
            val toolDefinitionTokens = estimateToolDefinitionsTokens(activeToolDefinitions) +
                if (planningPotential) estimatePlannerOverheadTokens(runtimeEnvironment) else 0
            val prepared = prepareRequestForStream(
                conversationId = conversationId,
                assistantMessageId = assistantMessageId,
                policy = policy,
                extraOverheadTokens = toolDefinitionTokens,
                emit = { event ->
                    if (event == StreamEvent.Compacting) compactionInProgress = true
                    emit(event)
                },
            )
            when (prepared) {
                is PreparedContext.TooLong -> {
                    persistTerminal(
                        conversationId = conversationId,
                        assistantMessageId = assistantMessageId,
                        content = accumulated.toString(),
                        status = MessageStatus.FAILED,
                        now = clock(),
                    )
                    terminal = true
                    logger.error(
                        "stream_failed",
                        fields = mapOf(
                            "conversationId" to conversationId,
                            "messageId" to assistantMessageId,
                            "errorType" to StreamFailure.ContextTooLong.logName(),
                        ),
                    )
                    emit(StreamEvent.Failed(StreamFailure.ContextTooLong))
                }

                is PreparedContext.Ready -> {
                    streamingStarted = true
                    val requestMessages = prepared.messages.toMutableList()
                    var stepIndex = 0
                    var finished = false
                    var loopToolDtos = activeToolDtos
                    var loopToolChoice = activeToolChoice

                    if (planningPotential) {
                        val planner = taskPlanner!!
                        when (
                            val outcome = runOrchestration(
                                conversationId = conversationId,
                                assistantMessageId = assistantMessageId,
                                preparedMessages = prepared.messages,
                                activeToolDefinitions = activeToolDefinitions,
                                activeToolDtos = activeToolDtos,
                                runtimeEnvironment = runtimeEnvironment,
                                planner = planner,
                                accumulated = accumulated,
                                emit = { event -> emit(event) },
                            )
                        ) {
                            is OrchestrationOutcome.Finished -> {
                                if (outcome.failure != null) {
                                    persistTerminal(
                                        conversationId = conversationId,
                                        assistantMessageId = assistantMessageId,
                                        content = accumulated.toString(),
                                        status = MessageStatus.FAILED,
                                        now = clock(),
                                    )
                                    terminal = true
                                    logger.error(
                                        "stream_failed",
                                        fields = mapOf(
                                            "conversationId" to conversationId,
                                            "messageId" to assistantMessageId,
                                            "errorType" to outcome.failure.logName(),
                                        ),
                                    )
                                    emit(StreamEvent.Failed(outcome.failure))
                                } else {
                                    persistTerminal(
                                        conversationId = conversationId,
                                        assistantMessageId = assistantMessageId,
                                        content = accumulated.toString(),
                                        status = MessageStatus.COMPLETED,
                                        now = clock(),
                                    )
                                    terminal = true
                                    emit(StreamEvent.Completed)
                                }
                                finished = true
                            }

                            OrchestrationOutcome.FallbackToolLoop -> {
                                logger.event(
                                    "task_plan_fallback",
                                    mapOf(
                                        "conversationId" to conversationId,
                                        "messageId" to assistantMessageId,
                                        "fallback" to true,
                                    ),
                                )
                            }

                            OrchestrationOutcome.PlainAnswer -> {
                                loopToolDtos = emptyList()
                                loopToolChoice = null
                            }
                        }
                    }

                    while (!finished) {
                        var readyCalls: List<ToolCall>? = null
                        var roundCompleted = false
                        var roundFailure: StreamFailure? = null
                        try {
                            streamClient.stream(
                                config = modelConfig,
                                messages = requestMessages,
                                tools = loopToolDtos.takeIf { it.isNotEmpty() },
                                toolChoice = loopToolChoice,
                            ).collect { event ->
                                when (event) {
                                    is StreamEvent.Delta -> {
                                        accumulated.append(event.text)
                                        emit(event)
                                    }

                                    StreamEvent.Compacting -> Unit
                                    is StreamEvent.ToolCallDelta -> Unit
                                    is StreamEvent.ToolCallsReady -> {
                                        readyCalls = event.calls
                                    }

                                    StreamEvent.Completed -> {
                                        roundCompleted = true
                                        throw StreamTerminatedException()
                                    }

                                    is StreamEvent.Failed -> {
                                        roundFailure = event.error
                                        throw StreamTerminatedException()
                                    }
                                }
                            }
                        } catch (_: StreamTerminatedException) {
                            // Terminal event for this round captured via flags above.
                        }

                        when {
                            roundFailure != null -> {
                                persistTerminal(
                                    conversationId = conversationId,
                                    assistantMessageId = assistantMessageId,
                                    content = accumulated.toString(),
                                    status = MessageStatus.FAILED,
                                    now = clock(),
                                )
                                terminal = true
                                emit(StreamEvent.Failed(roundFailure!!))
                                finished = true
                            }

                            roundCompleted -> {
                                persistTerminal(
                                    conversationId = conversationId,
                                    assistantMessageId = assistantMessageId,
                                    content = accumulated.toString(),
                                    status = MessageStatus.COMPLETED,
                                    now = clock(),
                                )
                                terminal = true
                                emit(StreamEvent.Completed)
                                finished = true
                            }

                            readyCalls != null -> {
                                val calls = readyCalls!!
                                val failure = when {
                                    loopToolDtos.isEmpty() || toolRegistry == null -> StreamFailure.ToolUnsupported
                                    calls.isEmpty() -> StreamFailure.StreamError
                                    stepIndex >= ToolLimits.MAX_TOOL_STEPS -> StreamFailure.ToolStepLimit
                                    calls.size > ToolLimits.MAX_TOOL_CALLS_PER_ROUND -> StreamFailure.ToolStepLimit
                                    else -> null
                                }
                                if (failure != null) {
                                    persistTerminal(
                                        conversationId = conversationId,
                                        assistantMessageId = assistantMessageId,
                                        content = accumulated.toString(),
                                        status = MessageStatus.FAILED,
                                        now = clock(),
                                    )
                                    terminal = true
                                    logger.error(
                                        "stream_failed",
                                        fields = mapOf(
                                            "conversationId" to conversationId,
                                            "messageId" to assistantMessageId,
                                            "errorType" to failure.logName(),
                                            "stepCount" to stepIndex,
                                        ),
                                    )
                                    emit(StreamEvent.Failed(failure))
                                    finished = true
                                } else {
                                    requestMessages.add(
                                        ChatMessageDto(
                                            role = "assistant",
                                            content = "",
                                            toolCalls = calls.map { call ->
                                                ToolCallDto(
                                                    id = call.id,
                                                    function = FunctionCallDto(
                                                        name = call.name,
                                                        arguments = call.argumentsJson,
                                                    ),
                                                )
                                            },
                                        ),
                                    )
                                    for ((callOrder, call) in calls.withIndex()) {
                                        val startedAt = clock()
                                        val created = clock()
                                        val invocationId = toolInvocationDao?.insert(
                                            ToolInvocationEntity(
                                                conversationId = conversationId,
                                                messageId = assistantMessageId,
                                                callId = call.id,
                                                toolName = call.name,
                                                argumentsJson = call.argumentsJson,
                                                status = ToolInvocationStatus.RUNNING,
                                                stepIndex = stepIndex,
                                                callOrder = callOrder,
                                                createdAt = created,
                                                updatedAt = created,
                                            ),
                                        ) ?: 0L
                                        logger.event(
                                            "tool_call_started",
                                            mapOf(
                                                "conversationId" to conversationId,
                                                "messageId" to assistantMessageId,
                                                "toolName" to call.name,
                                                "status" to "RUNNING",
                                                "stepCount" to stepIndex + 1,
                                            ),
                                        )
                                        val result = if (call.name !in allowedToolNames) {
                                            ToolExecutionResult.Failure("工具不可用")
                                        } else {
                                            toolRegistry!!.execute(call)
                                        }
                                        val duration = (clock() - startedAt).coerceAtLeast(0L)
                                        val updatedAt = clock()
                                        when (result) {
                                            is ToolExecutionResult.Success -> {
                                                toolInvocationDao?.updateResult(
                                                    id = invocationId,
                                                    status = ToolInvocationStatus.SUCCESS,
                                                    resultContent = result.content,
                                                    resultSummary = result.summary,
                                                    sourcesJson = encodeSourcesJson(result.sources),
                                                    errorMessage = null,
                                                    updatedAt = updatedAt,
                                                )
                                                logger.event(
                                                    "tool_call_finished",
                                                    mapOf(
                                                        "conversationId" to conversationId,
                                                        "messageId" to assistantMessageId,
                                                        "toolName" to call.name,
                                                        "status" to "SUCCESS",
                                                        "durationMs" to duration,
                                                        "stepCount" to stepIndex + 1,
                                                    ),
                                                )
                                                requestMessages.add(
                                                    ChatMessageDto(
                                                        role = "tool",
                                                        content = ToolResultFormatter.wrapForModel(result.content),
                                                        toolCallId = call.id,
                                                    ),
                                                )
                                            }

                                            is ToolExecutionResult.Failure -> {
                                                val safeMessage = ToolResultFormatter.sanitizeErrorMessage(result.message)
                                                toolInvocationDao?.updateResult(
                                                    id = invocationId,
                                                    status = ToolInvocationStatus.FAILED,
                                                    resultContent = safeMessage,
                                                    resultSummary = ToolResultFormatter.summarize("失败：$safeMessage"),
                                                    sourcesJson = null,
                                                    errorMessage = safeMessage,
                                                    updatedAt = updatedAt,
                                                )
                                                logger.event(
                                                    "tool_call_finished",
                                                    mapOf(
                                                        "conversationId" to conversationId,
                                                        "messageId" to assistantMessageId,
                                                        "toolName" to call.name,
                                                        "status" to "FAILED",
                                                        "durationMs" to duration,
                                                        "stepCount" to stepIndex + 1,
                                                        "errorType" to "ToolFailure",
                                                    ),
                                                )
                                                requestMessages.add(
                                                    ChatMessageDto(
                                                        role = "tool",
                                                        content = ToolResultFormatter.wrapForModel("工具执行失败：$safeMessage"),
                                                        toolCallId = call.id,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                    stepIndex++
                                }
                            }

                            else -> {
                                persistTerminal(
                                    conversationId = conversationId,
                                    assistantMessageId = assistantMessageId,
                                    content = accumulated.toString(),
                                    status = MessageStatus.FAILED,
                                    now = clock(),
                                )
                                terminal = true
                                emit(StreamEvent.Failed(StreamFailure.StreamError))
                                finished = true
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            if (compactionInProgress && !streamingStarted) {
                logger.event(
                    "compaction_cancelled",
                    mapOf("conversationId" to conversationId, "phase" to "auto"),
                )
            }
            withContext(NonCancellable) {
                persistStopped(conversationId, assistantMessageId, accumulated.toString())
            }
            throw e
        }
    }

    private suspend fun runOrchestration(
        conversationId: Long,
        assistantMessageId: Long,
        preparedMessages: List<ChatMessageDto>,
        activeToolDefinitions: List<ToolDefinition>,
        activeToolDtos: List<ToolDefinitionDto>,
        runtimeEnvironment: RuntimeEnvironmentInfo,
        planner: TaskPlanner,
        accumulated: StringBuilder,
        emit: suspend (StreamEvent) -> Unit,
    ): OrchestrationOutcome {
        val userRequest = preparedMessages.lastOrNull { it.role == "user" }?.content.orEmpty()
        val planningRequest = TaskPlanningRequest(
            userRequest = userRequest,
            history = preparedMessages,
            tools = activeToolDefinitions,
            environment = runtimeEnvironment,
        )
        val draft = when (val result = planner.plan(planningRequest)) {
            is TaskPlanningResult.Success -> result.draft
            TaskPlanningResult.Unsupported -> {
                logger.event(
                    "task_plan_fallback",
                    mapOf(
                        "conversationId" to conversationId,
                        "messageId" to assistantMessageId,
                        "errorType" to "PlannerUnsupported",
                    ),
                )
                return OrchestrationOutcome.FallbackToolLoop
            }

            is TaskPlanningResult.Failed -> {
                logger.event(
                    "task_plan_fallback",
                    mapOf(
                        "conversationId" to conversationId,
                        "messageId" to assistantMessageId,
                        "errorType" to "PlannerFailed",
                    ),
                )
                return OrchestrationOutcome.FallbackToolLoop
            }
        }
        when (val validation = TaskPlanValidator.validate(draft, activeToolDefinitions)) {
            TaskPlanValidationResult.Valid -> Unit
            is TaskPlanValidationResult.Invalid -> {
                logger.event(
                    "task_plan_fallback",
                    mapOf(
                        "conversationId" to conversationId,
                        "messageId" to assistantMessageId,
                        "errorType" to "PlanInvalid",
                        "stepCount" to draft.tasks.size,
                    ),
                )
                return OrchestrationOutcome.FallbackToolLoop
            }
        }
        if (draft.tasks.isEmpty()) {
            logger.event(
                "task_plan_generated",
                mapOf(
                    "conversationId" to conversationId,
                    "messageId" to assistantMessageId,
                    "planId" to 0L,
                    "stepCount" to 0,
                    "status" to TaskPlanStatus.COMPLETED.name,
                ),
            )
            return OrchestrationOutcome.PlainAnswer
        }

        val now = clock()
        val planId = taskPlanDao?.insert(
            TaskPlanEntity(
                conversationId = conversationId,
                messageId = assistantMessageId,
                goal = draft.goal,
                status = TaskPlanStatus.EXECUTING,
                replanCount = 0,
                createdAt = now,
                updatedAt = now,
            ),
        ) ?: 0L
        val steps = draft.tasks.mapIndexed { index, task ->
            val stepId = taskStepDao?.insert(
                TaskStepEntity(
                    planId = planId,
                    conversationId = conversationId,
                    messageId = assistantMessageId,
                    taskKey = task.id,
                    title = task.title,
                    toolName = task.tool,
                    argumentsTemplateJson = task.arguments.toString(),
                    dependsOnJson = TaskJson.encodeDependsOn(task.dependsOn),
                    status = TaskStatus.PENDING,
                    stepOrder = index,
                    parallelizable = task.parallelizable,
                    createdAt = now,
                    updatedAt = now,
                ),
            ) ?: 0L
            TaskStep(
                id = stepId,
                planId = planId,
                conversationId = conversationId,
                messageId = assistantMessageId,
                taskKey = task.id,
                title = task.title,
                toolName = task.tool,
                argumentsTemplateJson = task.arguments.toString(),
                dependsOn = task.dependsOn,
                status = TaskStatus.PENDING,
                stepOrder = index,
                parallelizable = task.parallelizable,
                createdAt = now,
                updatedAt = now,
            )
        }
        var plan = TaskPlan(
            id = planId,
            conversationId = conversationId,
            messageId = assistantMessageId,
            goal = draft.goal,
            status = TaskPlanStatus.EXECUTING,
            replanCount = 0,
            createdAt = now,
            updatedAt = now,
            steps = steps,
        )
        logger.event(
            "task_plan_generated",
            mapOf(
                "conversationId" to conversationId,
                "messageId" to assistantMessageId,
                "planId" to planId,
                "stepCount" to steps.size,
                "status" to plan.status.name,
            ),
        )

        val invocationMutex = Mutex()
        val executor = TaskToolExecutor { step, call ->
            val registry = toolRegistry
            if (registry == null) {
                return@TaskToolExecutor TaskToolExecution(
                    ToolExecutionResult.Failure("工具不可用"),
                )
            }
            val created = clock()
            val invocationId = invocationMutex.withLock {
                toolInvocationDao?.insert(
                    ToolInvocationEntity(
                        conversationId = conversationId,
                        messageId = assistantMessageId,
                        callId = call.id,
                        toolName = call.name,
                        argumentsJson = call.argumentsJson,
                        status = ToolInvocationStatus.RUNNING,
                        stepIndex = step.stepOrder,
                        callOrder = step.stepOrder,
                        createdAt = created,
                        updatedAt = created,
                    ),
                )
            } ?: 0L
            logger.event(
                "tool_call_started",
                mapOf(
                    "conversationId" to conversationId,
                    "messageId" to assistantMessageId,
                    "planId" to planId,
                    "taskId" to step.taskKey,
                    "toolName" to call.name,
                    "status" to "RUNNING",
                    "stepCount" to step.stepOrder + 1,
                ),
            )
            val startedAt = clock()
            val result = registry.execute(call)
            val duration = (clock() - startedAt).coerceAtLeast(0L)
            val updatedAt = clock()
            invocationMutex.withLock {
                when (result) {
                    is ToolExecutionResult.Success -> {
                        toolInvocationDao?.updateResult(
                            id = invocationId,
                            status = ToolInvocationStatus.SUCCESS,
                            resultContent = result.content,
                            resultSummary = result.summary,
                            sourcesJson = encodeSourcesJson(result.sources),
                            errorMessage = null,
                            updatedAt = updatedAt,
                        )
                    }

                    is ToolExecutionResult.Failure -> {
                        val safeMessage = ToolResultFormatter.sanitizeErrorMessage(result.message)
                        toolInvocationDao?.updateResult(
                            id = invocationId,
                            status = ToolInvocationStatus.FAILED,
                            resultContent = safeMessage,
                            resultSummary = ToolResultFormatter.summarize("失败：$safeMessage"),
                            sourcesJson = null,
                            errorMessage = safeMessage,
                            updatedAt = updatedAt,
                        )
                    }
                }
            }
            val status = if (result is ToolExecutionResult.Success) "SUCCESS" else "FAILED"
            logger.event(
                "tool_call_finished",
                buildMap {
                    put("conversationId", conversationId)
                    put("messageId", assistantMessageId)
                    put("planId", planId)
                    put("taskId", step.taskKey)
                    put("toolName", call.name)
                    put("status", status)
                    put("durationMs", duration)
                    put("stepCount", step.stepOrder + 1)
                    if (result is ToolExecutionResult.Failure) put("errorType", "ToolFailure")
                },
            )
            TaskToolExecution(result, invocationId.takeIf { it != 0L })
        }

        val stepStatuses = mutableMapOf<String, TaskStatus>()
        val stepStartedAt = mutableMapOf<String, Long>()
        steps.forEach { stepStatuses[it.taskKey] = it.status }
        val stepCallbackMutex = Mutex()
        val replanDraft: suspend (TaskReplanContext) -> TaskPlanDraft? = { context ->
            when (val result = planner.replan(planningRequest, context)) {
                is TaskPlanningResult.Success -> {
                    when (
                        TaskPlanValidator.validate(
                            result.draft,
                            activeToolDefinitions,
                            existingTaskIds = context.completedSteps.map { it.taskKey }.toSet(),
                        )
                    ) {
                        TaskPlanValidationResult.Valid -> result.draft
                        is TaskPlanValidationResult.Invalid -> null
                    }
                }

                else -> null
            }
        }
        val scheduler = TaskScheduler(
            toolRegistry = toolRegistry,
            toolExecutor = executor,
            budget = TaskExecutionBudget(),
            clock = clock,
        )
        val scheduleResult: TaskScheduleResult = scheduler.execute(
            plan = plan,
            steps = steps,
            originalRequest = userRequest,
            replan = replanDraft,
            onStepChanged = { step ->
                val previous = stepStatuses[step.taskKey]
                if (step.id != 0L) {
                    taskStepDao?.updateExecution(
                        id = step.id,
                        status = step.status,
                        resolvedArgumentsJson = step.resolvedArgumentsJson,
                        resultContent = step.resultContent,
                        resultSummary = step.resultSummary,
                        errorMessage = step.errorMessage,
                        toolInvocationId = step.toolInvocationId,
                        updatedAt = step.updatedAt,
                    )
                }
                if (previous != TaskStatus.RUNNING && step.status == TaskStatus.RUNNING) {
                    stepStartedAt[step.taskKey] = clock()
                    logger.event(
                        "task_started",
                        mapOf(
                            "conversationId" to conversationId,
                            "messageId" to assistantMessageId,
                            "planId" to planId,
                            "taskId" to step.taskKey,
                            "toolName" to step.toolName,
                            "status" to step.status.name,
                        ),
                    )
                }
                if (step.status == TaskStatus.SUCCESS ||
                    step.status == TaskStatus.FAILED ||
                    step.status == TaskStatus.CANCELLED ||
                    step.status == TaskStatus.SKIPPED
                ) {
                    if (previous == TaskStatus.RUNNING || previous == TaskStatus.PENDING) {
                        val started = stepStartedAt[step.taskKey] ?: clock()
                        logger.event(
                            "task_finished",
                            buildMap {
                                put("conversationId", conversationId)
                                put("messageId", assistantMessageId)
                                put("planId", planId)
                                put("taskId", step.taskKey)
                                put("toolName", step.toolName)
                                put("status", step.status.name)
                                put("durationMs", (clock() - started).coerceAtLeast(0L))
                                if (step.status == TaskStatus.FAILED) put("errorType", "TaskFailure")
                            },
                        )
                    }
                }
                stepStatuses[step.taskKey] = step.status
            },
            onPlanChanged = { updated ->
                plan = updated
                if (updated.id != 0L) {
                    taskPlanDao?.updateStatus(
                        id = updated.id,
                        status = updated.status,
                        replanCount = updated.replanCount,
                        updatedAt = updated.updatedAt,
                    )
                }
                if (updated.status == TaskPlanStatus.CANCELLED) {
                    logger.event(
                        "task_plan_cancelled",
                        mapOf(
                            "conversationId" to conversationId,
                            "messageId" to assistantMessageId,
                            "planId" to updated.id,
                            "status" to updated.status.name,
                        ),
                    )
                }
            },
            onStepsReplaced = { combined ->
                val stepDao = taskStepDao
                if (stepDao == null || planId == 0L) {
                    combined
                } else {
                    stepCallbackMutex.withLock {
                        val oldSteps = stepDao.getByPlan(planId)
                        val removedInvocationIds = oldSteps
                            .filter { it.status != TaskStatus.SUCCESS }
                            .mapNotNull { it.toolInvocationId }
                        if (removedInvocationIds.isNotEmpty()) {
                            toolInvocationDao?.deleteByIds(removedInvocationIds)
                        }
                        stepDao.deleteNonSuccessByPlan(planId)
                        combined.map { step ->
                            if (step.id != 0L) {
                                step
                            } else {
                                val id = stepDao.insert(
                                    TaskStepEntity(
                                        planId = planId,
                                        conversationId = conversationId,
                                        messageId = assistantMessageId,
                                        taskKey = step.taskKey,
                                        title = step.title,
                                        toolName = step.toolName,
                                        argumentsTemplateJson = step.argumentsTemplateJson,
                                        resolvedArgumentsJson = step.resolvedArgumentsJson,
                                        dependsOnJson = TaskJson.encodeDependsOn(step.dependsOn),
                                        status = step.status,
                                        resultContent = step.resultContent,
                                        resultSummary = step.resultSummary,
                                        errorMessage = step.errorMessage,
                                        toolInvocationId = step.toolInvocationId,
                                        stepOrder = step.stepOrder,
                                        parallelizable = step.parallelizable,
                                        createdAt = step.createdAt,
                                        updatedAt = step.updatedAt,
                                    ),
                                )
                                step.copy(id = id, planId = planId)
                            }
                        }
                    }
                }
            },
        )
        plan = scheduleResult.plan

        val synthesisMessages = preparedMessages.toMutableList()
        val callIds = scheduleResult.steps.associate { it.taskKey to "task_${planId}_${it.taskKey}" }
        synthesisMessages.add(
            ChatMessageDto(
                role = "assistant",
                content = "",
                toolCalls = scheduleResult.steps.map { step ->
                    ToolCallDto(
                        id = callIds.getValue(step.taskKey),
                        function = FunctionCallDto(
                            name = step.toolName,
                            arguments = step.resolvedArgumentsJson ?: step.argumentsTemplateJson,
                        ),
                    )
                },
            ),
        )
        scheduleResult.steps.forEach { step ->
            val resultText = when (step.status) {
                TaskStatus.SUCCESS -> ToolResultFormatter.wrapForModel(step.resultContent.orEmpty())
                TaskStatus.FAILED -> ToolResultFormatter.wrapForModel(
                    "任务执行失败：${step.errorMessage.orEmpty()}",
                )
                else -> ToolResultFormatter.wrapForModel("任务未执行：${step.status.name}")
            }
            synthesisMessages.add(
                ChatMessageDto(
                    role = "tool",
                    content = resultText,
                    toolCallId = callIds.getValue(step.taskKey),
                ),
            )
        }

        var completed = false
        var failure: StreamFailure? = null
        streamClient.stream(
            config = modelConfig,
            messages = synthesisMessages,
            tools = null,
            toolChoice = null,
        ).collect { event ->
            when (event) {
                is StreamEvent.Delta -> {
                    accumulated.append(event.text)
                    emit(event)
                }

                StreamEvent.Compacting, is StreamEvent.ToolCallDelta -> Unit
                is StreamEvent.ToolCallsReady -> {
                    failure = StreamFailure.ToolUnsupported
                }

                StreamEvent.Completed -> {
                    completed = true
                }

                is StreamEvent.Failed -> {
                    failure = event.error
                }
            }
        }
        if (!completed && failure == null) {
            failure = StreamFailure.StreamError
        }
        return OrchestrationOutcome.Finished(failure)
    }

    private fun estimatePlannerOverheadTokens(environment: RuntimeEnvironmentInfo): Int =
        TokenEstimator.estimateText(OpenAiTaskPlanner.DEFAULT_SYSTEM_PROMPT) +
            TokenEstimator.estimateText(OpenAiTaskPlanner.PLAN_INSTRUCTION) +
            TokenEstimator.estimateText(environment.render()) +
            160

    private suspend fun persistTerminal(
        conversationId: Long,
        assistantMessageId: Long,
        content: String,
        status: MessageStatus,
        now: Long,
    ) {
        toolInvocationDao?.updateRunningStatusForMessage(
            assistantMessageId,
            ToolInvocationStatus.CANCELLED,
            now,
        )
        messageDao.updateContentAndStatus(
            id = assistantMessageId,
            content = content,
            status = status,
            updatedAt = now,
        )
        conversationDao.updateUpdatedAt(conversationId, now)
    }

    private suspend fun prepareRequestForStream(
        conversationId: Long,
        assistantMessageId: Long,
        policy: ContextWindowPolicy,
        extraOverheadTokens: Int = 0,
        emit: suspend (StreamEvent) -> Unit,
    ): PreparedContext {
        suspend fun readMessages(): List<Message> = loadMessagesWithTools(conversationId)
            .filter {
                it.id < assistantMessageId && (
                    it.content.isNotBlank() ||
                        it.toolInvocations.isNotEmpty() ||
                        it.taskPlan?.steps?.isNotEmpty() == true
                    )
            }

        suspend fun readSummary(): ContextSummary? = summaryDao.getSummary(conversationId)
            ?.toDomain()
            ?.let { ContextPlanner.effectiveSummary(it) }

        val initialPlan = ContextPlanner.planAuto(readMessages(), readSummary(), policy, extraOverheadTokens)
        return when (initialPlan) {
            is ContextPlan.NoCompaction -> {
                if (initialPlan.trimsApplied > 0) {
                    logFallbackTrim(conversationId, initialPlan.trimsApplied)
                }
                PreparedContext.Ready(
                    messages = initialPlan.requestMessages.toDtos(),
                    estimatedTokens = initialPlan.estimatedTokens,
                )
            }

            ContextPlan.TooLongForWindow -> PreparedContext.TooLong

            is ContextPlan.ManualCompact -> PreparedContext.TooLong

            is ContextPlan.Compact -> compactionMutex.withLock {
                val messages = readMessages()
                val summary = readSummary()
                when (val plan = ContextPlanner.planAuto(messages, summary, policy, extraOverheadTokens)) {
                    is ContextPlan.NoCompaction -> {
                        if (plan.trimsApplied > 0) {
                            logFallbackTrim(conversationId, plan.trimsApplied)
                        }
                        PreparedContext.Ready(
                            messages = plan.requestMessages.toDtos(),
                            estimatedTokens = plan.estimatedTokens,
                        )
                    }

                    ContextPlan.TooLongForWindow -> PreparedContext.TooLong

                    is ContextPlan.ManualCompact -> PreparedContext.TooLong

                    is ContextPlan.Compact -> runAutoCompaction(
                        conversationId = conversationId,
                        plan = plan,
                        policy = policy,
                        extraOverheadTokens = extraOverheadTokens,
                        emit = emit,
                    )
                }
            }
        }
    }

    private suspend fun runAutoCompaction(
        conversationId: Long,
        plan: ContextPlan.Compact,
        policy: ContextWindowPolicy,
        extraOverheadTokens: Int,
        emit: suspend (StreamEvent) -> Unit,
    ): PreparedContext {
        val eligible = plan.eligibleMessages
        val existingSummary = plan.existingSummary
        val startedAt = clock()
        emit(StreamEvent.Compacting)
        logger.event(
            "compaction_started",
            mapOf(
                "conversationId" to conversationId,
                "phase" to "auto",
                "messageCount" to eligible.size,
            ),
        )
        val outcome = summaryGenerator.generate(
            config = modelConfig,
            existingSummary = existingSummary?.content,
            eligibleMessages = eligible,
            policy = policy,
        )
        return when (outcome) {
            is SummaryGenerationResult.Success -> {
                currentCoroutineContext().ensureActive()
                val now = clock()
                val coveredThrough = eligible.last().id
                summaryDao.upsert(
                    ContextSummaryEntity(
                        conversationId = conversationId,
                        content = outcome.content,
                        coveredThroughMessageId = coveredThrough,
                        updatedAt = now,
                    ),
                )
                logger.event(
                    "summary_generated",
                    mapOf(
                        "conversationId" to conversationId,
                        "coveredCount" to eligible.size,
                        "chunkCount" to outcome.chunkCount,
                        "durationMs" to (now - startedAt),
                    ),
                )
                val assembled = ContextPlanner.assembleRequest(
                    summaryContent = outcome.content,
                    retainedMessages = plan.retainedMessages,
                    policy = policy,
                    targetLimit = policy.trigger,
                    extraOverheadTokens = extraOverheadTokens,
                )
                if (assembled == null) {
                    logger.error(
                        "compaction_failed",
                        fields = mapOf(
                            "conversationId" to conversationId,
                            "errorType" to "ContextTooLong",
                            "phase" to "auto",
                            "durationMs" to (clock() - startedAt),
                        ),
                    )
                    PreparedContext.TooLong
                } else {
                    val usagePercent =
                        (assembled.estimatedTokens * 100 / policy.capacity).coerceIn(0, 100)
                    logger.event(
                        "compaction_completed",
                        mapOf(
                            "conversationId" to conversationId,
                            "coveredCount" to eligible.size,
                            "durationMs" to (clock() - startedAt),
                            "usagePercent" to usagePercent,
                        ),
                    )
                    if (assembled.trimsApplied > 0) {
                        logFallbackTrim(conversationId, assembled.trimsApplied)
                    }
                    PreparedContext.Ready(
                        messages = assembled.messages.toDtos(),
                        estimatedTokens = assembled.estimatedTokens,
                    )
                }
            }

            is SummaryGenerationResult.Failure -> {
                val duration = clock() - startedAt
                logger.error(
                    "compaction_failed",
                    fields = mapOf(
                        "conversationId" to conversationId,
                        "errorType" to outcome.failure.logName(),
                        "phase" to "auto",
                        "durationMs" to duration,
                    ),
                )
                val allAfterCoverage = (plan.eligibleMessages + plan.retainedMessages).sortedBy { it.id }
                val fallback = ContextPlanner.assembleRequest(
                    summaryContent = existingSummary?.content,
                    retainedMessages = allAfterCoverage,
                    policy = policy,
                    targetLimit = policy.hardLimit,
                    extraOverheadTokens = extraOverheadTokens,
                )
                if (fallback == null) {
                    PreparedContext.TooLong
                } else {
                    if (fallback.trimsApplied > 0) {
                        logFallbackTrim(conversationId, fallback.trimsApplied)
                    }
                    PreparedContext.Ready(
                        messages = fallback.messages.toDtos(),
                        estimatedTokens = fallback.estimatedTokens,
                    )
                }
            }
        }
    }

    override fun observeContextUsage(conversationId: Long): Flow<ContextUsage> =
        combine(
            messageDao.observeMessages(conversationId),
            summaryDao.observeSummary(conversationId),
            preferences.webSearchEnabled,
        ) { entities, summaryEntity, webSearchEnabled ->
            val policy = policy()
            val messages = entities.map { it.toDomain() }
            val effectiveSummary = summaryEntity
                ?.toDomain()
                ?.let { ContextPlanner.effectiveSummary(it) }
            val activeDefinitions = toolRegistry
                ?.definitionsFor(webSearchEnabled)
                .orEmpty()
            val toolTokens = estimateToolDefinitionsTokens(activeDefinitions) +
                if (activeDefinitions.isNotEmpty() && taskPlanner != null) {
                    estimatePlannerOverheadTokens(runtimeEnvironmentProvider())
                } else {
                    0
                }
            val estimate = ContextPlanner.estimateBaselineTokens(
                messages,
                effectiveSummary,
                policy,
                toolTokens,
            )
            val usagePercent = (estimate * 100 / policy.capacity).coerceIn(0, 100)
            ContextUsage(
                usagePercent = usagePercent,
                isCompacted = effectiveSummary != null,
                canCompact = ContextPlanner.canCompactManually(messages, effectiveSummary, policy),
            )
        }

    override suspend fun compactContext(conversationId: Long): ManualCompactionOutcome {
        val policy = policy()
        return compactionMutex.withLock {
            val messages = loadMessagesWithTools(conversationId)
                .filter {
                    it.content.isNotBlank() ||
                        it.toolInvocations.isNotEmpty() ||
                        it.taskPlan?.steps?.isNotEmpty() == true
                }
            val summary = summaryDao.getSummary(conversationId)
                ?.toDomain()
                ?.let { ContextPlanner.effectiveSummary(it) }
            val plan = ContextPlanner.planManual(messages, summary, policy)
            if (plan.eligibleMessages.isEmpty()) {
                return@withLock ManualCompactionOutcome.NothingToCompact
            }
            val startedAt = clock()
            logger.event(
                "compaction_started",
                mapOf(
                    "conversationId" to conversationId,
                    "phase" to "manual",
                    "messageCount" to plan.eligibleMessages.size,
                ),
            )
            try {
                val outcome = summaryGenerator.generate(
                    config = modelConfig,
                    existingSummary = plan.existingSummary?.content,
                    eligibleMessages = plan.eligibleMessages,
                    policy = policy,
                )
                when (outcome) {
                    is SummaryGenerationResult.Success -> {
                        currentCoroutineContext().ensureActive()
                        val now = clock()
                        summaryDao.upsert(
                            ContextSummaryEntity(
                                conversationId = conversationId,
                                content = outcome.content,
                                coveredThroughMessageId = plan.eligibleMessages.last().id,
                                updatedAt = now,
                            ),
                        )
                        logger.event(
                            "summary_generated",
                            mapOf(
                                "conversationId" to conversationId,
                                "coveredCount" to plan.eligibleMessages.size,
                                "chunkCount" to outcome.chunkCount,
                                "durationMs" to (now - startedAt),
                            ),
                        )
                        logger.event(
                            "compaction_completed",
                            mapOf(
                                "conversationId" to conversationId,
                                "coveredCount" to plan.eligibleMessages.size,
                                "durationMs" to (clock() - startedAt),
                            ),
                        )
                        ManualCompactionOutcome.Completed
                    }

                    is SummaryGenerationResult.Failure -> {
                        logger.error(
                            "compaction_failed",
                            fields = mapOf(
                                "conversationId" to conversationId,
                                "errorType" to outcome.failure.logName(),
                                "phase" to "manual",
                                "durationMs" to (clock() - startedAt),
                            ),
                        )
                        ManualCompactionOutcome.Failed
                    }
                }
            } catch (e: CancellationException) {
                logger.event(
                    "compaction_cancelled",
                    mapOf("conversationId" to conversationId, "phase" to "manual"),
                )
                throw e
            }
        }
    }

    private fun logFallbackTrim(conversationId: Long, trimsApplied: Int) {
        logger.event(
            "compaction_fallback_trimmed",
            mapOf(
                "conversationId" to conversationId,
                "messageCount" to trimsApplied,
                "fallback" to true,
            ),
        )
    }

    private suspend fun loadMessagesWithTools(conversationId: Long): List<Message> {
        val entities = messageDao.getMessages(conversationId)
        val dao = toolInvocationDao
        val planDao = taskPlanDao
        val stepDao = taskStepDao
        val groupedInvocations = dao?.getByConversation(conversationId)?.groupBy { it.messageId }.orEmpty()
        val plansByMessage = if (planDao != null && stepDao != null) {
            val stepsByPlan = stepDao.getByConversation(conversationId).groupBy { it.planId }
            planDao.getByConversation(conversationId)
                .sortedBy { it.id }
                .groupBy { it.messageId }
                .mapValues { (_, messagePlans) ->
                    val latest = messagePlans.last()
                    latest.toDomain(stepsByPlan[latest.id].orEmpty().map { it.toDomain() })
                }
        } else {
            emptyMap()
        }
        return entities.map { entity ->
            entity.toDomain(
                toolInvocations = groupedInvocations[entity.id].orEmpty().map { it.toDomain() },
                taskPlan = plansByMessage[entity.id],
            )
        }
    }

    private fun estimateToolDefinitionsTokens(definitions: List<ToolDefinition>): Int =
        definitions.sumOf { definition ->
            TokenEstimator.estimateText(definition.name) +
                TokenEstimator.estimateText(definition.description) +
                TokenEstimator.estimateText(definition.parameters.toString()) +
                4
        }

    private fun policy(): ContextWindowPolicy =
        ContextWindowPolicy.fromModelConfig(modelConfig)

    private suspend fun persistStopped(
        conversationId: Long,
        assistantMessageId: Long,
        partialContent: String,
    ) {
        val now = clock()
        val hasPlan = taskPlanDao?.getByMessage(assistantMessageId) != null
        if (partialContent.isEmpty() && !hasPlan) {
            taskStepDao?.deleteByMessageId(assistantMessageId)
            taskPlanDao?.deleteByMessageId(assistantMessageId)
            toolInvocationDao?.deleteByMessageId(assistantMessageId)
            messageDao.deleteById(assistantMessageId)
        } else {
            taskStepDao?.cancelRunningForMessage(assistantMessageId, now)
            taskStepDao?.skipPendingForMessage(assistantMessageId, now)
            val cancelledPlans = taskPlanDao?.cancelActiveForMessage(assistantMessageId, now) ?: 0
            if (cancelledPlans > 0) {
                taskPlanDao?.getByMessage(assistantMessageId)?.let { plan ->
                    logger.event(
                        "task_plan_cancelled",
                        mapOf(
                            "conversationId" to conversationId,
                            "messageId" to assistantMessageId,
                            "planId" to plan.id,
                            "status" to TaskPlanStatus.CANCELLED.name,
                        ),
                    )
                }
            }
            toolInvocationDao?.updateRunningStatusForMessage(
                assistantMessageId,
                ToolInvocationStatus.CANCELLED,
                now,
            )
            messageDao.updateContentAndStatus(
                id = assistantMessageId,
                content = partialContent,
                status = MessageStatus.STOPPED,
                updatedAt = now,
            )
        }
        conversationDao.updateUpdatedAt(conversationId, now)
    }

    override suspend fun stopGeneration(
        conversationId: Long,
        assistantMessageId: Long,
        partialContent: String,
    ) {
        val existing = messageDao.getById(assistantMessageId)
        if (existing == null) {
            conversationDao.updateUpdatedAt(conversationId, clock())
            return
        }
        if (existing.status != MessageStatus.STOPPED) {
            persistStopped(conversationId, assistantMessageId, partialContent)
        } else {
            conversationDao.updateUpdatedAt(conversationId, clock())
        }
    }

    override suspend fun retryMessage(conversationId: Long, assistantMessageId: Long): Boolean {
        val last = messageDao.getLastMessage(conversationId) ?: return false
        if (last.id != assistantMessageId) return false
        if (last.role != MessageRole.ASSISTANT) return false
        if (last.status?.isRetryable != true) return false

        val now = clock()
        transactionRunner.run {
            taskStepDao?.deleteByMessageId(assistantMessageId)
            taskPlanDao?.deleteByMessageId(assistantMessageId)
            toolInvocationDao?.deleteByMessageId(assistantMessageId)
            messageDao.updateContentAndStatus(
                id = assistantMessageId,
                content = "",
                status = MessageStatus.GENERATING,
                updatedAt = now,
            )
            conversationDao.updateUpdatedAt(conversationId, now)
        }
        return true
    }
}
