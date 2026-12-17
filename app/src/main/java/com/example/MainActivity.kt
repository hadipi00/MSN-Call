package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.HeadsetMic
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.ForwardedCallAlert
import com.example.data.WebRtcStreamInfo
import com.example.data.WebRtcStreamState
import com.example.ui.call.CallCenterScreen
import com.example.ui.comm.CommunicationCenterScreen
import com.example.ui.components.AvatarMonogram
import com.example.ui.components.DualSimPickerBottomSheet
import com.example.ui.components.MsnAmbientBackground
import com.example.ui.components.MsnGlassCard
import com.example.ui.components.PulsingStatusDot
import com.example.ui.device.DeviceCenterScreen
import com.example.ui.guide.GuideScreen
import com.example.ui.navigation.MsnBottomNav
import com.example.ui.navigation.Screen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.*
import com.example.util.LanguageManager
import com.example.viewmodel.MsnViewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

  private val requestPermissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) {
    // Microphone permission updated
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
    )

    setContent {
      MSNCallTheme {
        val currentLang = LanguageManager.currentLanguage
        val layoutDirection = if (currentLang == "fa") LayoutDirection.Rtl else LayoutDirection.Ltr

        CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
          val viewModel: MsnViewModel = viewModel()
          var currentScreen by remember { mutableStateOf<Screen>(Screen.CallCenter) }
          var showGuide by remember { mutableStateOf(false) }
          val statusBanner by viewModel.statusBanner.collectAsState()
          val forwardedAlert by viewModel.forwardedCallAlert.collectAsState()
          val pendingSimPrompt by viewModel.pendingSimPrompt.collectAsState()
          val selectedPrimaryDevice by viewModel.selectedPrimaryDevice.collectAsState()
          val selectedSim by viewModel.selectedSim.collectAsState()
          val webRtcStreamInfo by viewModel.webRtcStreamInfo.collectAsState()
          val activeCall by viewModel.activeCall.collectAsState()

          LaunchedEffect(statusBanner) {
            if (statusBanner != null) {
              delay(3200)
              viewModel.clearStatusBanner()
            }
          }

          BackHandler(enabled = currentScreen != Screen.CallCenter && !showGuide) {
            currentScreen = Screen.CallCenter
          }

          MsnAmbientBackground {
            Scaffold(
              modifier = Modifier.fillMaxSize(),
              containerColor = Color.Transparent,
              contentWindowInsets = WindowInsets(0, 0, 0, 0),
              bottomBar = {
                MsnBottomNav(
                  currentScreen = currentScreen,
                  onScreenSelected = { currentScreen = it }
                )
              }
            ) { innerPadding ->
              Box(
                modifier = Modifier
                  .fillMaxSize()
                  .padding(innerPadding)
              ) {
                AnimatedContent(
                  targetState = currentScreen,
                  transitionSpec = {
                    (fadeIn(animationSpec = tween(220)) + scaleIn(initialScale = 0.98f, animationSpec = tween(220)))
                      .togetherWith(fadeOut(animationSpec = tween(160)))
                  },
                  label = "screenTransition"
                ) { screen ->
                  when (screen) {
                    is Screen.CallCenter -> CallCenterScreen(viewModel = viewModel, onOpenGuide = { showGuide = true })
                    is Screen.DeviceCenter -> DeviceCenterScreen(viewModel = viewModel, onOpenGuide = { showGuide = true })
                    is Screen.CommunicationCenter -> CommunicationCenterScreen(viewModel = viewModel)
                    is Screen.Settings -> SettingsScreen(viewModel = viewModel, onOpenGuide = { showGuide = true })
                  }
                }

                // Incoming Forwarded Call Banner from Phone 1 -> Phone 2 (Caller Name + Number)
                AnimatedVisibility(
                  visible = forwardedAlert != null,
                  enter = slideInVertically { -it } + fadeIn(),
                  exit = slideOutVertically { -it } + fadeOut(),
                  modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                  forwardedAlert?.let { alert ->
                    ForwardedCallAlertBanner(
                      alert = alert,
                      onAnswer = { viewModel.acceptForwardedCall() },
                      onStartWebRtc = {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                          viewModel.startWebRtcFromForwardedAlert()
                        } else {
                          requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                      },
                      onDismiss = { viewModel.dismissForwardedCallAlert() }
                    )
                  }
                }

                // Live WebRTC Peer-to-Peer Audio Stream Pill (when not inside full-screen ActiveCallOverlay)
                AnimatedVisibility(
                  visible = webRtcStreamInfo.state != WebRtcStreamState.IDLE && activeCall == null && forwardedAlert == null,
                  enter = slideInVertically { -it } + fadeIn(),
                  exit = slideOutVertically { -it } + fadeOut(),
                  modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                  WebRtcLiveAudioBanner(
                    info = webRtcStreamInfo,
                    onStop = { viewModel.stopWebRtcAudio() }
                  )
                }

                // Floating Glass Status Banner
                AnimatedVisibility(
                  visible = statusBanner != null && forwardedAlert == null && (webRtcStreamInfo.state == WebRtcStreamState.IDLE || activeCall != null),
                  enter = slideInVertically { -it } + fadeIn(),
                  exit = slideOutVertically { -it } + fadeOut(),
                  modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                  statusBanner?.let { msg ->
                    Surface(
                      onClick = { viewModel.clearStatusBanner() },
                      color = MsnCardElevated.copy(alpha = 0.96f),
                      shape = RoundedCornerShape(16.dp),
                      border = BorderStroke(1.dp, MsnAccent.copy(alpha = 0.6f)),
                      shadowElevation = 12.dp,
                      modifier = Modifier.fillMaxWidth()
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                      ) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MsnAccent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                          text = msg,
                          color = MsnTextPrimary,
                          fontSize = 12.sp,
                          fontWeight = FontWeight.SemiBold
                        )
                      }
                    }
                  }
                }
              }
            }

            // Full-Screen Step-by-Step User Guide Overlay
            AnimatedVisibility(
              visible = showGuide,
              enter = fadeIn(tween(220)),
              exit = fadeOut(tween(180))
            ) {
              GuideScreen(
                viewModel = viewModel,
                onClose = { showGuide = false }
              )
            }

            // Interactive Dual-SIM Selection Bottom Sheet
            pendingSimPrompt?.let { prompt ->
              DualSimPickerBottomSheet(
                prompt = prompt,
                simCards = selectedPrimaryDevice?.simCards.orEmpty(),
                currentlySelectedSim = selectedSim,
                deviceName = selectedPrimaryDevice?.name.orEmpty(),
                onSelectSim = { sim -> viewModel.confirmSimPrompt(sim) },
                onDismiss = { viewModel.dismissSimPrompt() }
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ForwardedCallAlertBanner(
  alert: ForwardedCallAlert,
  onAnswer: () -> Unit,
  onStartWebRtc: () -> Unit,
  onDismiss: () -> Unit
) {
  val isFa = LanguageManager.currentLanguage == "fa"
  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    highlighted = true,
    shape = RoundedCornerShape(22.dp)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          PulsingStatusDot(color = MsnGreen, size = 8.dp)
          Spacer(modifier = Modifier.width(6.dp))
          Icon(Icons.Default.PhoneForwarded, contentDescription = null, tint = MsnAccentSoft, modifier = Modifier.size(15.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "${LanguageManager.getString("forwarded_call_from")} ${alert.sourceDeviceName}",
            color = MsnAccentSoft,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
          )
        }
        Surface(color = MsnCyan.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(Icons.Default.SimCard, contentDescription = null, tint = MsnCyan, modifier = Modifier.size(11.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = "SIM ${alert.simSlot} • ${alert.simCarrier}",
              color = MsnCyan,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }

      Row(verticalAlignment = Alignment.CenterVertically) {
        AvatarMonogram(name = alert.contactName, size = 48.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = alert.contactName,
            color = MsnTextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = alert.phoneNumber,
            color = MsnTextSecondary,
            fontSize = 14.sp,
            fontFamily = JetBrainsMonoFamily
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedButton(
          onClick = onDismiss,
          shape = RoundedCornerShape(14.dp),
          border = BorderStroke(1.dp, MsnRed.copy(alpha = 0.6f)),
          contentPadding = PaddingValues(horizontal = 8.dp),
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("forwarded_dismiss_button")
        ) {
          Icon(Icons.Default.CallEnd, contentDescription = null, tint = MsnRed, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(if (isFa) "رد" else "Dismiss", color = MsnRed, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
        }

        Button(
          onClick = onStartWebRtc,
          colors = ButtonDefaults.buttonColors(containerColor = MsnCyan),
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 8.dp),
          modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("forwarded_webrtc_button")
        ) {
          Icon(Icons.Default.HeadsetMic, contentDescription = null, tint = Color(0xFF041A21), modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = LanguageManager.getString("webrtc_route_btn"),
            color = Color(0xFF041A21),
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }

        Button(
          onClick = onAnswer,
          colors = ButtonDefaults.buttonColors(containerColor = MsnGreen),
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 8.dp),
          modifier = Modifier.weight(1.1f).heightIn(min = 48.dp).testTag("forwarded_callback_button")
        ) {
          Icon(Icons.Default.Call, contentDescription = null, tint = Color(0xFF031A0B), modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(if (isFa) "تماس" else "Call Back", color = Color(0xFF031A0B), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
        }
      }
    }
  }
}

@Composable
private fun WebRtcLiveAudioBanner(
  info: WebRtcStreamInfo,
  onStop: () -> Unit
) {
  val isStreaming = info.state == WebRtcStreamState.STREAMING
  val isBt = info.transportLabel == "Bluetooth"
  val accentColor = when (info.state) {
    WebRtcStreamState.STREAMING -> MsnGreen
    WebRtcStreamState.ERROR -> MsnRed
    else -> MsnCyan
  }
  val statusLabel = when {
    isBt && isStreaming -> LanguageManager.getString("bt_audio_live")
    isBt -> LanguageManager.getString("bt_audio_connecting")
    isStreaming -> LanguageManager.getString("webrtc_audio_live")
    else -> LanguageManager.getString("webrtc_connecting")
  }

  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    highlighted = true,
    shape = RoundedCornerShape(18.dp)
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        PulsingStatusDot(color = accentColor, size = 9.dp, isPulsing = isStreaming || info.state == WebRtcStreamState.CONNECTING)
        Spacer(modifier = Modifier.width(10.dp))
        Column {
          Text(
            text = statusLabel,
            color = accentColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "${info.peerName.ifBlank { "Peer" }} • SIM ${info.simSlot} (${info.iceStatus})",
            color = MsnTextSecondary,
            fontSize = 11.sp,
            fontFamily = JetBrainsMonoFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
      }

      Button(
        onClick = onStop,
        colors = ButtonDefaults.buttonColors(containerColor = MsnRed.copy(alpha = 0.2f)),
        border = BorderStroke(1.dp, MsnRed.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag("stop_webrtc_banner_button")
      ) {
        Icon(Icons.Default.CallEnd, contentDescription = LanguageManager.getString("webrtc_end_btn"), tint = MsnRed, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(
          text = LanguageManager.getString("webrtc_end_btn"),
          color = MsnRed,
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold
        )
      }
    }
  }
}
