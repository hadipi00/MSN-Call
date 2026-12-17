package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.theme.*
import com.example.util.LanguageManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DualSimPickerBottomSheet(
  prompt: PendingSimPrompt,
  simCards: List<SimCard>,
  currentlySelectedSim: SimCard?,
  deviceName: String,
  onSelectSim: (SimCard) -> Unit,
  onDismiss: () -> Unit
) {
  val isFa = LanguageManager.currentLanguage == "fa"
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  val titleText = when (prompt.actionType) {
    SimPromptActionType.INITIATE_CALL -> LanguageManager.getString("choose_sim_call")
    SimPromptActionType.FORWARD_CALL -> LanguageManager.getString("choose_sim_forward")
    SimPromptActionType.SWITCH_SIM -> LanguageManager.getString("choose_sim_switch")
  }
  val subtitleText = when (prompt.actionType) {
    SimPromptActionType.INITIATE_CALL -> {
      val target = prompt.contactName.ifBlank { prompt.phoneNumber }
      if (isFa) "تماس با $target از طریق $deviceName" else "Dialing $target via $deviceName"
    }
    SimPromptActionType.FORWARD_CALL -> {
      val dest = prompt.targetDevice?.name ?: "Companion"
      if (isFa) "انتقال و استریم صوتی WebRTC به $dest" else "Forward call & stream WebRTC audio to $dest"
    }
    SimPromptActionType.SWITCH_SIM -> deviceName
  }

  val actionIcon = when (prompt.actionType) {
    SimPromptActionType.INITIATE_CALL -> Icons.Default.Call
    SimPromptActionType.FORWARD_CALL -> Icons.Default.PhoneForwarded
    SimPromptActionType.SWITCH_SIM -> Icons.Default.SimCard
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MsnCard,
    scrimColor = MsnBg.copy(alpha = 0.72f),
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    dragHandle = {
      Box(
        modifier = Modifier
          .padding(top = 12.dp, bottom = 6.dp)
          .width(44.dp)
          .height(4.dp)
          .clip(CircleShape)
          .background(MsnBorderSubtle)
      )
    }
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Box(
          modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
              Brush.linearGradient(listOf(MsnAccent.copy(alpha = 0.30f), MsnCyan.copy(alpha = 0.14f)))
            )
            .border(1.dp, MsnAccent.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
          contentAlignment = Alignment.Center
        ) {
          Icon(actionIcon, contentDescription = titleText, tint = MsnAccentSoft, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = titleText,
            color = MsnTextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = subtitleText,
            color = MsnTextSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
      }

      if (prompt.phoneNumber.isNotBlank()) {
        Surface(
          color = MsnSecondary,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, MsnBorderSubtle),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = prompt.contactName.ifBlank { prompt.phoneNumber },
              color = MsnTextPrimary,
              fontWeight = FontWeight.SemiBold,
              fontSize = 13.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = prompt.phoneNumber,
              color = MsnCyan,
              fontSize = 12.sp,
              fontFamily = JetBrainsMonoFamily
            )
          }
        }
      }

      if (simCards.isEmpty()) {
        MsnGlassCard(shape = RoundedCornerShape(18.dp)) {
          Text(
            text = if (isFa) "سیم‌کارت فعالی روی این دستگاه یافت نشد." else "No active SIM cards detected on this device.",
            color = MsnTextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(16.dp)
          )
        }
      } else {
        simCards.forEach { sim ->
          val isCurrent = currentlySelectedSim?.id == sim.id
          MsnGlassCard(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("sim_sheet_option_${sim.slotIndex}"),
            highlighted = isCurrent,
            shape = RoundedCornerShape(20.dp),
            onClick = { onSelectSim(sim) }
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                  modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                      if (sim.slotIndex == 1) MsnAccent.copy(alpha = 0.2f)
                      else MsnCyan.copy(alpha = 0.2f)
                    )
                    .border(
                      1.dp,
                      if (sim.slotIndex == 1) MsnAccent.copy(alpha = 0.5f) else MsnCyan.copy(alpha = 0.5f),
                      RoundedCornerShape(14.dp)
                    ),
                  contentAlignment = Alignment.Center
                ) {
                  Text(
                    text = "S${sim.slotIndex}",
                    color = if (sim.slotIndex == 1) MsnAccentSoft else MsnCyan,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 15.sp
                  )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                      text = "SIM ${sim.slotIndex} • ${sim.carrierName}",
                      color = MsnTextPrimary,
                      fontWeight = FontWeight.Bold,
                      fontSize = 15.sp
                    )
                    if (isCurrent) {
                      Spacer(modifier = Modifier.width(6.dp))
                      Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MsnGreen, modifier = Modifier.size(16.dp))
                    }
                  }
                  if (sim.phoneNumber.isNotBlank()) {
                    Text(
                      text = sim.phoneNumber,
                      color = MsnTextSecondary,
                      fontSize = 12.sp,
                      fontFamily = JetBrainsMonoFamily
                    )
                  }
                }
              }

              SignalBarsIndicator(
                strength = sim.signalStrength,
                activeColor = if (isCurrent) MsnGreen else MsnTextSecondary
              )
            }
          }
        }
      }

      TextButton(
        onClick = onDismiss,
        modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)
      ) {
        Text(LanguageManager.getString("cancel"), color = MsnTextSecondary, fontWeight = FontWeight.SemiBold)
      }
    }
  }
}
