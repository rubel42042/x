package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class CheckerStatusColors(
    val exists: Color,
    val existsContainer: Color,
    val missing: Color,
    val missingContainer: Color,
    val warning: Color,
    val warningContainer: Color,
)

val LocalStatusColors = staticCompositionLocalOf {
    CheckerStatusColors(
        exists = StatusExistsDark,
        existsContainer = StatusExistsContainerDark,
        missing = StatusMissingDark,
        missingContainer = StatusMissingContainerDark,
        warning = StatusWarningDark,
        warningContainer = StatusWarningContainerDark,
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = XBlue,
    onPrimary = Color.White,
    primaryContainer = XBlueDarkContainer,
    onPrimaryContainer = XBlueLightContainer,
    secondary = StatusExistsDark,
    onSecondary = Color.Black,
    secondaryContainer = StatusExistsContainerDark,
    onSecondaryContainer = StatusExistsDark,
    background = ObsidianBg,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = ObsidianTextSecondary,
    outline = ObsidianOutline,
    error = StatusMissingDark,
    onError = Color.White,
    errorContainer = StatusMissingContainerDark,
    onErrorContainer = StatusMissingDark,
)

private val LightColorScheme = lightColorScheme(
    primary = XBlue,
    onPrimary = Color.White,
    primaryContainer = XBlueLightContainer,
    onPrimaryContainer = XBlueDarkContainer,
    secondary = StatusExistsLight,
    onSecondary = Color.White,
    secondaryContainer = StatusExistsContainerLight,
    onSecondaryContainer = StatusExistsLight,
    background = DaylightBg,
    onBackground = DaylightTextPrimary,
    surface = DaylightSurface,
    onSurface = DaylightTextPrimary,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = DaylightTextSecondary,
    outline = DaylightOutline,
    error = StatusMissingLight,
    onError = Color.White,
    errorContainer = StatusMissingContainerLight,
    onErrorContainer = StatusMissingLight,
)

@Composable
fun XCheckerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val statusColors = if (darkTheme) {
        CheckerStatusColors(
            exists = StatusExistsDark,
            existsContainer = StatusExistsContainerDark,
            missing = StatusMissingDark,
            missingContainer = StatusMissingContainerDark,
            warning = StatusWarningDark,
            warningContainer = StatusWarningContainerDark,
        )
    } else {
        CheckerStatusColors(
            exists = StatusExistsLight,
            existsContainer = StatusExistsContainerLight,
            missing = StatusMissingLight,
            missingContainer = StatusMissingContainerLight,
            warning = StatusWarningLight,
            warningContainer = StatusWarningContainerLight,
        )
    }

    CompositionLocalProvider(LocalStatusColors provides statusColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
