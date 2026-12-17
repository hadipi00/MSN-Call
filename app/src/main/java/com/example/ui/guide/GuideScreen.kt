package com.example.ui.guide

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SimForwardingMode
import com.example.ui.components.MsnAmbientBackground
import com.example.ui.components.MsnGlassCard
import com.example.ui.theme.*
import com.example.util.LanguageManager
import com.example.viewmodel.MsnViewModel

@Composable
fun GuideScreen(
  viewModel: MsnViewModel,
  onClose: () -> Unit
) {
  BackHandler(onBack = onClose)

  val context = LocalContext.current
  val localDevice by viewModel.localDevice.collectAsState()
  val meshPort by viewModel.meshPort.collectAsState()
  val simForwardingMode by viewModel.simForwardingMode.collectAsState()
  val devices by viewModel.devices.collectAsState()
  val isFa = LanguageManager.currentLanguage == "fa"

  val remotePeer = remember(devices) { devices.firstOrNull { !it.isLocalDevice } }

  MsnAmbientBackground(
    modifier = Modifier
      .fillMaxSize()
      .background(MsnBg.copy(alpha = 0.99f))
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
      // Top Guide Header
      MsnGlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = true,
        shape = RoundedCornerShape(22.dp)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            IconButton(
              onClick = onClose,
              modifier = Modifier.size(48.dp).testTag("guide_back_button")
            ) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MsnTextPrimary)
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column {
              Text(
                text = if (isFa) "آموزش کامل کار با MSN Call" else "MSN Call Step-by-Step Guide",
                color = MsnTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = if (isFa) "راهنمای گام‌به‌گام اتصال دو گوشی، دو سیم‌کارت و نمایش نام مخاطب"
                else "Connect Phone 1 & Phone 2, Dual-SIM Routing & Caller ID Sync",
                color = MsnTextSecondary,
                fontSize = 11.sp
              )
            }
          }
          Box(
            modifier = Modifier
              .size(42.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(MsnAccent.copy(alpha = 0.16f))
              .border(1.dp, MsnAccent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
          ) {
            Icon(Icons.Default.MenuBook, contentDescription = null, tint = MsnAccentSoft, modifier = Modifier.size(20.dp))
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
      ) {
        // Step 1
        item {
          GuideStepCard(
            stepNumber = if (isFa) "۱" else "1",
            title = if (isFa) "آماده‌سازی گوشی اول و گوشی دوم" else "Prepare Phone 1 & Phone 2",
            accent = MsnCyan,
            icon = Icons.Outlined.PhonelinkSetup,
            bullets = if (isFa) listOf(
              "برنامه MSN Call را روی هر دو گوشی (گوشی اول دارای سیم‌کارت و گوشی دوم) نصب و باز کنید.",
              "در بخش «مرکز دستگاه‌ها» روی دکمه تایید مجوزها بزنید تا دسترسی‌های تلفن، مخاطبین، تاریخچه تماس و پیامک فعال شود.",
              "گوشی اول را به‌عنوان دستگاه اصلی (PRIMARY) و گوشی دوم را به‌عنوان همراه (COMPANION) تنظیم کنید."
            ) else listOf(
              "Install and open MSN Call on both phones (Phone 1 with SIM cards and Phone 2 as companion).",
              "In Device Center, tap Grant Permissions on both devices for Phone, Contacts, Call Log, and SMS.",
              "Set Phone 1 role to PRIMARY and Phone 2 role to COMPANION in device settings."
            )
          )
        }

        // Step 2: Connecting Phone 1 to Phone 2 (Bluetooth or Wi-Fi)
        item {
          GuideStepCard(
            stepNumber = if (isFa) "۲" else "2",
            title = if (isFa) "اتصال گوشی اول و دوم (با بلوتوث یا Wi-Fi)" else "Connect Phone 1 & Phone 2 (Bluetooth or Wi-Fi)",
            accent = MsnAccent,
            icon = Icons.Outlined.BluetoothConnected,
            bullets = if (isFa) listOf(
              "روش بلوتوث (بدون نیاز به اینترنت یا Wi-Fi): در هر دو گوشی وارد تب «مرکز دستگاه‌ها» شوید و در کارت «اتصال مستقیم با بلوتوث»، مجوز و بلوتوث را روشن کنید.",
              "در گوشی سیم‌کارت‌دار دکمه «قابل مشاهده شدن» را بزنید و در گوشی بدون سیم‌کارت دکمه «اسکن بلوتوث» را بزنید؛ سپس روی نام گوشی مقابل دکمه «اتصال بلوتوث» را لمس کنید.",
              "روش Wi-Fi: هر دو گوشی را به یک مودم یا هات‌اسپات مشترک وصل کرده و از دکمه «اسکن Wi-Fi» یا کد IP:Port (${localDevice.ipAddress}:$meshPort) متصل شوید."
            ) else listOf(
              "Bluetooth (No Wi-Fi needed): Open Device Center on both phones, allow Bluetooth permissions, and turn Bluetooth on in the Bluetooth Direct Link card.",
              "Tap Make Visible on Phone 1 (with SIM), tap Scan Bluetooth on Phone 2 (no SIM), then tap Connect BT next to Phone 1.",
              "Wi-Fi Mesh option: Connect both phones to the same Wi-Fi/hotspot and pair via Scan Wi-Fi or IP:Port (${localDevice.ipAddress}:$meshPort)."
            )
          )
        }

        // Step 3: Dual SIM Selection (Single or Both)
        item {
          GuideStepCard(
            stepNumber = if (isFa) "۳" else "3",
            title = if (isFa) "انتقال تماس در گوشی دو سیم‌کارت (تکی یا هر دو)" else "Dual-SIM Call Forwarding (Single or Both)",
            accent = MsnGreen,
            icon = Icons.Outlined.SimCard,
            bullets = if (isFa) listOf(
              "اگر گوشی اول دو سیم‌کارت دارد، می‌توانید دقیقاً انتخاب کنید که تماس‌های «فقط سیم‌کارت ۱»، «فقط سیم‌کارت ۲» یا «هر دو سیم‌کارت» به گوشی دوم منتقل شوند.",
              "هنگام برقراری تماس یا ارسال پیامک از گوشی دوم نیز می‌توانید در بالای صفحه مرکز تماس انتخاب کنید که تماس با سیم‌کارت ۱ یا سیم‌کارت ۲ گوشی اول انجام شود.",
              "حالت انتقال دلخواه خود را همین الان در زیر انتخاب کنید:"
            ) else listOf(
              "If Phone 1 has two SIM cards, choose whether calls forward from SIM 1 Only, SIM 2 Only, or Both SIMs (1 & 2).",
              "When dialing or texting from Phone 2, pick SIM 1 or SIM 2 in the Call Center SIM strip.",
              "Choose your active SIM forwarding mode right here:"
            )
          ) {
            Spacer(modifier = Modifier.height(10.dp))
            SimForwardingModeSelector(
              currentMode = simForwardingMode,
              simNames = localDevice.simCards.map { "SIM ${it.slotIndex}: ${it.carrierName}" },
              onSelect = { viewModel.setSimForwardingMode(it) }
            )
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
              onClick = {
                val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                  addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }
              },
              color = MsnSecondary,
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, MsnGreen.copy(alpha = 0.35f)),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Outlined.SettingsPhone, contentDescription = null, tint = MsnGreen, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = if (isFa) "باز کردن تنظیمات شبکه و سیم‌کارت اندروید" else "Open Android SIM & Network Settings",
                  color = MsnGreen,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }
        }

        // Step 4: Caller Name + Number Display on Phone 2
        item {
          GuideStepCard(
            stepNumber = if (isFa) "۴" else "4",
            title = if (isFa) "نمایش نام شخص و شماره از گوشی اول روی گوشی دوم" else "Showing Caller Name & Number on Phone 2",
            accent = MsnAmber,
            icon = Icons.Outlined.ContactPhone,
            bullets = if (isFa) listOf(
              "بلافاصله پس از اتصال دو گوشی، دفترچه تلفن گوشی اول (نام و شماره مخاطبین) به گوشی دوم همگام‌سازی می‌شود.",
              "وقتی تماسی روی گوشی اول می‌آید یا تماس از گوشی اول به گوشی دوم منتقل می‌شود، گوشی اول نام مخاطب را از دفترچه تلفن پیدا کرده و همراه با شماره تلفن و نام سیم‌کارت روی صفحه گوشی دوم نمایش می‌دهد.",
              "با زدن دکمه زیر می‌توانید هم‌اکنون نام و شماره مخاطبین گوشی متصل را همگام‌سازی کنید:"
            ) else listOf(
              "When connected, Phone 1 syncs saved contact Names and Phone Numbers to Phone 2.",
              "When an incoming call rings on Phone 1 or a call is transferred, Phone 1 resolves the Contact Name + Number + SIM slot and pops an instant alert on Phone 2.",
              "Tap below to manually re-sync contacts from your connected primary phone:"
            )
          ) {
            if (remotePeer != null) {
              Spacer(modifier = Modifier.height(10.dp))
              Button(
                onClick = { viewModel.syncContactsFromPeer(remotePeer) },
                colors = ButtonDefaults.buttonColors(containerColor = MsnAmber),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
              ) {
                Icon(Icons.Default.Sync, contentDescription = null, tint = Color(0xFF1F1400), modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = "${LanguageManager.getString("sync_caller_id")} (${remotePeer.name})",
                  color = Color(0xFF1F1400),
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }
            }
          }
        }

        // Step 5: Answering & Calling from Phone 2
        item {
          GuideStepCard(
            stepNumber = if (isFa) "۵" else "5",
            title = if (isFa) "تماس و پیامک از گوشی دوم با خط گوشی اول" else "Calling & Texting from Phone 2",
            accent = MsnAccentSoft,
            icon = Icons.Outlined.PhoneForwarded,
            bullets = if (isFa) listOf(
              "در تب «مرکز تماس»، با دکمه تغییر دستگاه، گوشی اول را انتخاب کنید و سپس سیم‌کارت ۱ یا ۲ را لمس کنید.",
              "شماره را بگیرید یا از تب «ارتباطات» مخاطب را انتخاب کنید؛ دستور تماس و پیامک با نام مخاطب مستقیماً به گوشی اول ارسال و اجرا می‌شود.",
              "در حین تماس فعال می‌توانید از دکمه «انتقال (Transfer)» برای جابجایی تماس بین دستگاه‌های متصل استفاده کنید."
            ) else listOf(
              "In Call Center, tap Switch Device to choose Phone 1 and pick SIM 1 or SIM 2.",
              "Dial any number or pick a synced contact in Communication — the call/SMS command runs directly on Phone 1.",
              "During an active call, tap Transfer to push the call banner with caller Name & Number to your other linked phone."
            )
          )
        }
      }
    }
  }
}

