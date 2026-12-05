package com.example.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode(val key: String, val label: String) {
  DARK("dark", "Dark"),
  LIGHT("light", "Light"),
  SYSTEM("system", "Auto");

  companion object {
    fun fromKey(key: String?): ThemeMode = entries.find { it.key == key } ?: DARK
  }
}

enum class AppTheme(
  val key: String,
  val displayName: String,
  val previewDarkAccent: Color,
  val previewLightAccent: Color,
  val previewDarkSurface: Color,
  val previewLightSurface: Color,
) {
  VIOLET("violet", "Violet", ElegantDarkPrimary, VioletLightPrimary, ElegantDarkSurfaceVariant, VioletLightSurfaceVariant),
  OCEAN("ocean", "Ocean", OceanDarkPrimary, OceanLightPrimary, OceanDarkSurfaceVariant, OceanLightSurfaceVariant),
  EMERALD("emerald", "Emerald", EmeraldDarkPrimary, EmeraldLightPrimary, EmeraldDarkSurfaceVariant, EmeraldLightSurfaceVariant),
  SUNSET("sunset", "Sunset", SunsetDarkPrimary, SunsetLightPrimary, SunsetDarkSurfaceVariant, SunsetLightSurfaceVariant),
  ROSE("rose", "Rose", RoseDarkPrimary, RoseLightPrimary, RoseDarkSurfaceVariant, RoseLightSurfaceVariant),
  GRAPHITE("graphite", "Graphite", GraphiteDarkPrimary, GraphiteLightPrimary, GraphiteDarkSurfaceVariant, GraphiteLightSurfaceVariant);

  companion object {
    fun fromKey(key: String?): AppTheme = entries.find { it.key == key } ?: VIOLET
  }
}

object AppThemePrefs {
  private const val PREF_NAME = "app_settings"
  private const val KEY_THEME_MODE = "app_theme_mode"
  private const val KEY_APP_THEME = "app_theme_palette"

  fun getThemeMode(context: Context): ThemeMode {
    val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    return ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, ThemeMode.DARK.key))
  }

  fun setThemeMode(context: Context, mode: ThemeMode) {
    val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    prefs.edit().putString(KEY_THEME_MODE, mode.key).apply()
  }

  fun getAppTheme(context: Context): AppTheme {
    val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    return AppTheme.fromKey(prefs.getString(KEY_APP_THEME, AppTheme.VIOLET.key))
  }

  fun setAppTheme(context: Context, theme: AppTheme) {
    val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    prefs.edit().putString(KEY_APP_THEME, theme.key).apply()
  }
}

val LocalAppDarkTheme = staticCompositionLocalOf { true }
val LocalAppTheme = staticCompositionLocalOf { AppTheme.VIOLET }

