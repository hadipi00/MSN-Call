package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*
import com.example.util.LanguageManager

@Composable
fun MsnAmbientBackground(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit
) {
  Box(
    modifier = modifier
      .fillMaxSize()
      .background(MsnBg)
      .drawBehind {
        // Top-right soft neon pink ambient glow
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(MsnAccent.copy(alpha = 0.18f), Color.Transparent),
            center = Offset(size.width * 0.88f, size.height * 0.08f),
            radius = size.width * 0.74f
          ),
          radius = size.width * 0.74f,
          center = Offset(size.width * 0.88f, size.height * 0.08f)
        )
        // Mid-left cool cyan subtle counter-glow for depth
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(MsnCyan.copy(alpha = 0.08f), Color.Transparent),
            center = Offset(size.width * 0.12f, size.height * 0.48f),
            radius = size.width * 0.65f
          ),
          radius = size.width * 0.65f,
          center = Offset(size.width * 0.12f, size.height * 0.48f)
        )
        // Bottom-center deep crimson horizon glow
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(MsnAccentDeep.copy(alpha = 0.28f), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.95f),
            radius = size.width * 0.82f
          ),
          radius = size.width * 0.82f,
          center = Offset(size.width * 0.5f, size.height * 0.95f)
        )
      },
    content = content
  )
}

