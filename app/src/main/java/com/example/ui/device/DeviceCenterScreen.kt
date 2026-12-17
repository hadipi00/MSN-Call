package com.example.ui.device

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.util.LanguageManager
import com.example.viewmodel.MsnViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun DeviceCenterScreen(
  viewModel: MsnViewModel,
  onOpenGuide: () -> Unit = {}
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current

  val devices by viewModel.devices.collectAsState()
  val localDevice by viewModel.localDevice.collectAsState()
  val discoveredPeers by viewModel.discoveredPeers.collectAsState()
  val isMeshScanning by viewModel.isMeshScanning.collectAsState()
  val meshPort by viewModel.meshPort.collectAsState()
  val groups by viewModel.deviceGroups.collectAsState()
  val permissionStatuses by viewModel.permissionStatuses.collectAsState()
  val diagnosticReport by viewModel.diagnosticReport.collectAsState()
  val simForwardingMode by viewModel.simForwardingMode.collectAsState()
  val webRtcStreamInfo by viewModel.webRtcStreamInfo.collectAsState()
  val isBluetoothSupported by viewModel.isBluetoothSupported.collectAsState()
  val isBluetoothEnabled by viewModel.isBluetoothEnabled.collectAsState()
  val isBluetoothScanning by viewModel.isBluetoothScanning.collectAsState()
  val bluetoothCandidates by viewModel.bluetoothCandidates.collectAsState()

  var selectedGroupFilter by remember { mutableStateOf("All") }
  var selectedDeviceDetailId by remember { mutableStateOf<String?>(null) }
  var showPairingDialog by remember { mutableStateOf(false) }
  var showStoreInfoDialog by remember { mutableStateOf(false) }
  var showPermissionsMatrix by remember { mutableStateOf(false) }

  val isFa = LanguageManager.currentLanguage == "fa"
  val selectedDeviceDetail = remember(devices, selectedDeviceDetailId) {
    devices.firstOrNull { it.id == selectedDeviceDetailId }
  }

  val permLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) {
    viewModel.onPermissionsUpdated()
  }

  val btEnableLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult()
  ) {
    viewModel.refreshBluetoothState()
  }

  val btDiscoverableLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult()
  ) {
    viewModel.refreshBluetoothState()
  }

  val missingPerms = remember(permissionStatuses) {
    permissionStatuses.filter { !it.isGranted }
  }

  val hasBtPerms = remember(permissionStatuses) {
    com.example.telecom.LocalDeviceInspector.hasBluetoothConnectPermission(context) &&
      com.example.telecom.LocalDeviceInspector.hasBluetoothScanPermission(context)
  }

  val connectedCount = devices.count { it.status == DeviceStatus.CONNECTED }
  val filteredDevices = if (selectedGroupFilter == "All") devices else devices.filter { it.groupName == selectedGroupFilter }
  val unpairedPeers = remember(discoveredPeers, devices) {
    val pairedIds = devices.map { it.id }.toSet()
    discoveredPeers.filterNot { it.id in pairedIds }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      contentPadding = PaddingValues(top = 10.dp, bottom = 14.dp)
    ) {
      // Top Action Header
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = LanguageManager.getString("device_center"),
              color = MsnTextPrimary,
              fontSize = 24.sp,
              fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
              PulsingStatusDot(color = if (connectedCount > 0) MsnGreen else MsnRed, size = 8.dp)
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "$connectedCount ${LanguageManager.getString("connected_devices")} • :$meshPort",
                color = MsnTextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            IconButton(
              onClick = onOpenGuide,
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MsnCardElevated)
                .border(1.dp, MsnAccent.copy(alpha = 0.45f), CircleShape)
                .testTag("device_guide_button")
            ) {
              Icon(Icons.Outlined.HelpOutline, contentDescription = LanguageManager.getString("guide_title"), tint = MsnAccentSoft, modifier = Modifier.size(20.dp))
            }

            IconButton(
              onClick = { showStoreInfoDialog = true },
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MsnCardElevated)
                .border(1.dp, MsnBorderSubtle, CircleShape)
            ) {
              Icon(Icons.Outlined.VerifiedUser, contentDescription = "Store & Privacy Info", tint = MsnCyan, modifier = Modifier.size(20.dp))
            }

            Surface(
              onClick = { showPairingDialog = true },
              color = MsnAccent,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .heightIn(min = 48.dp)
                .shadow(10.dp, RoundedCornerShape(14.dp), ambientColor = MsnAccent, spotColor = MsnAccent)
                .testTag("pair_device_button")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = LanguageManager.getString("pair_device"),
                  color = Color.White,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }
        }
      }

      // Live Mesh Radar & Real Hardware Diagnostics Card
      item {
        DeviceMeshRadarCard(
          devices = devices,
          discoveredCount = unpairedPeers.size,
          isScanning = isMeshScanning,
          report = diagnosticReport,
          onRunDiagnostics = { viewModel.runRealDiagnostics() },
          onRefreshMesh = { viewModel.refreshMeshScan() }
        )
      }

      // Bluetooth Direct Link & Pairing Card
      item {
        BluetoothMeshCard(
          isSupported = isBluetoothSupported,
          isEnabled = isBluetoothEnabled,
          hasPermissions = hasBtPerms,
          isScanning = isBluetoothScanning,
          candidates = bluetoothCandidates,
          onRequestPermissions = {
            permLauncher.launch(com.example.telecom.LocalDeviceInspector.requiredBluetoothPermissions())
          },
          onEnableBluetooth = {
            btEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
          },
          onMakeVisible = {
            val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
              putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
            }
            btDiscoverableLauncher.launch(intent)
          },
          onStartScan = { viewModel.startBluetoothScan() },
          onOpenBtSettings = {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
          },
          onConnectCandidate = { candidate ->
            viewModel.connectBluetoothCandidate(candidate, "Home")
          }
        )
      }

      // Dual-SIM Call Forwarding Filter Card (SIM 1 / SIM 2 / Both)
      item {
        MsnGlassCard(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(20.dp)
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.SimCard, contentDescription = null, tint = MsnAccent, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = LanguageManager.getString("sim_forwarding_title"),
                  color = MsnTextPrimary,
                  fontWeight = FontWeight.Bold,
                  fontSize = 14.sp
                )
                Text(
                  text = if (isFa) "تعیین کنید تماس‌ها از کدام سیم‌کارت به گوشی دوم منتقل شوند"
                  else "Choose whether calls forward from SIM 1, SIM 2, or both SIMs",
                  color = MsnTextSecondary,
                  fontSize = 11.sp
                )
              }
            }
            com.example.ui.guide.SimForwardingModeSelector(
              currentMode = simForwardingMode,
              simNames = localDevice.simCards.map { "SIM ${it.slotIndex}: ${it.carrierName}" },
              onSelect = { viewModel.setSimForwardingMode(it) }
            )
          }
        }
      }

      // Runtime Permissions Matrix Summary Card
      item {
        MsnGlassCard(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(20.dp),
          onClick = { showPermissionsMatrix = !showPermissionsMatrix }
        ) {
          Column(modifier = Modifier.padding(14.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                  modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background((if (missingPerms.isEmpty()) MsnGreen else MsnAmber).copy(alpha = 0.16f)),
                  contentAlignment = Alignment.Center
                ) {
                  Icon(
                    imageVector = if (missingPerms.isEmpty()) Icons.Default.VerifiedUser else Icons.Default.Security,
                    contentDescription = null,
                    tint = if (missingPerms.isEmpty()) MsnGreen else MsnAmber,
                    modifier = Modifier.size(18.dp)
                  )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                  Text(
                    text = if (isFa) "مجوزهای مخابراتی سیستم" else "System Telecom Permissions",
                    color = MsnTextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                  )
                  val grantedCount = permissionStatuses.count { it.isGranted }
                  Text(
                    text = if (isFa) "$grantedCount از ${permissionStatuses.size} مجوز فعال"
                    else "$grantedCount of ${permissionStatuses.size} granted",
                    color = if (missingPerms.isEmpty()) MsnGreen else MsnAmber,
                    fontSize = 11.sp
                  )
                }
              }

              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (missingPerms.isNotEmpty()) {
                  Surface(
                    onClick = {
                      permLauncher.launch(missingPerms.map { it.permission }.toTypedArray())
                    },
                    color = MsnAccent,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("grant_all_perms_button")
                  ) {
                    Text(
                      text = LanguageManager.getString("grant_permissions"),
                      color = Color.White,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                  }
                }
                Icon(
                  imageVector = if (showPermissionsMatrix) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                  contentDescription = "Toggle permissions matrix",
                  tint = MsnTextSecondary
                )
              }
            }

            AnimatedVisibility(visible = showPermissionsMatrix) {
              Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                HorizontalDivider(color = MsnBorderSubtle)
                permissionStatuses.forEach { perm ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = if (isFa) perm.titleFa else perm.titleEn,
                      color = MsnTextSecondary,
                      fontSize = 12.sp
                    )
                    Surface(
                      color = (if (perm.isGranted) MsnGreen else MsnAmber).copy(alpha = 0.14f),
                      shape = RoundedCornerShape(6.dp)
                    ) {
                      Text(
                        text = if (perm.isGranted) (if (isFa) "فعال" else "GRANTED") else (if (isFa) "نیازمند تایید" else "MISSING"),
                        color = if (perm.isGranted) MsnGreen else MsnAmber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      // Discovered Nearby NSD Wi-Fi Peers
      if (unpairedPeers.isNotEmpty()) {
        item {
          Text(
            text = if (isFa) "دستگاه‌های یافت‌شده در شبکه Wi-Fi" else "DISCOVERED ON LOCAL WI-FI MESH",
            color = MsnCyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.1.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
          )
        }
        items(unpairedPeers, key = { "peer_${it.id}" }) { peer ->
          MsnGlassCard(
            modifier = Modifier.fillMaxWidth(),
            highlighted = true,
            shape = RoundedCornerShape(18.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.WifiTethering, contentDescription = null, tint = MsnCyan, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                  Text(peer.name, color = MsnTextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                  Text("${peer.ipAddress}:${peer.port} • ${peer.simCards.size} SIM", color = MsnTextSecondary, fontSize = 11.sp, fontFamily = JetBrainsMonoFamily)
                }
              }
              Button(
                onClick = { viewModel.pairDiscoveredPeer(peer, "Home") },
                colors = ButtonDefaults.buttonColors(containerColor = MsnCyan),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp)
              ) {
                Text(if (isFa) "اتصال" else "Pair", color = Color(0xFF041A21), fontWeight = FontWeight.Bold, fontSize = 12.sp)
              }
            }
          }
        }
      }

      // Scrollable Group Filter Pills
      item {
        LazyRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          item {
            GroupFilterPill(
              label = "${LanguageManager.getString("all")} (${devices.size})",
              selected = selectedGroupFilter == "All",
              onClick = { selectedGroupFilter = "All" }
            )
          }
          items(groups) { group ->
            val count = devices.count { it.groupName == group }
            val groupNameLocal = when (group) {
              "Home" -> LanguageManager.getString("home")
              "Work" -> LanguageManager.getString("work")
              "Personal" -> LanguageManager.getString("personal")
              else -> group
            }
            GroupFilterPill(
              label = "$groupNameLocal ($count)",
              selected = selectedGroupFilter == group,
              onClick = { selectedGroupFilter = group }
            )
          }
        }
      }

      // Device Cards
      items(filteredDevices, key = { it.id }) { device ->
        val isStreamingToThisPeer = webRtcStreamInfo.state != WebRtcStreamState.IDLE &&
          (webRtcStreamInfo.peerIp == device.ipAddress || webRtcStreamInfo.peerName == device.name)
        StunningDeviceCard(
          device = device,
          isWebRtcStreaming = isStreamingToThisPeer,
          onClick = { selectedDeviceDetailId = device.id },
          onDisconnect = {
            if (device.status == DeviceStatus.CONNECTED) viewModel.disconnectDevice(device.id)
            else viewModel.reconnectDevice(device.id)
          },
          onSetPreferred = { viewModel.setPreferredCallingDevice(device.id) },
          onWebRtcRoute = {
            if (isStreamingToThisPeer) {
              viewModel.stopWebRtcAudio()
            } else if (com.example.telecom.LocalDeviceInspector.hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
              viewModel.requestForwardWithSimCheck(device)
            } else {
              permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            }
          }
        )
      }
    }

    // Device Detail & Management Modal
    if (selectedDeviceDetail != null) {
      DeviceDetailDialog(
        device = selectedDeviceDetail,
        groups = groups,
        onDismiss = { selectedDeviceDetailId = null },
        viewModel = viewModel
      )
    }

    // Real Wi-Fi Mesh Pairing Dialog
    if (showPairingDialog) {
      val localUri = "msncall://${localDevice.ipAddress}:$meshPort/${localDevice.id}/${localDevice.name.replace(" ", "_")}"
      var manualAddress by remember { mutableStateOf("") }
      var aliasInput by remember { mutableStateOf("") }
      var selectedGroup by remember { mutableStateOf("Home") }

      AlertDialog(
        onDismissRequest = { showPairingDialog = false },
        title = {
          Text(
            if (isFa) "جفت‌سازی شبکه محلی Wi-Fi" else "Wi-Fi Mesh Pairing",
            color = MsnTextPrimary,
            fontWeight = FontWeight.Bold
          )
        },
        text = {
          LazyColumn(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            item {
              Box(
                modifier = Modifier
                  .size(164.dp)
                  .clip(RoundedCornerShape(22.dp))
                  .background(MsnSecondary)
                  .border(2.dp, Brush.linearGradient(listOf(MsnAccent, MsnCyan)), RoundedCornerShape(22.dp))
                  .padding(16.dp),
                contentAlignment = Alignment.Center
              ) {
                DeterministicQrMatrix(
                  payload = localUri,
                  modifier = Modifier.fillMaxSize()
                )
              }
            }
            item {
              Surface(
                onClick = { clipboard.setText(AnnotatedString("${localDevice.ipAddress}:$meshPort")) },
                color = MsnSecondary,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MsnCyan.copy(alpha = 0.4f))
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(Icons.Default.ContentCopy, contentDescription = "Copy address", tint = MsnCyan, modifier = Modifier.size(14.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = "${localDevice.ipAddress}:$meshPort",
                    color = MsnCyan,
                    fontSize = 12.sp,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold
                  )
                }
              }
            }
            item {
              Text(
                if (isFa) "برای اتصال مستقیم به دستگاه دیگر روی همین Wi-Fi، آدرس IP:Port یا کد جفت‌سازی آن دستگاه را وارد کنید:"
                else "Enter the IP:Port or msncall:// code of another MSN Call device on the same Wi-Fi:",
                color = MsnTextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
              )
            }
            item {
              OutlinedTextField(
                value = manualAddress,
                onValueChange = { manualAddress = it },
                label = { Text("IP:Port (e.g. 192.168.1.45:42100)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
              )
            }
            item {
              OutlinedTextField(
                value = aliasInput,
                onValueChange = { aliasInput = it },
                label = { Text(if (isFa) "نام دلخواه (اختیاری)" else "Custom Name (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
              )
            }
            item {
              LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(groups) { grp ->
                  GroupFilterPill(
                    label = grp,
                    selected = selectedGroup == grp,
                    onClick = { selectedGroup = grp }
                  )
                }
              }
            }
          }
        },
        confirmButton = {
          Button(
            onClick = {
              viewModel.pairDeviceByAddress(manualAddress, aliasInput, selectedGroup)
              showPairingDialog = false
            },
            colors = ButtonDefaults.buttonColors(containerColor = MsnAccent),
            shape = RoundedCornerShape(14.dp)
          ) {
            Text(if (isFa) "اتصال واقعی" else "Connect Peer", fontWeight = FontWeight.Bold)
          }
        },
        dismissButton = {
          TextButton(onClick = { showPairingDialog = false }) {
            Text(LanguageManager.getString("cancel"), color = MsnTextSecondary)
          }
        },
        containerColor = MsnCard,
        shape = RoundedCornerShape(28.dp)
      )
    }

    // Store & Privacy Compliance Dialog
    if (showStoreInfoDialog) {
      AlertDialog(
        onDismissRequest = { showStoreInfoDialog = false },
        title = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Verified, contentDescription = null, tint = MsnAccent)
            Spacer(modifier = Modifier.width(8.dp))
            Text(LanguageManager.getString("store_compliance"), color = MsnTextPrimary, fontWeight = FontWeight.Bold)
          }
        },
        text = {
          LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            item {
              Text(LanguageManager.getString("store_compliance_desc"), color = MsnTextSecondary, fontSize = 13.sp)
            }
            item { HorizontalDivider(color = MsnBorderSubtle) }
            item {
              Text(LanguageManager.getString("permissions_justification"), color = MsnAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            item {
              Text(
                if (isFa)
                  "• دسترسی تماس و وضعیت تلفن: برقراری تماس مخابراتی و خواندن سیم‌کارت‌ها\n• مخاطبین و تاریخچه تماس: همگام‌سازی دفترچه تلفن و آمار واقعی\n• پیامک: ارسال و نمایش صندوق پیامک\n• شبکه محلی: کشف و ارتباط مستقیم بین دستگاه‌ها"
                else
                  "• Call & Phone State: Real telecom calling & active SIM detection.\n• Contacts & Call Log: Phonebook matching & real call analytics.\n• SMS: Reading inbox threads and transmitting real SMS.\n• Local Wi-Fi Mesh: NSD discovery & direct peer sockets.",
                color = MsnTextSecondary,
                fontSize = 12.sp
              )
            }
          }
        },
        confirmButton = {
          Button(
            onClick = { showStoreInfoDialog = false },
            colors = ButtonDefaults.buttonColors(containerColor = MsnAccent),
            shape = RoundedCornerShape(12.dp)
          ) {
            Text(LanguageManager.getString("got_it"), fontWeight = FontWeight.Bold)
          }
        },
        containerColor = MsnCard,
        shape = RoundedCornerShape(24.dp)
      )
    }
  }
}