private fun buildColorScheme(appTheme: AppTheme, darkTheme: Boolean): ColorScheme {
  return when (appTheme) {
    AppTheme.VIOLET -> if (darkTheme) {
      darkColorScheme(
        primary = ElegantDarkPrimary,
        onPrimary = ElegantDarkOnPrimary,
        primaryContainer = ElegantDarkPrimaryContainer,
        onPrimaryContainer = ElegantDarkOnPrimaryContainer,
        secondary = ElegantDarkSecondary,
        onSecondary = ElegantDarkOnSecondary,
        secondaryContainer = ElegantDarkSurfaceVariant,
        onSecondaryContainer = ElegantDarkOnBackground,
        tertiary = ElegantDarkPrimary,
        background = ElegantDarkBg,
        onBackground = ElegantDarkOnBackground,
        surface = ElegantDarkSurface,
        onSurface = ElegantDarkOnSurface,
        surfaceVariant = ElegantDarkSurfaceVariant,
        onSurfaceVariant = Color(0xFFCDC4D8),
        outline = ElegantDarkOutline,
      )
    } else {
      lightColorScheme(
        primary = VioletLightPrimary,
        onPrimary = VioletLightOnPrimary,
        primaryContainer = VioletLightPrimaryContainer,
        onPrimaryContainer = VioletLightOnPrimaryContainer,
        secondary = VioletLightSecondary,
        onSecondary = VioletLightOnSecondary,
        secondaryContainer = VioletLightSurfaceVariant,
        onSecondaryContainer = VioletLightOnBackground,
        tertiary = VioletLightPrimary,
        background = VioletLightBg,
        onBackground = VioletLightOnBackground,
        surface = VioletLightSurface,
        onSurface = VioletLightOnSurface,
        surfaceVariant = VioletLightSurfaceVariant,
        onSurfaceVariant = Color(0xFF494257),
        outline = VioletLightOutline,
      )
    }

    AppTheme.OCEAN -> if (darkTheme) {
      darkColorScheme(
        primary = OceanDarkPrimary,
        onPrimary = OceanDarkOnPrimary,
        primaryContainer = OceanDarkPrimaryContainer,
        onPrimaryContainer = OceanDarkOnPrimaryContainer,
        secondary = OceanDarkSecondary,
        onSecondary = OceanDarkOnSecondary,
        secondaryContainer = OceanDarkSurfaceVariant,
        onSecondaryContainer = OceanDarkOnBackground,
        tertiary = OceanDarkPrimary,
        background = OceanDarkBg,
        onBackground = OceanDarkOnBackground,
        surface = OceanDarkSurface,
        onSurface = OceanDarkOnBackground,
        surfaceVariant = OceanDarkSurfaceVariant,
        onSurfaceVariant = Color(0xFFB4C8DE),
        outline = OceanDarkOutline,
      )
    } else {
      lightColorScheme(
        primary = OceanLightPrimary,
        onPrimary = OceanLightOnPrimary,
        primaryContainer = OceanLightPrimaryContainer,
        onPrimaryContainer = OceanLightOnPrimaryContainer,
        secondary = OceanLightSecondary,
        onSecondary = OceanLightOnSecondary,
        secondaryContainer = OceanLightSurfaceVariant,
        onSecondaryContainer = OceanLightOnBackground,
        tertiary = OceanLightPrimary,
        background = OceanLightBg,
        onBackground = OceanLightOnBackground,
        surface = OceanLightSurface,
        onSurface = OceanLightOnBackground,
        surfaceVariant = OceanLightSurfaceVariant,
        onSurfaceVariant = Color(0xFF3E4F63),
        outline = OceanLightOutline,
      )
    }

    AppTheme.EMERALD -> if (darkTheme) {
      darkColorScheme(
        primary = EmeraldDarkPrimary,
        onPrimary = EmeraldDarkOnPrimary,
        primaryContainer = EmeraldDarkPrimaryContainer,
        onPrimaryContainer = EmeraldDarkOnPrimaryContainer,
        secondary = EmeraldDarkSecondary,
        onSecondary = EmeraldDarkOnSecondary,
        secondaryContainer = EmeraldDarkSurfaceVariant,
        onSecondaryContainer = EmeraldDarkOnBackground,
        tertiary = EmeraldDarkPrimary,
        background = EmeraldDarkBg,
        onBackground = EmeraldDarkOnBackground,
        surface = EmeraldDarkSurface,
        onSurface = EmeraldDarkOnBackground,
        surfaceVariant = EmeraldDarkSurfaceVariant,
        onSurfaceVariant = Color(0xFFB1CBBF),
        outline = EmeraldDarkOutline,
      )
    } else {
      lightColorScheme(
        primary = EmeraldLightPrimary,
        onPrimary = EmeraldLightOnPrimary,
        primaryContainer = EmeraldLightPrimaryContainer,
        onPrimaryContainer = EmeraldLightOnPrimaryContainer,
        secondary = EmeraldLightSecondary,
        onSecondary = EmeraldLightOnSecondary,
        secondaryContainer = EmeraldLightSurfaceVariant,
        onSecondaryContainer = EmeraldLightOnBackground,
        tertiary = EmeraldLightPrimary,
        background = EmeraldLightBg,
        onBackground = EmeraldLightOnBackground,
        surface = EmeraldLightSurface,
        onSurface = EmeraldLightOnBackground,
        surfaceVariant = EmeraldLightSurfaceVariant,
        onSurfaceVariant = Color(0xFF3A5247),
        outline = EmeraldLightOutline,
      )
    }

    AppTheme.SUNSET -> if (darkTheme) {
      darkColorScheme(
        primary = SunsetDarkPrimary,
        onPrimary = SunsetDarkOnPrimary,
        primaryContainer = SunsetDarkPrimaryContainer,
        onPrimaryContainer = SunsetDarkOnPrimaryContainer,
        secondary = SunsetDarkSecondary,
        onSecondary = SunsetDarkOnSecondary,
        secondaryContainer = SunsetDarkSurfaceVariant,
        onSecondaryContainer = SunsetDarkOnBackground,
        tertiary = SunsetDarkPrimary,
        background = SunsetDarkBg,
        onBackground = SunsetDarkOnBackground,
        surface = SunsetDarkSurface,
        onSurface = SunsetDarkOnBackground,
        surfaceVariant = SunsetDarkSurfaceVariant,
        onSurfaceVariant = Color(0xFFDCC2B2),
        outline = SunsetDarkOutline,
      )
    } else {
      lightColorScheme(
        primary = SunsetLightPrimary,
        onPrimary = SunsetLightOnPrimary,
        primaryContainer = SunsetLightPrimaryContainer,
        onPrimaryContainer = SunsetLightOnPrimaryContainer,
        secondary = SunsetLightSecondary,
        onSecondary = SunsetLightOnSecondary,
        secondaryContainer = SunsetLightSurfaceVariant,
        onSecondaryContainer = SunsetLightOnBackground,
        tertiary = SunsetLightPrimary,
        background = SunsetLightBg,
        onBackground = SunsetLightOnBackground,
        surface = SunsetLightSurface,
        onSurface = SunsetLightOnBackground,
        surfaceVariant = SunsetLightSurfaceVariant,
        onSurfaceVariant = Color(0xFF5D4638),
        outline = SunsetLightOutline,
      )
    }

    AppTheme.ROSE -> if (darkTheme) {
      darkColorScheme(
        primary = RoseDarkPrimary,
        onPrimary = RoseDarkOnPrimary,
        primaryContainer = RoseDarkPrimaryContainer,
        onPrimaryContainer = RoseDarkOnPrimaryContainer,
        secondary = RoseDarkSecondary,
        onSecondary = RoseDarkOnSecondary,
        secondaryContainer = RoseDarkSurfaceVariant,
        onSecondaryContainer = RoseDarkOnBackground,
        tertiary = RoseDarkPrimary,
        background = RoseDarkBg,
        onBackground = RoseDarkOnBackground,
        surface = RoseDarkSurface,
        onSurface = RoseDarkOnBackground,
        surfaceVariant = RoseDarkSurfaceVariant,
        onSurfaceVariant = Color(0xFFDDBAC6),
        outline = RoseDarkOutline,
      )
    } else {
      lightColorScheme(
        primary = RoseLightPrimary,
        onPrimary = RoseLightOnPrimary,
        primaryContainer = RoseLightPrimaryContainer,
        onPrimaryContainer = RoseLightOnPrimaryContainer,
        secondary = RoseLightSecondary,
        onSecondary = RoseLightOnSecondary,
        secondaryContainer = RoseLightSurfaceVariant,
        onSecondaryContainer = RoseLightOnBackground,
        tertiary = RoseLightPrimary,
        background = RoseLightBg,
        onBackground = RoseLightOnBackground,
        surface = RoseLightSurface,
        onSurface = RoseLightOnBackground,
        surfaceVariant = RoseLightSurfaceVariant,
        onSurfaceVariant = Color(0xFF5D424B),
        outline = RoseLightOutline,
      )
    }

    AppTheme.GRAPHITE -> if (darkTheme) {
      darkColorScheme(
        primary = GraphiteDarkPrimary,
        onPrimary = GraphiteDarkOnPrimary,
        primaryContainer = GraphiteDarkPrimaryContainer,
        onPrimaryContainer = GraphiteDarkOnPrimaryContainer,
        secondary = GraphiteDarkSecondary,
        onSecondary = GraphiteDarkOnSecondary,
        secondaryContainer = GraphiteDarkSurfaceVariant,
        onSecondaryContainer = GraphiteDarkOnBackground,
        tertiary = GraphiteDarkPrimary,
        background = GraphiteDarkBg,
        onBackground = GraphiteDarkOnBackground,
        surface = GraphiteDarkSurface,
        onSurface = GraphiteDarkOnBackground,
        surfaceVariant = GraphiteDarkSurfaceVariant,
        onSurfaceVariant = Color(0xFFB5BECB),
        outline = GraphiteDarkOutline,
      )
    } else {
      lightColorScheme(
        primary = GraphiteLightPrimary,
        onPrimary = GraphiteLightOnPrimary,
        primaryContainer = GraphiteLightPrimaryContainer,
        onPrimaryContainer = GraphiteLightOnPrimaryContainer,
        secondary = GraphiteLightSecondary,
        onSecondary = GraphiteLightOnSecondary,
        secondaryContainer = GraphiteLightSurfaceVariant,
        onSecondaryContainer = GraphiteLightOnBackground,
        tertiary = GraphiteLightPrimary,
        background = GraphiteLightBg,
        onBackground = GraphiteLightOnBackground,
        surface = GraphiteLightSurface,
        onSurface = GraphiteLightOnBackground,
        surfaceVariant = GraphiteLightSurfaceVariant,
        onSurfaceVariant = Color(0xFF475262),
        outline = GraphiteLightOutline,
      )
    }
  }
}

