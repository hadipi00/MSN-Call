package com.example.ui.comm

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

private data class SmsThreadSummary(
  val normalizedKey: String,
  val phoneNumber: String,
  val contactName: String,
  val latestMessage: SmsMessage,
  val messageCount: Int
)

@Composable
fun CommunicationCenterScreen(
  viewModel: MsnViewModel
) {
  var selectedTab by remember { mutableStateOf(0) } // 0: Messages, 1: Contacts, 2: Call History
  val smsMessages by viewModel.smsMessages.collectAsState()
  val contacts by viewModel.contacts.collectAsState()
  val callRecords by viewModel.callRecords.collectAsState()
  val selectedDevice by viewModel.selectedPrimaryDevice.collectAsState()
  val selectedSim by viewModel.selectedSim.collectAsState()
  val permissionStatuses by viewModel.permissionStatuses.collectAsState()

  var searchQuery by remember { mutableStateOf("") }
  var showSendSmsDialog by remember { mutableStateOf(false) }
  var prefillPhone by remember { mutableStateOf("") }
  var prefillName by remember { mutableStateOf("") }
  var callFilter by remember { mutableStateOf<CallType?>(null) }

  // Active conversation thread overlay state
  var activeThreadKey by remember { mutableStateOf<String?>(null) }
  var activeThreadPhone by remember { mutableStateOf("") }
  var activeThreadName by remember { mutableStateOf("") }

  val isFa = LanguageManager.currentLanguage == "fa"

  val permMap = remember(permissionStatuses) { permissionStatuses.associateBy { it.key } }
  val smsPermGranted = (permMap["read_sms"]?.isGranted == true) && (permMap["send_sms"]?.isGranted == true)
  val contactsPermGranted = permMap["contacts"]?.isGranted == true
  val callLogPermGranted = permMap["call_log"]?.isGranted == true

  val commPermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) {
    viewModel.onPermissionsUpdated()
  }

  val requestCommPerms = {
    commPermLauncher.launch(
      arrayOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.SEND_SMS,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALL_LOG
      )
    )
  }

  // Group real SMS messages into conversation threads sorted by latest timestamp
  val smsThreads = remember(smsMessages) {
    smsMessages
      .groupBy { AndroidTelecomRepository.normalizePhone(it.phoneNumber).ifBlank { it.phoneNumber } }
      .map { (key, list) ->
        val sorted = list.sortedByDescending { it.timestampMillis }
        val latest = sorted.first()
        val displayName = sorted.firstOrNull { it.contactName != it.phoneNumber }?.contactName ?: latest.contactName
        SmsThreadSummary(
          normalizedKey = key,
          phoneNumber = latest.phoneNumber,
          contactName = displayName,
          latestMessage = latest,
          messageCount = list.size
        )
      }
      .sortedByDescending { it.latestMessage.timestampMillis }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
      // Telemetry Sync Header
      MsnGlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = true,
        shape = RoundedCornerShape(22.dp)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = LanguageManager.getString("comm_center"),
              color = MsnTextPrimary,
              fontSize = 22.sp,
              fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
              PulsingStatusDot(color = if (smsPermGranted || contactsPermGranted) MsnGreen else MsnAmber, size = 8.dp)
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "${selectedDevice?.name ?: "Primary"} • ${selectedSim?.carrierName ?: LanguageManager.getString("no_sim_short")}",
                color = MsnTextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          Surface(
            onClick = {
              prefillPhone = ""
              prefillName = ""
              showSendSmsDialog = true
            },
            color = MsnAccent,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .heightIn(min = 48.dp)
              .shadow(10.dp, RoundedCornerShape(14.dp), ambientColor = MsnAccent, spotColor = MsnAccent)
              .testTag("new_sms_button")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(Icons.Default.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = LanguageManager.getString("new_sms"),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }
        }
      }

      val needsPermForTab = when (selectedTab) {
        0 -> !smsPermGranted
        1 -> !contactsPermGranted
        else -> !callLogPermGranted
      }

      if (needsPermForTab) {
        Spacer(modifier = Modifier.height(10.dp))
        MsnPermissionCard(
          title = if (isFa) "دسترسی به پیامک، مخاطبین و تماس‌ها" else "Sync Real SMS, Contacts & Logs",
          description = if (isFa) "برای نمایش و ارسال پیامک واقعی و همگام‌سازی دفترچه تلفن، مجوزها را تایید کنید."
          else "Grant SMS, Contacts & Call Log permissions to load your real device threads and send messages.",
          onGrantClick = requestCommPerms
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      MsnSegmentedBar(
        items = listOf(
          SegmentedTabItem(LanguageManager.getString("messages"), Icons.Default.ChatBubbleOutline),
          SegmentedTabItem(LanguageManager.getString("contacts"), Icons.Default.PeopleOutline),
          SegmentedTabItem(LanguageManager.getString("history"), Icons.Default.History)
        ),
        selectedIndex = selectedTab,
        onSelect = { selectedTab = it }
      )

      Spacer(modifier = Modifier.height(12.dp))

      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = { Text(LanguageManager.getString("search_comm"), color = MsnTextMuted, fontSize = 13.sp) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MsnAccent) },
        trailingIcon = {
          if (searchQuery.isNotEmpty()) {
            IconButton(onClick = { searchQuery = "" }) {
              Icon(Icons.Default.Close, contentDescription = "Clear search", tint = MsnTextSecondary, modifier = Modifier.size(18.dp))
            }
          }
        },
        modifier = Modifier.fillMaxWidth().testTag("comm_search_input"),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
          focusedContainerColor = MsnCardElevated,
          unfocusedContainerColor = MsnCard,
          focusedBorderColor = MsnAccent,
          unfocusedBorderColor = MsnBorderSubtle,
          focusedTextColor = MsnTextPrimary,
          unfocusedTextColor = MsnTextPrimary
        ),
        singleLine = true
      )

      Spacer(modifier = Modifier.height(12.dp))

      when (selectedTab) {
        0 -> {
          val filteredThreads = smsThreads.filter {
            it.contactName.contains(searchQuery, ignoreCase = true) ||
              it.latestMessage.body.contains(searchQuery, ignoreCase = true) ||
              it.phoneNumber.contains(searchQuery)
          }
          if (filteredThreads.isEmpty()) {
            EmptyStateBox(
              icon = Icons.Outlined.MarkChatRead,
              message = if (!smsPermGranted) {
                if (isFa) "برای مشاهده صندوق پیامک، مجوز پیامک را تایید کنید" else "Grant SMS permission to sync your inbox"
              } else {
                if (isFa) "پیامکی یافت نشد" else "No message threads found"
              }
            )
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxWidth().weight(1f),
              verticalArrangement = Arrangement.spacedBy(10.dp),
              contentPadding = PaddingValues(bottom = 10.dp)
            ) {
              items(filteredThreads, key = { it.normalizedKey }) { thread ->
                SmsThreadCard(
                  thread = thread,
                  onOpenThread = {
                    activeThreadKey = thread.normalizedKey
                    activeThreadPhone = thread.phoneNumber
                    activeThreadName = thread.contactName
                  }
                )
              }
            }
          }
        }
        1 -> {
          val filteredContacts = contacts.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
              it.phoneNumber.contains(searchQuery) ||
              it.group.contains(searchQuery, ignoreCase = true)
          }
          if (filteredContacts.isEmpty()) {
            EmptyStateBox(
              icon = Icons.Outlined.PersonSearch,
              message = if (!contactsPermGranted) {
                if (isFa) "برای نمایش مخاطبین گوشی، مجوز مخاطبین را تایید کنید" else "Grant Contacts permission to load your phonebook"
              } else {
                if (isFa) "مخاطبی یافت نشد" else "No contacts found"
              }
            )
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxWidth().weight(1f),
              verticalArrangement = Arrangement.spacedBy(10.dp),
              contentPadding = PaddingValues(bottom = 10.dp)
            ) {
              items(filteredContacts, key = { it.id }) { contact ->
                StunningContactCard(
                  contact = contact,
                  onCall = { viewModel.requestCallWithSimCheck(contact.phoneNumber, contact.name) },
                  onSms = {
                    activeThreadKey = AndroidTelecomRepository.normalizePhone(contact.phoneNumber)
                    activeThreadPhone = contact.phoneNumber
                    activeThreadName = contact.name
                  }
                )
              }
            }
          }
        }
        2 -> {
          Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
            LazyRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            ) {
              item {
                HistoryFilterChip(
                  label = LanguageManager.getString("all"),
                  selected = callFilter == null,
                  onClick = { callFilter = null }
                )
              }
              item {
                HistoryFilterChip(
                  label = if (isFa) "ورودی" else "Incoming",
                  selected = callFilter == CallType.INCOMING,
                  onClick = { callFilter = CallType.INCOMING }
                )
              }
              item {
                HistoryFilterChip(
                  label = if (isFa) "خروجی" else "Outgoing",
                  selected = callFilter == CallType.OUTGOING,
                  onClick = { callFilter = CallType.OUTGOING }
                )
              }
              item {
                HistoryFilterChip(
                  label = if (isFa) "ازدست‌رفته" else "Missed",
                  selected = callFilter == CallType.MISSED,
                  onClick = { callFilter = CallType.MISSED }
                )
              }
            }

            val filteredCalls = callRecords.filter { record ->
              (callFilter == null || record.type == callFilter) &&
                (record.contactName.contains(searchQuery, ignoreCase = true) ||
                  record.phoneNumber.contains(searchQuery) ||
                  record.simCardName.contains(searchQuery, ignoreCase = true))
            }

            if (filteredCalls.isEmpty()) {
              EmptyStateBox(
                icon = Icons.Outlined.PhoneMissed,
                message = if (!callLogPermGranted) {
                  if (isFa) "برای نمایش تاریخچه تماس‌ها مجوز را تایید کنید" else "Grant Call Log permission to view history"
                } else {
                  if (isFa) "تماسی در این فیلتر یافت نشد" else "No calls in this category"
                }
              )
            } else {
              LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 10.dp)
              ) {
                items(filteredCalls, key = { it.id }) { call ->
                  StunningCallHistoryCard(
                    call = call,
                    onCallback = { viewModel.requestCallWithSimCheck(call.phoneNumber, call.contactName) }
                  )
                }
              }
            }
          }
        }
      }
    }

    // Full Interactive SMS Conversation Thread Overlay
    AnimatedVisibility(
      visible = activeThreadKey != null,
      enter = fadeIn(),
      exit = fadeOut()
    ) {
      activeThreadKey?.let { threadKey ->
        val threadMsgs = remember(smsMessages, threadKey) {
          smsMessages
            .filter {
              AndroidTelecomRepository.normalizePhone(it.phoneNumber).ifBlank { it.phoneNumber } == threadKey
            }
            .sortedBy { it.timestampMillis }
        }
        SmsConversationOverlay(
          contactName = activeThreadName,
          phoneNumber = activeThreadPhone,
          messages = threadMsgs,
          simLabel = "${selectedDevice?.name ?: "Device"} • ${selectedSim?.carrierName ?: "SIM"}",
          onBack = { activeThreadKey = null },
          onCall = { viewModel.requestCallWithSimCheck(activeThreadPhone, activeThreadName) },
          onSend = { text -> viewModel.sendSms(activeThreadPhone, text, activeThreadName) }
        )
      }
    }

    // Compose New SMS Dialog
    if (showSendSmsDialog) {
      var recipientNumber by remember(prefillPhone) { mutableStateOf(prefillPhone) }
      var messageBody by remember { mutableStateOf("") }

      AlertDialog(
        onDismissRequest = { showSendSmsDialog = false },
        title = {
          Column {
            Text(LanguageManager.getString("new_sms"), color = MsnTextPrimary, fontWeight = FontWeight.Bold)
            if (prefillName.isNotEmpty()) {
              Text(prefillName, color = MsnAccentSoft, fontSize = 12.sp)
            }
          }
        },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
              value = recipientNumber,
              onValueChange = { recipientNumber = it },
              label = { Text(LanguageManager.getString("phone_number")) },
              singleLine = true,
              shape = RoundedCornerShape(14.dp)
            )
            OutlinedTextField(
              value = messageBody,
              onValueChange = { messageBody = it },
              label = { Text(LanguageManager.getString("message_body")) },
              modifier = Modifier.height(110.dp),
              shape = RoundedCornerShape(14.dp)
            )
            MsnGlassCard(shape = RoundedCornerShape(12.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.SimCard, contentDescription = null, tint = MsnAccent, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = "${selectedDevice?.name ?: "Primary"} • ${selectedSim?.carrierName ?: "SIM"}",
                  color = MsnTextSecondary,
                  fontSize = 11.sp
                )
              }
            }
          }
        },
        confirmButton = {
          Button(
            onClick = {
              if (recipientNumber.isNotBlank() && messageBody.isNotBlank()) {
                viewModel.sendSms(recipientNumber, messageBody, prefillName)
                showSendSmsDialog = false
              }
            },
            colors = ButtonDefaults.buttonColors(containerColor = MsnAccent),
            shape = RoundedCornerShape(12.dp)
          ) {
            Text(LanguageManager.getString("send_sms"), fontWeight = FontWeight.Bold)
          }
        },
        dismissButton = {
          TextButton(onClick = { showSendSmsDialog = false }) {
            Text(LanguageManager.getString("cancel"), color = MsnTextSecondary)
          }
        },
        containerColor = MsnCard,
        shape = RoundedCornerShape(24.dp)
      )
    }
  }
}

