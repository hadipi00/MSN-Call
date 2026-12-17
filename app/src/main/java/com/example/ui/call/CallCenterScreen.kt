package com.example.ui.call

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.telecom.AndroidTelecomRepository
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.util.LanguageManager
import com.example.viewmodel.MsnViewModel

@Composable
fun CallCenterScreen(
  viewModel: MsnViewModel,
  onOpenGuide: () -> Unit = {}
) {
  val devices by viewModel.devices.collectAsState()
  val selectedDevice by viewModel.selectedPrimaryDevice.collectAsState()
  val selectedSim by viewModel.selectedSim.collectAsState()
  val dialerNumber by viewModel.dialerNumber.collectAsState()
  val activeCall by viewModel.activeCall.collectAsState()
  val callRecords by viewModel.callRecords.collectAsState()
  val contacts by viewModel.contacts.collectAsState()
  val permissionStatuses by viewModel.permissionStatuses.collectAsState()
  val analytics by viewModel.callAnalytics.collectAsState()
  val hapticsEnabled by viewModel.hapticsEnabled.collectAsState()
  val simForwardingMode by viewModel.simForwardingMode.collectAsState()

  var showDeviceSelector by remember { mutableStateOf(false) }
  var activeTab by remember { mutableStateOf(0) } // 0: Dialer, 1: Recent, 2: Analytics

  val isFa = LanguageManager.currentLanguage == "fa"
  val haptics = LocalHapticFeedback.current

  val telecomPermsGranted = remember(permissionStatuses) {
    val map = permissionStatuses.associateBy { it.key }
    (map["phone_state"]?.isGranted == true) &&
      (map["call_phone"]?.isGranted == true) &&
      (map["call_log"]?.isGranted == true)
  }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) {
    viewModel.onPermissionsUpdated()
  }

  val requestTelecomPerms = {
    permissionLauncher.launch(
      arrayOf(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.RECORD_AUDIO
      )
    )
  }

  val matchedContact = remember(dialerNumber, contacts) {
    val digits = AndroidTelecomRepository.normalizePhone(dialerNumber)
    if (digits.length < 3) null
    else contacts.firstOrNull {
      AndroidTelecomRepository.normalizePhone(it.phoneNumber).contains(digits)
    }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
      // Executive Primary Device & SIM Selector Hero Card
      MsnGlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = true,
        shape = RoundedCornerShape(24.dp)
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
              PulsingStatusDot(
                color = if (selectedDevice?.status == DeviceStatus.CONNECTED) MsnGreen else MsnRed,
                size = 9.dp,
                isPulsing = selectedDevice?.status == DeviceStatus.CONNECTED
              )
              Spacer(modifier = Modifier.width(8.dp))
              Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(
                    text = selectedDevice?.name ?: (if (isFa) "انتخاب دستگاه" else "Select Device"),
                    color = MsnTextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                  if (selectedDevice?.isLocalDevice == true) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                      color = MsnCyan.copy(alpha = 0.16f),
                      shape = RoundedCornerShape(6.dp)
                    ) {
                      Text(
                        text = LanguageManager.getString("this_device"),
                        color = MsnCyan,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                      )
                    }
                  }
                }
                val batSuffix = if (selectedDevice?.isCharging == true) "⚡" else ""
                val fwdLabel = when (simForwardingMode) {
                  SimForwardingMode.BOTH_SIMS -> "SIM 1+2"
                  SimForwardingMode.SIM_1_ONLY -> "SIM 1"
                  SimForwardingMode.SIM_2_ONLY -> "SIM 2"
                }
                Text(
                  text = "${selectedDevice?.networkType ?: "Offline"} • ${selectedDevice?.batteryLevel ?: 0}%$batSuffix • $fwdLabel",
                  color = MsnTextSecondary,
                  fontSize = 11.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                onClick = onOpenGuide,
                modifier = Modifier
                  .size(48.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(MsnSecondary)
                  .border(1.dp, MsnBorderSubtle, RoundedCornerShape(12.dp))
                  .testTag("call_guide_button")
              ) {
                Icon(Icons.Outlined.HelpOutline, contentDescription = LanguageManager.getString("guide_title"), tint = MsnCyan, modifier = Modifier.size(18.dp))
              }

              Surface(
                onClick = { showDeviceSelector = true },
                color = MsnAccent.copy(alpha = 0.18f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MsnAccent.copy(alpha = 0.45f)),
                modifier = Modifier.heightIn(min = 48.dp).testTag("switch_device_button")
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = MsnAccentSoft, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text(
                    text = LanguageManager.getString("switch_device"),
                    color = MsnAccentSoft,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                  )
                }
              }
            }
          }

          Spacer(modifier = Modifier.height(10.dp))

          if (selectedDevice?.simCards?.isNotEmpty() == true) {
            LazyRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.fillMaxWidth()
            ) {
              items(selectedDevice!!.simCards) { sim ->
                val isSimSelected = selectedSim?.id == sim.id
                Row(
                  modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                      if (isSimSelected) MsnAccent.copy(alpha = 0.18f)
                      else MsnSecondary.copy(alpha = 0.85f)
                    )
                    .border(
                      width = 1.dp,
                      color = if (isSimSelected) MsnAccent else MsnBorderSubtle,
                      shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { viewModel.selectSim(sim) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(
                    Icons.Default.SimCard,
                    contentDescription = null,
                    tint = if (isSimSelected) MsnAccent else MsnTextSecondary,
                    modifier = Modifier.size(14.dp)
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Column {
                    Text(
                      text = "SIM ${sim.slotIndex} • ${sim.carrierName}",
                      color = if (isSimSelected) Color.White else MsnTextSecondary,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.SemiBold
                    )
                    if (sim.phoneNumber.isNotBlank()) {
                      Text(
                        text = sim.phoneNumber,
                        color = MsnTextMuted,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily
                      )
                    }
                  }
                  Spacer(modifier = Modifier.width(8.dp))
                  SignalBarsIndicator(
                    strength = sim.signalStrength,
                    activeColor = if (isSimSelected) MsnGreen else MsnTextSecondary
                  )
                }
              }
            }
          } else {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MsnSecondary.copy(alpha = 0.72f))
                .border(1.dp, MsnBorderSubtle, RoundedCornerShape(12.dp))
                .clickable { if (!telecomPermsGranted) requestTelecomPerms() else showDeviceSelector = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.SimCardAlert, contentDescription = null, tint = MsnAmber, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = if (!telecomPermsGranted) {
                    if (isFa) "برای شناسایی سیم‌کارت‌ها مجوز تلفن را تایید کنید"
                    else "Grant Phone permission to read active SIM cards"
                  } else {
                    if (isFa) "سیم‌کارت فعالی روی این دستگاه یافت نشد"
                    else "No active SIM on this device — calls use system dialer or paired phone"
                  },
                  color = MsnTextSecondary,
                  fontSize = 11.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
              if (!telecomPermsGranted) {
                Text(
                  text = LanguageManager.getString("grant_permissions"),
                  color = MsnAccentSoft,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }
        }
      }

      if (!telecomPermsGranted) {
        Spacer(modifier = Modifier.height(10.dp))
        MsnPermissionCard(
          title = if (isFa) "فعال‌سازی مخابرات واقعی" else "Enable Real Telecom Calling",
          description = if (isFa) "برای شماره‌گیری مستقیم، خواندن سیم‌کارت و همگام‌سازی تماس‌ها مجوز را تایید کنید."
          else "Allow Phone & Call Log permissions for direct calling, live SIM status, and real analytics.",
          onGrantClick = requestTelecomPerms
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      // Segmented Bar
      MsnSegmentedBar(
        items = listOf(
          SegmentedTabItem(if (isFa) "شماره‌گیر" else "Dialer", Icons.Default.Dialpad),
          SegmentedTabItem(if (isFa) "تاریخچه" else "Recent", Icons.Default.History),
          SegmentedTabItem(if (isFa) "آمار" else "Analytics", Icons.Default.Insights)
        ),
        selectedIndex = activeTab,
        onSelect = { activeTab = it }
      )

      Spacer(modifier = Modifier.height(12.dp))

      when (activeTab) {
        0 -> {
          // Tactile Glass Dialer
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
          ) {
            // Readout Card
            MsnGlassCard(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(24.dp)
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(
                    Icons.Outlined.Dialpad,
                    contentDescription = null,
                    tint = MsnAccentSoft,
                    modifier = Modifier.size(15.dp)
                  )
                  Spacer(modifier = Modifier.width(7.dp))
                  Text(
                    text = if (isFa) "شماره موردنظر برای تماس" else "NUMBER TO CALL",
                    color = MsnTextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                  )
                  Spacer(modifier = Modifier.weight(1f))
                  Text(
                    text = if (isFa) "شماره‌گیر" else "DIALER",
                    color = MsnAccentSoft,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                  )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Text(
                    text = if (dialerNumber.isEmpty()) LanguageManager.getString("enter_number") else dialerNumber,
                    color = if (dialerNumber.isEmpty()) MsnTextMuted else MsnTextPrimary,
                    fontSize = if (dialerNumber.length > 12) 22.sp else 28.sp,
                    fontFamily = if (dialerNumber.isEmpty()) null else JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                  )
                  if (dialerNumber.isNotEmpty()) {
                    IconButton(
                      onClick = {
                        if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.backspaceDialer()
                      },
                      modifier = Modifier.size(48.dp).testTag("dialer_backspace")
                    ) {
                      Icon(Icons.Default.Backspace, contentDescription = "Backspace", tint = MsnAccent)
                    }
                  }
                }

                AnimatedVisibility(visible = matchedContact != null) {
                  matchedContact?.let { contact ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                      onClick = { viewModel.setDialerNumber(contact.phoneNumber) },
                      color = MsnAccent.copy(alpha = 0.14f),
                      shape = RoundedCornerShape(10.dp),
                      border = BorderStroke(1.dp, MsnAccent.copy(alpha = 0.35f))
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                      ) {
                        Icon(Icons.Default.Person, contentDescription = null, tint = MsnAccent, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                          text = "${contact.name} • ${contact.phoneNumber}",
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

            // Keypad Grid with T9 Letters
            val keyRows = listOf(
              listOf("1" to "∞", "2" to "ABC", "3" to "DEF"),
              listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
              listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
              listOf("*" to "", "0" to "+", "#" to "")
            )

            Column(
              modifier = Modifier.fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
              keyRows.forEach { row ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                ) {
                  row.forEach { (digit, sub) ->
                    TactileKeypadButton(
                      digit = digit,
                      subLabel = sub,
                      modifier = Modifier.weight(1f).testTag("keypad_$digit"),
                      onClick = {
                        if (hapticsEnabled) {
                          haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        viewModel.appendDialer(digit)
                      }
                    )
                  }
                }
              }
            }

            // Wide primary call action with a fixed, comfortable touch target
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 4.dp),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              IconButton(
                onClick = { viewModel.clearDialer() },
                modifier = Modifier
                  .size(50.dp)
                  .clip(CircleShape)
                  .background(MsnCardElevated)
                  .border(1.dp, MsnBorderSubtle, CircleShape)
                  .testTag("dialer_clear")
              ) {
                Icon(Icons.Default.Clear, contentDescription = if (isFa) "پاک کردن شماره" else "Clear number", tint = MsnTextSecondary)
              }

              Box(
                modifier = Modifier
                  .weight(1f)
                  .height(64.dp)
                  .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = MsnGreen, spotColor = MsnGreen)
                  .clip(RoundedCornerShape(22.dp))
                  .background(
                    Brush.horizontalGradient(
                      colors = listOf(Color(0xFF31E879), Color(0xFF00B85C), Color(0xFF009B50))
                    )
                  )
                  .clickable {
                    if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (dialerNumber.isNotEmpty()) {
                      viewModel.requestCallWithSimCheck(dialerNumber, matchedContact?.name ?: "")
                    } else {
                      val lastNum = callRecords.firstOrNull()?.phoneNumber
                      if (!lastNum.isNullOrBlank()) {
                        viewModel.setDialerNumber(lastNum)
                      }
                    }
                  }
                  .testTag("dialer_call_button"),
                contentAlignment = Alignment.Center
              ) {
                Row(
                  horizontalArrangement = Arrangement.Center,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(
                    Icons.Default.Call,
                    contentDescription = LanguageManager.getString("call"),
                    tint = Color(0xFF03210E),
                    modifier = Modifier.size(25.dp)
                  )
                  Spacer(modifier = Modifier.width(10.dp))
                  Column(horizontalAlignment = Alignment.Start) {
                    Text(
                      text = if (isFa) "تماس" else "Call",
                      color = Color(0xFF03210E),
                      fontSize = 17.sp,
                      fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                      text = selectedSim?.let { "SIM ${it.slotIndex} • ${it.carrierName}" }
                        ?: if (isFa) "تماس با سیم‌کارت پیش‌فرض" else "Default SIM",
                      color = Color(0xFF063D20).copy(alpha = 0.88f),
                      fontSize = 10.sp,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                  }
                }
              }

              IconButton(
                onClick = { viewModel.openSimSwitchSheet() },
                modifier = Modifier
                  .size(50.dp)
                  .clip(CircleShape)
                  .background(MsnCardElevated)
                  .border(1.dp, MsnAccent.copy(alpha = 0.42f), CircleShape)
                  .testTag("dialer_sim_button")
              ) {
                Icon(Icons.Default.SimCard, contentDescription = if (isFa) "انتخاب سیم‌کارت" else "Select SIM", tint = MsnAccent)
              }
            }
          }
        }
        1 -> {
          // Recent Calls List
          if (callRecords.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
              ) {
                Icon(Icons.Outlined.History, contentDescription = null, tint = MsnTextMuted, modifier = Modifier.size(48.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                  text = if (!telecomPermsGranted) {
                    if (isFa) "برای مشاهده تاریخچه تماس‌های گوشی، مجوزها را تایید کنید."
                    else "Grant Call Log permission to view your device's recent calls."
                  } else {
                    if (isFa) "هنوز تماسی ثبت نشده است" else "No recent calls yet"
                  },
                  color = MsnTextSecondary,
                  textAlign = TextAlign.Center
                )
                if (!telecomPermsGranted) {
                  Spacer(modifier = Modifier.height(12.dp))
                  Button(
                    onClick = requestTelecomPerms,
                    colors = ButtonDefaults.buttonColors(containerColor = MsnAccent),
                    shape = RoundedCornerShape(12.dp)
                  ) {
                    Text(LanguageManager.getString("grant_permissions"), fontWeight = FontWeight.Bold)
                  }
                }
              }
            }
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxWidth().weight(1f),
              verticalArrangement = Arrangement.spacedBy(10.dp),
              contentPadding = PaddingValues(bottom = 8.dp)
            ) {
              items(callRecords, key = { it.id }) { record ->
                CallRecordItem(
                  record = record,
                  onCallback = {
                    viewModel.requestCallWithSimCheck(record.phoneNumber, record.contactName)
                  },
                  onLoadToDialer = {
                    viewModel.setDialerNumber(record.phoneNumber)
                    activeTab = 0
                  }
                )
              }
            }
          }
        }
        2 -> {
          // Real Analytics Dashboard
          CallAnalyticsDashboard(
            analytics = analytics,
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f)
          )
        }
      }
    }

    // Active Call Overlay
    AnimatedVisibility(
      visible = activeCall != null,
      enter = fadeIn(tween(220)),
      exit = fadeOut(tween(180))
    ) {
      activeCall?.let { call ->
        ActiveCallOverlay(
          call = call,
          viewModel = viewModel
        )
      }
    }

    // Device Selector Dialog
    if (showDeviceSelector) {
      AlertDialog(
        onDismissRequest = { showDeviceSelector = false },
        title = {
          Text(
            if (isFa) "انتخاب دستگاه مخابراتی" else "Select Calling Device",
            color = MsnTextPrimary,
            fontWeight = FontWeight.Bold
          )
        },
        text = {
          LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(devices, key = { it.id }) { dev ->
              val isChosen = selectedDevice?.id == dev.id
              MsnGlassCard(
                highlighted = isChosen,
                shape = RoundedCornerShape(16.dp),
                onClick = {
                  viewModel.selectPrimaryDevice(dev)
                  showDeviceSelector = false
                }
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Text(dev.name, color = MsnTextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                      if (dev.isLocalDevice) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("(${LanguageManager.getString("this_device")})", color = MsnCyan, fontSize = 11.sp)
                      }
                    }
                    Text("${dev.role.name} • ${dev.simCards.size} SIM • ${dev.networkType}", color = MsnTextSecondary, fontSize = 12.sp)
                  }
                  if (isChosen) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MsnAccent)
                  }
                }
              }
            }
          }
        },
        confirmButton = {
          TextButton(onClick = { showDeviceSelector = false }) {
            Text(LanguageManager.getString("close"), color = MsnAccent, fontWeight = FontWeight.Bold)
          }
        },
        containerColor = MsnCard,
        shape = RoundedCornerShape(24.dp)
      )
    }
  }
}