@Composable
private fun animateSchemeColor(target: Color): Color {
  val animated by animateColorAsState(
    targetValue = target,
    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
    label = "themeColor"
  )
  return animated
}

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = true,
  appTheme: AppTheme = AppTheme.VIOLET,
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val targetScheme = buildColorScheme(appTheme = appTheme, darkTheme = darkTheme)
  val animatedScheme = targetScheme.copy(
    primary = animateSchemeColor(targetScheme.primary),
    onPrimary = animateSchemeColor(targetScheme.onPrimary),
    primaryContainer = animateSchemeColor(targetScheme.primaryContainer),
    onPrimaryContainer = animateSchemeColor(targetScheme.onPrimaryContainer),
    secondary = animateSchemeColor(targetScheme.secondary),
    onSecondary = animateSchemeColor(targetScheme.onSecondary),
    secondaryContainer = animateSchemeColor(targetScheme.secondaryContainer),
    onSecondaryContainer = animateSchemeColor(targetScheme.onSecondaryContainer),
    background = animateSchemeColor(targetScheme.background),
    onBackground = animateSchemeColor(targetScheme.onBackground),
    surface = animateSchemeColor(targetScheme.surface),
    onSurface = animateSchemeColor(targetScheme.onSurface),
    surfaceVariant = animateSchemeColor(targetScheme.surfaceVariant),
    onSurfaceVariant = animateSchemeColor(targetScheme.onSurfaceVariant),
    outline = animateSchemeColor(targetScheme.outline),
  )

  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window
      if (window != null) {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !darkTheme
        controller.isAppearanceLightNavigationBars = !darkTheme
      }
    }
  }

  CompositionLocalProvider(
    LocalAppDarkTheme provides darkTheme,
    LocalAppTheme provides appTheme,
  ) {
    MaterialTheme(colorScheme = animatedScheme, typography = Typography, content = content)
  }
}

