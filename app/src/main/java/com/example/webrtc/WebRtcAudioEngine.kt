package com.example.webrtc

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.*
import com.example.service.WebRtcAudioService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

object WebRtcAudioEngine {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  @Volatile
  private var isFactoryInitialized = false
  private var factory: PeerConnectionFactory? = null
  private var audioDeviceModule: JavaAudioDeviceModule? = null
  private var peerConnection: PeerConnection? = null
  private var audioSource: AudioSource? = null
  private var localAudioTrack: AudioTrack? = null

  private var appContext: Context? = null
  private var signalSender: (suspend (ip: String, port: Int, payload: JSONObject) -> Boolean)? = null
  private var localDeviceProvider: (() -> Device)? = null

  private var activePeerIp: String = ""
  private var activePeerPort: Int = 0
  private var remoteDescSet = false
  private val pendingRemoteIce = mutableListOf<IceCandidate>()

  private val _streamInfo = MutableStateFlow(WebRtcStreamInfo())
  val streamInfo: StateFlow<WebRtcStreamInfo> = _streamInfo.asStateFlow()

  fun configure(
    context: Context,
    localDeviceProvider: () -> Device,
    signalSender: suspend (ip: String, port: Int, payload: JSONObject) -> Boolean
  ) {
    this.appContext = context.applicationContext
    this.localDeviceProvider = localDeviceProvider
    this.signalSender = signalSender
  }

  @Synchronized
  private fun ensureFactory(context: Context): PeerConnectionFactory {
    if (!isFactoryInitialized) {
      PeerConnectionFactory.initialize(
        PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
          .createInitializationOptions()
      )
      isFactoryInitialized = true
    }
    factory?.let { return it }

    val adm = JavaAudioDeviceModule.builder(context.applicationContext)
      .setUseHardwareAcousticEchoCanceler(true)
      .setUseHardwareNoiseSuppressor(true)
      .createAudioDeviceModule()
    audioDeviceModule = adm

    val created = PeerConnectionFactory.builder()
      .setAudioDeviceModule(adm)
      .createPeerConnectionFactory()
    factory = created
    return created
  }

