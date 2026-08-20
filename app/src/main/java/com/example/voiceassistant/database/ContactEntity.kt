package com.example.voiceassistant.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contacts_cache")
data class ContactEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phoneNumber: String,
    val normalizedName: String,
    val nickname: String? = null
)
