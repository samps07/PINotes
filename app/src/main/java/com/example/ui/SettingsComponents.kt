package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.AppTheme
import com.example.ui.theme.LocalAppDarkTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Reusable smoothly animated collapsible card for Settings rows.
 * Guarantees the trailing chevron is always visible even when titles wrap onto 2 lines.
 */
@Composable
fun SettingsExpandableCard(
  title: String,
  icon: ImageVector,
  expanded: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier,
  badgeText: String? = null,
  badgeActive: Boolean = false,
  content: @Composable ColumnScope.() -> Unit,
) {
  val bgColor by animateColorAsState(
    targetValue = MaterialTheme.colorScheme.surfaceVariant.copy(
      alpha = if (expanded) 0.42f else 0.22f
    ),
    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
    label = "settingsCardBg",
  )
  val borderColor by animateColorAsState(
    targetValue = MaterialTheme.colorScheme.outline.copy(
      alpha = if (expanded) 0.35f else 0.16f
    ),
    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
    label = "settingsCardBorder",
  )
  val chevronRotation by animateFloatAsState(
    targetValue = if (expanded) 180f else 0f,
    animationSpec = spring(
      dampingRatio = 0.78f,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "settingsChevronRotation",
  )

  Column(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .background(bgColor, RoundedCornerShape(14.dp))
      .border(1.dp, borderColor, RoundedCornerShape(14.dp))
      .clickable(onClick = onToggle)
      .padding(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(20.dp),
      )

      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )

      if (!badgeText.isNullOrBlank()) {
        val badgeBg by animateColorAsState(
          targetValue = if (badgeActive) {
            MaterialTheme.colorScheme.primaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
          },
          animationSpec = tween(220),
          label = "badgeBg",
        )
        val badgeFg by animateColorAsState(
          targetValue = if (badgeActive) {
            MaterialTheme.colorScheme.onPrimaryContainer
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          },
          animationSpec = tween(220),
          label = "badgeFg",
        )
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = badgeBg,
        ) {
          Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall,
            color = badgeFg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
          )
        }
      }

      Icon(
        imageVector = Icons.Default.KeyboardArrowDown,
        contentDescription = if (expanded) "Collapse" else "Expand",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
          .size(20.dp)
          .graphicsLayer { rotationZ = chevronRotation },
      )
    }

    AnimatedVisibility(
      visible = expanded,
      enter = expandVertically(
        animationSpec = spring(
          dampingRatio = 0.85f,
          stiffness = Spring.StiffnessMediumLow,
        ),
        expandFrom = Alignment.Top,
      ) + fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)),
      exit = shrinkVertically(
        animationSpec = spring(
          dampingRatio = 0.92f,
          stiffness = Spring.StiffnessMedium,
        ),
        shrinkTowards = Alignment.Top,
      ) + fadeOut(animationSpec = tween(150, easing = FastOutSlowInEasing)),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 12.dp),
        content = content,
      )
    }
  }
}

/**
 * Light/Dark/Auto mode segmented toggle + 6 handcrafted App Theme palette swatches.
 */
