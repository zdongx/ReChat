package com.specktest.chat.data.local

import androidx.room.TypeConverter
import com.specktest.chat.domain.models.MessageRole
import com.specktest.chat.domain.models.MessageStatus
import com.specktest.chat.domain.models.ToolInvocationStatus
import com.specktest.chat.domain.tasks.TaskPlanStatus
import com.specktest.chat.domain.tasks.TaskStatus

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

    @TypeConverter
    fun toolStatusToString(status: ToolInvocationStatus): String = status.name

    @TypeConverter
    fun stringToToolStatus(value: String): ToolInvocationStatus =
        runCatching { ToolInvocationStatus.valueOf(value) }.getOrDefault(ToolInvocationStatus.CANCELLED)

    @TypeConverter
    fun taskPlanStatusToString(status: TaskPlanStatus): String = status.name

    @TypeConverter
    fun stringToTaskPlanStatus(value: String): TaskPlanStatus =
        runCatching { TaskPlanStatus.valueOf(value) }.getOrDefault(TaskPlanStatus.FAILED)

    @TypeConverter
    fun taskStatusToString(status: TaskStatus): String = status.name

    @TypeConverter
    fun stringToTaskStatus(value: String): TaskStatus =
        runCatching { TaskStatus.valueOf(value) }.getOrDefault(TaskStatus.FAILED)
}