@Composable
fun DeviceMeshRadarCard(
  devices: List<Device>,
  discoveredCount: Int,
  isScanning: Boolean,
  report: DiagnosticReport?,
  onRunDiagnostics: () -> Unit,
  onRefreshMesh: () -> Unit
) {
  val isFa = LanguageManager.currentLanguage == "fa"
  val infiniteTransition = rememberInfiniteTransition(label = "radar")
  val sweepAngle by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = 360f,
    animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart),
    label = "sweep"
  )

  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    highlighted = true,
    shape = RoundedCornerShape(24.dp)
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Box(
          modifier = Modifier.size(96.dp),
          contentAlignment = Alignment.Center
        ) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f - 4.dp.toPx()

            drawCircle(color = MsnBorderSubtle, radius = maxR, style = Stroke(1.dp.toPx()))
            drawCircle(color = MsnBorderSubtle.copy(alpha = 0.7f), radius = maxR * 0.62f, style = Stroke(1.dp.toPx()))

            val rad = (sweepAngle * PI / 180.0).toFloat()
            val endPt = Offset(center.x + maxR * cos(rad), center.y + maxR * sin(rad))
            drawLine(
              brush = Brush.linearGradient(listOf(MsnAccent, Color.Transparent), start = center, end = endPt),
              start = center,
              end = endPt,
              strokeWidth = if (isScanning) 2.8.dp.toPx() else 1.8.dp.toPx()
            )

            val activeDevices = devices.filter { it.status == DeviceStatus.CONNECTED }
            activeDevices.forEachIndexed { idx, dev ->
              val angle = ((idx * (360f / activeDevices.size.coerceAtLeast(1))) - 90f) * PI / 180.0
              val dist = maxR * 0.74f
              val nodePt = Offset(
                center.x + (dist * cos(angle)).toFloat(),
                center.y + (dist * sin(angle)).toFloat()
              )
              drawLine(
                color = MsnCyan.copy(alpha = 0.35f),
                start = center,
                end = nodePt,
                strokeWidth = 1.dp.toPx()
              )
              drawCircle(
                color = if (dev.role == DeviceRole.PRIMARY) MsnAccent else MsnCyan,
                radius = 4.5.dp.toPx(),
                center = nodePt
              )
            }

            drawCircle(color = MsnGreen, radius = 6.dp.toPx(), center = center)
          }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = if (isFa) "رادار شبکه مش و سخت‌افزار" else "Live Mesh Radar & Telemetry",
            color = MsnTextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = if (report != null) {
              "${report.networkStatus} • ${report.activeAudioRoute}"
            } else if (isScanning) {
              if (isFa) "اسکن mDNS روی شبکه محلی فعال است ($discoveredCount همتا)"
              else "NSD Wi-Fi discovery active ($discoveredCount nearby)"
            } else {
              if (isFa) "آماده بررسی وضعیت واقعی سخت‌افزار و شبکه"
              else "Inspect real audio hardware, SIMs, and socket status"
            },
            color = if (report != null) MsnGreen else MsnTextSecondary,
            fontSize = 12.sp
          )
          Spacer(modifier = Modifier.height(10.dp))

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
              onClick = onRunDiagnostics,
              color = MsnAccent.copy(alpha = 0.18f),
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, MsnAccent.copy(alpha = 0.5f)),
              modifier = Modifier.testTag("run_diagnostics_button")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.Radar, contentDescription = null, tint = MsnAccentSoft, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = if (isFa) "عیب‌یابی واقعی" else "Diagnostics",
                  color = Color.White,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            }

            Surface(
              onClick = onRefreshMesh,
              color = MsnCyan.copy(alpha = 0.14f),
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, MsnCyan.copy(alpha = 0.45f)),
              modifier = Modifier.testTag("scan_mesh_button")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.WifiFind, contentDescription = null, tint = MsnCyan, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = if (isFa) "اسکن Wi-Fi" else "Scan Wi-Fi",
                  color = MsnCyan,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }
        }
      }

      AnimatedVisibility(visible = report != null) {
        report?.let { r ->
          Column {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              DiagnosticMiniPill(
                label = "RX/TX",
                value = if (r.audioRxReady && r.audioTxReady) "Ready" else "Partial",
                color = if (r.audioRxReady && r.audioTxReady) MsnGreen else MsnAmber,
                modifier = Modifier.weight(1f)
              )
              DiagnosticMiniPill(
                label = "Route",
                value = r.activeAudioRoute,
                color = MsnCyan,
                modifier = Modifier.weight(1f)
              )
              DiagnosticMiniPill(
                label = "Port",
                value = ":${r.meshPort}",
                color = MsnAccentSoft,
                modifier = Modifier.weight(1f)
              )
            }
          }
        }
      }
    }
  }
}

