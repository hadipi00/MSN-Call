package com.example.data.room

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "call_history")
data class CallEntity(
  @PrimaryKey val id: String,
  val phoneNumber: String,
  val contactName: String,
  val type: String, // INCOMING, OUTGOING, MISSED
  val durationSeconds: Int,
  val timestamp: String,
  val timestampMillis: Long,
  val callingDeviceId: String,
  val callingDeviceName: String,
  val simCardName: String,
  val audioQuality: String
)

@Entity(tableName = "sms_messages")
data class SmsEntity(
  @PrimaryKey val id: String,
  val phoneNumber: String,
  val contactName: String,
  val body: String,
  val timestamp: String,
  val timestampMillis: Long,
  val isOutgoing: Boolean,
  val simCardName: String,
  val deviceName: String,
  val deliveryStatus: String,
  val subscriptionId: Int
)

@Entity(tableName = "paired_devices")
data class DeviceEntity(
  @PrimaryKey val id: String,
  val name: String,
  val model: String,
  val role: String,
  val status: String,
  val batteryLevel: Int,
  val networkType: String,
  val audioRxCompatible: Boolean,
  val audioTxCompatible: Boolean,
  val lastSyncTime: String,
  val groupName: String,
  val androidVersion: String,
  val manufacturer: String,
  val ipAddress: String,
  val port: Int,
  val bluetoothAddress: String = "",
  val transport: String = "WIFI_MESH",
  val isPreferredCalling: Boolean
)
