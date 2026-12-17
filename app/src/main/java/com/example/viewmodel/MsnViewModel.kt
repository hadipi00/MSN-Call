package com.example.viewmodel

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import android.text.format.DateUtils
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.data.room.*
import com.example.network.BluetoothAudioEngine
import com.example.network.BluetoothMeshEngine
import com.example.network.MeshDiscoveryEngine
import com.example.telecom.AndroidTelecomRepository
import com.example.telecom.LocalDeviceInspector
import com.example.util.LanguageManager
import com.example.webrtc.WebRtcAudioEngine
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

class MsnViewModel(application: Application) : AndroidViewModel(application) {

  private val appContext: Context = application.applicationContext
  private val prefs = appContext.getSharedPreferences("msn_prefs", Context.MODE_PRIVATE)
  private val db = MsnDatabase.getDatabase(application)
  private val callDao = db.callDao()
  private val smsDao = db.smsDao()
  private val deviceDao = db.deviceDao()

  private val _dtmfEnabled = MutableStateFlow(prefs.getBoolean("dtmf_enabled", true))
  val dtmfEnabled: StateFlow<Boolean> = _dtmfEnabled.asStateFlow()

  private val _hapticsEnabled = MutableStateFlow(prefs.getBoolean("haptics_enabled", true))
  val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

  private val _simForwardingMode = MutableStateFlow(
    runCatching {
      SimForwardingMode.valueOf(prefs.getString("sim_forwarding_mode", SimForwardingMode.BOTH_SIMS.name) ?: SimForwardingMode.BOTH_SIMS.name)
    }.getOrDefault(SimForwardingMode.BOTH_SIMS)
  )
  val simForwardingMode: StateFlow<SimForwardingMode> = _simForwardingMode.asStateFlow()

  private val _localDevice = MutableStateFlow(buildLocalDevice(0))
  val localDevice: StateFlow<Device> = _localDevice.asStateFlow()

  private val _remoteDevices = MutableStateFlow<List<Device>>(emptyList())
  private val _localContacts = MutableStateFlow<List<ContactItem>>(emptyList())
  private val _syncedRemoteContacts = MutableStateFlow<List<ContactItem>>(emptyList())

  val contacts: StateFlow<List<ContactItem>> = combine(
    _localContacts,
    _syncedRemoteContacts
  ) { local, remote ->
    val seen = mutableSetOf<String>()
    (local + remote).filter { seen.add(AndroidTelecomRepository.normalizePhone(it.phoneNumber).ifBlank { it.id }) }
  }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  private val _forwardedCallAlert = MutableStateFlow<ForwardedCallAlert?>(null)
  val forwardedCallAlert: StateFlow<ForwardedCallAlert?> = _forwardedCallAlert.asStateFlow()

  private val _pendingSimPrompt = MutableStateFlow<PendingSimPrompt?>(null)
  val pendingSimPrompt: StateFlow<PendingSimPrompt?> = _pendingSimPrompt.asStateFlow()

  val webRtcStreamInfo: StateFlow<WebRtcStreamInfo> = combine(
    WebRtcAudioEngine.streamInfo,
    BluetoothAudioEngine.streamInfo
  ) { rtc, bt ->
    if (bt.state != WebRtcStreamState.IDLE) bt else rtc
  }.stateIn(viewModelScope, SharingStarted.Eagerly, WebRtcStreamInfo())

  private val meshEngine: MeshDiscoveryEngine = MeshDiscoveryEngine(
    context = appContext,
    localDeviceProvider = { _localDevice.value },
    localContactsProvider = { _localContacts.value },
    onRemoteCommand = { cmd, phoneNumber, contactName, body, subId ->
      executeIncomingRemoteCommand(cmd, phoneNumber, contactName, body, subId)
    },
    onForwardedCallAlert = { alert ->
      handleIncomingForwardedAlert(alert)
    },
    onWebRtcSignal = { cmd, payload ->
      when (cmd) {
        "WEBRTC_OFFER" -> WebRtcAudioEngine.onOfferReceived(payload)
        "WEBRTC_ANSWER" -> WebRtcAudioEngine.onAnswerReceived(payload.optString("sdp"))
        "WEBRTC_ICE" -> WebRtcAudioEngine.onIceCandidateReceived(
          sdpMid = payload.optString("sdpMid"),
          sdpMLineIndex = payload.optInt("sdpMLineIndex", 0),
          candidateSdp = payload.optString("candidate")
        )
        "WEBRTC_HANGUP" -> WebRtcAudioEngine.stopStream(notifyPeer = false)
      }
    }
  )

  private val bluetoothEngine: BluetoothMeshEngine = BluetoothMeshEngine(
    context = appContext,
    localDeviceProvider = { _localDevice.value },
    localContactsProvider = { _localContacts.value },
    onRemoteCommand = { cmd, phoneNumber, contactName, body, subId ->
      executeIncomingRemoteCommand(cmd, phoneNumber, contactName, body, subId)
    },
    onForwardedCallAlert = { alert ->
      handleIncomingForwardedAlert(alert)
    },
    onPeerConnected = { peer ->
      onBluetoothPeerReady(peer)
    }
  )

  val meshPort: StateFlow<Int> = meshEngine.listenPort
  val isMeshScanning: StateFlow<Boolean> = meshEngine.isScanning
  val discoveredPeers: StateFlow<List<Device>> = meshEngine.discoveredPeers

  val isBluetoothSupported: StateFlow<Boolean> = bluetoothEngine.isBluetoothSupported
  val isBluetoothEnabled: StateFlow<Boolean> = bluetoothEngine.isBluetoothEnabled
  val isBluetoothScanning: StateFlow<Boolean> = bluetoothEngine.isBluetoothScanning
  val bluetoothCandidates: StateFlow<List<BluetoothPeerCandidate>> = bluetoothEngine.bluetoothCandidates
  val connectedBluetoothPeers: StateFlow<Map<String, Device>> = bluetoothEngine.connectedBluetoothPeers

