package com.example.voiceassistant.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts_cache")
    suspend fun getAllContacts(): List<ContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContacts(contacts: List<ContactEntity>)

    @Query("DELETE FROM contacts_cache")
    suspend fun clearCache()

    @Query("SELECT * FROM contacts_cache WHERE normalizedName LIKE :query OR nickname LIKE :query")
    suspend fun searchContacts(query: String): List<ContactEntity>
}
