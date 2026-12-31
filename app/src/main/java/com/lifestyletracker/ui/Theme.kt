package com.lifestyletracker.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import com.lifestyletracker.logic.Colours
import com.lifestyletracker.logic.Palette
import com.lifestyletracker.logic.Tones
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

private fun Int.c() = Color(0xFF000000L or toLong())

private fun scheme(t: Tones, dark: Boolean): ColorScheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = t.primary.c(), onPrimary = t.onPrimary.c(), primaryContainer = t.primaryBox.c(), onPrimaryContainer = t.onPrimaryBox.c(),
    secondary = t.second.c(), onSecondary = t.onSecond.c(), secondaryContainer = t.secondBox.c(), onSecondaryContainer = t.onSecondBox.c(),
    background = t.background.c(), onBackground = t.text.c(), surface = t.background.c(), onSurface = t.text.c(), surfaceVariant = t.highest.c(), onSurfaceVariant = t.muted.c(),
    surfaceContainerLowest = t.card.c(), surfaceContainerLow = t.card.c(), surfaceContainer = t.bar.c(), surfaceContainerHigh = t.high.c(), surfaceContainerHighest = t.highest.c(), outline = t.outline.c(), outlineVariant = t.highest.c(), surfaceTint = t.primary.c(),
)

/** Whether the page is dark now, whatever the phone or the settings say. */
val isDark: Boolean @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** The box and the picture colour of a goal. */
@Composable
fun goalColours(i: Int): Pair<Color, Color> = Colours.goal(i, isDark).let { (a, b) -> a.c() to b.c() }

/** The main colour of a theme, for choosing one. */
@Composable
fun swatch(p: Palette): Color = if (p.alwaysDark) Color.Black else Colours.tones(p, isDark).primary.c()

@Composable
fun AppTheme(settings: AppSettings?, content: @Composable () -> Unit) {
    val palette = settings?.palette ?: Palette.STONE
    val dark = palette.alwaysDark || when (settings?.theme ?: ThemeChoice.SYSTEM) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val window = LocalActivity.current?.window
    SideEffect {
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window?.insetsController?.setSystemBarsAppearance(if (dark) 0 else bars, bars)
    }
    MaterialTheme(colorScheme = remember(palette, dark) { scheme(Colours.tones(palette, dark), dark) }) {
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
