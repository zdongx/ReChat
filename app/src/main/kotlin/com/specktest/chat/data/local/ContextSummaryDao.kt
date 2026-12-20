package com.specktest.chat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.specktest.chat.data.local.entities.ContextSummaryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ContextSummaryDao {
    @Query("SELECT * FROM context_summaries WHERE conversation_id = :conversationId LIMIT 1")
    fun observeSummary(conversationId: Long): Flow<ContextSummaryEntity?>

    @Query("SELECT * FROM context_summaries WHERE conversation_id = :conversationId LIMIT 1")
    suspend fun getSummary(conversationId: Long): ContextSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ContextSummaryEntity)
}