  val devices: StateFlow<List<Device>> = combine(
    _localDevice,
    _remoteDevices,
    discoveredPeers,
    connectedBluetoothPeers
  ) { local, savedRemotes, liveWifiPeers, liveBtPeersByMac ->
    val liveWifiById = liveWifiPeers.associateBy { it.id }
    val liveBtById = liveBtPeersByMac.values.associateBy { it.id }
    val mergedRemotes = savedRemotes.map { saved ->
      val liveWifi = liveWifiById[saved.id]
      val liveBt = liveBtById[saved.id] ?: liveBtPeersByMac[saved.bluetoothAddress]
      val preferredLive = liveBt ?: liveWifi
      if (preferredLive != null && saved.status != DeviceStatus.DISCONNECTED) {
        val mergedTransport = when {
          liveWifi != null && liveBt != null -> ConnectionTransport.HYBRID
          liveBt != null -> liveBt.transport
          liveWifi != null -> ConnectionTransport.WIFI_MESH
          else -> saved.transport
        }
        preferredLive.copy(
          name = saved.name,
          groupName = saved.groupName,
          role = saved.role,
          isPreferredCalling = saved.isPreferredCalling,
          ipAddress = liveWifi?.ipAddress?.takeIf { it.isNotBlank() } ?: preferredLive.ipAddress.ifBlank { saved.ipAddress },
          port = liveWifi?.port?.takeIf { it > 0 } ?: preferredLive.port.takeIf { it > 0 } ?: saved.port,
          bluetoothAddress = liveBt?.bluetoothAddress?.takeIf { it.isNotBlank() } ?: saved.bluetoothAddress,
          transport = mergedTransport
        )
      } else {
        saved
      }
    }
    listOf(local) + mergedRemotes
  }.stateIn(viewModelScope, SharingStarted.Eagerly, listOf(_localDevice.value))

  private val _selectedPrimaryDevice = MutableStateFlow<Device?>(null)
  val selectedPrimaryDevice: StateFlow<Device?> = _selectedPrimaryDevice.asStateFlow()

  private val _selectedSim = MutableStateFlow<SimCard?>(null)
  val selectedSim: StateFlow<SimCard?> = _selectedSim.asStateFlow()

  private val _activeCall = MutableStateFlow<ActiveCallState?>(null)
  val activeCall: StateFlow<ActiveCallState?> = _activeCall.asStateFlow()

  private val _dialerNumber = MutableStateFlow("")
  val dialerNumber: StateFlow<String> = _dialerNumber.asStateFlow()

  private val _callRecords = MutableStateFlow<List<CallRecord>>(emptyList())
  val callRecords: StateFlow<List<CallRecord>> = _callRecords.asStateFlow()

  private val _smsMessages = MutableStateFlow<List<SmsMessage>>(emptyList())
  val smsMessages: StateFlow<List<SmsMessage>> = _smsMessages.asStateFlow()

  private val _permissionStatuses = MutableStateFlow(LocalDeviceInspector.getPermissionStatuses(appContext))
  val permissionStatuses: StateFlow<List<PermissionStatusItem>> = _permissionStatuses.asStateFlow()

  private val _diagnosticReport = MutableStateFlow<DiagnosticReport?>(null)
  val diagnosticReport: StateFlow<DiagnosticReport?> = _diagnosticReport.asStateFlow()

  private val _statusBanner = MutableStateFlow<String?>(null)
  val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

  private val _deviceGroups = MutableStateFlow(listOf("Home", "Work", "Personal"))
  val deviceGroups: StateFlow<List<String>> = _deviceGroups.asStateFlow()

  val callAnalytics: StateFlow<CallAnalyticsSummary> = _callRecords
    .map { computeCallAnalytics(it) }
    .stateIn(viewModelScope, SharingStarted.Eagerly, computeCallAnalytics(emptyList()))

  private var callTimerJob: Job? = null
  private var phoneStateReceiver: BroadcastReceiver? = null
  private var lastRingingNumber: String? = null
  private var lastRingingTimestamp: Long = 0L

  init {
    LanguageManager.currentLanguage = prefs.getString("lang", "en") ?: "en"

    WebRtcAudioEngine.configure(
      context = appContext,
      localDeviceProvider = { _localDevice.value },
      signalSender = { ip, port, payload -> meshEngine.sendWebRtcSignal(ip, port, payload) }
    )
    BluetoothAudioEngine.configure(
      context = appContext,
      localDeviceProvider = { _localDevice.value },
      hangupNotifier = { btAddr -> bluetoothEngine.sendAudioHangup(btAddr) }
    )
    meshEngine.start()
    bluetoothEngine.start()
    registerIncomingCallRelayReceiver()

    viewModelScope.launch {
      meshPort.collect { port ->
        _localDevice.value = buildLocalDevice(port)
      }
    }

    // Observe Room call history
    viewModelScope.launch {
      callDao.getAllCalls().collect { entities ->
        _callRecords.value = entities.map {
          val relTime = DateUtils.getRelativeTimeSpanString(
            it.timestampMillis,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
          ).toString()
          CallRecord(
            id = it.id,
            phoneNumber = it.phoneNumber,
            contactName = it.contactName,
            type = runCatching { CallType.valueOf(it.type) }.getOrDefault(CallType.OUTGOING),
            durationSeconds = it.durationSeconds,
            timestamp = relTime,
            timestampMillis = it.timestampMillis,
            callingDeviceId = it.callingDeviceId,
            callingDeviceName = it.callingDeviceName,
            simCardName = it.simCardName,
            audioQuality = it.audioQuality
          )
        }
      }
    }

    // Observe Room SMS messages
    viewModelScope.launch {
      smsDao.getAllSms().collect { entities ->
        _smsMessages.value = entities.map {
          val relTime = DateUtils.getRelativeTimeSpanString(
            it.timestampMillis,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
          ).toString()
          SmsMessage(
            id = it.id,
            phoneNumber = it.phoneNumber,
            contactName = it.contactName,
            body = it.body,
            timestamp = relTime,
            timestampMillis = it.timestampMillis,
            isOutgoing = it.isOutgoing,
            simCardName = it.simCardName,
            deviceName = it.deviceName,
            deliveryStatus = it.deliveryStatus,
            subscriptionId = it.subscriptionId
          )
        }
      }
    }

    // Observe Room paired remote devices
    viewModelScope.launch {
      deviceDao.getAllDevices().collect { entities ->
        _remoteDevices.value = entities.map { entity ->
          Device(
            id = entity.id,
            name = entity.name,
            model = entity.model,
            role = runCatching { DeviceRole.valueOf(entity.role) }.getOrDefault(DeviceRole.COMPANION),
            status = runCatching { DeviceStatus.valueOf(entity.status) }.getOrDefault(DeviceStatus.CONNECTED),
            batteryLevel = entity.batteryLevel,
            simCards = emptyList(),
            networkType = entity.networkType,
            audioRxCompatible = entity.audioRxCompatible,
            audioTxCompatible = entity.audioTxCompatible,
            lastSyncTime = entity.lastSyncTime,
            groupName = entity.groupName,
            androidVersion = entity.androidVersion,
            manufacturer = entity.manufacturer,
            ipAddress = entity.ipAddress,
            port = entity.port,
            bluetoothAddress = entity.bluetoothAddress,
            transport = runCatching { ConnectionTransport.valueOf(entity.transport) }.getOrDefault(ConnectionTransport.WIFI_MESH),
            isPreferredCalling = entity.isPreferredCalling,
            permissionsGranted = true,
            isLocalDevice = false
          )
        }
      }
    }

    // Keep selected primary device & SIM synced with real available devices
    viewModelScope.launch {
      devices.collect { all ->
        val currentId = _selectedPrimaryDevice.value?.id
        val preferred = all.firstOrNull { it.isPreferredCalling && it.status == DeviceStatus.CONNECTED }
        val resolved = all.firstOrNull { it.id == currentId }
          ?: preferred
          ?: all.firstOrNull { it.role == DeviceRole.PRIMARY && it.status == DeviceStatus.CONNECTED }
          ?: all.firstOrNull()
        _selectedPrimaryDevice.value = resolved

        val currentSimId = _selectedSim.value?.id
        val validSims = resolved?.simCards.orEmpty()
        _selectedSim.value = validSims.firstOrNull { it.id == currentSimId } ?: validSims.firstOrNull()
      }
    }

    refreshAll()
  }

