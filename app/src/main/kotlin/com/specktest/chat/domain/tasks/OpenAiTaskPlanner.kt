package com.specktest.chat.domain.tasks

import com.specktest.chat.config.ModelConfig
import com.specktest.chat.data.remote.ChatMessageDto
import com.specktest.chat.data.remote.CompletionResult
import com.specktest.chat.data.remote.FunctionCallDto
import com.specktest.chat.data.remote.FunctionDefinitionDto
import com.specktest.chat.data.remote.ModelCompletionClient
import com.specktest.chat.data.remote.ToolCallDto
import com.specktest.chat.data.remote.ToolDefinitionDto
import com.specktest.chat.domain.StreamFailure
import com.specktest.chat.domain.tools.ToolDefinition
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class OpenAiTaskPlanner(
    private val modelConfig: ModelConfig,
    private val completionClient: ModelCompletionClient,
    private val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
) : TaskPlanner {
    override suspend fun plan(request: TaskPlanningRequest): TaskPlanningResult {
        val userContent = buildString {
            appendLine(PLAN_INSTRUCTION)
            appendLine()
            appendLine("runtime_environment:")
            appendLine(request.environment.render())
            appendLine()
            appendLine("available_tools:")
            request.tools.forEach { tool ->
                appendLine(
                    "- ${tool.name}: ${tool.description} parameters=${tool.parameters}",
                )
            }
            appendLine()
            appendLine("user_request:")
            append(request.userRequest)
        }
        return invokePlanner(request.history, userContent)
    }

    override suspend fun replan(
        request: TaskPlanningRequest,
        context: TaskReplanContext,
    ): TaskPlanningResult {
        val completed = context.completedSteps.joinToString("\n") { step ->
            "- ${step.taskKey} | ${step.title} | ${step.toolName} | ${step.status} | " +
                "${step.resultSummary.orEmpty()}"
        }.ifBlank { "(none)" }
        val failed = context.failedSteps.joinToString("\n") { step ->
            "- ${step.taskKey} | ${step.title} | ${step.toolName} | ${step.status} | " +
                "${step.errorMessage.orEmpty()}"
        }.ifBlank { "(none)" }
        val pending = context.pendingSteps.joinToString("\n") { step ->
            "- ${step.taskKey} | ${step.title} | ${step.toolName} | ${step.dependsOnJson}"
        }.ifBlank { "(none)" }
        val userContent = buildString {
            appendLine(REPLAN_INSTRUCTION)
            appendLine("replan_attempt=${context.replanCount + 1}")
            appendLine()
            appendLine("runtime_environment:")
            appendLine(request.environment.render())
            appendLine()
            appendLine("available_tools:")
            request.tools.forEach { tool ->
                appendLine("- ${tool.name}: ${tool.description} parameters=${tool.parameters}")
            }
            appendLine()
            appendLine("original_request:")
            appendLine(request.userRequest)
            appendLine()
            appendLine("completed_steps:")
            appendLine(completed)
            appendLine()
            appendLine("failed_steps:")
            appendLine(failed)
            appendLine()
            appendLine("pending_steps:")
            append(pending)
        }
        return invokePlanner(request.history, userContent)
    }

    private suspend fun invokePlanner(
        history: List<ChatMessageDto>,
        userContent: String,
    ): TaskPlanningResult {
        val messages = buildList {
            add(ChatMessageDto(role = "system", content = systemPrompt))
            if (history.isEmpty()) {
                add(ChatMessageDto(role = "user", content = userContent))
            } else {
                addAll(history.dropLast(1))
                add(ChatMessageDto(role = "user", content = userContent))
            }
        }
        val plannerTool = ToolDefinitionDto(
            type = "function",
            function = FunctionDefinitionDto(
                name = TaskLimits.PLANNER_TOOL_NAME,
                description = "Submit the structured task plan for the current request.",
                parameters = planSchema(),
            ),
        )
        val toolChoice: JsonElement = buildJsonObject {
            put("type", "function")
            put(
                "function",
                buildJsonObject { put("name", TaskLimits.PLANNER_TOOL_NAME) },
            )
        }
        return when (
            val result = completionClient.completeWithTools(
                config = modelConfig,
                messages = messages,
                tools = listOf(plannerTool),
                toolChoice = toolChoice,
            )
        ) {
            is CompletionResult.Success -> parsePlannerOutput(result)
            is CompletionResult.Failed -> when (result.failure) {
                StreamFailure.ToolUnsupported -> TaskPlanningResult.Unsupported
                is StreamFailure.HttpError -> TaskPlanningResult.Failed("http_error")
                else -> TaskPlanningResult.Failed(result.failure::class.simpleName)
            }
        }
    }

    private fun parsePlannerOutput(result: CompletionResult.Success): TaskPlanningResult {
        val toolCall = result.toolCalls.firstOrNull {
            it.function.name == TaskLimits.PLANNER_TOOL_NAME
        }
        val candidates = buildList {
            if (toolCall != null) add(toolCall.function.arguments)
            if (result.content.isNotBlank()) add(result.content)
        }
        if (candidates.isEmpty()) {
            return TaskPlanningResult.Failed("empty_planner_response")
        }
        var lastFailure: TaskPlanParseResult.Failure? = null
        candidates.forEach { raw ->
            when (val parsed = TaskPlanParser.parse(raw)) {
                is TaskPlanParseResult.Success -> return TaskPlanningResult.Success(parsed.draft)
                is TaskPlanParseResult.Failure -> lastFailure = parsed
            }
        }
        return TaskPlanningResult.Failed(lastFailure?.message)
    }

    private fun planSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        put(
            "properties",
            buildJsonObject {
                put(
                    "goal",
                    buildJsonObject {
                        put("type", "string")
                        put("description", "Short summary of what the plan aims to accomplish.")
                    },
                )
                put(
                    "tasks",
                    buildJsonObject {
                        put("type", "array")
                        put("maxItems", TaskLimits.MAX_PLAN_TASKS)
                        put(
                            "items",
                            buildJsonObject {
                                put("type", "object")
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("id", buildJsonObject { put("type", "string") })
                                        put("title", buildJsonObject { put("type", "string") })
                                        put("tool", buildJsonObject { put("type", "string") })
                                        put("arguments", buildJsonObject { put("type", "object") })
                                        put(
                                            "dependsOn",
                                            buildJsonObject {
                                                put("type", "array")
                                                put(
                                                    "items",
                                                    buildJsonObject { put("type", "string") },
                                                )
                                            },
                                        )
                                        put("parallelizable", buildJsonObject { put("type", "boolean") })
                                    },
                                )
                                put(
                                    "required",
                                    buildJsonArray {
                                        add(kotlinx.serialization.json.JsonPrimitive("id"))
                                        add(kotlinx.serialization.json.JsonPrimitive("title"))
                                        add(kotlinx.serialization.json.JsonPrimitive("tool"))
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
        put(
            "required",
            buildJsonArray {
                add(kotlinx.serialization.json.JsonPrimitive("tasks"))
            },
        )
    }

    companion object {
        const val PLAN_INSTRUCTION =
            "Create a structured DAG task plan for the following request using only the available tools. " +
                "If no tool is needed, return an empty tasks array. " +
                "Each task has id, title, tool, arguments, dependsOn and parallelizable. " +
                "Reference an earlier task result in a string argument with {{taskId.output}} and list " +
                "that task in dependsOn. Use submit_task_plan to return the plan."

        const val REPLAN_INSTRUCTION =
            "Update the remaining plan after observing the execution result. " +
                "Keep useful completed steps in mind and return only unfinished or replacement tasks " +
                "through submit_task_plan. Use only the available tools and declare every dependency."

        const val DEFAULT_SYSTEM_PROMPT =
            "You are a general-purpose task planner. Decompose the request into atomic tasks with " +
                "explicit dependencies using the available tools and neutral runtime metadata. " +
                "Do not invent tools. Return the plan by calling submit_task_plan. " +
                "If the request can be answered without tools, submit an empty tasks array."
    }
}
