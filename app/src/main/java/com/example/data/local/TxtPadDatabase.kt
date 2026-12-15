package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DocumentEntity::class,
        FolderEntity::class,
        TagEntity::class,
        DocumentTagCrossRef::class
    ],
    version = 1,
    exportSchema = false
)
abstract class TxtPadDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun folderDao(): FolderDao
    abstract fun tagDao(): TagDao

    companion object {
        fun create(context: Context): TxtPadDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TxtPadDatabase::class.java,
                "txtpad_database.db"
            ).build()
        }
    }
}
