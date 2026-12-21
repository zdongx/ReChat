package com.specktest.chat.ui.chat.history

import com.specktest.chat.ui.chat.HistoryConversationUiModel
import java.time.ZoneId

object HistorySearch {
    fun normalizeQuery(raw: String): String = raw.trim()

    fun matches(conversation: HistoryConversationUiModel, rawQuery: String): Boolean {
        val query = normalizeQuery(rawQuery)
        if (query.isEmpty()) return true
        return matchesNormalized(conversation, query)
    }

    fun filter(
        items: List<HistoryConversationUiModel>,
        rawQuery: String,
    ): List<HistoryConversationUiModel> {
        val query = normalizeQuery(rawQuery)
        if (query.isEmpty()) return items
        return items.filter { matchesNormalized(it, query) }
    }

    fun sections(
        items: List<HistoryConversationUiModel>,
        rawQuery: String,
        now: Long,
        zone: ZoneId,
    ): List<HistorySection> =
        HistoryFormatter.sections(filter(items, rawQuery), now, zone)

    private fun matchesNormalized(
        conversation: HistoryConversationUiModel,
        query: String,
    ): Boolean =
        conversation.title.contains(query, ignoreCase = true) ||
            conversation.preview.contains(query, ignoreCase = true)
}