@Composable
fun SimForwardingModeSelector(
  currentMode: SimForwardingMode,
  simNames: List<String>,
  onSelect: (SimForwardingMode) -> Unit
) {
  val isFa = LanguageManager.currentLanguage == "fa"
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (simNames.isNotEmpty()) {
      Text(
        text = simNames.joinToString("  •  "),
        color = MsnCyan,
        fontSize = 11.sp,
        fontFamily = JetBrainsMonoFamily
      )
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      val options = listOf(
        SimForwardingMode.SIM_1_ONLY to LanguageManager.getString("sim_1_only"),
        SimForwardingMode.SIM_2_ONLY to LanguageManager.getString("sim_2_only"),
        SimForwardingMode.BOTH_SIMS to LanguageManager.getString("both_sims")
      )
      options.forEach { (mode, label) ->
        val selected = currentMode == mode
        Surface(
          onClick = { onSelect(mode) },
          color = if (selected) MsnAccent else MsnSecondary,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, if (selected) MsnAccentSoft else MsnBorderSubtle),
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sim_fwd_${mode.name}")
        ) {
          Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
          ) {
            Text(
              text = label,
              color = if (selected) Color.White else MsnTextSecondary,
              fontSize = if (isFa) 11.sp else 10.sp,
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
          }
        }
      }
    }
  }
}

@Composable
private fun GuideStepCard(
  stepNumber: String,
  title: String,
  accent: Color,
  icon: ImageVector,
  bullets: List<String>,
  extraContent: (@Composable ColumnScope.() -> Unit)? = null
) {
  MsnGlassCard(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp)
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
      ) {
        Box(
          modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.55f)))),
          contentAlignment = Alignment.Center
        ) {
          Text(
            text = stepNumber,
            color = Color(0xFF08080C),
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp
          )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = title,
          color = MsnTextPrimary,
          fontWeight = FontWeight.Bold,
          fontSize = 15.sp,
          modifier = Modifier.weight(1f)
        )
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
      }

      Spacer(modifier = Modifier.height(12.dp))

      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        bullets.forEach { line ->
          Row(verticalAlignment = Alignment.Top) {
            Box(
              modifier = Modifier
                .padding(top = 6.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(accent)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = line,
              color = MsnTextSecondary,
              fontSize = 12.sp,
              lineHeight = 19.sp
            )
          }
        }
      }

      extraContent?.invoke(this)
    }
  }
}
