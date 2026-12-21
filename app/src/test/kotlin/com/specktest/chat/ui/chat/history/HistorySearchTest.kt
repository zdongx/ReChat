package com.specktest.chat.ui.chat.history

import com.specktest.chat.ui.chat.HistoryConversationUiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class HistorySearchTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val now: Long = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()

    private fun at(iso: String): Long = Instant.parse(iso).toEpochMilli()

    private fun conversation(
        id: Long,
        title: String,
        preview: String = "暂无消息",
        iso: String = "2026-12-20T11:00:00Z",
    ) = HistoryConversationUiModel(
        id = id,
        title = title,
        updatedAt = at(iso),
        preview = preview,
    )

    @Test
    fun `normalize query trims only surrounding whitespace`() {
        assertEquals("南京两日游", HistorySearch.normalizeQuery("  南京两日游  "))
        assertEquals("南京 两日游", HistorySearch.normalizeQuery("\t南京 两日游\n"))
        assertEquals("", HistorySearch.normalizeQuery("   "))
        assertEquals("", HistorySearch.normalizeQuery(""))
    }

    @Test
    fun `empty or blank query matches everything`() {
        val item = conversation(1, "南京两日游", "第一天：中山陵")
        assertTrue(HistorySearch.matches(item, ""))
        assertTrue(HistorySearch.matches(item, "   "))
    }

    @Test
    fun `title and preview both participate in matching`() {
        val item = conversation(1, "南京两日游", "第一天：中山陵、美龄宫")
        assertTrue(HistorySearch.matches(item, "两日游"))
        assertTrue(HistorySearch.matches(item, "中山陵"))
        assertFalse(HistorySearch.matches(item, "夫子庙"))
    }

    @Test
    fun `matching ignores case for latin characters and surrounding whitespace`() {
        val item = conversation(1, "Parse Markdown Notes", "Summary about Kotlin")
        assertTrue(HistorySearch.matches(item, "markdown"))
        assertTrue(HistorySearch.matches(item, "  KOTLIN  "))
        assertTrue(HistorySearch.matches(item, "parse"))
        assertFalse(HistorySearch.matches(item, "swift"))
    }

    @Test
    fun `query containing inner spaces matches as a whole substring`() {
        val item = conversation(1, "南京 两日游 攻略", "第一天 中山陵")
        assertTrue(HistorySearch.matches(item, "南京 两日"))
        assertFalse(HistorySearch.matches(item, "两日 南京"))
    }

    @Test
    fun `filter keeps order and does not mutate input`() {
        val items = listOf(
            conversation(1, "南京两日游", "第一天：中山陵"),
            conversation(2, "Kotlin 示例", "写一段 Kotlin 代码"),
            conversation(3, "南京美食", "夫子庙小吃"),
        )
        val snapshot = items.toList()

        assertEquals(listOf(1L, 3L), HistorySearch.filter(items, "南京").map { it.id })
        assertEquals(listOf(2L), HistorySearch.filter(items, "示例").map { it.id })
        assertEquals(items, HistorySearch.filter(items, "   "))
        assertEquals(emptyList<HistoryConversationUiModel>(), HistorySearch.filter(items, "不存在"))
        assertEquals(snapshot, items)
    }

    @Test
    fun `filter returns all elements for empty query`() {
        val items = listOf(conversation(1, "标题一"), conversation(2, "标题二"))
        val result = HistorySearch.filter(items, "")
        assertEquals(items, result)
    }

    @Test
    fun `sections preserve grouping order and skip empty groups after filtering`() {
        val items = listOf(
            conversation(1, "今天南京", "今日内容", "2026-12-20T11:00:00Z"),
            conversation(2, "昨天南京", "昨日内容", "2026-12-19T10:00:00Z"),
            conversation(3, "更早南京", "更早内容", "2026-12-18T10:00:00Z"),
            conversation(4, "今天 Kotlin", "今日内容", "2026-12-20T09:00:00Z"),
        )

        val all = HistorySearch.sections(items, "", now, zone)
        assertEquals(listOf(HistoryGroup.TODAY, HistoryGroup.YESTERDAY, HistoryGroup.EARLIER), all.map { it.group })
        assertEquals(listOf(1L, 4L), all[0].items.map { it.id })

        val filtered = HistorySearch.sections(items, "南京", now, zone)
        assertEquals(listOf(HistoryGroup.TODAY, HistoryGroup.YESTERDAY, HistoryGroup.EARLIER), filtered.map { it.group })
        assertEquals(listOf(1L, 2L, 3L), filtered.flatMap { section -> section.items.map { it.id } })

        val todayOnly = HistorySearch.sections(items, "Kotlin", now, zone)
        assertEquals(listOf(HistoryGroup.TODAY), todayOnly.map { it.group })
        assertEquals(listOf(4L), todayOnly.single().items.map { it.id })
    }

    @Test
    fun `sections group ordering preserved for matches in multiple groups`() {
        val items = listOf(
            conversation(10, "旧会话 旅行", "旧", "2026-12-18T10:00:00Z"),
            conversation(11, "昨日 旅行", "昨", "2026-12-19T10:00:00Z"),
            conversation(12, "今日 旅行", "今", "2026-12-20T11:00:00Z"),
        )
        val sections = HistorySearch.sections(items, "旅行", now, zone)
        assertEquals(listOf(12L, 11L, 10L), sections.flatMap { section -> section.items.map { it.id } })
        assertEquals(listOf(HistoryGroup.TODAY, HistoryGroup.YESTERDAY, HistoryGroup.EARLIER), sections.map { it.group })
    }

    @Test
    fun `preview placeholder participates in matching as displayed text`() {
        val item = conversation(1, "新对话", HistoryFormatter.EMPTY_PREVIEW)
        assertTrue(HistorySearch.matches(item, "暂无消息"))
        assertFalse(HistorySearch.matches(item, "内容"))
    }

    @Test
    fun `hundred plus conversations filter correctly and deterministically`() {
        val items = (1L..150L).map { index ->
            conversation(
                id = index,
                title = "会话 $index",
                preview = if (index % 3 == 0L) "包含目标 关键词 $index" else "普通内容 $index",
                iso = if (index % 2 == 0L) "2026-12-20T11:00:00Z" else "2026-12-18T10:00:00Z",
            )
        }
        val first = HistorySearch.filter(items, "目标 关键词")
        val second = HistorySearch.filter(items, "目标 关键词")
        assertEquals(first, second)
        assertEquals((3L..150L step 3).toList(), first.map { it.id })

        val sections = HistorySearch.sections(items, "目标 关键词", now, zone)
        assertEquals(listOf(HistoryGroup.TODAY, HistoryGroup.EARLIER), sections.map { it.group })
        val matchedIds = (3L..150L step 3).toList()
        assertEquals(matchedIds.filter { it % 2 == 0L }, sections[0].items.map { it.id })
        assertEquals(matchedIds.filter { it % 2 != 0L }, sections[1].items.map { it.id })
    }

    @Test
    fun `matching is side effect free and returns equal data for repeated calls`() {
        val item = conversation(7, "南京两日游", "第一天：中山陵")
        val before = item.copy()
        repeat(5) { assertTrue(HistorySearch.matches(item, "南京")) }
        assertEquals(before, item)
        assertNotSame(item, before)
    }
}
