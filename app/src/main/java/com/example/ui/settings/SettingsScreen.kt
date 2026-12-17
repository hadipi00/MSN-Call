package com.example.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.MsnGlassCard
import com.example.ui.components.PulsingStatusDot
import com.example.ui.theme.*
import com.example.util.LanguageManager
import com.example.viewmodel.MsnViewModel

@Composable
fun SettingsScreen(
  viewModel: MsnViewModel,
  onOpenGuide: () -> Unit = {}
) {
  val context = LocalContext.current
  val uriHandler = LocalUriHandler.current

  val dtmfEnabled by viewModel.dtmfEnabled.collectAsState()
  val hapticsEnabled by viewModel.hapticsEnabled.collectAsState()
  val localDevice by viewModel.localDevice.collectAsState()
  val isFa = LanguageManager.currentLanguage == "fa"

  Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      contentPadding = PaddingValues(top = 10.dp, bottom = 16.dp)
    ) {
      // Header Banner
      item {
        MsnGlassCard(
          modifier = Modifier.fillMaxWidth(),
          highlighted = true,
          shape = RoundedCornerShape(22.dp)
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isFa) "تنظیمات و پیکربندی" else "Platform Settings",
                color = MsnTextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
              )
              Spacer(modifier = Modifier.height(4.dp))
              Row(verticalAlignment = Alignment.CenterVertically) {
                PulsingStatusDot(color = MsnAccent, size = 7.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = "${localDevice.name} • com.msncall.app",
                  color = MsnTextSecondary,
                  fontSize = 11.sp,
                  fontFamily = JetBrainsMonoFamily,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
            Box(
              modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MsnAccent.copy(alpha = 0.16f))
                .border(1.dp, MsnAccent.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
              contentAlignment = Alignment.Center
            ) {
              Icon(Icons.Default.Tune, contentDescription = null, tint = MsnAccentSoft, modifier = Modifier.size(22.dp))
            }
          }
        }
      }

      // Interactive User Guide Entry Card
      item {
        MsnGlassCard(
          modifier = Modifier.fillMaxWidth().testTag("settings_open_guide_card"),
          shape = RoundedCornerShape(20.dp),
          onClick = onOpenGuide
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
              SettingIconBox(Icons.Default.MenuBook, MsnCyan)
              Spacer(modifier = Modifier.width(12.dp))
              Column {
                Text(
                  text = if (isFa) "آموزش قدم‌به‌قدم کار با برنامه" else "Step-by-Step User Guide",
                  color = MsnTextPrimary,
                  fontWeight = FontWeight.Bold,
                  fontSize = 15.sp
                )
                Text(
                  text = if (isFa) "نحوه اتصال دو گوشی، انتخاب سیم‌کارت تکی یا جفت و نمایش نام مخاطب"
                  else "Connect Phone 1 & 2, Dual-SIM routing & Caller Name sync",
                  color = MsnTextSecondary,
                  fontSize = 11.sp
                )
              }
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MsnCyan)
          }
        }
      }

      // Section: Language (Persisted)
      item {
        SectionLabel(if (isFa) "زبان و منطقه" else "LANGUAGE & REGION")
        Spacer(modifier = Modifier.height(8.dp))
        MsnGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
          Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              SettingIconBox(Icons.Default.Language, MsnAccent)
              Spacer(modifier = Modifier.width(12.dp))
              Column {
                Text(
                  text = if (isFa) "زبان رابط کاربری" else "Interface Language",
                  color = MsnTextPrimary,
                  fontWeight = FontWeight.Bold,
                  fontSize = 15.sp
                )
                Text(
                  text = if (isFa) "چینش خودکار راست‌به‌چپ برای فارسی" else "Automatic RTL/LTR layout switching",
                  color = MsnTextSecondary,
                  fontSize = 12.sp
                )
              }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              LanguageChoicePill(
                label = "English (LTR)",
                selected = !isFa,
                modifier = Modifier.weight(1f).testTag("lang_en_button"),
                onClick = { if (isFa) viewModel.toggleLanguage() }
              )
              LanguageChoicePill(
                label = "فارسی (RTL)",
                selected = isFa,
                modifier = Modifier.weight(1f).testTag("lang_fa_button"),
                onClick = { if (!isFa) viewModel.toggleLanguage() }
              )
            }
          }
        }
      }

      // Section: Dialer & Telecom Hardware
      item {
        SectionLabel(if (isFa) "شماره‌گیر و سخت‌افزار" else "DIALER & HARDWARE")
        Spacer(modifier = Modifier.height(8.dp))
        MsnGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SettingToggleRow(
              icon = Icons.Outlined.MusicNote,
              iconTint = MsnAccent,
              title = if (isFa) "صدای کلیدهای شماره‌گیر (DTMF)" else "Dialer DTMF Key Tones",
              subtitle = if (isFa) "پخش تن واقعی مخابراتی هنگام لمس اعداد" else "Play real telecom DTMF audio on keypress",
              checked = dtmfEnabled,
              onCheckedChange = { viewModel.toggleDtmf(it) }
            )

            HorizontalDivider(color = MsnBorderSubtle)

            SettingToggleRow(
              icon = Icons.Outlined.Vibration,
              iconTint = MsnAmber,
              title = if (isFa) "بازخورد لمسی شماره‌گیر" else "Dialer Haptic Feedback",
              subtitle = if (isFa) "لرزش ملایم هنگام فشردن کلیدها" else "Tactile pulse on keypad press",
              checked = hapticsEnabled,
              onCheckedChange = { viewModel.toggleHaptics(it) }
            )

            HorizontalDivider(color = MsnBorderSubtle)

            Surface(
              onClick = {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                  Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                } else {
                  Intent(Settings.ACTION_SETTINGS)
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
              },
              color = MsnSecondary,
              shape = RoundedCornerShape(14.dp),
              border = BorderStroke(1.dp, MsnBorderSubtle),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Outlined.PhoneInTalk, contentDescription = null, tint = MsnCyan, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(10.dp))
                  Text(
                    text = if (isFa) "برنامه‌های پیش‌فرض تلفن اندروید" else "Android Default Phone Apps",
                    color = MsnTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                  )
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MsnTextMuted)
              }
            }
          }
        }
      }

      // Section: Designer Credit & Telegram Link
      item {
        val telegramUrl = "https://t.me/mehdisedighinasab"
        val openTelegramLink = {
          runCatching {
            uriHandler.openUri(telegramUrl)
          }.onFailure {
            runCatching {
              val intent = Intent(Intent.ACTION_VIEW, Uri.parse(telegramUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
              }
              context.startActivity(intent)
            }
          }
        }

        SectionLabel(if (isFa) "درباره برنامه" else "ABOUT")
        Spacer(modifier = Modifier.height(8.dp))
        MsnGlassCard(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("designer_credit_card"),
          highlighted = true,
          shape = RoundedCornerShape(20.dp),
          onClick = { openTelegramLink() }
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f)
            ) {
              SettingIconBox(Icons.Outlined.Person, MsnAccent)
              Spacer(modifier = Modifier.width(12.dp))
              Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                  text = buildAnnotatedString {
                    if (isFa) {
                      append("طراحی شده توسط ")
                      withStyle(
                        SpanStyle(
                          color = MsnAccentSoft,
                          fontWeight = FontWeight.ExtraBold,
                          textDecoration = TextDecoration.Underline
                        )
                      ) {
                        append("مهدی صدیقی نسب")
                      }
                    } else {
                      append("Designed by ")
                      withStyle(
                        SpanStyle(
                          color = MsnAccentSoft,
                          fontWeight = FontWeight.ExtraBold,
                          textDecoration = TextDecoration.Underline
                        )
                      ) {
                        append("Mehdi Sedighinasab")
                      }
                    }
                  },
                  color = MsnTextPrimary,
                  fontSize = 14.sp,
                  fontWeight = FontWeight.Bold
                )
                Text(
                  text = telegramUrl,
                  color = MsnTextSecondary,
                  fontSize = 11.sp,
                  fontFamily = JetBrainsMonoFamily,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
              imageVector = Icons.Outlined.OpenInNew,
              contentDescription = if (isFa) "باز کردن لینک تلگرام مهدی صدیقی نسب" else "Open Mehdi Sedighinasab Telegram",
              tint = MsnAccentSoft,
              modifier = Modifier.size(20.dp)
            )
          }
        }
      }
    }
  }
}

