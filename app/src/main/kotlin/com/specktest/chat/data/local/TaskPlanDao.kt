package com.specktest.chat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.specktest.chat.data.local.entities.TaskPlanEntity
import com.specktest.chat.domain.tasks.TaskPlanStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskPlanDao {
    @Query("SELECT * FROM task_plans WHERE conversation_id = :conversationId ORDER BY message_id ASC, id ASC")
    fun observeByConversation(conversationId: Long): Flow<List<TaskPlanEntity>>

    @Query("SELECT * FROM task_plans WHERE conversation_id = :conversationId ORDER BY message_id ASC, id ASC")
    suspend fun getByConversation(conversationId: Long): List<TaskPlanEntity>

    @Query("SELECT * FROM task_plans WHERE message_id = :messageId ORDER BY id DESC LIMIT 1")
    suspend fun getByMessage(messageId: Long): TaskPlanEntity?

    @Insert
    suspend fun insert(entity: TaskPlanEntity): Long

    @Query(
        "UPDATE task_plans SET status = :status, replan_count = :replanCount, " +
            "updated_at = :updatedAt WHERE id = :id",
    )
    suspend fun updateStatus(
        id: Long,
        status: TaskPlanStatus,
        replanCount: Int,
        updatedAt: Long,
    )

    @Query(
        "UPDATE task_plans SET status = 'CANCELLED', updated_at = :now " +
            "WHERE message_id = :messageId AND status IN ('PLANNING', 'EXECUTING')",
    )
    suspend fun cancelActiveForMessage(messageId: Long, now: Long): Int

    @Query(
        "UPDATE task_plans SET status = 'CANCELLED', updated_at = :now " +
            "WHERE status IN ('PLANNING', 'EXECUTING')",
    )
    suspend fun markActiveAsCancelled(now: Long): Int

    @Query("DELETE FROM task_plans WHERE message_id = :messageId")
    suspend fun deleteByMessageId(messageId: Long)
}