@Composable
fun TactileKeypadButton(
  digit: String,
  subLabel: String,
  modifier: Modifier = Modifier,
  onClick: () -> Unit
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()
  val pressScale by animateFloatAsState(
    targetValue = if (isPressed) 0.93f else 1f,
    animationSpec = spring(stiffness = Spring.StiffnessMedium),
    label = "keyScale"
  )

  Box(
    modifier = modifier
      .scale(pressScale)
      .height(58.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(
        Brush.verticalGradient(
          colors = if (isPressed) listOf(MsnAccent.copy(alpha = 0.22f), MsnCardElevated)
          else listOf(MsnCardElevated, MsnCard)
        )
      )
      .border(
        width = 1.dp,
        brush = Brush.verticalGradient(
          colors = if (isPressed) listOf(MsnAccent.copy(alpha = 0.65f), MsnAccent.copy(alpha = 0.18f))
          else listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f))
        ),
        shape = RoundedCornerShape(18.dp)
      )
      .clickable(
        interactionSource = interactionSource,
        indication = ripple(color = MsnAccent),
        onClick = onClick
      ),
    contentAlignment = Alignment.Center
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text(
        text = digit,
        color = MsnTextPrimary,
        fontSize = 23.sp,
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Bold
      )
      if (subLabel.isNotEmpty()) {
        Text(
          text = subLabel,
          color = MsnTextMuted,
          fontSize = 9.sp,
          letterSpacing = 1.2.sp,
          fontWeight = FontWeight.SemiBold
        )
      }
    }
  }
}