@Composable
fun SectionLabel(text: String) {
  Text(
    text = text,
    color = MsnAccentSoft,
    fontSize = 11.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = 1.4.sp,
    modifier = Modifier.padding(horizontal = 4.dp)
  )
}

@Composable
fun SettingIconBox(icon: ImageVector, tint: Color) {
  Box(
    modifier = Modifier
      .size(38.dp)
      .clip(RoundedCornerShape(12.dp))
      .background(tint.copy(alpha = 0.14f))
      .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
    contentAlignment = Alignment.Center
  ) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
  }
}

@Composable
fun LanguageChoicePill(
  label: String,
  selected: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit
) {
  Surface(
    onClick = onClick,
    modifier = modifier.heightIn(min = 48.dp),
    color = if (selected) MsnAccent else MsnSecondary,
    shape = RoundedCornerShape(14.dp),
    border = BorderStroke(1.dp, if (selected) MsnAccentSoft else MsnBorderSubtle)
  ) {
    Box(
      modifier = Modifier.padding(vertical = 12.dp),
      contentAlignment = Alignment.Center
    ) {
      Text(
        text = label,
        color = if (selected) Color.White else MsnTextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold
      )
    }
  }
}

@Composable
fun SettingToggleRow(
  icon: ImageVector,
  iconTint: Color,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
      SettingIconBox(icon, iconTint)
      Spacer(modifier = Modifier.width(12.dp))
      Column {
        Text(title, color = MsnTextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(subtitle, color = MsnTextSecondary, fontSize = 11.sp)
      }
    }
    Spacer(modifier = Modifier.width(8.dp))
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = MsnAccent,
        uncheckedThumbColor = MsnTextSecondary,
        uncheckedTrackColor = MsnSecondary,
        uncheckedBorderColor = MsnBorderSubtle
      )
    )
  }
}