@Composable
fun MsnGlassCard(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(22.dp),
  highlighted: Boolean = false,
  onClick: (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit
) {
  val borderBrush = if (highlighted) {
    Brush.linearGradient(
      colors = listOf(
        MsnAccent.copy(alpha = 0.80f),
        MsnAccentSoft.copy(alpha = 0.30f),
        MsnCyan.copy(alpha = 0.22f)
      )
    )
  } else {
    Brush.linearGradient(
      colors = listOf(
        Color.White.copy(alpha = 0.13f),
        Color.White.copy(alpha = 0.03f)
      )
    )
  }

  val bgBrush = if (highlighted) {
    Brush.linearGradient(
      colors = listOf(
        MsnCardElevated,
        Color(0xFF24101E),
        MsnCard
      )
    )
  } else {
    Brush.linearGradient(
      colors = listOf(
        MsnCardElevated.copy(alpha = 0.88f),
        MsnCard.copy(alpha = 0.96f)
      )
    )
  }

  val cardModifier = modifier
    .clip(shape)
    .background(bgBrush)
    .border(width = 1.dp, brush = borderBrush, shape = shape)
    .let { if (onClick != null) it.clickable(onClick = onClick) else it }

  Column(
    modifier = cardModifier,
    content = content
  )
}

@Composable
fun MsnPermissionCard(
  title: String,
  description: String,
  onGrantClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  MsnGlassCard(
    modifier = modifier.fillMaxWidth(),
    highlighted = true,
    shape = RoundedCornerShape(20.dp)
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        Box(
          modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MsnAmber.copy(alpha = 0.16f))
            .border(1.dp, MsnAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
          contentAlignment = Alignment.Center
        ) {
          Icon(Icons.Default.Shield, contentDescription = null, tint = MsnAmber, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
          Text(title, color = MsnTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
          Spacer(modifier = Modifier.height(2.dp))
          Text(description, color = MsnTextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
        }
      }
      Spacer(modifier = Modifier.width(10.dp))
      Button(
        onClick = onGrantClick,
        colors = ButtonDefaults.buttonColors(containerColor = MsnAccent),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag("grant_permissions_button")
      ) {
        Text(
          text = LanguageManager.getString("grant_permissions"),
          color = Color.White,
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold
        )
      }
    }
  }
}

@Composable
fun DeterministicQrMatrix(
  payload: String,
  modifier: Modifier = Modifier
) {
  val matrix = remember(payload) {
    val size = 15
    val grid = Array(size) { BooleanArray(size) }
    fun drawFinder(top: Int, left: Int) {
      for (r in 0..4) {
        for (c in 0..4) {
          val isBorder = r == 0 || r == 4 || c == 0 || c == 4
          val isCenter = r == 2 && c == 2
          grid[top + r][left + c] = isBorder || isCenter
        }
      }
    }
    drawFinder(0, 0)
    drawFinder(0, size - 5)
    drawFinder(size - 5, 0)

    var seed = payload.hashCode()
    for (r in 0 until size) {
      for (c in 0 until size) {
        val inFinder = (r < 6 && c < 6) || (r < 6 && c >= size - 6) || (r >= size - 6 && c < 6)
        if (!inFinder) {
          seed = seed * 1103515245 + 12345
          grid[r][c] = ((seed ushr 16) and 1) == 1
        }
      }
    }
    grid
  }

  Canvas(modifier = modifier) {
    val cells = matrix.size
    val cellSize = size.minDimension / cells
    for (r in 0 until cells) {
      for (c in 0 until cells) {
        if (matrix[r][c]) {
          val isFinder = (r < 5 && c < 5) || (r < 5 && c >= cells - 5) || (r >= cells - 5 && c < 5)
          drawRoundRect(
            color = if (isFinder) MsnAccent else Color.White,
            topLeft = Offset(c * cellSize + 1.5f, r * cellSize + 1.5f),
            size = Size(cellSize - 3f, cellSize - 3f),
            cornerRadius = CornerRadius(3f, 3f)
          )
        }
      }
    }
  }
}

@Composable
fun PulsingStatusDot(
  color: Color,
  size: Dp = 10.dp,
  isPulsing: Boolean = true
) {
  val infiniteTransition = rememberInfiniteTransition(label = "pulse")
  val scale by infiniteTransition.animateFloat(
    initialValue = 1f,
    targetValue = if (isPulsing) 2.2f else 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(1400, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Restart
    ),
    label = "pulseScale"
  )
  val alpha by infiniteTransition.animateFloat(
    initialValue = if (isPulsing) 0.55f else 0f,
    targetValue = 0f,
    animationSpec = infiniteRepeatable(
      animation = tween(1400, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Restart
    ),
    label = "pulseAlpha"
  )

  Box(
    modifier = Modifier.size(size * 2.2f),
    contentAlignment = Alignment.Center
  ) {
    if (isPulsing) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        drawCircle(
          color = color.copy(alpha = alpha),
          radius = (size.toPx() / 2f) * scale
        )
      }
    }
    Box(
      modifier = Modifier
        .size(size)
        .clip(CircleShape)
        .background(color)
    )
  }
}

@Composable
fun SignalBarsIndicator(
  strength: Int,
  maxBars: Int = 5,
  activeColor: Color = MsnGreen,
  modifier: Modifier = Modifier
) {
  Row(
    modifier = modifier,
    horizontalArrangement = Arrangement.spacedBy(2.dp),
    verticalAlignment = Alignment.Bottom
  ) {
    for (i in 1..maxBars) {
      val barHeight = (4 + i * 2).dp
      val isFilled = i <= strength
      Box(
        modifier = Modifier
          .width(3.dp)
          .height(barHeight)
          .clip(RoundedCornerShape(1.5.dp))
          .background(if (isFilled) activeColor else MsnBorderSubtle)
      )
    }
  }
}

data class SegmentedTabItem(
  val title: String,
  val icon: ImageVector
)

@Composable
fun MsnSegmentedBar(
  items: List<SegmentedTabItem>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  modifier: Modifier = Modifier
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .background(MsnSecondary.copy(alpha = 0.92f))
      .border(1.dp, MsnBorderSubtle, RoundedCornerShape(18.dp))
      .padding(5.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp)
  ) {
    items.forEachIndexed { index, item ->
      val selected = index == selectedIndex
      val bgColor by animateColorAsState(
        targetValue = if (selected) MsnAccent else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "segBg"
      )
      val contentColor by animateColorAsState(
        targetValue = if (selected) Color.White else MsnTextSecondary,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "segFg"
      )

      Row(
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .clip(RoundedCornerShape(13.dp))
          .background(bgColor)
          .clickable { onSelect(index) }
          .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Icon(
          imageVector = item.icon,
          contentDescription = item.title,
          tint = contentColor,
          modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = item.title,
          color = contentColor,
          fontSize = 12.sp,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
    }
  }
}

@Composable
fun AvatarMonogram(
  name: String,
  size: Dp = 44.dp
) {
  val initials = remember(name) {
    name.trim()
      .split(" ")
      .filter { it.isNotEmpty() }
      .take(2)
      .joinToString("") { it.first().uppercase() }
      .ifEmpty { "?" }
  }
  val palette = listOf(
    MsnAccent,
    MsnCyan,
    Color(0xFF9C27B0),
    Color(0xFF00BFA5),
    MsnAmber
  )
  val tint = palette[kotlin.math.abs(name.hashCode()) % palette.size]

  Box(
    modifier = Modifier
      .size(size)
      .clip(CircleShape)
      .background(
        Brush.linearGradient(
          colors = listOf(tint.copy(alpha = 0.28f), tint.copy(alpha = 0.08f))
        )
      )
      .border(1.dp, tint.copy(alpha = 0.5f), CircleShape),
    contentAlignment = Alignment.Center
  ) {
    Text(
      text = initials,
      color = Color.White,
      fontWeight = FontWeight.Bold,
      fontSize = (size.value * 0.36f).sp
    )
  }
}
