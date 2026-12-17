package com.example.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CallDao {
  @Query("SELECT * FROM call_history ORDER BY timestampMillis DESC")
  fun getAllCalls(): Flow<List<CallEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertCall(call: CallEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertCalls(calls: List<CallEntity>)
}

@Dao
interface SmsDao {
  @Query("SELECT * FROM sms_messages ORDER BY timestampMillis DESC")
  fun getAllSms(): Flow<List<SmsEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSms(sms: SmsEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSmsList(messages: List<SmsEntity>)
}

@Dao
interface DeviceDao {
  @Query("SELECT * FROM paired_devices")
  fun getAllDevices(): Flow<List<DeviceEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertDevice(device: DeviceEntity)

  @Query("DELETE FROM paired_devices WHERE id = :deviceId")
  suspend fun deleteDevice(deviceId: String)
}
