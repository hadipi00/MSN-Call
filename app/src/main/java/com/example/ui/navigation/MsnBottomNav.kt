package com.example.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*
import com.example.util.LanguageManager

sealed class Screen(
  val route: String,
  val titleKey: String,
  val activeIcon: ImageVector,
  val inactiveIcon: ImageVector
) {
  object CallCenter : Screen("call_center", "call_center", Icons.Filled.PhoneInTalk, Icons.Outlined.PhoneInTalk)
  object DeviceCenter : Screen("device_center", "device_center", Icons.Filled.Devices, Icons.Outlined.Devices)
  object CommunicationCenter : Screen("comm_center", "comm_center", Icons.Filled.Forum, Icons.Outlined.Forum)
  object Settings : Screen("settings", "settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

@Composable
fun MsnBottomNav(
  currentScreen: Screen,
  onScreenSelected: (Screen) -> Unit
) {
  val items = listOf(
    Screen.CallCenter,
    Screen.DeviceCenter,
    Screen.CommunicationCenter,
    Screen.Settings
  )

  Box(
    modifier = Modifier
      .fillMaxWidth()
      .background(
        Brush.verticalGradient(
          colors = listOf(Color.Transparent, MsnBg.copy(alpha = 0.92f), MsnBg)
        )
      )
      .navigationBarsPadding()
      .padding(horizontal = 14.dp, vertical = 10.dp)
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .shadow(16.dp, RoundedCornerShape(26.dp), ambientColor = MsnAccent.copy(alpha = 0.35f), spotColor = MsnAccent.copy(alpha = 0.35f))
        .clip(RoundedCornerShape(26.dp))
        .background(
          Brush.verticalGradient(
            colors = listOf(MsnCardElevated.copy(alpha = 0.96f), MsnSecondary.copy(alpha = 0.98f))
          )
        )
        .border(
          width = 1.dp,
          brush = Brush.horizontalGradient(
            colors = listOf(
              Color.White.copy(alpha = 0.14f),
              MsnAccent.copy(alpha = 0.45f),
              Color.White.copy(alpha = 0.14f)
            )
          ),
          shape = RoundedCornerShape(26.dp)
        )
        .padding(horizontal = 8.dp, vertical = 7.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      items.forEach { screen ->
        val selected = currentScreen == screen
        val title = when (screen.titleKey) {
          "call_center" -> if (LanguageManager.currentLanguage == "fa") "تماس" else "Calls"
          "device_center" -> if (LanguageManager.currentLanguage == "fa") "دستگاه‌ها" else "Devices"
          "comm_center" -> if (LanguageManager.currentLanguage == "fa") "ارتباطات" else "Comm"
          "settings" -> if (LanguageManager.currentLanguage == "fa") "تنظیمات" else "Settings"
          else -> screen.titleKey
        }

        val scale by animateFloatAsState(
          targetValue = if (selected) 1.05f else 1f,
          animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
          label = "navScale"
        )
        val iconColor by animateColorAsState(
          targetValue = if (selected) Color.White else MsnTextSecondary,
          label = "navIconColor"
        )
        val textColor by animateColorAsState(
          targetValue = if (selected) Color.White else MsnTextMuted,
          label = "navTextColor"
        )

        val pillBackground = if (selected) {
          Brush.horizontalGradient(colors = listOf(MsnAccent, Color(0xFFD90053)))
        } else {
          Brush.horizontalGradient(colors = listOf(Color.Transparent, Color.Transparent))
        }

        Box(
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 50.dp)
            .scale(scale)
            .clip(RoundedCornerShape(20.dp))
            .background(pillBackground)
            .clickable(
              interactionSource = remember { MutableInteractionSource() },
              indication = ripple(color = MsnAccentSoft),
              onClick = { onScreenSelected(screen) }
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
          contentAlignment = Alignment.Center
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
          ) {
            Icon(
              imageVector = if (selected) screen.activeIcon else screen.inactiveIcon,
              contentDescription = title,
              tint = iconColor,
              modifier = Modifier.size(21.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
              text = title,
              color = textColor,
              fontSize = 11.sp,
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }
      }
    }
  }
}
