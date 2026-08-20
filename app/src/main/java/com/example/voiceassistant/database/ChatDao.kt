package com.example.voiceassistant.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_history ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentChatsFlow(limit: Int): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chat_history ORDER BY timestamp ASC")
    suspend fun getAllChats(): List<ChatEntity>

    @Insert
    suspend fun insertChat(chat: ChatEntity)

    @Query("DELETE FROM chat_history")
    suspend fun clearHistory()
}