  private fun registerIncomingCallRelayReceiver() {
    val receiver = object : BroadcastReceiver() {
      @Suppress("DEPRECATION")
      override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        if (state != TelephonyManager.EXTRA_STATE_RINGING) return

        val incomingNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.trim().orEmpty()
        if (incomingNumber.isBlank()) return

        val now = System.currentTimeMillis()
        if (incomingNumber == lastRingingNumber && (now - lastRingingTimestamp) < 4000L) return
        lastRingingNumber = incomingNumber
        lastRingingTimestamp = now

        val subId = intent.getIntExtra("subscription", -1)
        val local = _localDevice.value
        val matchedSim = local.simCards.firstOrNull { it.subscriptionId == subId } ?: local.simCards.firstOrNull()
        val simSlot = matchedSim?.slotIndex ?: 1
        val simCarrier = matchedSim?.carrierName ?: "SIM $simSlot"

        // Enforce Single-SIM vs Both-SIM forwarding preference
        val mode = _simForwardingMode.value
        val shouldForward = when (mode) {
          SimForwardingMode.BOTH_SIMS -> true
          SimForwardingMode.SIM_1_ONLY -> simSlot == 1
          SimForwardingMode.SIM_2_ONLY -> simSlot == 2
        }
        if (!shouldForward) return

        val callerName = resolveContactNameLocally(incomingNumber)
        val alert = ForwardedCallAlert(
          phoneNumber = incomingNumber,
          contactName = callerName,
          simSlot = simSlot,
          simCarrier = simCarrier,
          sourceDeviceName = local.name,
          sourceIp = local.ipAddress,
          sourcePort = local.port,
          timestampMillis = now
        )
        broadcastAlertToCompanions(alert)
      }
    }
    phoneStateReceiver = receiver
    val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
    } else {
      appContext.registerReceiver(receiver, filter)
    }
  }

  private fun executeIncomingRemoteCommand(
    cmd: String,
    phoneNumber: String,
    contactName: String,
    body: String,
    subId: Int
  ): Boolean {
    return when (cmd) {
      "REMOTE_CALL" -> {
        val resolvedName = contactName.ifBlank { resolveContactNameLocally(phoneNumber) }
        val res = AndroidTelecomRepository.placeRealCall(appContext, phoneNumber, subId)
        if (res.isSuccess) {
          recordLocalCallToDb(phoneNumber, resolvedName, CallType.OUTGOING, _localDevice.value)
        }
        res.isSuccess
      }
      "REMOTE_SMS" -> {
        val resolvedName = contactName.ifBlank { resolveContactNameLocally(phoneNumber) }
        val res = AndroidTelecomRepository.sendRealSms(appContext, phoneNumber, body, subId)
        if (res.isSuccess) {
          recordLocalSmsToDb(phoneNumber, resolvedName, body, subId, _localDevice.value, "Sent")
        }
        res.isSuccess
      }
      else -> false
    }
  }

  private fun handleIncomingForwardedAlert(alert: ForwardedCallAlert) {
    val displayName = alert.contactName.ifBlank { resolveContactNameLocally(alert.phoneNumber) }
    val finalAlert = alert.copy(contactName = displayName)
    _forwardedCallAlert.value = finalAlert
    recordLocalCallToDb(
      phoneNumber = alert.phoneNumber,
      contactName = displayName,
      type = CallType.INCOMING,
      device = _localDevice.value,
      simName = "${alert.simCarrier} (SIM ${alert.simSlot})"
    )
  }

  private fun onBluetoothPeerReady(peer: Device) {
    viewModelScope.launch(Dispatchers.IO) {
      val existing = _remoteDevices.value.firstOrNull {
        it.id == peer.id || (peer.bluetoothAddress.isNotBlank() && it.bluetoothAddress == peer.bluetoothAddress)
      }
      val toSave = if (existing != null) {
        existing.copy(
          status = DeviceStatus.CONNECTED,
          batteryLevel = peer.batteryLevel,
          networkType = if (existing.ipAddress.isNotBlank() && existing.ipAddress != "0.0.0.0") existing.networkType else "Bluetooth",
          bluetoothAddress = peer.bluetoothAddress,
          transport = if (existing.ipAddress.isNotBlank() && existing.ipAddress != "0.0.0.0" && existing.port > 0) {
            ConnectionTransport.HYBRID
          } else {
            ConnectionTransport.BLUETOOTH
          },
          lastSyncTime = peer.lastSyncTime
        )
      } else {
        peer
      }
      deviceDao.upsertDevice(deviceToEntity(toSave))
      val fetched = bluetoothEngine.fetchPeerContacts(toSave)
      if (fetched.isNotEmpty()) {
        _syncedRemoteContacts.update { cur ->
          cur.filterNot { it.callingDeviceId == toSave.id } + fetched
        }
      }
    }
  }

  private fun shouldUseBluetooth(device: Device): Boolean {
    if (bluetoothEngine.isPeerConnected(device.bluetoothAddress)) return true
    val hasValidWifi = device.ipAddress.isNotBlank() && device.ipAddress != "0.0.0.0" && device.port > 0
    return device.bluetoothAddress.isNotBlank() && (!hasValidWifi || device.transport == ConnectionTransport.BLUETOOTH)
  }

  private fun broadcastAlertToCompanions(alert: ForwardedCallAlert) {
    viewModelScope.launch(Dispatchers.IO) {
      val targets = devices.value.filter { !it.isLocalDevice && it.status == DeviceStatus.CONNECTED }
      targets.forEach { peer ->
        val sentBt = if (peer.bluetoothAddress.isNotBlank() && shouldUseBluetooth(peer)) {
          bluetoothEngine.pushForwardedCallAlert(peer, alert)
        } else {
          false
        }
        if (!sentBt && peer.ipAddress.isNotBlank() && peer.port > 0) {
          meshEngine.pushForwardedCallAlert(peer, alert)
        }
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun resolveContactNameLocally(phoneNumber: String): String {
    val norm = AndroidTelecomRepository.normalizePhone(phoneNumber)
    val inState = contacts.value.firstOrNull {
      AndroidTelecomRepository.normalizePhone(it.phoneNumber) == norm
    }?.name
    if (!inState.isNullOrBlank()) return inState

    if (LocalDeviceInspector.hasPermission(appContext, Manifest.permission.READ_CONTACTS)) {
      try {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
        appContext.contentResolver.query(
          uri,
          arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
          null,
          null,
          null
        )?.use { cursor ->
          if (cursor.moveToFirst()) {
            val found = cursor.getString(0)
            if (!found.isNullOrBlank()) return found
          }
        }
      } catch (_: Throwable) {
      }
    }
    return phoneNumber
  }

  private fun buildLocalDevice(port: Int): Device {
    val localId = LocalDeviceInspector.getLocalDeviceId(appContext)
    val customName = prefs.getString("local_device_name", null)
    val group = prefs.getString("local_device_group", "Home") ?: "Home"
    val roleStr = prefs.getString("local_device_role", null)
    val roleOverride = roleStr?.let { runCatching { DeviceRole.valueOf(it) }.getOrNull() }
    val preferredId = prefs.getString("preferred_device_id", localId)
    return LocalDeviceInspector.inspectLocalDevice(
      context = appContext,
      customName = customName,
      groupName = group,
      roleOverride = roleOverride,
      isPreferred = preferredId == localId,
      meshPort = port
    ).copy(simForwardingMode = _simForwardingMode.value)
  }

  fun setSimForwardingMode(mode: SimForwardingMode) {
    _simForwardingMode.value = mode
    prefs.edit().putString("sim_forwarding_mode", mode.name).apply()
    _localDevice.value = buildLocalDevice(meshPort.value)
  }

  fun syncContactsFromPeer(device: Device) {
    if (device.isLocalDevice) return
    viewModelScope.launch {
      val fetched = if (shouldUseBluetooth(device)) {
        bluetoothEngine.fetchPeerContacts(device).ifEmpty { meshEngine.fetchPeerContacts(device) }
      } else {
        meshEngine.fetchPeerContacts(device).ifEmpty {
          if (device.bluetoothAddress.isNotBlank()) bluetoothEngine.fetchPeerContacts(device) else emptyList()
        }
      }
      if (fetched.isNotEmpty()) {
        _syncedRemoteContacts.update { existing ->
          (existing.filterNot { it.callingDeviceId == device.id } + fetched)
        }
        _statusBanner.value = "${LanguageManager.getString("contacts_synced")} ${device.name} (${fetched.size})"
      } else {
        _statusBanner.value = LanguageManager.getString("remote_peer_unreachable")
      }
    }
  }

  fun dismissForwardedCallAlert() {
    _forwardedCallAlert.value = null
  }

  fun acceptForwardedCall() {
    val alert = _forwardedCallAlert.value ?: return
    _forwardedCallAlert.value = null
    requestCallWithSimCheck(alert.phoneNumber, alert.contactName)
  }

  fun startWebRtcFromForwardedAlert() {
    val alert = _forwardedCallAlert.value ?: return
    _forwardedCallAlert.value = null
    if (!LocalDeviceInspector.hasPermission(appContext, Manifest.permission.RECORD_AUDIO)) {
      _statusBanner.value = LanguageManager.getString("mic_perm_webrtc")
      return
    }
    val peer = devices.value.firstOrNull {
      !it.isLocalDevice && (
        (alert.sourceBluetoothAddress.isNotBlank() && it.bluetoothAddress == alert.sourceBluetoothAddress) ||
          (alert.sourceIp.isNotBlank() && it.ipAddress == alert.sourceIp) ||
          it.name == alert.sourceDeviceName
        )
    } ?: if (alert.sourceBluetoothAddress.isNotBlank() || (alert.sourceIp.isNotBlank() && alert.sourcePort > 0)) {
      Device(
        id = if (alert.sourceBluetoothAddress.isNotBlank()) "bt_${alert.sourceBluetoothAddress.replace(":", "")}" else "peer_${alert.sourceIp}",
        name = alert.sourceDeviceName,
        model = "Primary",
        role = DeviceRole.PRIMARY,
        status = DeviceStatus.CONNECTED,
        batteryLevel = 100,
        simCards = emptyList(),
        networkType = if (alert.sourceBluetoothAddress.isNotBlank()) "Bluetooth" else "Wi-Fi",
        audioRxCompatible = true,
        audioTxCompatible = true,
        lastSyncTime = "Now",
        groupName = "Home",
        androidVersion = "Android",
        manufacturer = "Android",
        ipAddress = alert.sourceIp,
        port = alert.sourcePort,
        bluetoothAddress = alert.sourceBluetoothAddress,
        transport = if (alert.sourceBluetoothAddress.isNotBlank()) ConnectionTransport.BLUETOOTH else ConnectionTransport.WIFI_MESH
      )
    } else null

    if (peer != null) {
      if (shouldUseBluetooth(peer)) {
        BluetoothAudioEngine.startOutgoingAudio(
          peer = peer,
          simSlot = alert.simSlot,
          simCarrier = alert.simCarrier,
          contactName = alert.contactName,
          phoneNumber = alert.phoneNumber
        )
      } else {
        WebRtcAudioEngine.startOutgoingStream(
          peer = peer,
          simSlot = alert.simSlot,
          simCarrier = alert.simCarrier,
          contactName = alert.contactName,
          phoneNumber = alert.phoneNumber
        )
      }
      _activeCall.value = ActiveCallState(
        phoneNumber = alert.phoneNumber,
        contactName = alert.contactName,
        durationSeconds = 0,
        selectedDeviceName = peer.name,
        selectedSimName = "SIM ${alert.simSlot} • ${alert.simCarrier}",
        isRemoteCall = true
      )
      startCallTimer()
    }
  }

  fun onPermissionsUpdated() {
    bluetoothEngine.refreshStateAndEnsureServer()
    refreshAll()
  }

  fun refreshAll() {
    _permissionStatuses.value = LocalDeviceInspector.getPermissionStatuses(appContext)
    _localDevice.value = buildLocalDevice(meshPort.value)
    bluetoothEngine.refreshStateAndEnsureServer()
    syncDeviceTelecomData()
  }

  private fun syncDeviceTelecomData() {
    viewModelScope.launch(Dispatchers.IO) {
      val local = _localDevice.value
      val realContacts = AndroidTelecomRepository.loadRealContacts(appContext)
      if (realContacts.isNotEmpty()) {
        _localContacts.value = realContacts
      }

      val realCalls = AndroidTelecomRepository.loadRealCallLogs(
        context = appContext,
        localDeviceId = local.id,
        localDeviceName = local.name,
        sims = local.simCards
      )
      if (realCalls.isNotEmpty()) {
        callDao.insertCalls(
          realCalls.map {
            CallEntity(
              id = it.id,
              phoneNumber = it.phoneNumber,
              contactName = it.contactName,
              type = it.type.name,
              durationSeconds = it.durationSeconds,
              timestamp = it.timestamp,
              timestampMillis = it.timestampMillis,
              callingDeviceId = it.callingDeviceId,
              callingDeviceName = it.callingDeviceName,
              simCardName = it.simCardName,
              audioQuality = it.audioQuality
            )
          }
        )
      }

      val realSms = AndroidTelecomRepository.loadRealSms(
        context = appContext,
        localDeviceName = local.name,
        sims = local.simCards,
        knownContacts = realContacts
      )
      if (realSms.isNotEmpty()) {
        smsDao.insertSmsList(
          realSms.map {
            SmsEntity(
              id = it.id,
              phoneNumber = it.phoneNumber,
              contactName = it.contactName,
              body = it.body,
              timestamp = it.timestamp,
              timestampMillis = it.timestampMillis,
              isOutgoing = it.isOutgoing,
              simCardName = it.simCardName,
              deviceName = it.deviceName,
              deliveryStatus = it.deliveryStatus,
              subscriptionId = it.subscriptionId
            )
          }
        )
      }
    }
  }

  fun refreshMeshScan() {
    _localDevice.value = buildLocalDevice(meshPort.value)
    meshEngine.refreshScan()
  }

  fun selectPrimaryDevice(device: Device) {
    _selectedPrimaryDevice.value = device
    _selectedSim.value = device.simCards.firstOrNull()
  }

  fun selectSim(sim: SimCard) {
    _selectedSim.value = sim
  }

  fun appendDialer(char: String) {
    if (_dtmfEnabled.value) {
      AndroidTelecomRepository.playDtmfTone(char)
    }
    _dialerNumber.update { it + char }
  }

  fun clearDialer() {
    _dialerNumber.value = ""
  }

  fun backspaceDialer() {
    _dialerNumber.update { if (it.isNotEmpty()) it.dropLast(1) else it }
  }

  fun setDialerNumber(number: String) {
    _dialerNumber.value = number
  }

  fun requestCallWithSimCheck(phoneNumber: String, contactName: String = "") {
    val cleaned = phoneNumber.trim()
    if (cleaned.isBlank()) return
    val device = _selectedPrimaryDevice.value ?: _localDevice.value
    if (device.simCards.size > 1) {
      _pendingSimPrompt.value = PendingSimPrompt(
        actionType = SimPromptActionType.INITIATE_CALL,
        phoneNumber = cleaned,
        contactName = contactName.ifBlank { resolveContactNameLocally(cleaned) }
      )
    } else {
      startCall(cleaned, contactName)
    }
  }

  fun requestForwardWithSimCheck(targetDevice: Device) {
    val active = _activeCall.value
    val sourceSims = (_selectedPrimaryDevice.value ?: _localDevice.value).simCards
    if (sourceSims.size > 1) {
      _pendingSimPrompt.value = PendingSimPrompt(
        actionType = SimPromptActionType.FORWARD_CALL,
        phoneNumber = active?.phoneNumber ?: "",
        contactName = active?.contactName ?: "",
        targetDevice = targetDevice
      )
    } else {
      executeForwardToPeer(targetDevice, _selectedSim.value ?: sourceSims.firstOrNull())
    }
  }

  fun openSimSwitchSheet() {
    _pendingSimPrompt.value = PendingSimPrompt(actionType = SimPromptActionType.SWITCH_SIM)
  }

  fun dismissSimPrompt() {
    _pendingSimPrompt.value = null
  }

  fun confirmSimPrompt(sim: SimCard) {
    val prompt = _pendingSimPrompt.value ?: return
    _pendingSimPrompt.value = null
    _selectedSim.value = sim

    when (prompt.actionType) {
      SimPromptActionType.INITIATE_CALL -> {
        startCall(prompt.phoneNumber, prompt.contactName)
      }
      SimPromptActionType.FORWARD_CALL -> {
        prompt.targetDevice?.let { target ->
          executeForwardToPeer(target, sim)
        }
      }
      SimPromptActionType.SWITCH_SIM -> {
        // Selected SIM already updated
      }
    }
  }

  private fun executeForwardToPeer(targetDevice: Device, chosenSim: SimCard?) {
    val currentCall = _activeCall.value
    val simSlot = chosenSim?.slotIndex ?: 1
    val simCarrier = chosenSim?.carrierName ?: currentCall?.selectedSimName ?: "SIM $simSlot"
    val callerPhone = currentCall?.phoneNumber ?: ""
    val callerName = currentCall?.contactName ?: ""

    _activeCall.update {
      it?.copy(
        selectedDeviceName = targetDevice.name,
        selectedSimName = "SIM $simSlot • $simCarrier"
      )
    }

    if (!targetDevice.isLocalDevice) {
      viewModelScope.launch {
        if (callerPhone.isNotBlank()) {
          meshEngine.pushForwardedCallAlert(
            targetDevice,
            ForwardedCallAlert(
              phoneNumber = callerPhone,
              contactName = callerName,
              simSlot = simSlot,
              simCarrier = simCarrier,
              sourceDeviceName = _localDevice.value.name,
              sourceIp = _localDevice.value.ipAddress,
              sourcePort = _localDevice.value.port
            )
          )
        }
        if (LocalDeviceInspector.hasPermission(appContext, Manifest.permission.RECORD_AUDIO)) {
          if (shouldUseBluetooth(targetDevice)) {
            BluetoothAudioEngine.startOutgoingAudio(
              peer = targetDevice,
              simSlot = simSlot,
              simCarrier = simCarrier,
              contactName = callerName,
              phoneNumber = callerPhone
            )
          } else {
            WebRtcAudioEngine.startOutgoingStream(
              peer = targetDevice,
              simSlot = simSlot,
              simCarrier = simCarrier,
              contactName = callerName,
              phoneNumber = callerPhone
            )
          }
        } else {
          _statusBanner.value = LanguageManager.getString("mic_perm_webrtc")
        }
      }
    }
  }

  fun stopWebRtcAudio() {
    WebRtcAudioEngine.stopStream(notifyPeer = true)
    BluetoothAudioEngine.stopStream(notifyPeer = true)
  }

  fun startCall(phoneNumber: String, contactName: String = "") {
    val cleaned = phoneNumber.trim()
    if (cleaned.isBlank()) return
    val resolvedName = contactName.ifBlank { resolveContactNameLocally(cleaned) }

    val device = _selectedPrimaryDevice.value ?: _localDevice.value
    val sim = _selectedSim.value ?: device.simCards.firstOrNull()
    val subId = sim?.subscriptionId ?: -1

    if (device.isLocalDevice) {
      val res = AndroidTelecomRepository.placeRealCall(appContext, cleaned, subId)
      if (res.isSuccess) {
        val mode = res.getOrNull()
        _activeCall.value = ActiveCallState(
          phoneNumber = cleaned,
          contactName = resolvedName,
          durationSeconds = 0,
          selectedDeviceName = device.name,
          selectedSimName = sim?.let { "SIM ${it.slotIndex} • ${it.carrierName}" } ?: LanguageManager.getString("no_sim_short"),
          isRemoteCall = false
        )
        startCallTimer()
        recordLocalCallToDb(cleaned, resolvedName, CallType.OUTGOING, device, sim?.carrierName ?: "SIM")
        if (mode == "dialer_opened") {
          _statusBanner.value = LanguageManager.getString("dialer_fallback_msg")
        }
      } else {
        _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: LanguageManager.getString("call_failed")
      }
    } else {
      viewModelScope.launch {
        val useBt = shouldUseBluetooth(device)
        val res = if (useBt) {
          val btRes = bluetoothEngine.sendRemoteCommand(device, "REMOTE_CALL", cleaned, resolvedName, "", subId)
          if (btRes.isFailure && device.ipAddress.isNotBlank() && device.port > 0) {
            meshEngine.sendRemoteCommand(device, "REMOTE_CALL", cleaned, resolvedName, "", subId)
          } else {
            btRes
          }
        } else {
          val wifiRes = meshEngine.sendRemoteCommand(device, "REMOTE_CALL", cleaned, resolvedName, "", subId)
          if (wifiRes.isFailure && device.bluetoothAddress.isNotBlank()) {
            bluetoothEngine.sendRemoteCommand(device, "REMOTE_CALL", cleaned, resolvedName, "", subId)
          } else {
            wifiRes
          }
        }

        if (res.isSuccess) {
          _activeCall.value = ActiveCallState(
            phoneNumber = cleaned,
            contactName = resolvedName,
            durationSeconds = 0,
            selectedDeviceName = device.name,
            selectedSimName = sim?.let { "SIM ${it.slotIndex} • ${it.carrierName}" } ?: "Remote SIM",
            isRemoteCall = true
          )
          startCallTimer()
          recordLocalCallToDb(cleaned, resolvedName, CallType.OUTGOING, device, sim?.carrierName ?: "Remote SIM")
          _statusBanner.value = "${LanguageManager.getString("remote_call_dispatched")}: ${device.name}"
          if (LocalDeviceInspector.hasPermission(appContext, Manifest.permission.RECORD_AUDIO)) {
            if (useBt) {
              BluetoothAudioEngine.startOutgoingAudio(
                peer = device,
                simSlot = sim?.slotIndex ?: 1,
                simCarrier = sim?.carrierName ?: "Remote SIM",
                contactName = resolvedName,
                phoneNumber = cleaned
              )
            } else {
              WebRtcAudioEngine.startOutgoingStream(
                peer = device,
                simSlot = sim?.slotIndex ?: 1,
                simCarrier = sim?.carrierName ?: "Remote SIM",
                contactName = resolvedName,
                phoneNumber = cleaned
              )
            }
          }
        } else {
          _statusBanner.value = LanguageManager.getString("remote_peer_unreachable")
        }
      }
    }
  }

  private fun startCallTimer() {
    callTimerJob?.cancel()
    callTimerJob = viewModelScope.launch {
      while (_activeCall.value != null) {
        delay(1000)
        _activeCall.update { current ->
          if (current == null || current.isOnHold) current
          else current.copy(durationSeconds = current.durationSeconds + 1)
        }
      }
    }
  }

  fun endCall() {
    callTimerJob?.cancel()
    callTimerJob = null
    WebRtcAudioEngine.stopStream(notifyPeer = true)
    BluetoothAudioEngine.stopStream(notifyPeer = true)
    AndroidTelecomRepository.setAudioMute(appContext, false)
    AndroidTelecomRepository.setAudioSpeaker(appContext, false)
    _activeCall.value = null
    viewModelScope.launch {
      delay(1200)
      syncDeviceTelecomData()
    }
  }

  fun toggleMute() {
    val nextMuted = !(_activeCall.value?.isMuted ?: false)
    AndroidTelecomRepository.setAudioMute(appContext, nextMuted)
    WebRtcAudioEngine.setMuted(nextMuted)
    BluetoothAudioEngine.setMuted(nextMuted)
    _activeCall.update { it?.copy(isMuted = nextMuted) }
  }

  fun toggleSpeaker() {
    val nextSpeaker = !(_activeCall.value?.isSpeakerOn ?: false)
    AndroidTelecomRepository.setAudioSpeaker(appContext, nextSpeaker)
    WebRtcAudioEngine.setSpeakerphone(nextSpeaker)
    BluetoothAudioEngine.setSpeakerphone(nextSpeaker)
    _activeCall.update {
      it?.copy(
        isSpeakerOn = nextSpeaker,
        audioRoute = if (nextSpeaker) "Speaker" else "Earpiece"
      )
    }
  }

  fun cycleAudioRoute() {
    val current = _activeCall.value?.audioRoute ?: "Earpiece"
    val next = AndroidTelecomRepository.cycleAudioRoute(appContext, current)
    WebRtcAudioEngine.setSpeakerphone(next == "Speaker")
    BluetoothAudioEngine.setSpeakerphone(next == "Speaker")
    _activeCall.update {
      it?.copy(
        audioRoute = next,
        isSpeakerOn = next == "Speaker"
      )
    }
  }

  fun toggleHold() {
    _activeCall.update { it?.copy(isOnHold = !it.isOnHold) }
  }

  fun transferCall(targetDeviceName: String) {
    val targetDevice = devices.value.firstOrNull { it.name == targetDeviceName } ?: return
    requestForwardWithSimCheck(targetDevice)
  }

  fun sendSms(phoneNumber: String, body: String, contactName: String = "") {
    val cleaned = phoneNumber.trim()
    val text = body.trim()
    if (cleaned.isBlank() || text.isBlank()) return

    val resolvedName = contactName.ifBlank { resolveContactNameLocally(cleaned) }
    val device = _selectedPrimaryDevice.value ?: _localDevice.value
    val sim = _selectedSim.value ?: device.simCards.firstOrNull()
    val subId = sim?.subscriptionId ?: -1

    viewModelScope.launch {
      if (device.isLocalDevice) {
        val res = AndroidTelecomRepository.sendRealSms(appContext, cleaned, text, subId)
        if (res.isSuccess) {
          recordLocalSmsToDb(cleaned, resolvedName, text, subId, device, "Sent")
          _statusBanner.value = LanguageManager.getString("sms_sent_success")
        } else {
          _statusBanner.value = LanguageManager.getString("sms_perm_needed")
        }
      } else {
        val res = if (shouldUseBluetooth(device)) {
          val btRes = bluetoothEngine.sendRemoteCommand(device, "REMOTE_SMS", cleaned, resolvedName, text, subId)
          if (btRes.isFailure && device.ipAddress.isNotBlank() && device.port > 0) {
            meshEngine.sendRemoteCommand(device, "REMOTE_SMS", cleaned, resolvedName, text, subId)
          } else {
            btRes
          }
        } else {
          val wifiRes = meshEngine.sendRemoteCommand(device, "REMOTE_SMS", cleaned, resolvedName, text, subId)
          if (wifiRes.isFailure && device.bluetoothAddress.isNotBlank()) {
            bluetoothEngine.sendRemoteCommand(device, "REMOTE_SMS", cleaned, resolvedName, text, subId)
          } else {
            wifiRes
          }
        }
        if (res.isSuccess) {
          recordLocalSmsToDb(cleaned, resolvedName, text, subId, device, "Sent via ${device.name}")
          _statusBanner.value = "${LanguageManager.getString("sms_sent_success")} (${device.name})"
        } else {
          _statusBanner.value = LanguageManager.getString("remote_peer_unreachable")
        }
      }
    }
  }

  private fun recordLocalCallToDb(
    phoneNumber: String,
    contactName: String,
    type: CallType,
    device: Device,
    simName: String = "SIM"
  ) {
    viewModelScope.launch(Dispatchers.IO) {
      val now = System.currentTimeMillis()
      callDao.insertCall(
        CallEntity(
          id = "local_c_$now",
          phoneNumber = phoneNumber,
          contactName = contactName,
          type = type.name,
          durationSeconds = 0,
          timestamp = "Just now",
          timestampMillis = now,
          callingDeviceId = device.id,
          callingDeviceName = device.name,
          simCardName = simName,
          audioQuality = "HD Voice"
        )
      )
    }
  }

  private fun recordLocalSmsToDb(
    phoneNumber: String,
    contactName: String,
    body: String,
    subId: Int,
    device: Device,
    status: String
  ) {
    viewModelScope.launch(Dispatchers.IO) {
      val now = System.currentTimeMillis()
      val simName = device.simCards.firstOrNull { it.subscriptionId == subId }?.carrierName
        ?: device.simCards.firstOrNull()?.carrierName
        ?: "SIM"
      smsDao.insertSms(
        SmsEntity(
          id = "local_m_$now",
          phoneNumber = phoneNumber,
          contactName = contactName,
          body = body,
          timestamp = "Just now",
          timestampMillis = now,
          isOutgoing = true,
          simCardName = simName,
          deviceName = device.name,
          deliveryStatus = status,
          subscriptionId = subId
        )
      )
    }
  }

  fun startBluetoothScan() {
    bluetoothEngine.refreshStateAndEnsureServer()
    val started = bluetoothEngine.startScan()
    if (!started) {
      _statusBanner.value = LanguageManager.getString("bt_connect_failed")
    }
  }

  fun connectBluetoothCandidate(candidate: BluetoothPeerCandidate, groupName: String = "Home") {
    _statusBanner.value = LanguageManager.getString("bt_connecting")
    viewModelScope.launch {
      val connected = bluetoothEngine.connectToDevice(candidate.address)
      if (connected != null) {
        val peerWithGroup = connected.copy(groupName = groupName)
        deviceDao.upsertDevice(deviceToEntity(peerWithGroup))
        _statusBanner.value = "${LanguageManager.getString("bt_connected_success")}: ${peerWithGroup.name}"
        syncContactsFromPeer(peerWithGroup)
      } else {
        _statusBanner.value = LanguageManager.getString("bt_connect_failed")
      }
    }
  }

  fun refreshBluetoothState() {
    bluetoothEngine.refreshStateAndEnsureServer()
  }

  fun pairDiscoveredPeer(peer: Device, groupName: String) {
    viewModelScope.launch(Dispatchers.IO) {
      deviceDao.upsertDevice(
        DeviceEntity(
          id = peer.id,
          name = peer.name,
          model = peer.model,
          role = peer.role.name,
          status = DeviceStatus.CONNECTED.name,
          batteryLevel = peer.batteryLevel,
          networkType = peer.networkType,
          audioRxCompatible = peer.audioRxCompatible,
          audioTxCompatible = peer.audioTxCompatible,
          lastSyncTime = peer.lastSyncTime,
          groupName = groupName,
          androidVersion = peer.androidVersion,
          manufacturer = peer.manufacturer,
          ipAddress = peer.ipAddress,
          port = peer.port,
          bluetoothAddress = peer.bluetoothAddress,
          transport = peer.transport.name,
          isPreferredCalling = false
        )
      )
      _statusBanner.value = "${LanguageManager.getString("device_paired_success")}: ${peer.name}"
      syncContactsFromPeer(peer)
    }
  }

  fun pairDeviceByAddress(rawInput: String, customAlias: String, groupName: String) {
    val trimmed = rawInput.trim()
    var ip = trimmed
    var port = 0
    if (trimmed.startsWith("msncall://")) {
      val body = trimmed.removePrefix("msncall://")
      val hostPort = body.substringBefore("/")
      ip = hostPort.substringBefore(":")
      port = hostPort.substringAfter(":", "0").toIntOrNull() ?: 0
    } else if (trimmed.contains(":")) {
      ip = trimmed.substringBefore(":")
      port = trimmed.substringAfter(":").toIntOrNull() ?: 0
    }

    if (ip.isBlank() || port <= 0) {
      _statusBanner.value = LanguageManager.getString("invalid_mesh_address")
      return
    }

    viewModelScope.launch {
      val queried = meshEngine.queryPeerTelemetry(ip, port)
      if (queried != null) {
        val finalPeer = if (customAlias.isNotBlank()) queried.copy(name = customAlias) else queried
        pairDiscoveredPeer(finalPeer, groupName)
      } else {
        _statusBanner.value = LanguageManager.getString("remote_peer_unreachable")
      }
    }
  }

  fun renameDevice(deviceId: String, newName: String) {
    val clean = newName.trim()
    if (clean.isBlank()) return
    if (deviceId == _localDevice.value.id) {
      prefs.edit().putString("local_device_name", clean).apply()
      _localDevice.value = buildLocalDevice(meshPort.value)
    } else {
      val target = _remoteDevices.value.firstOrNull { it.id == deviceId } ?: return
      upsertRemote(target.copy(name = clean))
    }
  }

  fun changeDeviceGroup(deviceId: String, groupName: String) {
    if (deviceId == _localDevice.value.id) {
      prefs.edit().putString("local_device_group", groupName).apply()
      _localDevice.value = buildLocalDevice(meshPort.value)
    } else {
      val target = _remoteDevices.value.firstOrNull { it.id == deviceId } ?: return
      upsertRemote(target.copy(groupName = groupName))
    }
  }

  fun changeDeviceRole(deviceId: String, role: DeviceRole) {
    if (deviceId == _localDevice.value.id) {
      prefs.edit().putString("local_device_role", role.name).apply()
      _localDevice.value = buildLocalDevice(meshPort.value)
    } else {
      val target = _remoteDevices.value.firstOrNull { it.id == deviceId } ?: return
      upsertRemote(target.copy(role = role))
    }
  }

  fun disconnectDevice(deviceId: String) {
    val target = _remoteDevices.value.firstOrNull { it.id == deviceId } ?: return
    if (target.bluetoothAddress.isNotBlank()) {
      bluetoothEngine.disconnectPeer(target.bluetoothAddress)
    }
    upsertRemote(target.copy(status = DeviceStatus.DISCONNECTED))
  }

  fun reconnectDevice(deviceId: String) {
    val target = _remoteDevices.value.firstOrNull { it.id == deviceId } ?: return
    viewModelScope.launch {
      val btLive = if (target.bluetoothAddress.isNotBlank()) {
        bluetoothEngine.connectToDevice(target.bluetoothAddress)
      } else null

      val wifiLive = if (target.ipAddress.isNotBlank() && target.port > 0) {
        meshEngine.queryPeerTelemetry(target.ipAddress, target.port)
      } else null

      val live = btLive ?: wifiLive
      if (live != null) {
        upsertRemote(
          live.copy(
            name = target.name,
            groupName = target.groupName,
            role = target.role,
            isPreferredCalling = target.isPreferredCalling,
            bluetoothAddress = target.bluetoothAddress.ifBlank { live.bluetoothAddress }
          )
        )
        _statusBanner.value = "${LanguageManager.getString("reconnected_success")}: ${target.name}"
        syncContactsFromPeer(live)
      } else {
        upsertRemote(target.copy(status = DeviceStatus.CONNECTED, lastSyncTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())))
      }
    }
  }

  fun revokeDevice(deviceId: String) {
    if (deviceId == _localDevice.value.id) return
    viewModelScope.launch(Dispatchers.IO) {
      deviceDao.deleteDevice(deviceId)
    }
  }

  fun setPreferredCallingDevice(deviceId: String) {
    prefs.edit().putString("preferred_device_id", deviceId).apply()
    _localDevice.value = buildLocalDevice(meshPort.value)
    viewModelScope.launch(Dispatchers.IO) {
      _remoteDevices.value.forEach { dev ->
        val updated = dev.copy(isPreferredCalling = dev.id == deviceId)
        deviceDao.upsertDevice(deviceToEntity(updated))
      }
    }
  }

  fun runRealDiagnostics() {
    val report = LocalDeviceInspector.runDiagnosticReport(
      context = appContext,
      simCount = _localDevice.value.simCards.size,
      meshPort = meshPort.value
    )
    _diagnosticReport.value = report
    _localDevice.value = buildLocalDevice(meshPort.value)
  }

  fun toggleLanguage() {
    LanguageManager.toggleLanguage()
    prefs.edit().putString("lang", LanguageManager.currentLanguage).apply()
  }

  fun toggleDtmf(enabled: Boolean) {
    _dtmfEnabled.value = enabled
    prefs.edit().putBoolean("dtmf_enabled", enabled).apply()
  }

  fun toggleHaptics(enabled: Boolean) {
    _hapticsEnabled.value = enabled
    prefs.edit().putBoolean("haptics_enabled", enabled).apply()
  }

  fun clearStatusBanner() {
    _statusBanner.value = null
  }

  private fun upsertRemote(device: Device) {
    viewModelScope.launch(Dispatchers.IO) {
      deviceDao.upsertDevice(deviceToEntity(device))
    }
  }

  private fun deviceToEntity(d: Device) = DeviceEntity(
    id = d.id,
    name = d.name,
    model = d.model,
    role = d.role.name,
    status = d.status.name,
    batteryLevel = d.batteryLevel,
    networkType = d.networkType,
    audioRxCompatible = d.audioRxCompatible,
    audioTxCompatible = d.audioTxCompatible,
    lastSyncTime = d.lastSyncTime,
    groupName = d.groupName,
    androidVersion = d.androidVersion,
    manufacturer = d.manufacturer,
    ipAddress = d.ipAddress,
    port = d.port,
    bluetoothAddress = d.bluetoothAddress,
    transport = d.transport.name,
    isPreferredCalling = d.isPreferredCalling
  )

  private fun computeCallAnalytics(records: List<CallRecord>): CallAnalyticsSummary {
    val total = records.size
    val answered = records.filter { it.durationSeconds > 0 }
    val avgDur = if (answered.isNotEmpty()) answered.sumOf { it.durationSeconds } / answered.size else 0
    val incoming = records.count { it.type == CallType.INCOMING }
    val outgoing = records.count { it.type == CallType.OUTGOING }
    val missed = records.count { it.type == CallType.MISSED }

    val dayFmt = SimpleDateFormat("EEE", Locale.getDefault())
    val cal = Calendar.getInstance()
    val dailyBuckets = (6 downTo 0).map { daysAgo ->
      val c = Calendar.getInstance().apply {
        timeInMillis = cal.timeInMillis
        add(Calendar.DAY_OF_YEAR, -daysAgo)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
      }
      val start = c.timeInMillis
      val end = start + DateUtils.DAY_IN_MILLIS
      val count = records.count { it.timestampMillis in start until end }
      dayFmt.format(Date(start)) to count
    }

    val hourStarts = listOf(8, 11, 14, 17, 20)
    val hourCounts = hourStarts.map { startHour ->
      val label = "${startHour}:00"
      val c = records.count { rec ->
        val rc = Calendar.getInstance().apply { timeInMillis = rec.timestampMillis }
        val h = rc.get(Calendar.HOUR_OF_DAY)
        h in startHour until (startHour + 3)
      }
      label to c.toFloat()
    }
    val maxPeak = hourCounts.maxOfOrNull { it.second }?.coerceAtLeast(1f) ?: 1f
    val normalizedPeaks = hourCounts.map { (lbl, cnt) -> lbl to (cnt / maxPeak) }

    return CallAnalyticsSummary(
      totalCalls = total,
      avgDurationSeconds = avgDur,
      incomingCount = incoming,
      outgoingCount = outgoing,
      missedCount = missed,
      dailyVolumes = dailyBuckets,
      peakHours = normalizedPeaks
    )
  }

  override fun onCleared() {
    super.onCleared()
    phoneStateReceiver?.let { runCatching { appContext.unregisterReceiver(it) } }
    phoneStateReceiver = null
    meshEngine.shutdown()
    bluetoothEngine.shutdown()
  }
}
