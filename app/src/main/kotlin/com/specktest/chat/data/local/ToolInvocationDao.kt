package com.specktest.chat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.specktest.chat.data.local.entities.ToolInvocationEntity
import com.specktest.chat.domain.models.ToolInvocationStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface ToolInvocationDao {
    @Query(
        "SELECT * FROM tool_invocations WHERE conversation_id = :conversationId " +
            "ORDER BY message_id ASC, step_index ASC, call_order ASC, id ASC",
    )
    fun observeByConversation(conversationId: Long): Flow<List<ToolInvocationEntity>>

    @Query(
        "SELECT * FROM tool_invocations WHERE conversation_id = :conversationId " +
            "ORDER BY message_id ASC, step_index ASC, call_order ASC, id ASC",
    )
    suspend fun getByConversation(conversationId: Long): List<ToolInvocationEntity>

    @Query(
        "SELECT * FROM tool_invocations WHERE message_id = :messageId " +
            "ORDER BY step_index ASC, call_order ASC, id ASC",
    )
    suspend fun getByMessage(messageId: Long): List<ToolInvocationEntity>

    @Insert
    suspend fun insert(entity: ToolInvocationEntity): Long

    @Query(
        "UPDATE tool_invocations SET status = :status, result_content = :resultContent, " +
            "result_summary = :resultSummary, sources_json = :sourcesJson, " +
            "error_message = :errorMessage, updated_at = :updatedAt WHERE id = :id",
    )
    suspend fun updateResult(
        id: Long,
        status: ToolInvocationStatus,
        resultContent: String?,
        resultSummary: String?,
        sourcesJson: String?,
        errorMessage: String?,
        updatedAt: Long,
    )

    @Query("UPDATE tool_invocations SET status = :status, updated_at = :updatedAt WHERE message_id = :messageId AND status = 'RUNNING'")
    suspend fun updateRunningStatusForMessage(
        messageId: Long,
        status: ToolInvocationStatus,
        updatedAt: Long,
    ): Int

    @Query("UPDATE tool_invocations SET status = 'CANCELLED', updated_at = :now WHERE status = 'RUNNING'")
    suspend fun markRunningAsCancelled(now: Long): Int

    @Query("DELETE FROM tool_invocations WHERE message_id = :messageId")
    suspend fun deleteByMessageId(messageId: Long)

    @Query("DELETE FROM tool_invocations WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int
}
