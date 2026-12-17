package com.example.data

data class SimCard(
  val id: String,
  val carrierName: String,
  val phoneNumber: String,
  val signalStrength: Int, // 1 to 5
  val slotIndex: Int,
  val subscriptionId: Int = -1
)

enum class ConnectionTransport {
  WIFI_MESH, BLUETOOTH, HYBRID
}

data class BluetoothPeerCandidate(
  val name: String,
  val address: String,
  val isBonded: Boolean,
  val isConnected: Boolean = false
)

data class Device(
  val id: String,
  val name: String,
  val model: String,
  val role: DeviceRole, // PRIMARY, COMPANION
  val status: DeviceStatus, // CONNECTED, DISCONNECTED, PAIRING
  val batteryLevel: Int, // 0 to 100
  val isCharging: Boolean = false,
  val simCards: List<SimCard>,
  val networkType: String, // 5G, 4G LTE, Wi-Fi, Bluetooth, Offline
  val audioRxCompatible: Boolean,
  val audioTxCompatible: Boolean,
  val lastSyncTime: String,
  val groupName: String, // Home, Work, Personal
  val androidVersion: String,
  val manufacturer: String,
  val ipAddress: String,
  val port: Int = 0,
  val bluetoothAddress: String = "",
  val transport: ConnectionTransport = ConnectionTransport.WIFI_MESH,
  val isPreferredCalling: Boolean = false,
  val permissionsGranted: Boolean = true,
  val isLocalDevice: Boolean = false,
  val simForwardingMode: SimForwardingMode = SimForwardingMode.BOTH_SIMS
)

enum class SimForwardingMode {
  BOTH_SIMS, SIM_1_ONLY, SIM_2_ONLY
}

data class ForwardedCallAlert(
  val phoneNumber: String,
  val contactName: String,
  val simSlot: Int,
  val simCarrier: String,
  val sourceDeviceName: String,
  val sourceIp: String = "",
  val sourcePort: Int = 0,
  val sourceBluetoothAddress: String = "",
  val timestampMillis: Long = System.currentTimeMillis()
)

enum class WebRtcStreamState {
  IDLE, SIGNALING, CONNECTING, STREAMING, ERROR
}

data class WebRtcStreamInfo(
  val state: WebRtcStreamState = WebRtcStreamState.IDLE,
  val peerDeviceId: String = "",
  val peerName: String = "",
  val peerIp: String = "",
  val simSlot: Int = 1,
  val simCarrier: String = "",
  val contactName: String = "",
  val phoneNumber: String = "",
  val isMuted: Boolean = false,
  val isSpeakerOn: Boolean = false,
  val iceStatus: String = "",
  val transportLabel: String = "WebRTC"
)

enum class SimPromptActionType {
  INITIATE_CALL,
  FORWARD_CALL,
  SWITCH_SIM
}

data class PendingSimPrompt(
  val actionType: SimPromptActionType,
  val phoneNumber: String = "",
  val contactName: String = "",
  val targetDevice: Device? = null
)

enum class DeviceRole {
  PRIMARY, COMPANION
}

enum class DeviceStatus {
  CONNECTED, DISCONNECTED, PAIRING
}

data class CallRecord(
  val id: String,
  val phoneNumber: String,
  val contactName: String,
  val type: CallType, // INCOMING, OUTGOING, MISSED
  val durationSeconds: Int,
  val timestamp: String,
  val timestampMillis: Long = System.currentTimeMillis(),
  val callingDeviceId: String,
  val callingDeviceName: String,
  val simCardName: String,
  val audioQuality: String
)

enum class CallType {
  INCOMING, OUTGOING, MISSED
}

data class SmsMessage(
  val id: String,
  val phoneNumber: String,
  val contactName: String,
  val body: String,
  val timestamp: String,
  val timestampMillis: Long = System.currentTimeMillis(),
  val isOutgoing: Boolean,
  val simCardName: String,
  val deviceName: String,
  val deliveryStatus: String,
  val subscriptionId: Int = -1
)

data class ContactItem(
  val id: String,
  val name: String,
  val phoneNumber: String,
  val email: String,
  val group: String,
  val callingDeviceId: String
)

data class ActiveCallState(
  val phoneNumber: String,
  val contactName: String,
  val durationSeconds: Int,
  val isMuted: Boolean = false,
  val isSpeakerOn: Boolean = false,
  val isOnHold: Boolean = false,
  val isCallWaiting: Boolean = false,
  val audioQuality: String = "HD Voice",
  val audioRoute: String = "Earpiece",
  val selectedDeviceName: String = "",
  val selectedSimName: String = "",
  val isRemoteCall: Boolean = false
)

data class PermissionStatusItem(
  val key: String,
  val permission: String,
  val titleEn: String,
  val titleFa: String,
  val isGranted: Boolean
)

data class DiagnosticReport(
  val timestamp: String,
  val audioRxReady: Boolean,
  val audioTxReady: Boolean,
  val activeAudioRoute: String,
  val networkStatus: String,
  val batteryHealth: String,
  val simCount: Int,
  val meshPort: Int
)

data class CallAnalyticsSummary(
  val totalCalls: Int,
  val avgDurationSeconds: Int,
  val incomingCount: Int,
  val outgoingCount: Int,
  val missedCount: Int,
  val dailyVolumes: List<Pair<String, Int>>, // 7 days
  val peakHours: List<Pair<String, Float>> // 5 time buckets
)
