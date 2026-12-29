package com.lifestyletracker.ui

import android.view.WindowInsetsController
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.ThemeChoice

private val Light = lightColorScheme(
    primary = Color(0xFF1F5F5B), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE8E3), onPrimaryContainer = Color(0xFF07302D),
    secondary = Color(0xFF8A5A1F), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF7E3C8), onSecondaryContainer = Color(0xFF3B2405),
    background = Color(0xFFF8F7F3), onBackground = Color(0xFF1C1F1E),
    surface = Color(0xFFF8F7F3), onSurface = Color(0xFF1C1F1E),
    surfaceVariant = Color(0xFFE7E8E2), onSurfaceVariant = Color(0xFF4A504D),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF0F0EA), surfaceContainerHigh = Color(0xFFEBEBE5),
    surfaceContainerHighest = Color(0xFFE5E6DF), outline = Color(0xFF767C78),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8FD1C8), onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF1C4D49), onPrimaryContainer = Color(0xFFCDE8E3),
    secondary = Color(0xFFECC08A), onSecondary = Color(0xFF452B07),
    secondaryContainer = Color(0xFF5B3D15), onSecondaryContainer = Color(0xFFF7E3C8),
    background = Color(0xFF121514), onBackground = Color(0xFFE2E4E0),
    surface = Color(0xFF121514), onSurface = Color(0xFFE2E4E0),
    surfaceVariant = Color(0xFF343A37), onSurfaceVariant = Color(0xFFBDC4C0),
    surfaceContainerLowest = Color(0xFF0D100F), surfaceContainerLow = Color(0xFF1B1F1D),
    surfaceContainer = Color(0xFF1F2322), surfaceContainerHigh = Color(0xFF292E2C),
    surfaceContainerHighest = Color(0xFF343937), outline = Color(0xFF8A918D),
)

@Composable
fun AppTheme(settings: AppSettings?, content: @Composable () -> Unit) {
    val dark = when (settings?.theme ?: ThemeChoice.SYSTEM) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val window = LocalActivity.current?.window
    SideEffect {
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window?.insetsController?.setSystemBarsAppearance(if (dark) 0 else bars, bars)
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
    }
}

/** Current settings, or null for the instant before they are loaded. */
@Composable
fun rememberSettings(): AppSettings? {
    val repo = LocalContext.current.app.repo
    val s by repo.settingsFlow.collectAsStateWithLifecycle(null)
    return s
}
