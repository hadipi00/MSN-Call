package com.example.data.room

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
  entities = [CallEntity::class, SmsEntity::class, DeviceEntity::class],
  version = 3,
  exportSchema = false
)
abstract class MsnDatabase : RoomDatabase() {
  abstract fun callDao(): CallDao
  abstract fun smsDao(): SmsDao
  abstract fun deviceDao(): DeviceDao

  companion object {
    @Volatile
    private var INSTANCE: MsnDatabase? = null

    fun getDatabase(context: Context): MsnDatabase {
      return INSTANCE ?: synchronized(this) {
        val instance = Room.databaseBuilder(
          context.applicationContext,
          MsnDatabase::class.java,
          "msn_call_database"
        )
          .fallbackToDestructiveMigration(true)
          .build()
        INSTANCE = instance
        instance
      }
    }
  }
}
