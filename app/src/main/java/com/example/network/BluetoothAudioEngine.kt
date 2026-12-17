package com.example.network

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.Device
import com.example.data.WebRtcStreamInfo
import com.example.data.WebRtcStreamState
import com.example.service.WebRtcAudioService
import com.example.telecom.LocalDeviceInspector
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

object BluetoothAudioEngine {

  val AUDIO_UUID: UUID = UUID.fromString("9b2c1f80-4e1a-4b92-a7d3-6c8f10e59421")
  private const val SAMPLE_RATE = 16000
  private const val FRAME_BYTES = 640 // 20ms at 16kHz 16-bit mono

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private var appContext: Context? = null
  private var localDeviceProvider: (() -> Device)? = null
  private var hangupNotifier: ((String) -> Unit)? = null

  private var serverSocket: BluetoothServerSocket? = null
  private var serverJob: Job? = null
  private var activeSocket: BluetoothSocket? = null
  private var streamJob: Job? = null
  @Volatile private var activePeerAddress: String = ""
  @Volatile private var isMutedFlag: Boolean = false

  private val _streamInfo = MutableStateFlow(WebRtcStreamInfo(transportLabel = "Bluetooth"))
  val streamInfo: StateFlow<WebRtcStreamInfo> = _streamInfo.asStateFlow()

  fun configure(
    context: Context,
    localDeviceProvider: () -> Device,
    hangupNotifier: (String) -> Unit
  ) {
    this.appContext = context.applicationContext
    this.localDeviceProvider = localDeviceProvider
    this.hangupNotifier = hangupNotifier
  }

  @SuppressLint("MissingPermission")
  fun startServer(context: Context) {
    val ctx = context.applicationContext
    this.appContext = ctx
    if (!LocalDeviceInspector.hasBluetoothConnectPermission(ctx)) return
    val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = bm?.adapter ?: return
    if (!adapter.isEnabled || serverJob?.isActive == true) return

    serverJob = scope.launch {
      try {
        val srv = adapter.listenUsingRfcommWithServiceRecord("MSNCallAudioBT", AUDIO_UUID)
        serverSocket = srv
        while (isActive) {
          val client = try {
            srv.accept()
          } catch (_: Throwable) {
            break
          }
          if (client != null) {
            handleIncomingAudioSocket(ctx, client)
          }
        }
      } catch (_: Throwable) {
      }
    }
  }

  @SuppressLint("MissingPermission")
  fun startOutgoingAudio(
    peer: Device,
    simSlot: Int,
    simCarrier: String,
    contactName: String,
    phoneNumber: String
  ) {
    val ctx = appContext ?: return
    if (peer.bluetoothAddress.isBlank()) {
      _streamInfo.value = WebRtcStreamInfo(
        state = WebRtcStreamState.ERROR,
        iceStatus = "Bluetooth address missing",
        transportLabel = "Bluetooth"
      )
      return
    }
    if (!LocalDeviceInspector.hasBluetoothConnectPermission(ctx)) {
      _streamInfo.value = WebRtcStreamInfo(
        state = WebRtcStreamState.ERROR,
        iceStatus = "Bluetooth permission required",
        transportLabel = "Bluetooth"
      )
      return
    }
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      _streamInfo.value = WebRtcStreamInfo(
        state = WebRtcStreamState.ERROR,
        iceStatus = "Microphone permission required",
        transportLabel = "Bluetooth"
      )
      return
    }