@Composable
fun DiagnosticMiniPill(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(MsnSecondary.copy(alpha = 0.85f))
      .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
      .padding(horizontal = 8.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(label, color = MsnTextMuted, fontSize = 10.sp)
    Text(value, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMonoFamily, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
fun GroupFilterPill(
  label: String,
  selected: Boolean,
  onClick: () -> Unit
) {
  Surface(
    onClick = onClick,
    color = if (selected) MsnAccent else MsnCardElevated,
    shape = RoundedCornerShape(14.dp),
    border = BorderStroke(1.dp, if (selected) MsnAccentSoft else MsnBorderSubtle)
  ) {
    Text(
      text = label,
      color = if (selected) Color.White else MsnTextSecondary,
      fontSize = 12.sp,
      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
    )
  }
}

@Composable
fun StunningDeviceCard(
  device: Device,
  isWebRtcStreaming: Boolean = false,
  onClick: () -> Unit,
  onDisconnect: () -> Unit,
  onSetPreferred: () -> Unit,
  onWebRtcRoute: () -> Unit = {}
) {
  val isFa = LanguageManager.currentLanguage == "fa"
  val isConnected = device.status == DeviceStatus.CONNECTED

  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    highlighted = device.isPreferredCalling || device.isLocalDevice || isWebRtcStreaming,
    shape = RoundedCornerShape(22.dp),
    onClick = onClick
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          Box(
            modifier = Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(16.dp))
              .background(
                Brush.linearGradient(
                  listOf(MsnAccent.copy(alpha = 0.25f), MsnCyan.copy(alpha = 0.14f))
                )
              )
              .border(1.dp, MsnAccent.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
          ) {
            Icon(
              imageVector = if (device.role == DeviceRole.PRIMARY) Icons.Default.PhoneAndroid else Icons.Default.TabletMac,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(24.dp)
            )
          }
          Spacer(modifier = Modifier.width(12.dp))
          Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                text = device.name,
                color = MsnTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              if (device.isLocalDevice) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(color = MsnCyan.copy(alpha = 0.18f), shape = RoundedCornerShape(6.dp)) {
                  Text(
                    text = LanguageManager.getString("this_device"),
                    color = MsnCyan,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                  )
                }
              }
              if (device.isPreferredCalling) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(color = MsnAccent, shape = RoundedCornerShape(6.dp)) {
                  Text(
                    text = if (isFa) "اصلی" else "PREFERRED",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                  )
                }
              }
              if (isWebRtcStreaming) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(color = MsnGreen.copy(alpha = 0.2f), shape = RoundedCornerShape(6.dp)) {
                  Text(
                    text = "WebRTC",
                    color = MsnGreen,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                  )
                }
              }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text = "${device.manufacturer} ${device.model} • ${device.androidVersion}",
              color = MsnTextSecondary,
              fontSize = 11.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }

        PulsingStatusDot(
          color = if (isConnected) MsnGreen else MsnRed,
          size = 8.dp,
          isPulsing = isConnected
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(MsnSecondary.copy(alpha = 0.78f))
          .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        DeviceMetricBadge(
          icon = if (device.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
          label = "${device.batteryLevel}%",
          tint = if (device.batteryLevel > 25) MsnGreen else MsnRed
        )
        DeviceMetricBadge(
          icon = Icons.Default.NetworkCell,
          label = device.networkType,
          tint = MsnCyan
        )
        DeviceMetricBadge(
          icon = Icons.Default.SimCard,
          label = "${device.simCards.size} SIM",
          tint = MsnAccentSoft
        )
        Text(
          text = when {
            device.bluetoothAddress.isNotBlank() && (device.ipAddress.isBlank() || device.ipAddress == "0.0.0.0") ->
              "BT ${device.bluetoothAddress.takeLast(8)}"
            else -> device.ipAddress
          },
          color = MsnTextMuted,
          fontSize = 10.sp,
          fontFamily = JetBrainsMonoFamily
        )
      }

      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Surface(
          color = if (device.bluetoothAddress.isNotBlank()) MsnCyan.copy(alpha = 0.14f) else MsnSurfaceVariant.copy(alpha = 0.7f),
          shape = RoundedCornerShape(8.dp)
        ) {
          val transportText = when (device.transport) {
            ConnectionTransport.BLUETOOTH -> "BT"
            ConnectionTransport.HYBRID -> "BT+WiFi"
            ConnectionTransport.WIFI_MESH -> "WiFi"
          }
          Text(
            text = "${device.role.name} • $transportText • ${device.groupName}",
            color = if (device.bluetoothAddress.isNotBlank()) MsnCyan else MsnTextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          if (!device.isLocalDevice && isConnected) {
            Surface(
              onClick = onWebRtcRoute,
              color = (if (isWebRtcStreaming) MsnRed else MsnCyan).copy(alpha = 0.16f),
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, (if (isWebRtcStreaming) MsnRed else MsnCyan).copy(alpha = 0.45f)),
              modifier = Modifier.testTag("device_webrtc_route_${device.id}")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(
                  imageVector = if (isWebRtcStreaming) Icons.Default.CallEnd else Icons.Default.HeadsetMic,
                  contentDescription = LanguageManager.getString("webrtc_route_btn"),
                  tint = if (isWebRtcStreaming) MsnRed else MsnCyan,
                  modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = if (isWebRtcStreaming) LanguageManager.getString("webrtc_end_btn") else "WebRTC",
                  color = if (isWebRtcStreaming) MsnRed else MsnCyan,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }

          if (!device.isPreferredCalling) {
            Surface(
              onClick = onSetPreferred,
              color = MsnAccent.copy(alpha = 0.14f),
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, MsnAccent.copy(alpha = 0.35f))
            ) {
              Text(
                text = LanguageManager.getString("set_preferred"),
                color = MsnAccentSoft,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
              )
            }
          }

          if (!device.isLocalDevice) {
            Surface(
              onClick = onDisconnect,
              color = (if (isConnected) MsnRed else MsnGreen).copy(alpha = 0.14f),
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, (if (isConnected) MsnRed else MsnGreen).copy(alpha = 0.35f))
            ) {
              Text(
                text = if (isConnected) LanguageManager.getString("disconnect") else LanguageManager.getString("reconnect"),
                color = if (isConnected) MsnRed else MsnGreen,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
              )
            }
          }
        }
      }
    }
  }
}

