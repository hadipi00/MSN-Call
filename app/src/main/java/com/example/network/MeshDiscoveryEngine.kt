package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.*

class MeshDiscoveryEngine(
  private val context: Context,
  private val localDeviceProvider: () -> Device,
  private val localContactsProvider: () -> List<ContactItem>,
  private val onRemoteCommand: (cmd: String, phoneNumber: String, contactName: String, body: String, subId: Int) -> Boolean,
  private val onForwardedCallAlert: (ForwardedCallAlert) -> Unit,
  private val onWebRtcSignal: (cmd: String, payload: JSONObject) -> Unit
) {
  companion object {
    const val SERVICE_TYPE = "_msncall._tcp."
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
  private var multicastLock: WifiManager.MulticastLock? = null

  private var serverSocket: ServerSocket? = null
  private var registrationListener: NsdManager.RegistrationListener? = null
  private var discoveryListener: NsdManager.DiscoveryListener? = null

  private val _listenPort = MutableStateFlow(0)
  val listenPort: StateFlow<Int> = _listenPort.asStateFlow()

  private val _isScanning = MutableStateFlow(false)
  val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

  private val _discoveredPeers = MutableStateFlow<List<Device>>(emptyList())
  val discoveredPeers: StateFlow<List<Device>> = _discoveredPeers.asStateFlow()

  private val resolvingServices = Collections.synchronizedSet(mutableSetOf<String>())
  private var registeredServiceName: String = ""

  fun start() {
    if (serverSocket != null) return
    scope.launch {
      try {
        val ss = ServerSocket(0)
        serverSocket = ss
        _listenPort.value = ss.localPort
        registerNsdService(ss.localPort)
        startDiscovery()
        acceptLoop(ss)
      } catch (_: Throwable) {
      }
    }
  }

  fun refreshScan() {
    scope.launch {
      stopDiscovery()
      delay(250)
      startDiscovery()
    }
  }

  private fun acceptLoop(ss: ServerSocket) {
    while (!ss.isClosed) {
      try {
        val client = ss.accept()
        scope.launch { handleIncomingClient(client) }
      } catch (_: Throwable) {
        if (ss.isClosed) break
      }
    }
  }

  private fun handleIncomingClient(socket: Socket) {
    socket.use { s ->
      s.soTimeout = 4500
      val reader = BufferedReader(InputStreamReader(s.getInputStream()))
      val writer = PrintWriter(s.getOutputStream(), true)
      val line = reader.readLine() ?: return
      val req = runCatching { JSONObject(line) }.getOrNull() ?: return
      val cmd = req.optString("cmd")

      when (cmd) {
        "TELEMETRY", "PAIR" -> {
          val reply = deviceToJson(localDeviceProvider())
          reply.put("ok", true)
          writer.println(reply.toString())
        }
        "SYNC_CONTACTS" -> {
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
          writer.println(JSONObject().put("ok", true).put("contacts", arr).toString())
        }
        "FORWARD_CALL_ALERT" -> {
          val alert = ForwardedCallAlert(
            phoneNumber = req.optString("phoneNumber"),
            contactName = req.optString("contactName"),
            simSlot = req.optInt("simSlot", 1),
            simCarrier = req.optString("simCarrier", "SIM"),
            sourceDeviceName = req.optString("sourceDeviceName", "Primary Device"),
            sourceIp = req.optString("sourceIp", ""),
            sourcePort = req.optInt("sourcePort", 0)
          )
          onForwardedCallAlert(alert)
          writer.println(JSONObject().put("ok", true).toString())
        }
        "WEBRTC_OFFER", "WEBRTC_ANSWER", "WEBRTC_ICE", "WEBRTC_HANGUP" -> {
          onWebRtcSignal(cmd, req)
          writer.println(JSONObject().put("ok", true).toString())
        }
        "REMOTE_CALL" -> {
          val number = req.optString("phoneNumber")
          val contactName = req.optString("contactName", number)
          val subId = req.optInt("subscriptionId", -1)
          val ok = onRemoteCommand("REMOTE_CALL", number, contactName, "", subId)
          writer.println(JSONObject().put("ok", ok).toString())
        }
        "REMOTE_SMS" -> {
          val number = req.optString("phoneNumber")
          val contactName = req.optString("contactName", number)
          val body = req.optString("body")
          val subId = req.optInt("subscriptionId", -1)
          val ok = onRemoteCommand("REMOTE_SMS", number, contactName, body, subId)
          writer.println(JSONObject().put("ok", ok).toString())
        }
        else -> {
          writer.println(JSONObject().put("ok", false).put("error", "Unknown command").toString())
        }
      }
    }
  }

  private fun registerNsdService(port: Int) {
    val mgr = nsdManager ?: return
    val local = localDeviceProvider()
    val serviceName = "MSNCall-${local.id.takeLast(5)}"
    registeredServiceName = serviceName

    val serviceInfo = NsdServiceInfo().apply {
      this.serviceName = serviceName
      this.serviceType = SERVICE_TYPE
      this.port = port
    }

    val listener = object : NsdManager.RegistrationListener {
      override fun onServiceRegistered(info: NsdServiceInfo) {
        registeredServiceName = info.serviceName
      }
      override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
      override fun onServiceUnregistered(arg0: NsdServiceInfo) {}
      override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
    }
    registrationListener = listener
    runCatching {
      mgr.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
    }
  }

  private fun startDiscovery() {
    val mgr = nsdManager ?: return
    if (_isScanning.value) return
    acquireMulticastLock()
    _isScanning.value = true

    val listener = object : NsdManager.DiscoveryListener {
      override fun onDiscoveryStarted(regType: String) {
        _isScanning.value = true
      }

      override fun onServiceFound(service: NsdServiceInfo) {
        if (!service.serviceType.contains("_msncall")) return
        if (service.serviceName == registeredServiceName) return
        if (!resolvingServices.add(service.serviceName)) return

        resolvePeerService(mgr, service)
      }

      override fun onServiceLost(service: NsdServiceInfo) {
        resolvingServices.remove(service.serviceName)
      }

      override fun onDiscoveryStopped(serviceType: String) {
        _isScanning.value = false
      }

      override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
        _isScanning.value = false
        runCatching { mgr.stopServiceDiscovery(this) }
      }

      override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
        _isScanning.value = false
      }
    }
    discoveryListener = listener
    runCatching {
      mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }.onFailure {
      _isScanning.value = false
    }
  }

  @Suppress("DEPRECATION")
  private fun resolvePeerService(mgr: NsdManager, service: NsdServiceInfo) {
    mgr.resolveService(service, object : NsdManager.ResolveListener {
      override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
        resolvingServices.remove(serviceInfo.serviceName)
      }

      override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
        resolvingServices.remove(serviceInfo.serviceName)
        val host = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
          serviceInfo.hostAddresses.firstOrNull()?.hostAddress
        } else {
          serviceInfo.host?.hostAddress
        } ?: return
        val port = serviceInfo.port
        if (port <= 0) return

        scope.launch {
          val peer = queryPeerTelemetry(host, port)
          if (peer != null && peer.id != localDeviceProvider().id) {
            _discoveredPeers.update { current ->
              (current.filterNot { it.id == peer.id } + peer)
            }
          }
        }
      }
    })
  }

  suspend fun queryPeerTelemetry(ip: String, port: Int): Device? = withContext(Dispatchers.IO) {
    return@withContext try {
      Socket().use { socket ->
        socket.connect(InetSocketAddress(ip, port), 2500)
        socket.soTimeout = 2500
        val writer = PrintWriter(socket.getOutputStream(), true)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        writer.println(JSONObject().put("cmd", "TELEMETRY").toString())
        val resp = reader.readLine() ?: return@withContext null
        val json = JSONObject(resp)
        jsonToDevice(json, ip, port)
      }
    } catch (_: Throwable) {
      null
    }
  }

  suspend fun fetchPeerContacts(device: Device): List<ContactItem> = withContext(Dispatchers.IO) {
    if (device.ipAddress.isBlank() || device.port <= 0) return@withContext emptyList()
    return@withContext try {
      Socket().use { socket ->
        socket.connect(InetSocketAddress(device.ipAddress, device.port), 3000)
        socket.soTimeout = 3500
        val writer = PrintWriter(socket.getOutputStream(), true)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        writer.println(JSONObject().put("cmd", "SYNC_CONTACTS").toString())
        val resp = reader.readLine() ?: return@withContext emptyList()
        val json = JSONObject(resp)
        val arr = json.optJSONArray("contacts") ?: JSONArray()
        buildList {
          for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
              ContactItem(
                id = "remote_${device.id}_${o.optString("id", i.toString())}",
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
    } catch (_: Throwable) {
      emptyList()
    }
  }

  suspend fun pushForwardedCallAlert(device: Device, alert: ForwardedCallAlert): Boolean = withContext(Dispatchers.IO) {
    if (device.ipAddress.isBlank() || device.port <= 0) return@withContext false
    return@withContext try {
      Socket().use { socket ->
        socket.connect(InetSocketAddress(device.ipAddress, device.port), 2500)
        socket.soTimeout = 2500
        val writer = PrintWriter(socket.getOutputStream(), true)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        val payload = JSONObject()
          .put("cmd", "FORWARD_CALL_ALERT")
          .put("phoneNumber", alert.phoneNumber)
          .put("contactName", alert.contactName)
          .put("simSlot", alert.simSlot)
          .put("simCarrier", alert.simCarrier)
          .put("sourceDeviceName", alert.sourceDeviceName)
          .put("sourceIp", alert.sourceIp)
          .put("sourcePort", alert.sourcePort)
        writer.println(payload.toString())
        val resp = reader.readLine()
        resp?.let { runCatching { JSONObject(it).optBoolean("ok", false) }.getOrDefault(false) } ?: false
      }
    } catch (_: Throwable) {
      false
    }
  }

  suspend fun sendWebRtcSignal(ip: String, port: Int, payload: JSONObject): Boolean = withContext(Dispatchers.IO) {
    if (ip.isBlank() || port <= 0) return@withContext false
    return@withContext try {
      Socket().use { socket ->
        socket.connect(InetSocketAddress(ip, port), 2500)
        socket.soTimeout = 2500
        val writer = PrintWriter(socket.getOutputStream(), true)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        writer.println(payload.toString())
        val resp = reader.readLine()
        resp?.let { runCatching { JSONObject(it).optBoolean("ok", false) }.getOrDefault(false) } ?: false
      }
    } catch (_: Throwable) {
      false
    }
  }

  suspend fun sendRemoteCommand(
    device: Device,
    cmd: String,
    phoneNumber: String,
    contactName: String = "",
    body: String = "",
    subscriptionId: Int = -1
  ): Result<Unit> = withContext(Dispatchers.IO) {
    if (device.ipAddress.isBlank() || device.port <= 0) {
      return@withContext Result.failure(IllegalStateException("Device has no active mesh socket"))
    }
    return@withContext try {
      Socket().use { socket ->
        socket.connect(InetSocketAddress(device.ipAddress, device.port), 3000)
        socket.soTimeout = 3000
        val writer = PrintWriter(socket.getOutputStream(), true)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        val payload = JSONObject()
          .put("cmd", cmd)
          .put("phoneNumber", phoneNumber)
          .put("contactName", contactName)
          .put("body", body)
          .put("subscriptionId", subscriptionId)
        writer.println(payload.toString())
        val resp = reader.readLine()
        val ok = resp?.let { runCatching { JSONObject(it).optBoolean("ok", false) }.getOrDefault(false) } ?: false
        if (ok) Result.success(Unit) else Result.failure(IllegalStateException("Remote peer rejected $cmd"))
      }
    } catch (e: Throwable) {
      Result.failure(e)
    }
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
      .put("simForwardingMode", d.simForwardingMode.name)
      .put("simCards", simsArr)
  }

  private fun jsonToDevice(json: JSONObject, ip: String, port: Int): Device {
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

    return Device(
      id = json.optString("id", "peer_${ip.replace(".", "_")}"),
      name = json.optString("name", "Android Device"),
      model = json.optString("model", "Unknown"),
      role = role,
      status = DeviceStatus.CONNECTED,
      batteryLevel = json.optInt("batteryLevel", 100),
      isCharging = json.optBoolean("isCharging", false),
      simCards = sims,
      networkType = json.optString("networkType", "Wi-Fi"),
      audioRxCompatible = json.optBoolean("audioRxCompatible", true),
      audioTxCompatible = json.optBoolean("audioTxCompatible", true),
      lastSyncTime = nowLabel,
      groupName = json.optString("groupName", "Home"),
      androidVersion = json.optString("androidVersion", "Android"),
      manufacturer = json.optString("manufacturer", "Android"),
      ipAddress = ip,
      port = port,
      isPreferredCalling = false,
      permissionsGranted = true,
      isLocalDevice = false,
      simForwardingMode = fwdMode
    )
  }

  private fun acquireMulticastLock() {
    try {
      val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
      if (multicastLock == null && wm != null) {
        multicastLock = wm.createMulticastLock("MsnCallMeshLock").apply {
          setReferenceCounted(false)
          acquire()
        }
      }
    } catch (_: Throwable) {
    }
  }

  private fun stopDiscovery() {
    val mgr = nsdManager ?: return
    discoveryListener?.let { listener ->
      runCatching { mgr.stopServiceDiscovery(listener) }
    }
    discoveryListener = null
    _isScanning.value = false
  }

  fun shutdown() {
    stopDiscovery()
    val mgr = nsdManager
    registrationListener?.let { listener ->
      runCatching { mgr?.unregisterService(listener) }
    }
    registrationListener = null
    runCatching { multicastLock?.release() }
    multicastLock = null
    runCatching { serverSocket?.close() }
    serverSocket = null
    scope.cancel()
  }
}