    scope.launch {
      cleanupStreamOnly()
      activePeerAddress = peer.bluetoothAddress

      _streamInfo.value = WebRtcStreamInfo(
        state = WebRtcStreamState.CONNECTING,
        peerDeviceId = peer.id,
        peerName = peer.name,
        peerIp = peer.bluetoothAddress,
        simSlot = simSlot,
        simCarrier = simCarrier,
        contactName = contactName,
        phoneNumber = phoneNumber,
        iceStatus = "BT_RFCOMM_CONNECTING",
        transportLabel = "Bluetooth"
      )

      val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
      val adapter = bm?.adapter
      val btDev = runCatching { adapter?.getRemoteDevice(peer.bluetoothAddress) }.getOrNull()
      if (btDev == null) {
        _streamInfo.update { it.copy(state = WebRtcStreamState.ERROR, iceStatus = "Device unreachable") }
        return@launch
      }

      val socket = try {
        runCatching { adapter?.cancelDiscovery() }
        val s = btDev.createRfcommSocketToServiceRecord(AUDIO_UUID)
        s.connect()
        s
      } catch (_: Throwable) {
        _streamInfo.update { it.copy(state = WebRtcStreamState.ERROR, iceStatus = "BT Audio connect failed") }
        return@launch
      }

      val localName = localDeviceProvider?.invoke()?.name ?: "MSN Device"
      val header = JSONObject()
        .put("fromName", localName)
        .put("simSlot", simSlot)
        .put("simCarrier", simCarrier)
        .put("contactName", contactName)
        .put("phoneNumber", phoneNumber)
        .toString() + "\n"
      runCatching {
        socket.outputStream.write(header.toByteArray(Charsets.UTF_8))
        socket.outputStream.flush()
      }

      runBidirectionalAudio(
        context = ctx,
        socket = socket,
        peerName = peer.name,
        peerAddress = peer.bluetoothAddress,
        simSlot = simSlot,
        simCarrier = simCarrier,
        contactName = contactName,
        phoneNumber = phoneNumber
      )
    }
  }

  private fun handleIncomingAudioSocket(context: Context, socket: BluetoothSocket) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      runCatching { socket.close() }
      return
    }
    scope.launch {
      cleanupStreamOnly()
      val addr = socket.remoteDevice?.address.orEmpty()
      activePeerAddress = addr

      val headerLine = readLineFromStream(socket.inputStream)
      val header = runCatching { JSONObject(headerLine) }.getOrNull()
      val peerName = header?.optString("fromName")?.ifBlank { null } ?: addr.ifBlank { "Bluetooth Peer" }
      val simSlot = header?.optInt("simSlot", 1) ?: 1
      val simCarrier = header?.optString("simCarrier", "SIM $simSlot") ?: "SIM $simSlot"
      val contactName = header?.optString("contactName", "") ?: ""
      val phoneNumber = header?.optString("phoneNumber", "") ?: ""

      runBidirectionalAudio(
        context = context,
        socket = socket,
        peerName = peerName,
        peerAddress = addr,
        simSlot = simSlot,
        simCarrier = simCarrier,
        contactName = contactName,
        phoneNumber = phoneNumber
      )
    }
  }

  private fun readLineFromStream(input: InputStream): String {
    val sb = StringBuilder()
    while (sb.length < 2048) {
      val b = input.read()
      if (b == -1 || b == '\n'.code) break
      if (b != '\r'.code) sb.append(b.toChar())
    }
    return sb.toString()
  }

  @SuppressLint("MissingPermission")
  private fun runBidirectionalAudio(
    context: Context,
    socket: BluetoothSocket,
    peerName: String,
    peerAddress: String,
    simSlot: Int,
    simCarrier: String,
    contactName: String,
    phoneNumber: String
  ) {
    activeSocket = socket
    isMutedFlag = false
    configureAudioMode(context, speakerOn = false)
    startForegroundAudioService(context, peerName, contactName.ifBlank { phoneNumber })

    _streamInfo.value = WebRtcStreamInfo(
      state = WebRtcStreamState.STREAMING,
      peerDeviceId = peerAddress,
      peerName = peerName,
      peerIp = peerAddress,
      simSlot = simSlot,
      simCarrier = simCarrier,
      contactName = contactName,
      phoneNumber = phoneNumber,
      isMuted = false,
      isSpeakerOn = false,
      iceStatus = "BT_PCM_ACTIVE",
      transportLabel = "Bluetooth"
    )

    streamJob = scope.launch {
      val minRecBuf = AudioRecord.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT
      ).coerceAtLeast(FRAME_BYTES * 4)

      val minPlayBuf = AudioTrack.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT
      ).coerceAtLeast(FRAME_BYTES * 4)

      val recorder = runCatching {
        AudioRecord(
          MediaRecorder.AudioSource.VOICE_COMMUNICATION,
          SAMPLE_RATE,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
          minRecBuf
        )
      }.getOrNull()

      var aec: AcousticEchoCanceler? = null
      var ns: NoiseSuppressor? = null
      if (recorder != null && recorder.state == AudioRecord.STATE_INITIALIZED) {
        if (AcousticEchoCanceler.isAvailable()) {
          aec = runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
          ns = runCatching { NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
        }
      }

      val player = runCatching {
        AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setSampleRate(SAMPLE_RATE)
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setBufferSizeInBytes(minPlayBuf)
          .setTransferMode(AudioTrack.MODE_STREAM)
          .build()
      }.getOrNull()

      try {
        recorder?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }?.startRecording()
        player?.takeIf { it.state == AudioTrack.STATE_INITIALIZED }?.play()

        val txJob = launch {
          val buf = ByteArray(FRAME_BYTES)
          val out: OutputStream = socket.outputStream
          while (isActive && socket.isConnected) {
            val read = recorder?.read(buf, 0, buf.size) ?: -1
            if (read > 0) {
              if (isMutedFlag) {
                buf.fill(0, 0, read)
              }
              out.write(buf, 0, read)
            } else {
              delay(10)
            }
          }
        }

        val rxJob = launch {
          val buf = ByteArray(FRAME_BYTES)
          val input: InputStream = socket.inputStream
          while (isActive && socket.isConnected) {
            val read = input.read(buf, 0, buf.size)
            if (read <= 0) break
            player?.write(buf, 0, read)
          }
        }

        rxJob.join()
        txJob.cancel()
      } catch (_: Throwable) {
      } finally {
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        runCatching { player?.stop() }
        runCatching { player?.release() }
        runCatching { socket.close() }
        if (activeSocket == socket) {
          activeSocket = null
          activePeerAddress = ""
          restoreAudioMode(context)
          runCatching { context.stopService(Intent(context, WebRtcAudioService::class.java)) }
          _streamInfo.value = WebRtcStreamInfo(state = WebRtcStreamState.IDLE, transportLabel = "Bluetooth")
        }
      }
    }
  }

  fun setMuted(muted: Boolean) {
    isMutedFlag = muted
    _streamInfo.update { it.copy(isMuted = muted) }
  }

  fun setSpeakerphone(speakerOn: Boolean) {
    appContext?.let { configureAudioMode(it, speakerOn) }
    _streamInfo.update { it.copy(isSpeakerOn = speakerOn) }
  }

  fun stopStream(notifyPeer: Boolean = true) {
    val addr = activePeerAddress
    if (notifyPeer && addr.isNotBlank()) {
      hangupNotifier?.invoke(addr)
    }
    scope.launch {
      cleanupStreamOnly()
      appContext?.let { ctx ->
        restoreAudioMode(ctx)
        runCatching { ctx.stopService(Intent(ctx, WebRtcAudioService::class.java)) }
      }
      _streamInfo.value = WebRtcStreamInfo(state = WebRtcStreamState.IDLE, transportLabel = "Bluetooth")
    }
  }

  fun stopAll() {
    stopStream(notifyPeer = false)
    serverJob?.cancel()
    serverJob = null
    runCatching { serverSocket?.close() }
    serverSocket = null
  }

  private fun cleanupStreamOnly() {
    streamJob?.cancel()
    streamJob = null
    runCatching { activeSocket?.close() }
    activeSocket = null
    activePeerAddress = ""
  }

  private fun configureAudioMode(context: Context, speakerOn: Boolean) {
    runCatching {
      val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      am.mode = AudioManager.MODE_IN_COMMUNICATION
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
    }
  }

  private fun restoreAudioMode(context: Context) {
    runCatching {
      val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      am.isMicrophoneMute = false
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        am.clearCommunicationDevice()
      } else {
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = false
      }
      am.mode = AudioManager.MODE_NORMAL
    }
  }

  private fun startForegroundAudioService(context: Context, peerName: String, callerLabel: String) {
    val intent = Intent(context, WebRtcAudioService::class.java).apply {
      putExtra(WebRtcAudioService.EXTRA_PEER_NAME, "$peerName (BT)")
      putExtra(WebRtcAudioService.EXTRA_CALLER_LABEL, callerLabel)
    }
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
    }
  }
}
