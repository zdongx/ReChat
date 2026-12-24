package com.specktest.chat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.specktest.chat.data.local.entities.TaskStepEntity
import com.specktest.chat.domain.tasks.TaskStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskStepDao {
    @Query("SELECT * FROM task_steps WHERE conversation_id = :conversationId ORDER BY plan_id ASC, step_order ASC, id ASC")
    fun observeByConversation(conversationId: Long): Flow<List<TaskStepEntity>>

    @Query("SELECT * FROM task_steps WHERE conversation_id = :conversationId ORDER BY plan_id ASC, step_order ASC, id ASC")
    suspend fun getByConversation(conversationId: Long): List<TaskStepEntity>

    @Query("SELECT * FROM task_steps WHERE plan_id = :planId ORDER BY step_order ASC, id ASC")
    suspend fun getByPlan(planId: Long): List<TaskStepEntity>

    @Insert
    suspend fun insert(entity: TaskStepEntity): Long

    @Query(
        "UPDATE task_steps SET status = :status, resolved_arguments_json = :resolvedArgumentsJson, " +
            "result_content = :resultContent, result_summary = :resultSummary, " +
            "error_message = :errorMessage, tool_invocation_id = :toolInvocationId, " +
            "updated_at = :updatedAt WHERE id = :id",
    )
    suspend fun updateExecution(
        id: Long,
        status: TaskStatus,
        resolvedArgumentsJson: String?,
        resultContent: String?,
        resultSummary: String?,
        errorMessage: String?,
        toolInvocationId: Long?,
        updatedAt: Long,
    )

    @Query(
        "UPDATE task_steps SET status = 'CANCELLED', updated_at = :now " +
            "WHERE message_id = :messageId AND status = 'RUNNING'",
    )
    suspend fun cancelRunningForMessage(messageId: Long, now: Long): Int

    @Query(
        "UPDATE task_steps SET status = 'SKIPPED', updated_at = :now " +
            "WHERE message_id = :messageId AND status = 'PENDING'",
    )
    suspend fun skipPendingForMessage(messageId: Long, now: Long): Int

    @Query("UPDATE task_steps SET status = 'CANCELLED', updated_at = :now WHERE status = 'RUNNING'")
    suspend fun markRunningAsCancelled(now: Long): Int

    @Query("UPDATE task_steps SET status = 'SKIPPED', updated_at = :now WHERE status = 'PENDING'")
    suspend fun markPendingAsSkipped(now: Long): Int

    @Query("DELETE FROM task_steps WHERE message_id = :messageId")
    suspend fun deleteByMessageId(messageId: Long)

    @Query("DELETE FROM task_steps WHERE plan_id = :planId AND status != 'SUCCESS'")
    suspend fun deleteNonSuccessByPlan(planId: Long)
}
