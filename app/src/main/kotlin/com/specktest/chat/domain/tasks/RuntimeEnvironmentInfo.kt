package com.specktest.chat.domain.tasks

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Neutral runtime metadata shared with planner/synthesizer. It never contains
 * question-type or business-scenario rules.
 */
data class RuntimeEnvironmentInfo(
    val nowMillis: Long,
    val zoneId: String,
    val localeTag: String,
) {
    fun render(): String {
        val zone = runCatching { ZoneId.of(zoneId) }.getOrDefault(ZoneId.systemDefault())
        val zoned = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val date = zoned.format(DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT))
        val time = zoned.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))
        return "runtime_context: date=$date, time=$time, zone=$zoneId, locale=$localeTag"
    }

    companion object {
        fun default(
            clock: () -> Long = { System.currentTimeMillis() },
            zoneId: String = ZoneId.systemDefault().id,
            localeTag: String = Locale.getDefault().toLanguageTag(),
        ): RuntimeEnvironmentInfo = RuntimeEnvironmentInfo(
            nowMillis = clock(),
            zoneId = zoneId,
            localeTag = localeTag,
        )
    }
}