@Composable
fun CallRecordItem(
  record: CallRecord,
  onCallback: () -> Unit,
  onLoadToDialer: () -> Unit
) {
  val icon = when (record.type) {
    CallType.INCOMING -> Icons.Default.CallReceived
    CallType.OUTGOING -> Icons.Default.CallMade
    CallType.MISSED -> Icons.Default.CallMissed
  }
  val tint = when (record.type) {
    CallType.INCOMING -> MsnGreen
    CallType.OUTGOING -> MsnCyan
    CallType.MISSED -> MsnRed
  }
  val durLabel = if (record.durationSeconds > 0) "${record.durationSeconds / 60}m ${record.durationSeconds % 60}s" else "0s"

  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    onClick = onLoadToDialer
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        Box(contentAlignment = Alignment.BottomEnd) {
          AvatarMonogram(name = record.contactName, size = 44.dp)
          Box(
            modifier = Modifier
              .size(18.dp)
              .clip(CircleShape)
              .background(MsnBg)
              .border(1.dp, tint.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center
          ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(11.dp))
          }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
          Text(
            record.contactName,
            color = MsnTextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            "${record.phoneNumber} • ${record.simCardName}",
            color = MsnTextSecondary,
            fontSize = 12.sp,
            fontFamily = JetBrainsMonoFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            "${record.callingDeviceName} • $durLabel • ${record.timestamp}",
            color = MsnTextMuted,
            fontSize = 11.sp
          )
        }
      }

      IconButton(
        onClick = onCallback,
        modifier = Modifier
          .size(48.dp)
          .clip(CircleShape)
          .background(MsnGreen.copy(alpha = 0.14f))
          .border(1.dp, MsnGreen.copy(alpha = 0.35f), CircleShape)
      ) {
        Icon(Icons.Default.Phone, contentDescription = "Callback", tint = MsnGreen, modifier = Modifier.size(20.dp))
      }
    }
  }
}