@Composable
private fun SmsConversationOverlay(
  contactName: String,
  phoneNumber: String,
  messages: List<SmsMessage>,
  simLabel: String,
  onBack: () -> Unit,
  onCall: () -> Unit,
  onSend: (String) -> Unit
) {
  BackHandler(onBack = onBack)
  var draft by remember { mutableStateOf("") }
  val listState = rememberLazyListState()
  val isFa = LanguageManager.currentLanguage == "fa"

  LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.lastIndex)
    }
  }

  MsnAmbientBackground(
    modifier = Modifier
      .fillMaxSize()
      .background(MsnBg.copy(alpha = 0.98f))
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
      // Top Chat Header
      MsnGlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = true,
        shape = RoundedCornerShape(20.dp)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MsnTextPrimary)
            }
            AvatarMonogram(name = contactName, size = 40.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
              Text(
                text = contactName,
                color = MsnTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = phoneNumber,
                color = MsnTextSecondary,
                fontSize = 11.sp,
                fontFamily = JetBrainsMonoFamily
              )
            }
          }
          IconButton(
            onClick = onCall,
            modifier = Modifier
              .size(48.dp)
              .clip(CircleShape)
              .background(MsnGreen.copy(alpha = 0.16f))
              .border(1.dp, MsnGreen.copy(alpha = 0.4f), CircleShape)
          ) {
            Icon(Icons.Default.Call, contentDescription = "Call Contact", tint = MsnGreen, modifier = Modifier.size(20.dp))
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Chat Messages List
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 6.dp)
      ) {
        items(messages, key = { it.id }) { msg ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (msg.isOutgoing) Arrangement.End else Arrangement.Start
          ) {
            Column(
              modifier = Modifier
                .widthIn(max = 290.dp)
                .clip(
                  RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (msg.isOutgoing) 18.dp else 4.dp,
                    bottomEnd = if (msg.isOutgoing) 4.dp else 18.dp
                  )
                )
                .background(
                  if (msg.isOutgoing) Brush.linearGradient(listOf(MsnAccent, Color(0xFFC2004B)))
                  else Brush.linearGradient(listOf(MsnCardElevated, MsnCard))
                )
                .border(
                  1.dp,
                  if (msg.isOutgoing) MsnAccentSoft.copy(alpha = 0.45f) else MsnBorderSubtle,
                  RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
              Text(
                text = msg.body,
                color = Color.White,
                fontSize = 13.sp,
                lineHeight = 19.sp
              )
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = "${msg.timestamp} • ${msg.simCardName}",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 10.sp
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      // Reply Bar
      MsnGlassCard(shape = RoundedCornerShape(20.dp)) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            placeholder = {
              Text(
                text = if (isFa) "پاسخ از طریق $simLabel..." else "Reply via $simLabel...",
                color = MsnTextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            },
            modifier = Modifier.weight(1f),
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = Color.Transparent,
              unfocusedBorderColor = Color.Transparent,
              focusedTextColor = MsnTextPrimary,
              unfocusedTextColor = MsnTextPrimary
            ),
            maxLines = 3
          )
          IconButton(
            onClick = {
              if (draft.isNotBlank()) {
                onSend(draft)
                draft = ""
              }
            },
            modifier = Modifier
              .size(48.dp)
              .clip(CircleShape)
              .background(if (draft.isNotBlank()) MsnAccent else MsnSurfaceVariant)
          ) {
            Icon(
              Icons.AutoMirrored.Filled.Send,
              contentDescription = LanguageManager.getString("send_sms"),
              tint = Color.White,
              modifier = Modifier.size(18.dp)
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SmsThreadCard(thread: SmsThreadSummary, onOpenThread: () -> Unit) {
  val msg = thread.latestMessage
  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    highlighted = msg.isOutgoing,
    shape = RoundedCornerShape(18.dp),
    onClick = onOpenThread
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          AvatarMonogram(name = thread.contactName, size = 42.dp)
          Spacer(modifier = Modifier.width(10.dp))
          Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                thread.contactName,
                color = MsnTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Spacer(modifier = Modifier.width(6.dp))
              Icon(
                imageVector = if (msg.isOutgoing) Icons.Default.NorthEast else Icons.Default.SouthWest,
                contentDescription = null,
                tint = if (msg.isOutgoing) MsnAccentSoft else MsnGreen,
                modifier = Modifier.size(13.dp)
              )
            }
            Text(thread.phoneNumber, color = MsnTextMuted, fontSize = 11.sp, fontFamily = JetBrainsMonoFamily)
          }
        }
        Column(horizontalAlignment = Alignment.End) {
          Text(msg.timestamp, color = MsnTextMuted, fontSize = 11.sp)
          if (thread.messageCount > 1) {
            Spacer(modifier = Modifier.height(4.dp))
            Surface(color = MsnAccent.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
              Text(
                text = "${thread.messageCount}",
                color = MsnAccentSoft,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .background(MsnSecondary.copy(alpha = 0.78f))
          .padding(10.dp)
      ) {
        Text(
          msg.body,
          color = MsnTextPrimary.copy(alpha = 0.9f),
          fontSize = 13.sp,
          lineHeight = 19.sp,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis
        )
      }

      Spacer(modifier = Modifier.height(8.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.SimCard, contentDescription = null, tint = MsnAccent, modifier = Modifier.size(12.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("${msg.simCardName} • ${msg.deviceName}", color = MsnTextSecondary, fontSize = 10.sp)
        }
        Surface(
          color = MsnGreen.copy(alpha = 0.14f),
          shape = RoundedCornerShape(6.dp)
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(Icons.Default.DoneAll, contentDescription = null, tint = MsnGreen, modifier = Modifier.size(11.dp))
            Spacer(modifier = Modifier.width(3.dp))
            Text(msg.deliveryStatus, color = MsnGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
          }
        }
      }
    }
  }
}

@Composable
fun ColumnScope.EmptyStateBox(icon: androidx.compose.ui.graphics.vector.ImageVector, message: String) {
  Box(
    modifier = Modifier.fillMaxWidth().weight(1f),
    contentAlignment = Alignment.Center
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
      Icon(icon, contentDescription = null, tint = MsnTextMuted, modifier = Modifier.size(48.dp))
      Spacer(modifier = Modifier.height(10.dp))
      Text(message, color = MsnTextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
  }
}

@Composable
fun HistoryFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
  Surface(
    onClick = onClick,
    color = if (selected) MsnAccent else MsnCardElevated,
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, if (selected) MsnAccentSoft else MsnBorderSubtle)
  ) {
    Text(
      text = label,
      color = if (selected) Color.White else MsnTextSecondary,
      fontSize = 11.sp,
      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    )
  }
}

@Composable
fun StunningContactCard(contact: ContactItem, onCall: () -> Unit, onSms: () -> Unit) {
  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp)
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        AvatarMonogram(name = contact.name, size = 44.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              contact.name,
              color = MsnTextPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 15.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
              color = MsnSurfaceVariant,
              shape = RoundedCornerShape(6.dp)
            ) {
              Text(
                text = contact.group,
                color = MsnTextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
              )
            }
          }
          Spacer(modifier = Modifier.height(2.dp))
          Text(contact.phoneNumber, color = MsnTextSecondary, fontSize = 12.sp, fontFamily = JetBrainsMonoFamily)
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(
          onClick = onSms,
          modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MsnAccent.copy(alpha = 0.14f))
            .border(1.dp, MsnAccent.copy(alpha = 0.35f), CircleShape)
        ) {
          Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = "Message Contact", tint = MsnAccentSoft, modifier = Modifier.size(19.dp))
        }

        IconButton(
          onClick = onCall,
          modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MsnGreen.copy(alpha = 0.14f))
            .border(1.dp, MsnGreen.copy(alpha = 0.35f), CircleShape)
        ) {
          Icon(Icons.Default.Phone, contentDescription = "Call Contact", tint = MsnGreen, modifier = Modifier.size(19.dp))
        }
      }
    }
  }
}

@Composable
fun StunningCallHistoryCard(call: CallRecord, onCallback: () -> Unit) {
  val icon = when (call.type) {
    CallType.INCOMING -> Icons.Default.CallReceived
    CallType.OUTGOING -> Icons.Default.CallMade
    CallType.MISSED -> Icons.Default.CallMissed
  }
  val tint = when (call.type) {
    CallType.INCOMING -> MsnGreen
    CallType.OUTGOING -> MsnCyan
    CallType.MISSED -> MsnRed
  }
  val durationText = if (call.durationSeconds > 0) "${call.durationSeconds / 60}m ${call.durationSeconds % 60}s" else "0s"

  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    onClick = onCallback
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
          AvatarMonogram(name = call.contactName, size = 44.dp)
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
            call.contactName,
            color = MsnTextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            "${call.phoneNumber} • ${call.simCardName}",
            color = MsnTextSecondary,
            fontSize = 11.sp,
            fontFamily = JetBrainsMonoFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            "${call.callingDeviceName} • $durationText • ${call.timestamp}",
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
        Icon(Icons.Default.Phone, contentDescription = "Callback", tint = MsnGreen, modifier = Modifier.size(19.dp))
      }
    }
  }
}
