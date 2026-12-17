package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.example.util.LanguageManager

private val MsnDarkColorScheme =
  darkColorScheme(
    primary = MsnAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF520021),
    onPrimaryContainer = Color(0xFFFFD8E4),
    secondary = MsnSecondary,
    onSecondary = MsnTextPrimary,
    tertiary = MsnCyan,
    background = MsnBg,
    onBackground = MsnTextPrimary,
    surface = MsnCard,
    onSurface = MsnTextPrimary,
    surfaceVariant = MsnSurfaceVariant,
    onSurfaceVariant = MsnTextSecondary,
    outline = MsnBorderSubtle,
    error = MsnRed,
    onError = Color.White,
  )

@Composable
fun MSNCallTheme(content: @Composable () -> Unit) {
  val isFarsi = LanguageManager.currentLanguage == "fa"
  MaterialTheme(
    colorScheme = MsnDarkColorScheme,
    typography = msnTypography(isFarsi),
    content = content,
  )
}