@Composable
fun resolveDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
  ThemeMode.DARK -> true
  ThemeMode.LIGHT -> false
  ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun getAppNoteColor(colorIndex: Int, darkTheme: Boolean = LocalAppDarkTheme.current): Color {
  return if (darkTheme) {
    when (colorIndex) {
      0 -> MaterialTheme.colorScheme.surface
      1 -> Color(0xFF3D2C2E) // Muted Burgundy
      2 -> Color(0xFF3C312B) // Muted Terracotta
      3 -> Color(0xFF3B3929) // Muted Bronze Gold
      4 -> Color(0xFF2B3A34) // Muted Emerald Pine
      5 -> Color(0xFF273240) // Muted Slate Blue
      6 -> MaterialTheme.colorScheme.surfaceVariant // Active Theme Accent Card
      else -> MaterialTheme.colorScheme.surface
    }
  } else {
    when (colorIndex) {
      0 -> MaterialTheme.colorScheme.surface
      1 -> Color(0xFFFDE8EC) // Soft Rose Paper
      2 -> Color(0xFFFFEFE3) // Soft Apricot Paper
      3 -> Color(0xFFFEF7D6) // Soft Butter Paper
      4 -> Color(0xFFE3F6EC) // Soft Mint Paper
      5 -> Color(0xFFE5F1FF) // Soft Sky Paper
      6 -> MaterialTheme.colorScheme.surfaceVariant // Active Theme Accent Card
      else -> MaterialTheme.colorScheme.surface
    }
  }
}

@Composable
fun getAppNoteOnColor(colorIndex: Int, darkTheme: Boolean = LocalAppDarkTheme.current): Color {
  return if (darkTheme) {
    when (colorIndex) {
      0 -> MaterialTheme.colorScheme.onSurface
      1 -> Color(0xFFFFD9DF)
      2 -> Color(0xFFFFDEC7)
      3 -> Color(0xFFFFF3BE)
      4 -> Color(0xFFCBF1D9)
      5 -> Color(0xFFCFE4FF)
      6 -> MaterialTheme.colorScheme.primary
      else -> MaterialTheme.colorScheme.onSurface
    }
  } else {
    when (colorIndex) {
      0 -> MaterialTheme.colorScheme.onSurface
      1 -> Color(0xFF5A1E2B)
      2 -> Color(0xFF5B2F14)
      3 -> Color(0xFF4F420C)
      4 -> Color(0xFF154732)
      5 -> Color(0xFF163B63)
      6 -> MaterialTheme.colorScheme.primary
      else -> MaterialTheme.colorScheme.onSurface
    }
  }
}
