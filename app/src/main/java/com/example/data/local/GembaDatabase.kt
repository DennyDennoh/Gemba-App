package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        StaffProfileEntity::class,
        UserRoleEntity::class,
        AuthCredentialEntity::class,
        OneTimeCodeEntity::class,
        TaskEntity::class,
        TaskPersonEntity::class,
        TaskCommentEntity::class,
        TaskAttachmentEntity::class,
        TaskHistoryEntity::class,
        AlertEntity::class,
        OfflineActionEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class GembaDatabase : RoomDatabase() {
    abstract fun dao(): GembaDao

    companion object {
        @Volatile
        private var instance: GembaDatabase? = null

        fun getInstance(context: Context): GembaDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GembaDatabase::class.java,
                    "gemba_kengen.db",
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