@Composable
fun CallAnalyticsDashboard(analytics: CallAnalyticsSummary, modifier: Modifier = Modifier) {
  val isFa = LanguageManager.currentLanguage == "fa"

  val animProgress by animateFloatAsState(
    targetValue = 1f,
    animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
    label = "chartReveal"
  )

  val avgLabel = remember(analytics.avgDurationSeconds) {
    val m = analytics.avgDurationSeconds / 60
    val s = analytics.avgDurationSeconds % 60
    "${m}m ${s}s"
  }
  val answerRate = remember(analytics) {
    val answered = analytics.incomingCount + analytics.outgoingCount
    if (analytics.totalCalls > 0) "${(answered * 100) / analytics.totalCalls}%" else "—"
  }

  LazyColumn(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(14.dp),
    contentPadding = PaddingValues(bottom = 10.dp)
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = if (isFa) "داشبورد تحلیل مکالمات واقعی" else "Real Telecom Analytics",
          color = MsnTextPrimary,
          fontSize = 18.sp,
          fontWeight = FontWeight.Bold
        )
        Surface(
          color = MsnGreen.copy(alpha = 0.14f),
          shape = RoundedCornerShape(10.dp)
        ) {
          Text(
            text = if (isFa) "زنده • پایگاه‌داده" else "LIVE • ROOM DB",
            color = MsnGreen,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
          )
        }
      }
    }

    // Real KPI Summary Row
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        StatCard(
          title = if (isFa) "کل تماس‌ها" else "Total Calls",
          value = "${analytics.totalCalls}",
          badge = "${analytics.outgoingCount}↑ / ${analytics.incomingCount}↓",
          accent = MsnAccent,
          icon = Icons.Default.Call
        )
        StatCard(
          title = if (isFa) "میانگین مدت" else "Avg Time",
          value = avgLabel,
          badge = "${analytics.missedCount} ${if (isFa) "بی‌پاسخ" else "Missed"}",
          accent = MsnCyan,
          icon = Icons.Default.Timer
        )
        StatCard(
          title = if (isFa) "نرخ پاسخگویی" else "Answer Rate",
          value = answerRate,
          badge = "Real Log",
          accent = MsnGreen,
          icon = Icons.Default.GraphicEq
        )
      }
    }

    if (analytics.totalCalls == 0) {
      item {
        MsnGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            Icon(Icons.Outlined.Insights, contentDescription = null, tint = MsnAccentSoft, modifier = Modifier.size(40.dp))
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = if (isFa) "داده‌ای برای تحلیل موجود نیست" else "No Call Telemetry Recorded Yet",
              color = MsnTextPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 15.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = if (isFa) "پس از برقراری تماس یا تایید مجوز تاریخچه تماس، نمودارها با داده‌های واقعی ترسیم می‌شوند."
              else "Place calls or grant Call Log permission to populate live volume and peak-hour charts.",
              color = MsnTextSecondary,
              fontSize = 12.sp,
              textAlign = TextAlign.Center
            )
          }
        }
      }
    } else {
      // Smooth Cubic Bezier Area Chart from REAL 7-day call log counts
      item {
        val peakCount = analytics.dailyVolumes.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
        MsnGlassCard(
          modifier = Modifier.fillMaxWidth(),
          highlighted = true,
          shape = RoundedCornerShape(22.dp)
        ) {
          Column(modifier = Modifier.padding(18.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = if (isFa) "روند حجم تماس (۷ روز اخیر)" else "Call Volume (Last 7 Days)",
                color = MsnTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
              )
              Text(
                text = if (isFa) "اوج: $peakCount تماس" else "Peak: $peakCount",
                color = MsnAccentSoft,
                fontSize = 11.sp,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold
              )
            }
            Spacer(modifier = Modifier.height(16.dp))

            val points = analytics.dailyVolumes.map { it.second.toFloat() }
            val days = analytics.dailyVolumes.map { it.first }

            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MsnSecondary.copy(alpha = 0.7f))
                .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
              Canvas(modifier = Modifier.fillMaxSize()) {
                val maxVal = peakCount.toFloat().coerceAtLeast(4f) * 1.15f
                val widthStep = size.width / (points.size - 1).coerceAtLeast(1)

                for (g in 1..3) {
                  val gy = size.height * (g / 4f)
                  drawLine(
                    color = Color.White.copy(alpha = 0.06f),
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1.dp.toPx()
                  )
                }

                val coords = points.mapIndexed { index, value ->
                  Offset(
                    x = index * widthStep,
                    y = size.height - ((value * animProgress) / maxVal) * size.height
                  )
                }

                val strokePath = Path().apply {
                  moveTo(coords.first().x, coords.first().y)
                  for (i in 0 until coords.size - 1) {
                    val p0 = coords[i]
                    val p1 = coords[i + 1]
                    val cx = (p0.x + p1.x) / 2f
                    cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                  }
                }

                val fillPath = Path().apply {
                  addPath(strokePath)
                  lineTo(coords.last().x, size.height)
                  lineTo(coords.first().x, size.height)
                  close()
                }

                drawPath(
                  path = fillPath,
                  brush = Brush.verticalGradient(
                    colors = listOf(MsnAccent.copy(alpha = 0.38f), Color.Transparent)
                  )
                )

                drawPath(
                  path = strokePath,
                  brush = Brush.horizontalGradient(colors = listOf(MsnCyan, MsnAccent, MsnAccentSoft)),
                  style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                )

                coords.forEachIndexed { idx, pt ->
                  drawCircle(
                    color = if (idx == coords.lastIndex) MsnAccentSoft else Color.White,
                    radius = if (idx == coords.lastIndex) 5.dp.toPx() else 3.5.dp.toPx(),
                    center = pt
                  )
                }
              }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              days.forEach { d ->
                Text(d, color = MsnTextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
              }
            }
          }
        }
      }

      // Real Peak Usage Hours Bar Chart
      item {
        MsnGlassCard(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(22.dp)
        ) {
          Column(modifier = Modifier.padding(18.dp)) {
            Text(
              text = if (isFa) "توزیع ساعات تماس" else "Peak Usage Hours",
              color = MsnTextPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 15.sp
            )
            Spacer(modifier = Modifier.height(16.dp))

            Row(
              modifier = Modifier
                .fillMaxWidth()
                .height(130.dp),
              horizontalArrangement = Arrangement.SpaceAround,
              verticalAlignment = Alignment.Bottom
            ) {
              analytics.peakHours.forEach { (time, ratio) ->
                val isPeak = ratio > 0.80f
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.Bottom
                ) {
                  Text(
                    text = "${(ratio * 100).toInt()}%",
                    color = if (isPeak) MsnAccentSoft else MsnTextMuted,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMonoFamily
                  )
                  Spacer(modifier = Modifier.height(4.dp))
                  Box(
                    modifier = Modifier
                      .width(28.dp)
                      .height((90 * ratio * animProgress).dp.coerceAtLeast(6.dp))
                      .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                      .background(
                        if (isPeak) Brush.verticalGradient(listOf(MsnAccentSoft, MsnAccent))
                        else Brush.verticalGradient(listOf(MsnCyan.copy(alpha = 0.65f), MsnSurfaceVariant))
                      )
                  )
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(time, color = MsnTextSecondary, fontSize = 10.sp, fontFamily = JetBrainsMonoFamily)
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun RowScope.StatCard(
  title: String,
  value: String,
  badge: String,
  accent: Color,
  icon: ImageVector
) {
  MsnGlassCard(
    modifier = Modifier.weight(1f),
    shape = RoundedCornerShape(18.dp)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      horizontalAlignment = Alignment.Start
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Text(
          text = badge,
          color = accent,
          fontSize = 9.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1
        )
      }
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = value,
        color = MsnTextPrimary,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        fontFamily = JetBrainsMonoFamily
      )
      Text(
        text = title,
        color = MsnTextSecondary,
        fontSize = 10.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

@Composable
fun ActiveCallOverlay(
  call: ActiveCallState,
  viewModel: MsnViewModel
) {
  val devices by viewModel.devices.collectAsState()
  val webRtcStreamInfo by viewModel.webRtcStreamInfo.collectAsState()
  var showTransferDialog by remember { mutableStateOf(false) }
  val isFa = LanguageManager.currentLanguage == "fa"

  val micPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) {
      showTransferDialog = true
    }
  }

  BackHandler {
    if (showTransferDialog) {
      showTransferDialog = false
    } else {
      viewModel.endCall()
    }
  }

  val formattedTime = remember(call.durationSeconds) {
    val mins = call.durationSeconds / 60
    val secs = call.durationSeconds % 60
    String.format("%02d:%02d", mins, secs)
  }

  val infiniteTransition = rememberInfiniteTransition(label = "callRings")
  val ringScale by infiniteTransition.animateFloat(
    initialValue = 1f,
    targetValue = 1.55f,
    animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Restart),
    label = "ringScale"
  )
  val ringAlpha by infiniteTransition.animateFloat(
    initialValue = 0.45f,
    targetValue = 0f,
    animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Restart),
    label = "ringAlpha"
  )

  MsnAmbientBackground(
    modifier = Modifier
      .fillMaxSize()
      .background(MsnBg.copy(alpha = 0.97f))
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(horizontal = 20.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
      ) {
        Surface(
          color = MsnAccent.copy(alpha = 0.16f),
          shape = RoundedCornerShape(20.dp),
          border = BorderStroke(1.dp, MsnAccent.copy(alpha = 0.4f))
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            PulsingStatusDot(color = if (call.isOnHold) MsnAmber else MsnGreen, size = 7.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = if (call.isOnHold) (if (isFa) "تماس در انتظار" else "CALL ON HOLD")
              else LanguageManager.getString("active_call"),
              color = MsnAccentSoft,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              letterSpacing = 1.5.sp
            )
          }
        }

        Spacer(modifier = Modifier.height(22.dp))

        Box(
          modifier = Modifier.size(134.dp),
          contentAlignment = Alignment.Center
        ) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
              color = MsnAccent.copy(alpha = ringAlpha),
              radius = (size.minDimension / 3f) * ringScale,
              style = Stroke(width = 2.dp.toPx())
            )
          }
          Box(
            modifier = Modifier
              .size(102.dp)
              .clip(CircleShape)
              .background(
                Brush.radialGradient(
                  colors = listOf(MsnAccent.copy(alpha = 0.38f), MsnCardElevated)
                )
              )
              .border(2.dp, MsnAccent.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center
          ) {
            AvatarMonogram(name = call.contactName, size = 80.dp)
          }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(call.contactName, color = MsnTextPrimary, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(2.dp))
        Text(call.phoneNumber, color = MsnTextSecondary, fontSize = 15.sp, fontFamily = JetBrainsMonoFamily)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = formattedTime,
          color = if (call.isOnHold) MsnAmber else MsnGreen,
          fontSize = 22.sp,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(12.dp))

        MsnGlassCard(shape = RoundedCornerShape(14.dp)) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MsnGreen, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "${call.audioRoute} • ${call.selectedDeviceName} (${call.selectedSimName})",
              color = MsnTextSecondary,
              fontSize = 11.sp
            )
          }
        }

        AnimatedVisibility(visible = webRtcStreamInfo.state != WebRtcStreamState.IDLE) {
          val isLive = webRtcStreamInfo.state == WebRtcStreamState.STREAMING
          val rtcColor = when (webRtcStreamInfo.state) {
            WebRtcStreamState.STREAMING -> MsnGreen
            WebRtcStreamState.ERROR -> MsnRed
            else -> MsnCyan
          }
          Spacer(modifier = Modifier.height(10.dp))
          MsnGlassCard(
            highlighted = isLive,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                PulsingStatusDot(color = rtcColor, size = 8.dp, isPulsing = isLive || webRtcStreamInfo.state == WebRtcStreamState.CONNECTING)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                  Text(
                    text = if (isLive) LanguageManager.getString("webrtc_audio_live") else LanguageManager.getString("webrtc_connecting"),
                    color = rtcColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                  )
                  Text(
                    text = "${webRtcStreamInfo.peerName.ifBlank { "Peer" }} • ICE: ${webRtcStreamInfo.iceStatus}",
                    color = MsnTextSecondary,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMonoFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
              }
              TextButton(
                onClick = { viewModel.stopWebRtcAudio() },
                modifier = Modifier.testTag("active_call_stop_webrtc")
              ) {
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
      }

      // Real Audio & Transfer Control Deck
      MsnGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp)
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            CallControlButton(
              icon = if (call.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
              label = if (call.isMuted) LanguageManager.getString("unmute") else LanguageManager.getString("mute"),
              isActive = call.isMuted,
              onClick = { viewModel.toggleMute() }
            )
            CallControlButton(
              icon = Icons.Default.VolumeUp,
              label = LanguageManager.getString("speaker"),
              isActive = call.isSpeakerOn,
              onClick = { viewModel.toggleSpeaker() }
            )
            CallControlButton(
              icon = Icons.Default.Pause,
              label = LanguageManager.getString("hold"),
              isActive = call.isOnHold,
              onClick = { viewModel.toggleHold() }
            )
          }

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            CallControlButton(
              icon = Icons.Default.SwapCalls,
              label = LanguageManager.getString("transfer"),
              isActive = webRtcStreamInfo.state != WebRtcStreamState.IDLE,
              onClick = {
                val hasMic = com.example.telecom.LocalDeviceInspector.hasPermission(
                  viewModel.getApplication(),
                  Manifest.permission.RECORD_AUDIO
                )
                if (hasMic) {
                  showTransferDialog = true
                } else {
                  micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
              }
            )
            CallControlButton(
              icon = Icons.Default.HeadsetMic,
              label = call.audioRoute,
              isActive = call.audioRoute != "Earpiece",
              onClick = { viewModel.cycleAudioRoute() }
            )
          }
        }
      }

      // Persistent full-width hang-up action, outside the scrollable call details
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(66.dp)
          .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = MsnRed, spotColor = MsnRed)
          .clip(RoundedCornerShape(22.dp))
          .background(
            Brush.horizontalGradient(
              colors = listOf(Color(0xFFFF5266), MsnRed, Color(0xFFB71C1C))
            )
          )
          .clickable { viewModel.endCall() }
          .testTag("end_call_button"),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Icon(
          Icons.Default.CallEnd,
          contentDescription = LanguageManager.getString("end_call"),
          tint = Color.White,
          modifier = Modifier.size(26.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = if (isFa) "پایان تماس" else "End call",
          color = Color.White,
          fontSize = 17.sp,
          fontWeight = FontWeight.ExtraBold
        )
      }
    }

    if (showTransferDialog) {
      AlertDialog(
        onDismissRequest = { showTransferDialog = false },
        title = {
          Text(
            if (isFa) "انتقال تماس و صوت WebRTC به دستگاه" else "Forward Call & WebRTC Audio",
            color = MsnTextPrimary,
            fontWeight = FontWeight.Bold
          )
        },
        text = {
          LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(devices.filter { it.status == DeviceStatus.CONNECTED }) { dev ->
              MsnGlassCard(
                shape = RoundedCornerShape(14.dp),
                onClick = {
                  viewModel.transferCall(dev.name)
                  showTransferDialog = false
                }
              ) {
                Column(modifier = Modifier.padding(14.dp)) {
                  Text(dev.name, color = MsnTextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                  Text("${dev.role.name} • ${dev.ipAddress}", color = MsnTextSecondary, fontSize = 12.sp)
                }
              }
            }
          }
        },
        confirmButton = {
          TextButton(onClick = { showTransferDialog = false }) {
            Text(LanguageManager.getString("cancel"), color = MsnAccent, fontWeight = FontWeight.Bold)
          }
        },
        containerColor = MsnCard,
        shape = RoundedCornerShape(24.dp)
      )
    }
  }
}

@Composable
fun CallControlButton(
  icon: ImageVector,
  label: String,
  isActive: Boolean,
  onClick: () -> Unit
) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
      modifier = Modifier
        .size(56.dp)
        .clip(CircleShape)
        .background(
          if (isActive) Brush.linearGradient(listOf(MsnAccent, Color(0xFFD90053)))
          else Brush.linearGradient(listOf(MsnSecondary, MsnCard))
        )
        .border(
          width = 1.dp,
          color = if (isActive) MsnAccentSoft else MsnBorderSubtle,
          shape = CircleShape
        )
        .clickable(onClick = onClick),
      contentAlignment = Alignment.Center
    ) {
      Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
    }
    Spacer(modifier = Modifier.height(6.dp))
    Text(label, color = if (isActive) MsnTextPrimary else MsnTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
  }
}
