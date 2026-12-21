package com.specktest.chat.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Embedded

data class ConversationWithPreview(
    @Embedded
    val conversation: ConversationEntity,
    @ColumnInfo(name = "last_preview")
    val lastPreview: String?,
)
