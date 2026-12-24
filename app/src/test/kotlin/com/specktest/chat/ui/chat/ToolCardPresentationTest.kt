package com.specktest.chat.ui.chat

import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus
import com.specktest.chat.domain.tools.SearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCardPresentationTest {

    @Test
    fun `tool argument summary renders human readable built-in arguments`() {
        assertEquals(
            "搜索：南京今天天气 实时天气",
            toolArgumentSummary("web_search", """{"query":"南京今天天气 实时天气"}"""),
        )
        assertEquals(
            "计算：(12+8)*3",
            toolArgumentSummary("calculator", """{"expression":"(12+8)*3"}"""),
        )
        assertEquals("", toolArgumentSummary("current_time", "{}"))
        assertEquals("", toolArgumentSummary("current_time", """{"zone":"UTC"}"""))
    }

    @Test
    fun `tool argument summary handles generic empty and invalid arguments safely`() {
        val generic = toolArgumentSummary("custom_tool", """{"city":"南京","days":3}""")
        assertTrue(generic.contains("city=南京"))
        assertTrue(generic.contains("days=3"))
        assertFalse(generic.contains("{"))
        assertEquals("", toolArgumentSummary("web_search", "{}"))
        assertEquals("", toolArgumentSummary("web_search", """{"query":"   "}"""))
        assertEquals("", toolArgumentSummary("calculator", "{broken"))
        assertEquals("", toolArgumentSummary("calculator", "\"not-an-object\""))
        assertEquals("", toolArgumentSummary("calculator", ""))
        assertFalse(toolArgumentSummary("web_search", """{"nested":{"a":1}}""").contains("{"))
    }

    @Test
    fun `source domain strips www and rejects missing or invalid urls`() {
        assertEquals("weather.com.cn", sourceDomain("https://www.weather.com.cn/news/123"))
        assertEquals("news.example.com", sourceDomain("http://news.example.com:8080/a"))
        assertEquals("sub.example.co.uk", sourceDomain("https://sub.example.co.uk/path"))
        assertEquals("", sourceDomain(""))
        assertEquals("", sourceDomain("not a url"))
    }

    @Test
    fun `source display title falls back from title to url to placeholder`() {
        assertEquals("南京天气", sourceDisplayTitle(" 南京天气 ", "https://example.com"))
        assertEquals("https://example.com/a", sourceDisplayTitle("   ", "https://example.com/a"))
        assertEquals("来源", sourceDisplayTitle("", ""))
    }

    @Test
    fun `visible sources defaults to three and expands with continuous numbering`() {
        val sources = (1..5).map { index ->
            SearchSource(
                title = "标题$index",
                url = "https://www.site$index.com/path",
                snippet = "摘要$index",
            )
        }
        val preview = visibleSources(sources, expanded = false)
        assertEquals(3, preview.size)
        assertEquals(listOf(1, 2, 3), preview.map { it.index })
        assertEquals(listOf("标题1", "标题2", "标题3"), preview.map { it.title })
        assertEquals(listOf("site1.com", "site2.com", "site3.com"), preview.map { it.domain })
        assertEquals("https://www.site1.com/path", preview.first().url)

        val all = visibleSources(sources, expanded = true)
        assertEquals(5, all.size)
        assertEquals(listOf(1, 2, 3, 4, 5), all.map { it.index })
        assertEquals("标题5", all.last().title)
        assertEquals("site5.com", all.last().domain)

        assertEquals(2, visibleSources(sources, expanded = false, previewCount = 2).size)
        assertTrue(visibleSources(emptyList(), expanded = true).isEmpty())
        val fallback = visibleSources(listOf(SearchSource("", "", "")), expanded = false).single()
        assertEquals(1, fallback.index)
        assertEquals("来源", fallback.title)
        assertEquals("", fallback.domain)
        assertEquals(3, DEFAULT_VISIBLE_SOURCE_COUNT)
    }

    @Test
    fun `plan summary counts successful steps and formats status and replan count`() {
        val active = plan(
            status = TaskPlanStatus.EXECUTING,
            steps = listOf(
                step("t1", TaskStatus.SUCCESS),
                step("t2", TaskStatus.RUNNING),
                step("t3", TaskStatus.PENDING),
            ),
        )
        val activeSummary = planSummary(active)
        assertEquals(1, activeSummary.successCount)
        assertEquals(3, activeSummary.totalCount)
        assertEquals("1/3 步骤成功 · 执行中", activeSummary.metaText)
        assertTrue(activeSummary.isActive)
        assertFalse(activeSummary.isFailure)

        val completed = plan(
            status = TaskPlanStatus.COMPLETED,
            replanCount = 1,
            steps = listOf(step("t1", TaskStatus.SUCCESS), step("t2", TaskStatus.SUCCESS)),
        )
        val completedSummary = planSummary(completed)
        assertEquals("2/2 步骤成功 · 已完成 · 重规划 1", completedSummary.metaText)
        assertFalse(completedSummary.isActive)
        assertFalse(completedSummary.isFailure)

        val failed = planSummary(plan(TaskPlanStatus.FAILED, listOf(step("t1", TaskStatus.FAILED))))
        assertEquals("0/1 步骤成功 · 失败", failed.metaText)
        assertTrue(failed.isFailure)
        assertFalse(failed.isActive)

        val planning = planSummary(plan(TaskPlanStatus.PLANNING, emptyList()))
        assertEquals("0/0 步骤成功 · 规划中", planning.metaText)
        assertTrue(planning.isActive)

        val cancelledSummary = planSummary(plan(TaskPlanStatus.CANCELLED, listOf(step("t1", TaskStatus.CANCELLED))))
        assertEquals("0/1 步骤成功 · 已取消", cancelledSummary.metaText)
        assertFalse(cancelledSummary.isActive)
        assertFalse(cancelledSummary.isFailure)
    }

    @Test
    fun `result presentation prefers failure and avoids repeating source titles`() {
        val failure = invocation(
            errorMessage = "除数不能为 0",
            resultSummary = "失败摘要",
            sources = listOf(SearchSource("标题", "https://e.com", "摘要")),
        )
        assertEquals(
            ToolResultPresentation.Failure("除数不能为 0"),
            resultPresentation(failure),
        )

        val withSources = invocation(
            resultSummary = "找到 5 条结果：标题1；标题2；标题3",
            sources = (1..5).map { SearchSource("标题$it", "https://e$it.com", "摘要") },
            truncated = true,
        )
        val success = resultPresentation(withSources) as ToolResultPresentation.SuccessSummary
        assertEquals("找到 5 条结果", success.text)
        assertEquals(5, success.sourceCount)
        assertTrue(success.showSourceCount)

        val noSources = invocation(resultSummary = "2+3 = 5")
        val noSourcesResult = resultPresentation(noSources) as ToolResultPresentation.SuccessSummary
        assertEquals("2+3 = 5", noSourcesResult.text)
        assertEquals(null, noSourcesResult.sourceCount)
        assertFalse(noSourcesResult.showSourceCount)

        val blank = invocation(resultSummary = null)
        val blankResult = resultPresentation(blank) as ToolResultPresentation.SuccessSummary
        assertEquals("已完成", blankResult.text)
    }

    private fun invocation(
        status: ToolInvocationStatus = ToolInvocationStatus.SUCCESS,
        errorMessage: String? = null,
        resultSummary: String? = null,
        sources: List<SearchSource> = emptyList(),
        truncated: Boolean = false,
    ) = ToolInvocationUiModel(
        id = 1L,
        callId = "call_1",
        toolName = "web_search",
        displayName = "网页搜索",
        status = status,
        argumentsSummary = "",
        resultSummary = resultSummary,
        sources = sources,
        errorMessage = errorMessage,
        truncated = truncated,
    )

    private fun plan(
        status: TaskPlanStatus,
        steps: List<TaskStepUiModel>,
        replanCount: Int = 0,
    ) = TaskPlanUiModel(
        planId = 1L,
        goal = "目标",
        status = status,
        replanCount = replanCount,
        steps = steps,
    )

    private fun step(key: String, status: TaskStatus) = TaskStepUiModel(
        taskKey = key,
        title = "步骤$key",
        toolName = "calculator",
        displayToolName = "计算器",
        status = status,
    )
}
