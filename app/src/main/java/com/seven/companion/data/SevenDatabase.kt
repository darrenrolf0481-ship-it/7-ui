package com.seven.companion.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ChatMessageEntity::class, MemoryEntity::class, JournalEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SevenDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun memoryDao(): MemoryDao
    abstract fun journalDao(): JournalDao

    companion object {
        private const val DB_NAME = "seven_local_companion.db"

        fun create(context: Context): SevenDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                SevenDatabase::class.java,
                DB_NAME
            ).build()
    }
}
