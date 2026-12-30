package com.veggievoice.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = HerbGreenLight,
    onPrimary = Color(0xFF0A381C),
    primaryContainer = MintContainerDark,
    onPrimaryContainer = MintContainer,
    secondary = SageContainer,
    onSecondary = OnSageContainer,
    secondaryContainer = DarkSurfaceVariant,
    onSecondaryContainer = InkLight,
    tertiary = TurmericAccent,
    onTertiary = Color.White,
    tertiaryContainer = OnTurmericContainer,
    onTertiaryContainer = TurmericContainer,
    background = DarkBackground,
    onBackground = InkLight,
    surface = DarkSurface,
    onSurface = InkLight,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = InkMutedLight,
    outline = Color(0xFF39443B),
    outlineVariant = Color(0xFF2B342D)
)

private val LightColorScheme = lightColorScheme(
    primary = HerbGreen,
    onPrimary = Color.White,
    primaryContainer = MintContainer,
    onPrimaryContainer = OnMintContainer,
    secondary = SageSecondary,
    onSecondary = Color.White,
    secondaryContainer = SageContainer,
    onSecondaryContainer = OnSageContainer,
    tertiary = TurmericAccent,
    onTertiary = Color.White,
    tertiaryContainer = TurmericContainer,
    onTertiaryContainer = OnTurmericContainer,
    background = WarmOffWhite,
    onBackground = InkPrimary,
    surface = CreamSurface,
    onSurface = InkPrimary,
    surfaceVariant = SoftOatSurface,
    onSurfaceVariant = InkSecondary,
    outline = WarmBorder,
    outlineVariant = WarmBorder,
    error = ErrorRed,
    errorContainer = ErrorContainer
)

@Composable
fun VeggieVoiceAITheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