@Composable
fun DeviceMetricBadge(icon: ImageVector, label: String, tint: Color) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
    Spacer(modifier = Modifier.width(4.dp))
    Text(label, color = MsnTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = JetBrainsMonoFamily)
  }
}

@Composable
fun DeviceDetailDialog(
  device: Device,
  groups: List<String>,
  onDismiss: () -> Unit,
  viewModel: MsnViewModel
) {
  val isFa = LanguageManager.currentLanguage == "fa"
  var editedName by remember(device.id) { mutableStateOf(device.name) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Devices, contentDescription = null, tint = MsnAccent)
        Spacer(modifier = Modifier.width(10.dp))
        Text(device.name, color = MsnTextPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    },
    text = {
      LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        item {
          OutlinedTextField(
            value = editedName,
            onValueChange = { editedName = it },
            label = { Text(if (isFa) "نام دستگاه" else "Device Alias") },
            singleLine = true,
            trailingIcon = {
              IconButton(onClick = { viewModel.renameDevice(device.id, editedName) }) {
                Icon(Icons.Default.Check, contentDescription = "Save name", tint = MsnGreen)
              }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
          )
        }
        item {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            groups.forEach { grp ->
              GroupFilterPill(
                label = grp,
                selected = device.groupName == grp,
                onClick = { viewModel.changeDeviceGroup(device.id, grp) }
              )
            }
          }
        }
        item {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeviceRole.entries.forEach { role ->
              GroupFilterPill(
                label = role.name,
                selected = device.role == role,
                onClick = { viewModel.changeDeviceRole(device.id, role) }
              )
            }
          }
        }
        item { HorizontalDivider(color = MsnBorderSubtle) }
        item { DetailRow("Model", device.model) }
        item { DetailRow("Manufacturer", device.manufacturer) }
        item { DetailRow("OS", device.androidVersion) }
        item { DetailRow("IP : Port", "${device.ipAddress}:${device.port}") }
        if (device.bluetoothAddress.isNotBlank()) {
          item { DetailRow("Bluetooth MAC", device.bluetoothAddress) }
        }
        item { DetailRow("Transport", device.transport.name) }
        item { DetailRow("Battery", "${device.batteryLevel}%${if (device.isCharging) " ⚡" else ""}") }
        item { DetailRow("Network", device.networkType) }
        item { DetailRow("Audio RX", if (device.audioRxCompatible) "Ready" else "Unavailable") }
        item { DetailRow("Audio TX", if (device.audioTxCompatible) "Ready" else "Unavailable") }
        item { DetailRow("Last Sync", device.lastSyncTime) }
        if (!device.isLocalDevice) {
          item {
            Spacer(modifier = Modifier.height(4.dp))
            Button(
              onClick = { viewModel.syncContactsFromPeer(device) },
              colors = ButtonDefaults.buttonColors(containerColor = MsnCyan),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
              Icon(Icons.Default.Sync, contentDescription = null, tint = Color(0xFF041A21), modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = LanguageManager.getString("sync_caller_id"),
                color = Color(0xFF041A21),
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
              )
            }
          }
          item {
            val context = LocalContext.current
            Button(
              onClick = {
                if (com.example.telecom.LocalDeviceInspector.hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
                  viewModel.requestForwardWithSimCheck(device)
                  onDismiss()
                }
              },
              colors = ButtonDefaults.buttonColors(containerColor = MsnAccent),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dialog_webrtc_route_button")
            ) {
              Icon(Icons.Default.HeadsetMic, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = LanguageManager.getString("webrtc_route_btn"),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
              )
            }
          }
        }
        if (device.simCards.isNotEmpty()) {
          item {
            Spacer(modifier = Modifier.height(6.dp))
            Text("SIM Cards & Carriers", color = MsnAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
          }
          items(device.simCards) { sim ->
            MsnGlassCard(shape = RoundedCornerShape(14.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column {
                  Text("${sim.carrierName} (Slot ${sim.slotIndex})", color = MsnTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                  if (sim.phoneNumber.isNotBlank()) {
                    Text(sim.phoneNumber, color = MsnTextSecondary, fontSize = 12.sp, fontFamily = JetBrainsMonoFamily)
                  }
                }
                SignalBarsIndicator(strength = sim.signalStrength)
              }
            }
          }
        }
      }
    },
    confirmButton = {
      if (!device.isLocalDevice) {
        TextButton(onClick = {
          viewModel.revokeDevice(device.id)
          onDismiss()
        }) {
          Text(LanguageManager.getString("revoke_access"), color = MsnRed, fontWeight = FontWeight.Bold)
        }
      }
    },
    dismissButton = {
      TextButton(onClick = {
        if (editedName != device.name) viewModel.renameDevice(device.id, editedName)
        onDismiss()
      }) {
        Text(LanguageManager.getString("close"), color = MsnAccent, fontWeight = FontWeight.Bold)
      }
    },
    containerColor = MsnCard,
    shape = RoundedCornerShape(24.dp)
  )
}

