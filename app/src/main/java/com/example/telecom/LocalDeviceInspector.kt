package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.data.*
import java.net.Inet4Address
import java.text.SimpleDateFormat
import java.util.*

object LocalDeviceInspector {

  fun getLocalDeviceId(context: Context): String {
    val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
    return if (!androidId.isNullOrBlank()) "local_${androidId.take(10)}" else "local_device"
  }

  fun hasPermission(context: Context, permission: String): Boolean {
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
  }

  fun getPermissionStatuses(context: Context): List<PermissionStatusItem> {
    val list = mutableListOf(
      PermissionStatusItem(
        key = "phone_state",
        permission = Manifest.permission.READ_PHONE_STATE,
        titleEn = "SIM & Cellular Status",
        titleFa = "وضعیت سیم‌کارت و شبکه",
        isGranted = hasPermission(context, Manifest.permission.READ_PHONE_STATE)
      ),
      PermissionStatusItem(
        key = "call_phone",
        permission = Manifest.permission.CALL_PHONE,
        titleEn = "Direct Telecom Calling",
        titleFa = "برقراری مستقیم تماس",
        isGranted = hasPermission(context, Manifest.permission.CALL_PHONE)
      ),
      PermissionStatusItem(
        key = "call_log",
        permission = Manifest.permission.READ_CALL_LOG,
        titleEn = "Device Call History",
        titleFa = "خواندن تاریخچه تماس",
        isGranted = hasPermission(context, Manifest.permission.READ_CALL_LOG)
      ),
      PermissionStatusItem(
        key = "contacts",
        permission = Manifest.permission.READ_CONTACTS,
        titleEn = "Phonebook Contacts",
        titleFa = "دسترسی به مخاطبین",
        isGranted = hasPermission(context, Manifest.permission.READ_CONTACTS)
      ),
      PermissionStatusItem(
        key = "read_sms",
        permission = Manifest.permission.READ_SMS,
        titleEn = "SMS Inbox Sync",
        titleFa = "همگام‌سازی پیامک‌ها",
        isGranted = hasPermission(context, Manifest.permission.READ_SMS)
      ),
      PermissionStatusItem(
        key = "send_sms",
        permission = Manifest.permission.SEND_SMS,
        titleEn = "Send SMS Messages",
        titleFa = "ارسال پیامک",
        isGranted = hasPermission(context, Manifest.permission.SEND_SMS)
      ),
      PermissionStatusItem(
        key = "record_audio",
        permission = Manifest.permission.RECORD_AUDIO,
        titleEn = "Audio TX / Microphone",
        titleFa = "میکروفون و انتقال صدا",
        isGranted = hasPermission(context, Manifest.permission.RECORD_AUDIO)
      )
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      list.add(
        PermissionStatusItem(
          key = "phone_numbers",
          permission = Manifest.permission.READ_PHONE_NUMBERS,
          titleEn = "SIM Phone Numbers",
          titleFa = "خواندن شماره سیم‌کارت",
          isGranted = hasPermission(context, Manifest.permission.READ_PHONE_NUMBERS)
        )
      )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      list.add(
        PermissionStatusItem(
          key = "bt_connect",
          permission = Manifest.permission.BLUETOOTH_CONNECT,
          titleEn = "Bluetooth Device Link",
          titleFa = "اتصال بلوتوث به دستگاه",
          isGranted = hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        )
      )
      list.add(
        PermissionStatusItem(
          key = "bt_scan",
          permission = Manifest.permission.BLUETOOTH_SCAN,
          titleEn = "Bluetooth Device Scan",
          titleFa = "جستجوی دستگاه بلوتوث",
          isGranted = hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        )
      )
    } else {
      list.add(
        PermissionStatusItem(
          key = "bt_location",
          permission = Manifest.permission.ACCESS_FINE_LOCATION,
          titleEn = "Bluetooth Discovery (Location)",
          titleFa = "اسکن بلوتوث (موقعیت)",
          isGranted = hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        )
      )
    }
    return list
  }

