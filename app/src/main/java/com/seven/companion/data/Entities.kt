package com.seven.companion.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val role: String, // "user" | "assistant" | "system"
    val content: String,
    val timestamp: Long,
    val hasSnapshotAttachment: Boolean = false
)

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val tags: String, // comma-separated normalized tags
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "journals")
data class JournalEntity(
    @PrimaryKey val date: String, // YYYY-MM-DD
    val title: String,
    val body: String,
    val updatedAt: Long
)

@Entity(tableName = "dream_logs")
data class DreamLogEntity(
    @PrimaryKey val id: String,
    val date: String, // YYYY-MM-DD
    val title: String,
    val summary: String,
    val themes: String, // comma-separated normalized themes
    val phiPeak: Float, // 0f..1f resonance level during synthesis
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val mimeType: String,
    val category: String, // TEXT | PDF | IMAGE | AUDIO | VIDEO | FILE
    val byteSize: Long,
    val notes: String = "",
    val tags: String = "",
    val extractedText: String = "",
    val storageFileName: String,
    val createdAt: Long,
    val updatedAt: Long
)