@Composable
fun DetailRow(label: String, value: String, modifier: Modifier = Modifier) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween
  ) {
    Text(label, color = MsnTextSecondary, fontSize = 13.sp)
    Text(value, color = MsnTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = JetBrainsMonoFamily)
  }
}

@Composable
fun BluetoothMeshCard(
  isSupported: Boolean,
  isEnabled: Boolean,
  hasPermissions: Boolean,
  isScanning: Boolean,
  candidates: List<BluetoothPeerCandidate>,
  onRequestPermissions: () -> Unit,
  onEnableBluetooth: () -> Unit,
  onMakeVisible: () -> Unit,
  onStartScan: () -> Unit,
  onOpenBtSettings: () -> Unit,
  onConnectCandidate: (BluetoothPeerCandidate) -> Unit
) {
  val isFa = LanguageManager.currentLanguage == "fa"
  var expandedList by remember { mutableStateOf(true) }

  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    highlighted = isEnabled && hasPermissions,
    shape = RoundedCornerShape(22.dp)
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          Box(
            modifier = Modifier
              .size(40.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(MsnCyan.copy(alpha = 0.16f))
              .border(1.dp, MsnCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
          ) {
            Icon(
              imageVector = if (isScanning) Icons.Default.BluetoothSearching else Icons.Default.Bluetooth,
              contentDescription = null,
              tint = MsnCyan,
              modifier = Modifier.size(20.dp)
            )
          }
          Spacer(modifier = Modifier.width(10.dp))
          Column {
            Text(
              text = LanguageManager.getString("bt_mesh_title"),
              color = MsnTextPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 14.sp
            )
            Text(
              text = when {
                !isSupported -> if (isFa) "این دستگاه سخت‌افزار بلوتوث ندارد" else "Bluetooth hardware not present"
                !hasPermissions -> if (isFa) "برای اتصال مستقیم، مجوز بلوتوث را تایید کنید" else "Grant Bluetooth permissions for direct link"
                !isEnabled -> if (isFa) "بلوتوث خاموش است" else "Bluetooth is turned off"
                isScanning -> if (isFa) "در حال جستجوی گوشی‌های اطراف..." else "Searching nearby Bluetooth phones..."
                else -> if (isFa) "${candidates.size} دستگاه بلوتوث در دسترس (بدون نیاز به Wi-Fi)" else "${candidates.size} Bluetooth peers available (No Wi-Fi needed)"
              },
              color = if (isEnabled && hasPermissions) MsnCyan else MsnAmber,
              fontSize = 11.sp
            )
          }
        }

        if (isSupported && hasPermissions && isEnabled) {
          IconButton(
            onClick = { expandedList = !expandedList },
            modifier = Modifier.size(48.dp)
          ) {
            Icon(
              imageVector = if (expandedList) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
              contentDescription = "Toggle Bluetooth list",
              tint = MsnTextSecondary
            )
          }
        }
      }

      if (isSupported) {
        if (!hasPermissions) {
          Button(
            onClick = onRequestPermissions,
            colors = ButtonDefaults.buttonColors(containerColor = MsnCyan),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("bt_grant_perm_button")
          ) {
            Icon(Icons.Default.Bluetooth, contentDescription = null, tint = Color(0xFF041A21), modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = LanguageManager.getString("bt_grant_perm"),
              color = Color(0xFF041A21),
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp
            )
          }
        } else if (!isEnabled) {
          Button(
            onClick = onEnableBluetooth,
            colors = ButtonDefaults.buttonColors(containerColor = MsnCyan),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("bt_enable_button")
          ) {
            Icon(Icons.Default.Bluetooth, contentDescription = null, tint = Color(0xFF041A21), modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = LanguageManager.getString("bt_enable"),
              color = Color(0xFF041A21),
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp
            )
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Surface(
              onClick = onStartScan,
              color = MsnCyan.copy(alpha = 0.16f),
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, MsnCyan.copy(alpha = 0.5f)),
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bt_scan_button")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.BluetoothSearching, contentDescription = null, tint = MsnCyan, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = if (isScanning) LanguageManager.getString("bt_scanning") else LanguageManager.getString("bt_scan"),
                  color = MsnCyan,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }

            Surface(
              onClick = onMakeVisible,
              color = MsnAccent.copy(alpha = 0.16f),
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, MsnAccent.copy(alpha = 0.45f)),
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bt_visible_button")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.Visibility, contentDescription = null, tint = MsnAccentSoft, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = LanguageManager.getString("bt_make_visible"),
                  color = MsnAccentSoft,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }

            IconButton(
              onClick = onOpenBtSettings,
              modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MsnSecondary)
                .border(1.dp, MsnBorderSubtle, RoundedCornerShape(12.dp))
                .testTag("bt_settings_button")
            ) {
              Icon(Icons.Outlined.SettingsBluetooth, contentDescription = "Bluetooth Settings", tint = MsnTextSecondary, modifier = Modifier.size(18.dp))
            }
          }

          AnimatedVisibility(visible = expandedList) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              if (candidates.isEmpty()) {
                Text(
                  text = if (isFa) "هیچ دستگاهی پیدا نشد. در گوشی دیگر دکمه «قابل مشاهده شدن» و اینجا «اسکن بلوتوث» را بزنید."
                  else "No devices found yet. Tap Make Visible on the other phone and Scan Bluetooth here.",
                  color = MsnTextMuted,
                  fontSize = 11.sp
                )
              } else {
                candidates.take(8).forEach { cand ->
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .clip(RoundedCornerShape(14.dp))
                      .background(MsnSecondary.copy(alpha = 0.85f))
                      .border(
                        1.dp,
                        if (cand.isConnected) MsnGreen.copy(alpha = 0.55f) else MsnBorderSubtle,
                        RoundedCornerShape(14.dp)
                      )
                      .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                          text = cand.name,
                          color = MsnTextPrimary,
                          fontWeight = FontWeight.Bold,
                          fontSize = 13.sp,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                          color = (if (cand.isConnected) MsnGreen else if (cand.isBonded) MsnCyan else MsnAmber).copy(alpha = 0.16f),
                          shape = RoundedCornerShape(6.dp)
                        ) {
                          Text(
                            text = when {
                              cand.isConnected -> LanguageManager.getString("bt_connected_badge")
                              cand.isBonded -> if (isFa) "جفت‌شده" else "Paired"
                              else -> if (isFa) "یافت‌شده" else "Found"
                            },
                            color = if (cand.isConnected) MsnGreen else if (cand.isBonded) MsnCyan else MsnAmber,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                          )
                        }
                      }
                      Text(
                        text = cand.address,
                        color = MsnTextMuted,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily
                      )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                      onClick = { onConnectCandidate(cand) },
                      color = if (cand.isConnected) MsnGreen.copy(alpha = 0.18f) else MsnCyan,
                      shape = RoundedCornerShape(10.dp),
                      modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                      Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                      ) {
                        Text(
                          text = if (cand.isConnected) LanguageManager.getString("sync_caller_id").take(12) else LanguageManager.getString("bt_connect"),
                          color = if (cand.isConnected) MsnGreen else Color(0xFF041A21),
                          fontSize = 11.sp,
                          fontWeight = FontWeight.Bold
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}
