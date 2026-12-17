package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.text.format.DateUtils
import com.example.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AndroidTelecomRepository {

  suspend fun loadRealContacts(context: Context): List<ContactItem> = withContext(Dispatchers.IO) {
    if (!LocalDeviceInspector.hasPermission(context, Manifest.permission.READ_CONTACTS)) {
      return@withContext emptyList()
    }
    val contacts = mutableListOf<ContactItem>()
    val seenNumbers = mutableSetOf<String>()
    val projection = arrayOf(
      ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
      ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
      ContactsContract.CommonDataKinds.Phone.NUMBER,
      ContactsContract.CommonDataKinds.Phone.TYPE
    )
    try {
      context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        projection,
        null,
        null,
        "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
      )?.use { cursor ->
        val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
        val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
        val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
        val typeIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)

        while (cursor.moveToNext() && contacts.size < 300) {
          val rawNum = cursor.getString(numIdx)?.trim().orEmpty()
          if (rawNum.isBlank()) continue
          val normalized = normalizePhone(rawNum)
          if (!seenNumbers.add(normalized)) continue

          val name = cursor.getString(nameIdx)?.trim().takeUnless { it.isNullOrBlank() } ?: rawNum
          val phoneType = cursor.getInt(typeIdx)
          val groupLabel = when (phoneType) {
            ContactsContract.CommonDataKinds.Phone.TYPE_WORK,
            ContactsContract.CommonDataKinds.Phone.TYPE_COMPANY_MAIN -> "Work"
            ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
            else -> "Personal"
          }
          contacts.add(
            ContactItem(
              id = "con_${cursor.getString(idIdx)}_${contacts.size}",
              name = name,
              phoneNumber = rawNum,
              email = "",
              group = groupLabel,
              callingDeviceId = LocalDeviceInspector.getLocalDeviceId(context)
            )
          )
        }
      }
    } catch (_: Throwable) {
    }
    contacts
  }

  @SuppressLint("MissingPermission")
  suspend fun loadRealCallLogs(
    context: Context,
    localDeviceId: String,
    localDeviceName: String,
    sims: List<SimCard>
  ): List<CallRecord> = withContext(Dispatchers.IO) {
    if (!LocalDeviceInspector.hasPermission(context, Manifest.permission.READ_CALL_LOG)) {
      return@withContext emptyList()
    }
    val records = mutableListOf<CallRecord>()
    val projection = arrayOf(
      CallLog.Calls._ID,
      CallLog.Calls.NUMBER,
      CallLog.Calls.CACHED_NAME,
      CallLog.Calls.TYPE,
      CallLog.Calls.DATE,
      CallLog.Calls.DURATION,
      CallLog.Calls.PHONE_ACCOUNT_ID
    )
    try {
      context.contentResolver.query(
        CallLog.Calls.CONTENT_URI,
        projection,
        null,
        null,
        "${CallLog.Calls.DATE} DESC"
      )?.use { cursor ->
        val idIdx = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
        val numIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
        val nameIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
        val typeIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
        val dateIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
        val durIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)
        val accIdx = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)

        val defaultSimName = sims.firstOrNull()?.carrierName ?: "SIM 1"

        while (cursor.moveToNext() && records.size < 150) {
          val number = cursor.getString(numIdx)?.trim().orEmpty().ifBlank { "Private Number" }
          val cachedName = cursor.getString(nameIdx)?.trim().takeUnless { it.isNullOrBlank() } ?: number
          val typeInt = cursor.getInt(typeIdx)
          val dateMs = cursor.getLong(dateIdx)
          val durationSec = cursor.getInt(durIdx).coerceAtLeast(0)
          val accountId = if (accIdx >= 0) cursor.getString(accIdx).orEmpty() else ""

          val callType = when (typeInt) {
            CallLog.Calls.INCOMING_TYPE,
            CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> CallType.INCOMING
            CallLog.Calls.OUTGOING_TYPE -> CallType.OUTGOING
            else -> CallType.MISSED
          }

          val matchedSim = sims.firstOrNull {
            accountId.contains(it.subscriptionId.toString()) || accountId.contains(it.slotIndex.toString())
          }?.carrierName ?: defaultSimName

          val timeLabel = DateUtils.getRelativeTimeSpanString(
            dateMs,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
          ).toString()

          records.add(
            CallRecord(
              id = "call_${cursor.getString(idIdx)}",
              phoneNumber = number,
              contactName = cachedName,
              type = callType,
              durationSeconds = durationSec,
              timestamp = timeLabel,
              timestampMillis = dateMs,
              callingDeviceId = localDeviceId,
              callingDeviceName = localDeviceName,
              simCardName = matchedSim,
              audioQuality = if (durationSec > 0) "HD Voice" else "—"
            )
          )
        }
      }
    } catch (_: Throwable) {
    }
    records
  }

  suspend fun loadRealSms(
    context: Context,
    localDeviceName: String,
    sims: List<SimCard>,
    knownContacts: List<ContactItem>
  ): List<SmsMessage> = withContext(Dispatchers.IO) {
    if (!LocalDeviceInspector.hasPermission(context, Manifest.permission.READ_SMS)) {
      return@withContext emptyList()
    }
    val contactByNorm = knownContacts.associateBy { normalizePhone(it.phoneNumber) }
    val lookupCache = mutableMapOf<String, String>()
    val canLookupContacts = LocalDeviceInspector.hasPermission(context, Manifest.permission.READ_CONTACTS)

    val list = mutableListOf<SmsMessage>()
    val projection = mutableListOf(
      Telephony.Sms._ID,
      Telephony.Sms.ADDRESS,
      Telephony.Sms.BODY,
      Telephony.Sms.DATE,
      Telephony.Sms.TYPE,
      Telephony.Sms.STATUS,
      Telephony.Sms.SUBSCRIPTION_ID
    )

    try {
      context.contentResolver.query(
        Telephony.Sms.CONTENT_URI,
        projection.toTypedArray(),
        null,
        null,
        "${Telephony.Sms.DATE} DESC"
      )?.use { cursor ->
        val idIdx = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
        val addrIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
        val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
        val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
        val typeIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.TYPE)
        val statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS)
        val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

        while (cursor.moveToNext() && list.size < 200) {
          val address = cursor.getString(addrIdx)?.trim().orEmpty()
          if (address.isBlank()) continue
          val body = cursor.getString(bodyIdx).orEmpty()
          val dateMs = cursor.getLong(dateIdx)
          val msgType = cursor.getInt(typeIdx)
          val subId = if (subIdx >= 0) cursor.getInt(subIdx) else -1
          val statusInt = if (statusIdx >= 0) cursor.getInt(statusIdx) else Telephony.Sms.STATUS_NONE

          val isOutgoing = msgType == Telephony.Sms.MESSAGE_TYPE_SENT ||
            msgType == Telephony.Sms.MESSAGE_TYPE_OUTBOX ||
            msgType == Telephony.Sms.MESSAGE_TYPE_QUEUED

          val norm = normalizePhone(address)
          val resolvedName = contactByNorm[norm]?.name
            ?: lookupCache.getOrPut(norm) {
              if (canLookupContacts) lookupContactName(context, address) ?: address else address
            }

          val simName = sims.firstOrNull { it.subscriptionId == subId }?.carrierName
            ?: sims.firstOrNull()?.carrierName
            ?: "SIM"

          val deliveryLabel = when {
            !isOutgoing -> "Received"
            statusInt == Telephony.Sms.STATUS_COMPLETE -> "Delivered"
            statusInt == Telephony.Sms.STATUS_FAILED -> "Failed"
            msgType == Telephony.Sms.MESSAGE_TYPE_OUTBOX -> "Sending"
            else -> "Sent"
          }

          val timeLabel = DateUtils.getRelativeTimeSpanString(
            dateMs,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
          ).toString()

          list.add(
            SmsMessage(
              id = "sms_${cursor.getString(idIdx)}",
              phoneNumber = address,
              contactName = resolvedName,
              body = body,
              timestamp = timeLabel,
              timestampMillis = dateMs,
              isOutgoing = isOutgoing,
              simCardName = simName,
              deviceName = localDeviceName,
              deliveryStatus = deliveryLabel,
              subscriptionId = subId
            )
          )
        }
      }
    } catch (_: Throwable) {
    }
    list
  }

  private fun lookupContactName(context: Context, phoneNumber: String): String? {
    return try {
      val uri = Uri.withAppendedPath(
        ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
        Uri.encode(phoneNumber)
      )
      context.contentResolver.query(
        uri,
        arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
        null,
        null,
        null
      )?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
      }
    } catch (_: Throwable) {
      null
    }
  }

  @SuppressLint("MissingPermission")
  fun placeRealCall(
    context: Context,
    phoneNumber: String,
    subscriptionId: Int = -1
  ): Result<String> {
    val cleaned = phoneNumber.trim()
    if (cleaned.isBlank()) return Result.failure(IllegalArgumentException("Empty phone number"))
    val uri = Uri.fromParts("tel", cleaned, null)

    if (LocalDeviceInspector.hasPermission(context, Manifest.permission.CALL_PHONE)) {
      // Try TelecomManager with SIM PhoneAccountHandle if subscriptionId provided
      try {
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        if (tm != null && subscriptionId > 0) {
          val handles = tm.callCapablePhoneAccounts
          val matching = handles.firstOrNull { it.id.contains(subscriptionId.toString()) }
          if (matching != null) {
            val extras = Bundle().apply {
              putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, matching)
            }
            tm.placeCall(uri, extras)
            return Result.success("telecom_placed")
          }
        }
      } catch (_: Throwable) {
      }

      // Direct ACTION_CALL fallback
      return try {
        val intent = Intent(Intent.ACTION_CALL, uri).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        Result.success("action_call_started")
      } catch (e: Throwable) {
        Result.failure(e)
      }
    } else {
      // Open system Dialer safely if CALL_PHONE permission not granted yet
      return try {
        val intent = Intent(Intent.ACTION_DIAL, uri).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        Result.success("dialer_opened")
      } catch (e: Throwable) {
        Result.failure(e)
      }
    }
  }

  fun sendRealSms(
    context: Context,
    phoneNumber: String,
    message: String,
    subscriptionId: Int = -1
  ): Result<Unit> {
    if (!LocalDeviceInspector.hasPermission(context, Manifest.permission.SEND_SMS)) {
      return Result.failure(SecurityException("SEND_SMS permission is required"))
    }
    val cleaned = phoneNumber.trim()
    if (cleaned.isBlank() || message.isBlank()) {
      return Result.failure(IllegalArgumentException("Invalid SMS input"))
    }
    return try {
      val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val base = context.getSystemService(SmsManager::class.java)
        if (subscriptionId > 0) base.createForSubscriptionId(subscriptionId) else base
      } else {
        @Suppress("DEPRECATION")
        if (subscriptionId > 0) SmsManager.getSmsManagerForSubscriptionId(subscriptionId) else SmsManager.getDefault()
      }

      if (message.length > 155) {
        val parts = smsManager.divideMessage(message)
        smsManager.sendMultipartTextMessage(cleaned, null, parts, null, null)
      } else {
        smsManager.sendTextMessage(cleaned, null, message, null, null)
      }
      Result.success(Unit)
    } catch (e: Throwable) {
      Result.failure(e)
    }
  }

  fun setAudioMute(context: Context, muted: Boolean) {
    try {
      val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      am.isMicrophoneMute = muted
    } catch (_: Throwable) {
    }
  }

  fun setAudioSpeaker(context: Context, speakerOn: Boolean) {
    try {
      val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (speakerOn) {
          val speaker = am.availableCommunicationDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
          }
          if (speaker != null) am.setCommunicationDevice(speaker)
        } else {
          am.clearCommunicationDevice()
        }
      } else {
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = speakerOn
      }
    } catch (_: Throwable) {
    }
  }

  fun cycleAudioRoute(context: Context, currentRoute: String): String {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val hasBt = outputs.any {
      it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
    }
    val next = when {
      currentRoute == "Earpiece" -> "Speaker"
      currentRoute == "Speaker" && hasBt -> "Bluetooth"
      else -> "Earpiece"
    }
    setAudioSpeaker(context, next == "Speaker")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && next == "Bluetooth") {
      try {
        val bt = am.availableCommunicationDevices.firstOrNull {
          it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
        if (bt != null) am.setCommunicationDevice(bt)
      } catch (_: Throwable) {
      }
    }
    return next
  }

  fun playDtmfTone(digit: String) {
    val toneType = when (digit) {
      "0" -> ToneGenerator.TONE_DTMF_0
      "1" -> ToneGenerator.TONE_DTMF_1
      "2" -> ToneGenerator.TONE_DTMF_2
      "3" -> ToneGenerator.TONE_DTMF_3
      "4" -> ToneGenerator.TONE_DTMF_4
      "5" -> ToneGenerator.TONE_DTMF_5
      "6" -> ToneGenerator.TONE_DTMF_6
      "7" -> ToneGenerator.TONE_DTMF_7
      "8" -> ToneGenerator.TONE_DTMF_8
      "9" -> ToneGenerator.TONE_DTMF_9
      "*" -> ToneGenerator.TONE_DTMF_S
      "#" -> ToneGenerator.TONE_DTMF_P
      else -> return
    }
    try {
      val tg = ToneGenerator(AudioManager.STREAM_DTMF, 65)
      tg.startTone(toneType, 110)
    } catch (_: Throwable) {
    }
  }

  fun normalizePhone(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    return if (digits.length >= 10) digits.takeLast(10) else digits
  }
}
