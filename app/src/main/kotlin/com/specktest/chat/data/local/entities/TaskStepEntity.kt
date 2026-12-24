package com.specktest.chat.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.specktest.chat.domain.tasks.TaskStatus

@Entity(
    tableName = "task_steps",
    foreignKeys = [
        ForeignKey(
            entity = TaskPlanEntity::class,
            parentColumns = ["id"],
            childColumns = ["plan_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("plan_id"),
        Index(value = ["plan_id", "task_key"], unique = true),
        Index("conversation_id"),
        Index("message_id"),
    ],
)
data class TaskStepEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "plan_id")
    val planId: Long,
    @ColumnInfo(name = "conversation_id")
    val conversationId: Long,
    @ColumnInfo(name = "message_id")
    val messageId: Long,
    @ColumnInfo(name = "task_key")
    val taskKey: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "tool_name")
    val toolName: String,
    @ColumnInfo(name = "arguments_template_json")
    val argumentsTemplateJson: String,
    @ColumnInfo(name = "resolved_arguments_json")
    val resolvedArgumentsJson: String? = null,
    @ColumnInfo(name = "depends_on_json")
    val dependsOnJson: String,
    @ColumnInfo(name = "status")
    val status: TaskStatus,
    @ColumnInfo(name = "result_content")
    val resultContent: String? = null,
    @ColumnInfo(name = "result_summary")
    val resultSummary: String? = null,
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,
    @ColumnInfo(name = "tool_invocation_id")
    val toolInvocationId: Long? = null,
    @ColumnInfo(name = "step_order")
    val stepOrder: Int,
    @ColumnInfo(name = "parallelizable")
    val parallelizable: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
