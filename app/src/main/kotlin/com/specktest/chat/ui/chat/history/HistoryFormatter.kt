package com.specktest.chat.ui.chat.history

import com.specktest.chat.ui.chat.HistoryConversationUiModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class HistoryGroup(val title: String) {
    TODAY("今天"),
    YESTERDAY("昨天"),
    EARLIER("更早"),
}

data class HistorySection(
    val group: HistoryGroup,
    val items: List<HistoryConversationUiModel>,
)

object HistoryFormatter {
    const val EMPTY_PREVIEW = "暂无消息"
    private const val MAX_PREVIEW_LENGTH = 40
    private const val JUST_NOW_MILLIS = 60_000L
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val monthDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
    private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")

    private fun dateOf(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    fun group(updatedAt: Long, now: Long, zone: ZoneId): HistoryGroup {
        val today = dateOf(now, zone)
        val date = dateOf(updatedAt, zone)
        return when {
            !date.isBefore(today) -> HistoryGroup.TODAY
            date == today.minusDays(1) -> HistoryGroup.YESTERDAY
            else -> HistoryGroup.EARLIER
        }
    }

    fun sections(
        items: List<HistoryConversationUiModel>,
        now: Long,
        zone: ZoneId,
    ): List<HistorySection> {
        val grouped = items.groupBy { group(it.updatedAt, now, zone) }
        return HistoryGroup.entries.mapNotNull { group ->
            grouped[group]?.let { HistorySection(group, it) }
        }
    }

    fun timeLabel(updatedAt: Long, now: Long, zone: ZoneId): String {
        val today = dateOf(now, zone)
        val date = dateOf(updatedAt, zone)
        return when {
            !date.isBefore(today) -> {
                if (updatedAt <= now && now - updatedAt < JUST_NOW_MILLIS) {
                    "刚刚"
                } else {
                    Instant.ofEpochMilli(updatedAt).atZone(zone).format(timeFormatter)
                }
            }

            date == today.minusDays(1) -> "昨天"
            date.year == today.year -> date.format(monthDayFormatter)
            else -> date.format(fullDateFormatter)
        }
    }

    fun previewText(raw: String?): String {
        if (raw.isNullOrBlank()) return EMPTY_PREVIEW
        var text = raw
            .replace(IMAGE_REGEX, "$1")
            .replace(LINK_REGEX, "$1")
            .lines()
            .joinToString("\n") { line ->
                var current = line.trim()
                if (current.startsWith("```") || current.startsWith("~~~")) return@joinToString ""
                current = current.replace(LINE_PREFIX_REGEX, "")
                current
            }
        text = text
            .replace("**", "")
            .replace("__", "")
            .replace("~~", "")
            .replace("`", "")
            .replace("*", "")
            .replace(UNDERSCORE_EMPHASIS_REGEX, "$1")
        text = text.replace(WHITESPACE_REGEX, " ").trim()
        if (text.isEmpty()) return EMPTY_PREVIEW
        return if (text.length > MAX_PREVIEW_LENGTH) text.take(MAX_PREVIEW_LENGTH) + "…" else text
    }

    private val IMAGE_REGEX = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val LINK_REGEX = Regex("\\[([^\\]]*)]\\([^)]*\\)")
    private val LINE_PREFIX_REGEX = Regex("^(?:#{1,6}\\s*|>+\\s?|[-*+]\\s+|\\d{1,9}[.)]\\s+)+")
    private val UNDERSCORE_EMPHASIS_REGEX = Regex("(?<![A-Za-z0-9])_([^_\\n]+)_(?![A-Za-z0-9])")
    private val WHITESPACE_REGEX = Regex("\\s+")
}
