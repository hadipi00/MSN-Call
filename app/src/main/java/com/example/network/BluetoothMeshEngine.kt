package com.example.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.example.data.*
import com.example.telecom.LocalDeviceInspector
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentHashMap

class BluetoothMeshEngine(
  private val context: Context,
  private val localDeviceProvider: () -> Device,
  private val localContactsProvider: () -> List<ContactItem>,
  private val onRemoteCommand: (cmd: String, phoneNumber: String, contactName: String, body: String, subId: Int) -> Boolean,
  private val onForwardedCallAlert: (ForwardedCallAlert) -> Unit,
  private val onPeerConnected: (Device) -> Unit
) {
  companion object {
    val CONTROL_UUID: UUID = UUID.fromString("8a9e6d34-7b2f-4c4e-9c83-2d5f71a0b312")
    const val SERVICE_NAME = "MSNCallMeshBT"
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
  private val btAdapter: BluetoothAdapter? = btManager?.adapter

  private var serverSocket: BluetoothServerSocket? = null
  private var serverJob: Job? = null
  private var receiverRegistered = false
  @Volatile private var pendingBondAddress: String? = null

  private val _isBluetoothSupported = MutableStateFlow(btAdapter != null)
  val isBluetoothSupported: StateFlow<Boolean> = _isBluetoothSupported.asStateFlow()

  private val _isBluetoothEnabled = MutableStateFlow(btAdapter?.isEnabled == true)
  val isBluetoothEnabled: StateFlow<Boolean> = _isBluetoothEnabled.asStateFlow()

  private val _isScanning = MutableStateFlow(false)
  val isBluetoothScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

  private val _candidates = MutableStateFlow<List<BluetoothPeerCandidate>>(emptyList())
  val bluetoothCandidates: StateFlow<List<BluetoothPeerCandidate>> = _candidates.asStateFlow()

  private val _connectedPeers = MutableStateFlow<Map<String, Device>>(emptyMap())
  val connectedBluetoothPeers: StateFlow<Map<String, Device>> = _connectedPeers.asStateFlow()

  private data class BtSession(
    val address: String,
    val socket: BluetoothSocket,
    val writer: PrintWriter,
    val writeMutex: Mutex = Mutex()
  )

  private val sessions = ConcurrentHashMap<String, BtSession>()
  private val pendingResponses = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()

  private val btReceiver = object : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(ctx: Context?, intent: Intent?) {
      when (intent?.action) {
        BluetoothAdapter.ACTION_STATE_CHANGED -> {
          val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
          val enabled = state == BluetoothAdapter.STATE_ON
          _isBluetoothEnabled.value = enabled
          if (enabled) {
            refreshStateAndEnsureServer()
          } else {
            stopServerAndSessions()
          }
        }
        BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
          _isScanning.value = true
        }
        BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
          _isScanning.value = false
        }
        BluetoothDevice.ACTION_FOUND -> {
          if (!LocalDeviceInspector.hasBluetoothConnectPermission(context)) return
          val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
          } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
          } ?: return
          val addr = device.address ?: return
          val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Bluetooth Device"
          val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
          upsertCandidate(
            BluetoothPeerCandidate(
              name = name,
              address = addr,
              isBonded = bonded,
              isConnected = sessions.containsKey(addr)
            )
          )
        }
        BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
          if (!LocalDeviceInspector.hasBluetoothConnectPermission(context)) return
          val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
          } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
          } ?: return
          val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
          if (bondState == BluetoothDevice.BOND_BONDED) {
            refreshBondedCandidates()
            val addr = device.address
            if (addr != null && addr == pendingBondAddress) {
              pendingBondAddress = null
              scope.launch { connectToDevice(addr) }
            }
          }
        }
      }
    }
  }

  fun start() {
    registerReceiverIfNeeded()
    refreshStateAndEnsureServer()
  }

  @SuppressLint("MissingPermission")
  fun refreshStateAndEnsureServer() {
    _isBluetoothSupported.value = btAdapter != null
    val enabled = btAdapter?.isEnabled == true
    _isBluetoothEnabled.value = enabled
    if (!enabled || !LocalDeviceInspector.hasBluetoothConnectPermission(context)) {
      return
    }
    refreshBondedCandidates()
    ensureServerStarted()
    BluetoothAudioEngine.startServer(context)
  }

  @SuppressLint("MissingPermission")
  fun refreshBondedCandidates() {
    val adapter = btAdapter ?: return
    if (!adapter.isEnabled || !LocalDeviceInspector.hasBluetoothConnectPermission(context)) {
      return
    }
    val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
    val bondedList = bonded.mapNotNull { dev ->
      val addr = dev.address ?: return@mapNotNull null
      val name = runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: addr
      BluetoothPeerCandidate(
        name = name,
        address = addr,
        isBonded = true,
        isConnected = sessions.containsKey(addr)
      )
    }
    _candidates.update { existing ->
      val byAddr = existing.associateBy { it.address }.toMutableMap()
      bondedList.forEach { byAddr[it.address] = it }
      byAddr.values.sortedWith(
        compareByDescending<BluetoothPeerCandidate> { it.isConnected }
          .thenByDescending { it.isBonded }
          .thenBy { it.name }
      )
    }
  }

  private fun upsertCandidate(candidate: BluetoothPeerCandidate) {
    _candidates.update { existing ->
      val byAddr = existing.associateBy { it.address }.toMutableMap()
      byAddr[candidate.address] = candidate
      byAddr.values.sortedWith(
        compareByDescending<BluetoothPeerCandidate> { it.isConnected }
          .thenByDescending { it.isBonded }
          .thenBy { it.name }
      )
    }
  }

  @SuppressLint("MissingPermission")
  fun startScan(): Boolean {
    val adapter = btAdapter ?: return false
    if (!adapter.isEnabled) return false
    if (!LocalDeviceInspector.hasBluetoothScanPermission(context)) return false
    refreshBondedCandidates()
    return runCatching {
      if (adapter.isDiscovering) {
        adapter.cancelDiscovery()
      }
      val started = adapter.startDiscovery()
      _isScanning.value = started
      started
    }.getOrDefault(false)
  }

  @SuppressLint("MissingPermission")
  fun stopScan() {
    val adapter = btAdapter ?: return
    if (!LocalDeviceInspector.hasBluetoothScanPermission(context)) return
    runCatching {
      if (adapter.isDiscovering) {
        adapter.cancelDiscovery()
      }
    }
    _isScanning.value = false
  }

  @SuppressLint("MissingPermission")
  private fun ensureServerStarted() {
    val adapter = btAdapter ?: return
    if (!adapter.isEnabled || !LocalDeviceInspector.hasBluetoothConnectPermission(context)) return
    if (serverJob?.isActive == true) return

    serverJob = scope.launch {
      try {
        val srv = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, CONTROL_UUID)
        serverSocket = srv
        while (isActive) {
          val socket = try {
            srv.accept()
          } catch (_: Throwable) {
            break
          }
          if (socket != null) {
            scope.launch {
              attachSession(socket, isInitiator = false)
            }
          }
        }
      } catch (_: Throwable) {
      }
    }
  }

  @SuppressLint("MissingPermission")
  suspend fun connectToDevice(address: String): Device? = withContext(Dispatchers.IO) {
    val adapter = btAdapter ?: return@withContext null
    if (!adapter.isEnabled || !LocalDeviceInspector.hasBluetoothConnectPermission(context)) {
      return@withContext null
    }
    if (address.isBlank()) return@withContext null

    // Reuse active session if already open
    sessions[address]?.let { existing ->
      if (existing.socket.isConnected) {
        val refreshed = querySessionTelemetry(existing)
        if (refreshed != null) return@withContext refreshed
      } else {
        closeSession(address)
      }
    }

    stopScan()

    val btDevice = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return@withContext null

    val socket = try {
      val s = btDevice.createRfcommSocketToServiceRecord(CONTROL_UUID)
      s.connect()
      s
    } catch (_: Throwable) {
      // Fallback: initiate OS pairing if not yet bonded, then auto-connect on BOND_BONDED
      if (runCatching { btDevice.bondState == BluetoothDevice.BOND_NONE }.getOrDefault(false)) {
        pendingBondAddress = address
        runCatching { btDevice.createBond() }
      }
      return@withContext null
    }

    attachSession(socket, isInitiator = true)
    return@withContext sessions[address]?.let { querySessionTelemetry(it) }
  }

  private fun attachSession(socket: BluetoothSocket, isInitiator: Boolean) {
    val addr = socket.remoteDevice?.address ?: return
    closeSession(addr)

    val writer = PrintWriter(socket.outputStream, true)
    val session = BtSession(address = addr, socket = socket, writer = writer)
    sessions[addr] = session

    _candidates.update { list ->
      list.map { if (it.address == addr) it.copy(isConnected = true, isBonded = true) else it }
    }

    scope.launch {
      if (!isInitiator) {
        // Proactively request initiator telemetry so both sides get peer Device info
        delay(200)
        querySessionTelemetry(session)
      }
    }

    scope.launch {
      try {
        val reader = BufferedReader(InputStreamReader(socket.inputStream))
        while (isActive && socket.isConnected) {
          val line = reader.readLine() ?: break
          val json = runCatching { JSONObject(line) }.getOrNull() ?: continue
          handleIncomingMessage(session, json)
        }
      } catch (_: Throwable) {
      } finally {
        closeSession(addr)
      }
    }
  }

  private suspend fun handleIncomingMessage(session: BtSession, json: JSONObject) {
    val replyTo = json.optString("replyTo")
    if (replyTo.isNotBlank()) {
      pendingResponses.remove(replyTo)?.complete(json)
      return
    }

    val cmd = json.optString("cmd")
    val reqId = json.optString("reqId")

    // If peer sent its own telemetry inside TELEMETRY_REQ, register it immediately
    json.optJSONObject("senderDevice")?.let { senderJson ->
      val peerDev = jsonToDevice(senderJson, session.address)
      _connectedPeers.update { it + (session.address to peerDev) }
      onPeerConnected(peerDev)
    }

    when (cmd) {
      "TELEMETRY_REQ" -> {
        val reply = deviceToJson(localDeviceProvider())
        reply.put("ok", true)
        reply.put("replyTo", reqId)
        sendRaw(session, reply)
      }
      "SYNC_CONTACTS_REQ" -> {
        val arr = JSONArray()
        val localId = localDeviceProvider().id
        localContactsProvider().take(250).forEach { c ->
          arr.put(
            JSONObject()
              .put("id", c.id)
              .put("name", c.name)
              .put("phoneNumber", c.phoneNumber)
              .put("group", c.group)
              .put("callingDeviceId", localId)
          )
        }
        sendRaw(
          session,
          JSONObject()
            .put("replyTo", reqId)
            .put("ok", true)
            .put("contacts", arr)
        )
      }
      "FORWARD_CALL_ALERT" -> {
        val alert = ForwardedCallAlert(
          phoneNumber = json.optString("phoneNumber"),
          contactName = json.optString("contactName"),
          simSlot = json.optInt("simSlot", 1),
          simCarrier = json.optString("simCarrier", "SIM"),
          sourceDeviceName = json.optString("sourceDeviceName", "Bluetooth Peer"),
          sourceBluetoothAddress = session.address
        )
        onForwardedCallAlert(alert)
        if (reqId.isNotBlank()) {
          sendRaw(session, JSONObject().put("replyTo", reqId).put("ok", true))
        }
      }
      "REMOTE_CALL", "REMOTE_SMS" -> {
        val number = json.optString("phoneNumber")
        val contactName = json.optString("contactName", number)
        val body = json.optString("body", "")
        val subId = json.optInt("subscriptionId", -1)
        val ok = onRemoteCommand(cmd, number, contactName, body, subId)
        if (reqId.isNotBlank()) {
          sendRaw(session, JSONObject().put("replyTo", reqId).put("ok", ok))
        }
      }
      "BT_AUDIO_HANGUP" -> {
        BluetoothAudioEngine.stopStream(notifyPeer = false)
        if (reqId.isNotBlank()) {
          sendRaw(session, JSONObject().put("replyTo", reqId).put("ok", true))
        }
      }
    }
  }

  private suspend fun sendRaw(session: BtSession, payload: JSONObject) {
    session.writeMutex.withLock {
      runCatching {
        session.writer.println(payload.toString())
        session.writer.flush()
      }
    }
  }

  private suspend fun sendRequest(session: BtSession, payload: JSONObject, timeoutMs: Long = 3500L): JSONObject? {
    val reqId = UUID.randomUUID().toString()
    val deferred = CompletableDeferred<JSONObject>()
    pendingResponses[reqId] = deferred
    payload.put("reqId", reqId)
    sendRaw(session, payload)
    return try {
      withTimeoutOrNull(timeoutMs) { deferred.await() }
    } finally {
      pendingResponses.remove(reqId)
    }
  }

  private suspend fun ensureSession(address: String): BtSession? {
    if (address.isBlank()) return null
    val existing = sessions[address]
    if (existing != null && existing.socket.isConnected) return existing
    connectToDevice(address)
    return sessions[address]?.takeIf { it.socket.isConnected }
  }

  private suspend fun querySessionTelemetry(session: BtSession): Device? {
    val payload = JSONObject()
      .put("cmd", "TELEMETRY_REQ")
      .put("senderDevice", deviceToJson(localDeviceProvider()))
    val resp = sendRequest(session, payload) ?: return null
    if (!resp.optBoolean("ok", false)) return null
    val peerDev = jsonToDevice(resp, session.address)
    _connectedPeers.update { it + (session.address to peerDev) }
    onPeerConnected(peerDev)
    return peerDev
  }

  suspend fun fetchPeerContacts(device: Device): List<ContactItem> = withContext(Dispatchers.IO) {
    val session = ensureSession(device.bluetoothAddress) ?: return@withContext emptyList()
    val resp = sendRequest(session, JSONObject().put("cmd", "SYNC_CONTACTS_REQ"), 4500L) ?: return@withContext emptyList()
    val arr = resp.optJSONArray("contacts") ?: JSONArray()
    buildList {
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        add(
          ContactItem(
            id = "bt_${device.id}_${o.optString("id", i.toString())}",
            name = o.optString("name", o.optString("phoneNumber")),
            phoneNumber = o.optString("phoneNumber"),
            email = "",
            group = o.optString("group", "Synced"),
            callingDeviceId = device.id
          )
        )
      }
    }
  }

  suspend fun pushForwardedCallAlert(device: Device, alert: ForwardedCallAlert): Boolean = withContext(Dispatchers.IO) {
    val session = ensureSession(device.bluetoothAddress) ?: return@withContext false
    val payload = JSONObject()
      .put("cmd", "FORWARD_CALL_ALERT")
      .put("phoneNumber", alert.phoneNumber)
      .put("contactName", alert.contactName)
      .put("simSlot", alert.simSlot)
      .put("simCarrier", alert.simCarrier)
      .put("sourceDeviceName", alert.sourceDeviceName)
    val resp = sendRequest(session, payload)
    resp?.optBoolean("ok", false) ?: false
  }

  suspend fun sendRemoteCommand(
    device: Device,
    cmd: String,
    phoneNumber: String,
    contactName: String = "",
    body: String = "",
    subscriptionId: Int = -1
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val session = ensureSession(device.bluetoothAddress)
      ?: return@withContext Result.failure(IllegalStateException("Bluetooth peer unavailable"))
    val payload = JSONObject()
      .put("cmd", cmd)
      .put("phoneNumber", phoneNumber)
      .put("contactName", contactName)
      .put("body", body)
      .put("subscriptionId", subscriptionId)
    val resp = sendRequest(session, payload)
    val ok = resp?.optBoolean("ok", false) ?: false
    if (ok) Result.success(Unit) else Result.failure(IllegalStateException("Bluetooth peer rejected $cmd"))
  }

  fun sendAudioHangup(address: String) {
    val session = sessions[address] ?: return
    scope.launch {
      sendRaw(session, JSONObject().put("cmd", "BT_AUDIO_HANGUP"))
    }
  }

  fun isPeerConnected(address: String): Boolean {
    return address.isNotBlank() && sessions[address]?.socket?.isConnected == true
  }

  fun disconnectPeer(address: String) {
    closeSession(address)
  }

  private fun closeSession(address: String) {
    sessions.remove(address)?.let { s ->
      runCatching { s.writer.close() }
      runCatching { s.socket.close() }
    }
    _connectedPeers.update { it - address }
    _candidates.update { list ->
      list.map { if (it.address == address) it.copy(isConnected = false) else it }
    }
  }

  private fun stopServerAndSessions() {
    serverJob?.cancel()
    serverJob = null
    runCatching { serverSocket?.close() }
    serverSocket = null
    sessions.keys.toList().forEach { closeSession(it) }
    BluetoothAudioEngine.stopAll()
  }

  private fun registerReceiverIfNeeded() {
    if (receiverRegistered) return
    val filter = IntentFilter().apply {
      addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
      addAction(BluetoothDevice.ACTION_FOUND)
      addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
      addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
      addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      context.registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED)
    } else {
      context.registerReceiver(btReceiver, filter)
    }
    receiverRegistered = true
  }

  private fun deviceToJson(d: Device): JSONObject {
    val simsArr = JSONArray()
    d.simCards.forEach { s ->
      simsArr.put(
        JSONObject()
          .put("id", s.id)
          .put("carrierName", s.carrierName)
          .put("phoneNumber", s.phoneNumber)
          .put("signalStrength", s.signalStrength)
          .put("slotIndex", s.slotIndex)
          .put("subscriptionId", s.subscriptionId)
      )
    }
    return JSONObject()
      .put("id", d.id)
      .put("name", d.name)
      .put("model", d.model)
      .put("role", d.role.name)
      .put("batteryLevel", d.batteryLevel)
      .put("isCharging", d.isCharging)
      .put("networkType", d.networkType)
      .put("audioRxCompatible", d.audioRxCompatible)
      .put("audioTxCompatible", d.audioTxCompatible)
      .put("groupName", d.groupName)
      .put("androidVersion", d.androidVersion)
      .put("manufacturer", d.manufacturer)
      .put("ipAddress", d.ipAddress)
      .put("port", d.port)
      .put("simForwardingMode", d.simForwardingMode.name)
      .put("simCards", simsArr)
  }

  private fun jsonToDevice(json: JSONObject, btAddress: String): Device {
    val simsJson = json.optJSONArray("simCards") ?: JSONArray()
    val sims = buildList {
      for (i in 0 until simsJson.length()) {
        val o = simsJson.optJSONObject(i) ?: continue
        add(
          SimCard(
            id = o.optString("id", "sim_$i"),
            carrierName = o.optString("carrierName", "SIM ${i + 1}"),
            phoneNumber = o.optString("phoneNumber", ""),
            signalStrength = o.optInt("signalStrength", 3),
            slotIndex = o.optInt("slotIndex", i + 1),
            subscriptionId = o.optInt("subscriptionId", -1)
          )
        )
      }
    }
    val roleStr = json.optString("role", DeviceRole.COMPANION.name)
    val role = runCatching { DeviceRole.valueOf(roleStr) }.getOrDefault(
      if (sims.isNotEmpty()) DeviceRole.PRIMARY else DeviceRole.COMPANION
    )
    val fwdMode = runCatching {
      SimForwardingMode.valueOf(json.optString("simForwardingMode", SimForwardingMode.BOTH_SIMS.name))
    }.getOrDefault(SimForwardingMode.BOTH_SIMS)
    val nowLabel = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    val remoteIp = json.optString("ipAddress", "")
    val remotePort = json.optInt("port", 0)
    val transport = if (remoteIp.isNotBlank() && remoteIp != "0.0.0.0" && remotePort > 0) {
      ConnectionTransport.HYBRID
    } else {
      ConnectionTransport.BLUETOOTH
    }

    return Device(
      id = json.optString("id", "bt_${btAddress.replace(":", "")}"),
      name = json.optString("name", "Bluetooth Phone"),
      model = json.optString("model", "Android"),
      role = role,
      status = DeviceStatus.CONNECTED,
      batteryLevel = json.optInt("batteryLevel", 100),
      isCharging = json.optBoolean("isCharging", false),
      simCards = sims,
      networkType = "Bluetooth",
      audioRxCompatible = json.optBoolean("audioRxCompatible", true),
      audioTxCompatible = json.optBoolean("audioTxCompatible", true),
      lastSyncTime = nowLabel,
      groupName = json.optString("groupName", "Home"),
      androidVersion = json.optString("androidVersion", "Android"),
      manufacturer = json.optString("manufacturer", "Android"),
      ipAddress = remoteIp,
      port = remotePort,
      bluetoothAddress = btAddress,
      transport = transport,
      isPreferredCalling = false,
      permissionsGranted = true,
      isLocalDevice = false,
      simForwardingMode = fwdMode
    )
  }

  fun shutdown() {
    stopScan()
    stopServerAndSessions()
    if (receiverRegistered) {
      runCatching { context.unregisterReceiver(btReceiver) }
      receiverRegistered = false
    }
    scope.cancel()
  }
}
