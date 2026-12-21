package com.specktest.chat.ui.chat.history

import com.specktest.chat.ui.chat.HistoryConversationUiModel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class HistoryFormatterTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val now: Long = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()

    private fun at(iso: String): Long = Instant.parse(iso).toEpochMilli()

    @Test
    fun `groups by local date`() {
        assertEquals(HistoryGroup.TODAY, HistoryFormatter.group(at("2026-12-20T00:00:00Z"), now, zone))
        assertEquals(HistoryGroup.TODAY, HistoryFormatter.group(at("2026-12-20T11:59:00Z"), now, zone))
        assertEquals(HistoryGroup.YESTERDAY, HistoryFormatter.group(at("2026-12-19T23:59:59Z"), now, zone))
        assertEquals(HistoryGroup.YESTERDAY, HistoryFormatter.group(at("2026-12-19T00:00:00Z"), now, zone))
        assertEquals(HistoryGroup.EARLIER, HistoryFormatter.group(at("2026-12-18T23:59:59Z"), now, zone))
        assertEquals(HistoryGroup.EARLIER, HistoryFormatter.group(at("2025-01-01T00:00:00Z"), now, zone))
    }

    @Test
    fun `near midnight boundary uses local calendar day`() {
        val justAfterMidnight = at("2026-12-20T00:01:00Z")
        assertEquals(
            HistoryGroup.YESTERDAY,
            HistoryFormatter.group(at("2026-12-19T23:59:30Z"), justAfterMidnight, zone),
        )
        assertEquals(
            "昨天",
            HistoryFormatter.timeLabel(at("2026-12-19T23:59:30Z"), justAfterMidnight, zone),
        )
        val shanghai = ZoneId.of("Asia/Shanghai")
        // 2026-12-20T16:30Z is 2026-12-21 00:30 in Shanghai, so it is still "today" for a viewer at 00:40 local.
        val localNow = at("2026-12-20T16:40:00Z")
        assertEquals(HistoryGroup.TODAY, HistoryFormatter.group(at("2026-12-20T16:30:00Z"), localNow, shanghai))
        assertEquals(HistoryGroup.YESTERDAY, HistoryFormatter.group(at("2026-12-20T15:30:00Z"), localNow, shanghai))
    }

    @Test
    fun `future timestamps are treated as today`() {
        val future = at("2026-12-20T13:00:00Z")
        assertEquals(HistoryGroup.TODAY, HistoryFormatter.group(future, now, zone))
        assertEquals("13:00", HistoryFormatter.timeLabel(future, now, zone))
    }

    @Test
    fun `time labels follow the day rules`() {
        assertEquals("刚刚", HistoryFormatter.timeLabel(at("2026-12-20T11:59:30Z"), now, zone))
        assertEquals("11:30", HistoryFormatter.timeLabel(at("2026-12-20T11:30:00Z"), now, zone))
        assertEquals("昨天", HistoryFormatter.timeLabel(at("2026-12-19T08:00:00Z"), now, zone))
        assertEquals("12月18日", HistoryFormatter.timeLabel(at("2026-12-18T08:00:00Z"), now, zone))
        assertEquals("2025年12月31日", HistoryFormatter.timeLabel(at("2025-12-31T08:00:00Z"), now, zone))
    }

    @Test
    fun `sections keep order skip empty groups and use titles`() {
        fun item(id: Long, iso: String) = HistoryConversationUiModel(id, "会话$id", at(iso))
        val items = listOf(
            item(1, "2026-12-20T11:00:00Z"),
            item(2, "2026-12-20T09:00:00Z"),
            item(3, "2026-12-18T09:00:00Z"),
        )
        val sections = HistoryFormatter.sections(items, now, zone)
        assertEquals(listOf(HistoryGroup.TODAY, HistoryGroup.EARLIER), sections.map { it.group })
        assertEquals(listOf(1L, 2L), sections[0].items.map { it.id })
        assertEquals(listOf(3L), sections[1].items.map { it.id })
        assertEquals(listOf("今天", "更早"), sections.map { it.group.title })
        assertEquals("昨天", HistoryGroup.YESTERDAY.title)
        assertEquals(emptyList<HistorySection>(), HistoryFormatter.sections(emptyList(), now, zone))
    }

    @Test
    fun `preview text strips markdown markers and keeps visible text`() {
        assertEquals("标题 加粗 与 code", HistoryFormatter.previewText("## 标题\n**加粗** 与 `code`"))
        assertEquals("项一 项二", HistoryFormatter.previewText("- 项一\n- 项二"))
        assertEquals("甲 乙", HistoryFormatter.previewText("1. 甲\n2) 乙"))
        assertEquals("引用", HistoryFormatter.previewText("> 引用"))
        assertEquals("文字 和 图", HistoryFormatter.previewText("[文字](https://x.com) 和 ![图](a.png)"))
        assertEquals("val a = 1", HistoryFormatter.previewText("```kotlin\nval a = 1\n```"))
        assertEquals("删除 斜体 snake_case", HistoryFormatter.previewText("~~删除~~ *斜体* snake_case"))
    }

    @Test
    fun `preview text collapses whitespace truncates and uses placeholder`() {
        assertEquals("一 二 三", HistoryFormatter.previewText("一\n\n  二\t三  "))
        val long = "字".repeat(50)
        assertEquals("字".repeat(40) + "…", HistoryFormatter.previewText(long))
        assertEquals("字".repeat(40), HistoryFormatter.previewText("字".repeat(40)))
        assertEquals("暂无消息", HistoryFormatter.previewText(null))
        assertEquals("暂无消息", HistoryFormatter.previewText("   \n "))
        assertEquals("暂无消息", HistoryFormatter.previewText("## "))
    }
}