  fun hasBluetoothConnectPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
      true
    }
  }

  fun hasBluetoothScanPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)
    } else {
      hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
    }
  }

  fun requiredBluetoothPermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      arrayOf(
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_ADVERTISE
      )
    } else {
      arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
  }

  @SuppressLint("MissingPermission")
  fun inspectLocalDevice(
    context: Context,
    customName: String?,
    groupName: String,
    roleOverride: DeviceRole?,
    isPreferred: Boolean,
    meshPort: Int
  ): Device {
    val manufacturer = Build.MANUFACTURER.replaceFirstChar {
      if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
    }
    val model = Build.MODEL
    val displayName = customName?.takeIf { it.isNotBlank() } ?: "$manufacturer $model"
    val battery = readBatteryState(context)
    val sims = readSimCards(context)
    val (networkLabel, ipAddress) = readNetworkAndIp(context)

    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val hasMic = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
    val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val audioRx = outputs.isNotEmpty()
    val audioTx = hasMic && audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).isNotEmpty()

    val phonePerm = hasPermission(context, Manifest.permission.READ_PHONE_STATE)
    val callPerm = hasPermission(context, Manifest.permission.CALL_PHONE)
    val role = roleOverride ?: if (sims.isNotEmpty()) DeviceRole.PRIMARY else DeviceRole.COMPANION

    val nowLabel = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    return Device(
      id = getLocalDeviceId(context),
      name = displayName,
      model = model,
      role = role,
      status = DeviceStatus.CONNECTED,
      batteryLevel = battery.first,
      isCharging = battery.second,
      simCards = sims,
      networkType = networkLabel,
      audioRxCompatible = audioRx,
      audioTxCompatible = audioTx,
      lastSyncTime = nowLabel,
      groupName = groupName,
      androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
      manufacturer = manufacturer,
      ipAddress = ipAddress,
      port = meshPort,
      isPreferredCalling = isPreferred,
      permissionsGranted = phonePerm && callPerm,
      isLocalDevice = true
    )
  }

  private fun readBatteryState(context: Context): Pair<Int, Boolean> {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
      status == BatteryManager.BATTERY_STATUS_FULL
    return pct.coerceIn(0, 100) to isCharging
  }

  @SuppressLint("MissingPermission")
  fun readSimCards(context: Context): List<SimCard> {
    if (!hasPermission(context, Manifest.permission.READ_PHONE_STATE)) {
      return emptyList()
    }
    return try {
      val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        ?: return emptyList()
      val activeList: List<SubscriptionInfo> = subManager.activeSubscriptionInfoList ?: emptyList()
      val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

      activeList.map { info ->
        val slot = info.simSlotIndex + 1
        val carrier = info.displayName?.toString()?.takeIf { it.isNotBlank() }
          ?: info.carrierName?.toString()?.takeIf { it.isNotBlank() }
          ?: "SIM $slot"

        val number = readPhoneNumberForSub(context, subManager, info)
        val signal = readSignalLevel(telephonyManager, info.subscriptionId)

        SimCard(
          id = "sim_${info.subscriptionId}",
          carrierName = carrier,
          phoneNumber = number,
          signalStrength = signal,
          slotIndex = slot,
          subscriptionId = info.subscriptionId
        )
      }
    } catch (_: Throwable) {
      emptyList()
    }
  }

  @SuppressLint("MissingPermission", "HardwareIds")
  private fun readPhoneNumberForSub(
    context: Context,
    subManager: SubscriptionManager,
    info: SubscriptionInfo
  ): String {
    val hasNumPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      hasPermission(context, Manifest.permission.READ_PHONE_NUMBERS)
    } else {
      true
    }
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hasNumPerm) {
        subManager.getPhoneNumber(info.subscriptionId).takeIf { it.isNotBlank() } ?: ""
      } else {
        @Suppress("DEPRECATION")
        info.number?.takeIf { it.isNotBlank() } ?: ""
      }
    } catch (_: Throwable) {
      ""
    }
  }

  @SuppressLint("MissingPermission")
  private fun readSignalLevel(telephonyManager: TelephonyManager?, subscriptionId: Int): Int {
    if (telephonyManager == null) return 3
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val subTm = telephonyManager.createForSubscriptionId(subscriptionId)
        val level = subTm.signalStrength?.level ?: 3 // 0..4
        (level + 1).coerceIn(1, 5)
      } else {
        4
      }
    } catch (_: Throwable) {
      3
    }
  }

  @SuppressLint("MissingPermission")
  fun readNetworkAndIp(context: Context): Pair<String, String> {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = cm.activeNetwork ?: return "Offline" to "0.0.0.0"
    val caps = cm.getNetworkCapabilities(network)
    val linkProps = cm.getLinkProperties(network)

    val ip = linkProps?.linkAddresses
      ?.mapNotNull { it.address }
      ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
      ?.hostAddress ?: "0.0.0.0"

    val label = when {
      caps == null -> "Offline"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
        if (caps.linkDownstreamBandwidthKbps > 100_000) "Wi-Fi High-Speed" else "Wi-Fi"
      }
      caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
        readCellularTypeLabel(context)
      }
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
      else -> "Connected"
    }
    return label to ip
  }

  @SuppressLint("MissingPermission")
  private fun readCellularTypeLabel(context: Context): String {
    if (!hasPermission(context, Manifest.permission.READ_PHONE_STATE)) return "Cellular"
    return try {
      val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
      when (tm.dataNetworkType) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_UMTS -> "3G HSPA"
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_GPRS -> "2G EDGE"
        else -> "Cellular"
      }
    } catch (_: Throwable) {
      "Cellular"
    }
  }

  fun runDiagnosticReport(context: Context, simCount: Int, meshPort: Int): DiagnosticReport {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)

    val hasBluetooth = outputs.any {
      it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
    }
    val hasWired = outputs.any {
      it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    val route = when {
      @Suppress("DEPRECATION")
      audioManager.isSpeakerphoneOn -> "Speakerphone"
      hasBluetooth -> "Bluetooth Audio"
      hasWired -> "Wired Headset"
      else -> "Earpiece"
    }

    val (networkLabel, ip) = readNetworkAndIp(context)
    val (batteryPct, charging) = readBatteryState(context)
    val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    return DiagnosticReport(
      timestamp = timeStr,
      audioRxReady = outputs.isNotEmpty(),
      audioTxReady = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) && inputs.isNotEmpty(),
      activeAudioRoute = route,
      networkStatus = "$networkLabel ($ip)",
      batteryHealth = "$batteryPct%${if (charging) " ⚡" else ""}",
      simCount = simCount,
      meshPort = meshPort
    )
  }
}