  private fun createPeerConnection(
    context: Context,
    peerIp: String,
    peerPort: Int
  ): PeerConnection? {
    val pcFactory = ensureFactory(context)
    val iceServers = listOf(
      PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
    )
    val config = PeerConnection.RTCConfiguration(iceServers).apply {
      sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
      continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
    }

    remoteDescSet = false
    pendingRemoteIce.clear()

    val pc = pcFactory.createPeerConnection(config, object : PeerConnection.Observer {
      override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}

      override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
        val stateLabel = newState?.name ?: ""
        val mapped = when (newState) {
          PeerConnection.IceConnectionState.CONNECTED,
          PeerConnection.IceConnectionState.COMPLETED -> WebRtcStreamState.STREAMING
          PeerConnection.IceConnectionState.CHECKING -> WebRtcStreamState.CONNECTING
          PeerConnection.IceConnectionState.FAILED -> WebRtcStreamState.ERROR
          PeerConnection.IceConnectionState.DISCONNECTED,
          PeerConnection.IceConnectionState.CLOSED -> WebRtcStreamState.IDLE
          else -> _streamInfo.value.state
        }
        _streamInfo.update { it.copy(state = mapped, iceStatus = stateLabel) }
      }

      override fun onIceConnectionReceivingChange(receiving: Boolean) {}
      override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {}

      override fun onIceCandidate(candidate: IceCandidate?) {
        val cand = candidate ?: return
        val sender = signalSender ?: return
        val ip = peerIp
        val port = peerPort
        if (ip.isBlank() || port <= 0) return
        scope.launch {
          sender(
            ip,
            port,
            JSONObject()
              .put("cmd", "WEBRTC_ICE")
              .put("sdpMid", cand.sdpMid)
              .put("sdpMLineIndex", cand.sdpMLineIndex)
              .put("candidate", cand.sdp)
          )
        }
      }

      override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
      override fun onAddStream(stream: MediaStream?) {}
      override fun onRemoveStream(stream: MediaStream?) {}
      override fun onDataChannel(channel: DataChannel?) {}
      override fun onRenegotiationNeeded() {}
      override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
        receiver?.track()?.setEnabled(true)
      }
    }) ?: return null

    val constraints = MediaConstraints().apply {
      mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
      mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
      mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
      mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
    }
    audioSource = pcFactory.createAudioSource(constraints)
    localAudioTrack = pcFactory.createAudioTrack("MSN_AUDIO_0", audioSource).apply {
      setEnabled(!_streamInfo.value.isMuted)
    }
    pc.addTrack(localAudioTrack, listOf("MSN_P2P_STREAM"))
    return pc
  }

  fun startOutgoingStream(
    peer: Device,
    simSlot: Int,
    simCarrier: String,
    contactName: String,
    phoneNumber: String
  ) {
    val context = appContext ?: return
    if (peer.ipAddress.isBlank() || peer.port <= 0) {
      _streamInfo.value = WebRtcStreamInfo(state = WebRtcStreamState.ERROR, iceStatus = "Peer socket unavailable")
      return
    }
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      _streamInfo.value = WebRtcStreamInfo(state = WebRtcStreamState.ERROR, iceStatus = "RECORD_AUDIO permission required")
      return
    }

    scope.launch {
      cleanupPeerOnly()
      activePeerIp = peer.ipAddress
      activePeerPort = peer.port

      configureAudioMode(context, speakerOn = false)
      startForegroundAudioService(context, peer.name, contactName.ifBlank { phoneNumber })

      _streamInfo.value = WebRtcStreamInfo(
        state = WebRtcStreamState.SIGNALING,
        peerDeviceId = peer.id,
        peerName = peer.name,
        peerIp = peer.ipAddress,
        simSlot = simSlot,
        simCarrier = simCarrier,
        contactName = contactName,
        phoneNumber = phoneNumber,
        iceStatus = "CREATING_OFFER"
      )

      val pc = createPeerConnection(context, peer.ipAddress, peer.port)
      if (pc == null) {
        _streamInfo.update { it.copy(state = WebRtcStreamState.ERROR, iceStatus = "PeerConnection init failed") }
        return@launch
      }
      peerConnection = pc

      val mediaConstraints = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
      }

      pc.createOffer(object : SimpleSdpObserver() {
        override fun onCreateSuccess(desc: SessionDescription?) {
          val offer = desc ?: return
          pc.setLocalDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
              val sender = signalSender ?: return
              val local = localDeviceProvider?.invoke()
              scope.launch {
                val ok = sender(
                  peer.ipAddress,
                  peer.port,
                  JSONObject()
                    .put("cmd", "WEBRTC_OFFER")
                    .put("sdp", offer.description)
                    .put("fromDeviceId", local?.id ?: "")
                    .put("fromDeviceName", local?.name ?: "Primary Device")
                    .put("fromIp", local?.ipAddress ?: "")
                    .put("fromPort", local?.port ?: 0)
                    .put("simSlot", simSlot)
                    .put("simCarrier", simCarrier)
                    .put("contactName", contactName)
                    .put("phoneNumber", phoneNumber)
                )
                if (!ok) {
                  _streamInfo.update { it.copy(state = WebRtcStreamState.ERROR, iceStatus = "Offer delivery failed") }
                } else {
                  _streamInfo.update { it.copy(state = WebRtcStreamState.CONNECTING, iceStatus = "OFFER_SENT") }
                }
              }
            }
          }, offer)
        }

        override fun onCreateFailure(error: String?) {
          _streamInfo.update { it.copy(state = WebRtcStreamState.ERROR, iceStatus = error ?: "Offer error") }
        }
      }, mediaConstraints)
    }
  }

  fun onOfferReceived(json: JSONObject) {
    val context = appContext ?: return
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      return
    }
    val offerSdp = json.optString("sdp")
    val fromIp = json.optString("fromIp")
    val fromPort = json.optInt("fromPort", 0)
    val fromDeviceId = json.optString("fromDeviceId")
    val fromDeviceName = json.optString("fromDeviceName", "Primary Device")
    val simSlot = json.optInt("simSlot", 1)
    val simCarrier = json.optString("simCarrier", "SIM $simSlot")
    val contactName = json.optString("contactName")
    val phoneNumber = json.optString("phoneNumber")

    if (offerSdp.isBlank() || fromIp.isBlank() || fromPort <= 0) return

    scope.launch {
      cleanupPeerOnly()
      activePeerIp = fromIp
      activePeerPort = fromPort

      configureAudioMode(context, speakerOn = false)
      startForegroundAudioService(context, fromDeviceName, contactName.ifBlank { phoneNumber })

      _streamInfo.value = WebRtcStreamInfo(
        state = WebRtcStreamState.CONNECTING,
        peerDeviceId = fromDeviceId,
        peerName = fromDeviceName,
        peerIp = fromIp,
        simSlot = simSlot,
        simCarrier = simCarrier,
        contactName = contactName,
        phoneNumber = phoneNumber,
        iceStatus = "OFFER_RECEIVED"
      )

      val pc = createPeerConnection(context, fromIp, fromPort) ?: return@launch
      peerConnection = pc

      val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
      pc.setRemoteDescription(object : SimpleSdpObserver() {
        override fun onSetSuccess() {
          remoteDescSet = true
          flushPendingIce(pc)
          val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
          }
          pc.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
              val answer = desc ?: return
              pc.setLocalDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                  val sender = signalSender ?: return
                  scope.launch {
                    sender(
                      fromIp,
                      fromPort,
                      JSONObject()
                        .put("cmd", "WEBRTC_ANSWER")
                        .put("sdp", answer.description)
                    )
                  }
                }
              }, answer)
            }
          }, constraints)
        }
      }, remoteOffer)
    }
  }

  fun onAnswerReceived(sdp: String) {
    val pc = peerConnection ?: return
    if (sdp.isBlank()) return
    scope.launch {
      val answer = SessionDescription(SessionDescription.Type.ANSWER, sdp)
      pc.setRemoteDescription(object : SimpleSdpObserver() {
        override fun onSetSuccess() {
          remoteDescSet = true
          flushPendingIce(pc)
          _streamInfo.update { it.copy(iceStatus = "ANSWER_APPLIED") }
        }
      }, answer)
    }
  }

  fun onIceCandidateReceived(sdpMid: String, sdpMLineIndex: Int, candidateSdp: String) {
    val pc = peerConnection ?: return
    val cand = IceCandidate(sdpMid, sdpMLineIndex, candidateSdp)
    if (remoteDescSet) {
      pc.addIceCandidate(cand)
    } else {
      synchronized(pendingRemoteIce) {
        pendingRemoteIce.add(cand)
      }
    }
  }

  private fun flushPendingIce(pc: PeerConnection) {
    synchronized(pendingRemoteIce) {
      pendingRemoteIce.forEach { pc.addIceCandidate(it) }
      pendingRemoteIce.clear()
    }
  }

  fun setMuted(muted: Boolean) {
    localAudioTrack?.setEnabled(!muted)
    appContext?.let { ctx ->
      runCatching {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.isMicrophoneMute = muted
      }
    }
    _streamInfo.update { it.copy(isMuted = muted) }
  }

  fun setSpeakerphone(speakerOn: Boolean) {
    appContext?.let { ctx ->
      configureAudioMode(ctx, speakerOn)
    }
    _streamInfo.update { it.copy(isSpeakerOn = speakerOn) }
  }

  fun stopStream(notifyPeer: Boolean = true) {
    val ip = activePeerIp
    val port = activePeerPort
    val sender = signalSender
    if (notifyPeer && ip.isNotBlank() && port > 0 && sender != null) {
      scope.launch {
        sender(ip, port, JSONObject().put("cmd", "WEBRTC_HANGUP"))
      }
    }
    scope.launch {
      cleanupPeerOnly()
      appContext?.let { ctx ->
        restoreAudioMode(ctx)
        runCatching { ctx.stopService(Intent(ctx, WebRtcAudioService::class.java)) }
      }
      _streamInfo.value = WebRtcStreamInfo(state = WebRtcStreamState.IDLE)
    }
  }

  private fun cleanupPeerOnly() {
    remoteDescSet = false
    synchronized(pendingRemoteIce) { pendingRemoteIce.clear() }
    runCatching { localAudioTrack?.dispose() }
    localAudioTrack = null
    runCatching { audioSource?.dispose() }
    audioSource = null
    runCatching { peerConnection?.close() }
    runCatching { peerConnection?.dispose() }
    peerConnection = null
    activePeerIp = ""
    activePeerPort = 0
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
      putExtra(WebRtcAudioService.EXTRA_PEER_NAME, peerName)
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

  private open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
  }
}
