package com.specktest.chat.domain.tasks

import com.specktest.chat.domain.tools.ToolDefinition
import com.specktest.chat.domain.tools.ToolRiskLevel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPlanValidatorTest {
    private val definitions = listOf(
        ToolDefinition("calculator", "calc", buildJsonObject { put("type", "object") }, ToolRiskLevel.LOCAL_COMPUTE),
        ToolDefinition("search_mock", "search", buildJsonObject { put("type", "object") }, ToolRiskLevel.NETWORK),
    )

    private fun task(
        id: String,
        tool: String = "calculator",
        dependsOn: List<String> = emptyList(),
        arguments: JsonObject = JsonObject(emptyMap()),
        parallelizable: Boolean = false,
        title: String = "任务 $id",
    ) = TaskDraft(id, title, tool, arguments, dependsOn, parallelizable)

    private fun invalid(draft: TaskPlanDraft): List<TaskPlanValidationError> =
        (TaskPlanValidator.validate(draft, definitions) as TaskPlanValidationResult.Invalid).errors

    @Test
    fun `valid empty and dag plans pass`() {
        assertTrue(TaskPlanValidator.validate(TaskPlanDraft(tasks = emptyList()), definitions) is TaskPlanValidationResult.Valid)
        val valid = TaskPlanDraft(
            goal = "g",
            tasks = listOf(
                task("t1", parallelizable = true),
                task("t2", dependsOn = listOf("t1"), arguments = buildJsonObject { put("expression", "{{t1.output}}") }),
            ),
        )
        assertTrue(TaskPlanValidator.validate(valid, definitions) is TaskPlanValidationResult.Valid)
    }

    @Test
    fun `replan draft can depend on already completed task ids`() {
        val draft = TaskPlanDraft(
            tasks = listOf(
                task("t2", dependsOn = listOf("t0"), arguments = buildJsonObject { put("expression", "{{t0.output}}") }),
            ),
        )
        assertTrue(TaskPlanValidator.validate(draft, definitions, existingTaskIds = setOf("t0")) is TaskPlanValidationResult.Valid)
        assertTrue(TaskPlanValidator.validate(draft, definitions) is TaskPlanValidationResult.Invalid)
    }

    @Test
    fun `rejects id title tool and duplicate violations`() {
        val errors = invalid(
            TaskPlanDraft(
                tasks = listOf(
                    task("bad id", title = " "),
                    task("t2", tool = "missing"),
                    task("t2"),
                ),
            ),
        )
        assertTrue(errors.any { it.field == "id" })
        assertTrue(errors.any { it.field == "title" })
        assertTrue(errors.any { it.field == "tool" })
        assertTrue(errors.any { it.message.contains("重复") })
    }

    @Test
    fun `rejects missing self and cyclic dependencies`() {
        val errors = invalid(
            TaskPlanDraft(
                tasks = listOf(
                    task("t1", dependsOn = listOf("t1", "ghost")),
                    task("t2", dependsOn = listOf("t3")),
                    task("t3", dependsOn = listOf("t2")),
                ),
            ),
        )
        assertTrue(errors.any { it.message.contains("自身") })
        assertTrue(errors.any { it.message.contains("不存在") })
        assertTrue(errors.any { it.message.contains("循环") })
    }

    @Test
    fun `rejects output references outside direct dependencies and malformed placeholders`() {
        val errors = invalid(
            TaskPlanDraft(
                tasks = listOf(
                    task("t0"),
                    task("t1", arguments = buildJsonObject { put("expression", "{{t0.output}}") }),
                    task("t2", dependsOn = listOf("t0"), arguments = buildJsonObject { put("expression", "{{t1.output}}") }),
                    task("t3", arguments = buildJsonObject { put("expression", "{{bad}}") }),
                ),
            ),
        )
        assertTrue(errors.any { it.message.contains("直接依赖") })
        assertTrue(errors.any { it.message.contains("格式不合法") })
    }

    @Test
    fun `rejects more than max tasks and oversized arguments`() {
        val many = (1..11).map { task("t$it") }
        assertTrue(invalid(TaskPlanDraft(tasks = many)).any { it.message.contains("数量") })
        val huge = TaskPlanDraft(
            tasks = listOf(task("t1", arguments = buildJsonObject { put("expression", "x".repeat(4100)) })),
        )
        assertTrue(invalid(huge).any { it.field == "arguments" })
    }
}
