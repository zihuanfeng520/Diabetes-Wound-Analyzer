package com.example.topics_diabetes

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(entities = [WoundGroupEntity::class, AnalysisRecordEntity::class], version = 1, exportSchema = false)
@TypeConverters(MapTypeConverter::class) // ★ 核心修改：掛上我們剛剛寫好的轉換器
abstract class WoundDatabase : RoomDatabase() {
    abstract fun woundDao(): WoundDao

    companion object {
        @Volatile
        private var INSTANCE: WoundDatabase? = null

        fun getDatabase(context: Context): WoundDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    WoundDatabase::class.java,
                    "wound_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}