@Composable
fun AppearanceSettingsContent(
  themeMode: ThemeMode,
  appTheme: AppTheme,
  onThemeModeChange: (ThemeMode) -> Unit,
  onAppThemeChange: (AppTheme) -> Unit,
) {
  val isDarkNow = LocalAppDarkTheme.current

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Light / Dark / Auto Mode Segmented Bar
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(
        text = "Display Mode",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          val modes = listOf(
            Triple(ThemeMode.LIGHT, "Light", Icons.Default.LightMode),
            Triple(ThemeMode.DARK, "Dark", Icons.Default.DarkMode),
            Triple(ThemeMode.SYSTEM, "Auto", Icons.Default.BrightnessAuto),
          )
          modes.forEach { (mode, label, modeIcon) ->
            val selected = themeMode == mode
            val pillBg by animateColorAsState(
              targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
              animationSpec = tween(220, easing = FastOutSlowInEasing),
              label = "modePillBg",
            )
            val pillFg by animateColorAsState(
              targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
              animationSpec = tween(220, easing = FastOutSlowInEasing),
              label = "modePillFg",
            )

            Row(
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(9.dp))
                .background(pillBg)
                .clickable { onThemeModeChange(mode) }
                .padding(vertical = 8.dp, horizontal = 6.dp)
                .testTag("theme_mode_${mode.key}"),
              horizontalArrangement = Arrangement.Center,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = modeIcon,
                contentDescription = label,
                tint = pillFg,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.size(5.dp))
              Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = pillFg,
                maxLines = 1,
              )
            }
          }
        }
      }
    }

    // 2. App Color Theme Grid (2 rows of 3 swatches)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(
        text = "App Theme",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      val rows = remember { AppTheme.entries.chunked(3) }
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowThemes ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            rowThemes.forEach { theme ->
              val isSelected = appTheme == theme
              val accent = if (isDarkNow) theme.previewDarkAccent else theme.previewLightAccent
              val tintSurface = if (isDarkNow) theme.previewDarkSurface else theme.previewLightSurface
              val cardBorder by animateColorAsState(
                targetValue = if (isSelected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
                animationSpec = tween(220),
                label = "themeSwatchBorder",
              )
              val cardBg by animateColorAsState(
                targetValue = if (isSelected) {
                  accent.copy(alpha = if (isDarkNow) 0.16f else 0.12f)
                } else {
                  MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                },
                animationSpec = tween(220),
                label = "themeSwatchBg",
              )
              val scale by animateFloatAsState(
                targetValue = if (isSelected) 1.03f else 1.0f,
                animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                label = "themeSwatchScale",
              )

              Column(
                modifier = Modifier
                  .weight(1f)
                  .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                  }
                  .clip(RoundedCornerShape(12.dp))
                  .background(cardBg, RoundedCornerShape(12.dp))
                  .border(
                    width = if (isSelected) 1.8.dp else 1.dp,
                    color = cardBorder,
                    shape = RoundedCornerShape(12.dp),
                  )
                  .clickable { onAppThemeChange(theme) }
                  .padding(vertical = 9.dp, horizontal = 6.dp)
                  .testTag("app_theme_${theme.key}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Box(
                  modifier = Modifier.size(30.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  Canvas(modifier = Modifier.fillMaxSize()) {
                    // Base circle in accent color
                    drawCircle(color = accent)
                    // Lower-right diagonal arc in theme's surface tone for dual-tone preview
                    drawArc(
                      color = tintSurface,
                      startAngle = 35f,
                      sweepAngle = 180f,
                      useCenter = true,
                    )
                  }
                  androidx.compose.animation.AnimatedVisibility(
                    visible = isSelected,
                    enter = scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(150)),
                    exit = scaleOut(tween(120)) + fadeOut(tween(120)),
                  ) {
                    Box(
                      modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                      contentAlignment = Alignment.Center,
                    ) {
                      Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = accent,
                        modifier = Modifier.size(12.dp),
                      )
                    }
                  }
                }
                Text(
                  text = theme.displayName,
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                  color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  textAlign = TextAlign.Center,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }
    }
  }
}

/**
 * Dialog container that animates both entrance and exit smoothly with spring scale + fade + gentle slide.
 */
@Composable
fun SmoothAnimatedDialog(
  onDismissRequest: () -> Unit,
  maxWidth: Dp = 460.dp,
  widthFraction: Float = 0.92f,
  content: @Composable (requestDismiss: () -> Unit) -> Unit,
) {
  var isVisible by remember { mutableStateOf(false) }
  var isClosing by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  LaunchedEffect(Unit) {
    isVisible = true
  }

  val requestDismiss: () -> Unit = {
    if (!isClosing) {
      isClosing = true
      isVisible = false
      scope.launch {
        delay(170)
        onDismissRequest()
      }
    }
  }

  val scaledDensity = LocalDensity.current

  Dialog(
    onDismissRequest = requestDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      dismissOnBackPress = true,
      dismissOnClickOutside = true,
    ),
  ) {
    CompositionLocalProvider(LocalDensity provides scaledDensity) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing)
        .imePadding()
        .clickable(
          indication = null,
          interactionSource = remember { MutableInteractionSource() },
          onClick = requestDismiss,
        ),
      contentAlignment = Alignment.Center,
    ) {
      AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(animationSpec = tween(200, easing = FastOutSlowInEasing)) +
          scaleIn(
            initialScale = 0.92f,
            animationSpec = spring(
              dampingRatio = 0.82f,
              stiffness = Spring.StiffnessMediumLow,
            ),
          ) +
          slideInVertically(
            initialOffsetY = { it / 18 },
            animationSpec = spring(
              dampingRatio = 0.85f,
              stiffness = Spring.StiffnessMediumLow,
            ),
          ),
        exit = fadeOut(animationSpec = tween(150, easing = FastOutSlowInEasing)) +
          scaleOut(
            targetScale = 0.94f,
            animationSpec = tween(150, easing = FastOutSlowInEasing),
          ) +
          slideOutVertically(
            targetOffsetY = { it / 22 },
            animationSpec = tween(150, easing = FastOutSlowInEasing),
          ),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(widthFraction)
            .widthIn(max = maxWidth)
            .clickable(
              indication = null,
              interactionSource = remember { MutableInteractionSource() },
              onClick = {},
            ),
        ) {
          content(requestDismiss)
        }
      }
    }
    }
  }
}
