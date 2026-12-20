package com.xenith.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AppUsageSessionEntity::class,
        DailyAggregateEntity::class,
        SleepWindowEntity::class,
        SleepRecordEntity::class,
        AccountabilityEventEntity::class,
        SelectedAppEntity::class,
        PendingSyncEventEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class XenithDatabase : RoomDatabase() {
    abstract fun appUsageSessionDao(): AppUsageSessionDao
    abstract fun dailyAggregateDao(): DailyAggregateDao
    abstract fun sleepWindowDao(): SleepWindowDao
    abstract fun sleepRecordDao(): SleepRecordDao
    abstract fun accountabilityEventDao(): AccountabilityEventDao
    abstract fun selectedAppDao(): SelectedAppDao
    abstract fun pendingSyncEventDao(): PendingSyncEventDao

    companion object {
        private const val DATABASE_NAME = "xenith.db"

        @Volatile
        private var instance: XenithDatabase? = null

        fun getInstance(context: Context): XenithDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    XenithDatabase::class.java,
                    DATABASE_NAME,
                ).build().also { db ->
                    instance = db
                }
            }
        }
    }
}
