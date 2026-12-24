package com.specktest.chat.domain.tasks

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPlanParserTest {
    @Test
    fun `parses valid plan with arguments and dependencies`() {
        val raw = """
            {"goal":"通用目标","tasks":[
              {"id":"t1","title":"步骤一","tool":"calculator","arguments":{"expression":"1+2"},"dependsOn":[],"parallelizable":true},
              {"id":"t2","title":"步骤二","tool":"calculator","arguments":{"expression":"{{t1.output}}"},"dependsOn":["t1"]}
            ]}
        """.trimIndent()
        val result = TaskPlanParser.parse(raw) as TaskPlanParseResult.Success
        assertEquals("通用目标", result.draft.goal)
        assertEquals(2, result.draft.tasks.size)
        assertEquals(listOf("t1"), result.draft.tasks[1].dependsOn)
        assertTrue(result.draft.tasks[0].parallelizable)
    }

    @Test
    fun `parses empty tasks plan and fenced content`() {
        val result = TaskPlanParser.parse("```json\n{\"goal\":null,\"tasks\":[]}\n```") as TaskPlanParseResult.Success
        assertTrue(result.draft.tasks.isEmpty())
    }

    @Test
    fun `rejects non json and malformed schema`() {
        assertTrue(TaskPlanParser.parse("not json") is TaskPlanParseResult.Failure)
        assertTrue(TaskPlanParser.parse("{\"tasks\":[{\"id\":\"t1\"}]}") is TaskPlanParseResult.Failure)
    }
}
