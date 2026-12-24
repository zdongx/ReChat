package com.specktest.chat.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.specktest.chat.data.local.entities.ContextSummaryEntity
import com.specktest.chat.data.local.entities.ConversationEntity
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.data.local.entities.TaskPlanEntity
import com.specktest.chat.data.local.entities.TaskStepEntity
import com.specktest.chat.data.local.entities.ToolInvocationEntity

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        ContextSummaryEntity::class,
        ToolInvocationEntity::class,
        TaskPlanEntity::class,
        TaskStepEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao

    abstract fun messageDao(): MessageDao

    abstract fun contextSummaryDao(): ContextSummaryDao

    abstract fun toolInvocationDao(): ToolInvocationDao

    abstract fun taskPlanDao(): TaskPlanDao

    abstract fun taskStepDao(): TaskStepDao
}
