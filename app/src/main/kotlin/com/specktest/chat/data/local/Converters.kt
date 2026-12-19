package com.specktest.chat.data.local

import androidx.room.TypeConverter
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus

class Converters {
    @TypeConverter
    fun messageRoleToString(role: MessageRole): String = role.name

    @TypeConverter
    fun stringToMessageRole(value: String): MessageRole =
        runCatching { MessageRole.valueOf(value) }.getOrDefault(MessageRole.USER)

    @TypeConverter
    fun messageStatusToString(status: MessageStatus?): String? = status?.name

    @TypeConverter
    fun stringToMessageStatus(value: String?): MessageStatus? =
        value?.let {
            runCatching { MessageStatus.valueOf(it) }.getOrElse { MessageStatus.FAILED }
        }
}
