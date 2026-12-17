package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.webrtc.WebRtcAudioEngine

class WebRtcAudioService : Service() {

  companion object {
    const val CHANNEL_ID = "msn_webrtc_audio_channel"
    const val NOTIFICATION_ID = 4041
    const val ACTION_STOP_STREAM = "com.example.action.STOP_WEBRTC_STREAM"
    const val EXTRA_PEER_NAME = "extra_peer_name"
    const val EXTRA_CALLER_LABEL = "extra_caller_label"
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP_STREAM) {
      WebRtcAudioEngine.stopStream(notifyPeer = true)
      com.example.network.BluetoothAudioEngine.stopStream(notifyPeer = true)
      stopSelf()
      return START_NOT_STICKY
    }

    val peerName = intent?.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "Companion Device" }
    val callerLabel = intent?.getStringExtra(EXTRA_CALLER_LABEL).orEmpty()

    createChannelIfNeeded()

    val openAppIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    val stopIntent = PendingIntent.getService(
      this,
      1,
      Intent(this, WebRtcAudioService::class.java).apply { action = ACTION_STOP_STREAM },
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    val contentText = if (callerLabel.isNotBlank()) {
      "P2P Audio Routing: $callerLabel ↔ $peerName"
    } else {
      "Live WebRTC Audio Bridge ↔ $peerName"
    }

    val notification = NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("MSN Call WebRTC Audio")
      .setContentText(contentText)
      .setOngoing(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setContentIntent(openAppIntent)
      .addAction(0, "End Audio", stopIntent)
      .build()

    val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    if (!hasMic) {
      stopSelf()
      return START_NOT_STICKY
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }

    return START_NOT_STICKY
  }

  private fun createChannelIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val channel = NotificationChannel(
        CHANNEL_ID,
        "WebRTC P2P Call Audio",
        NotificationManager.IMPORTANCE_LOW
      ).apply {
        description = "Keeps peer-to-peer WebRTC call audio forwarding active"
      }
      nm.createNotificationChannel(channel)
    }
  }
}
