package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val MonochromeOledColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = OledBlack,
    primaryContainer = CharcoalElevated,
    onPrimaryContainer = PureWhite,
    secondary = SilverInk,
    onSecondary = OledBlack,
    secondaryContainer = GraphiteCard,
    onSecondaryContainer = PureWhite,
    tertiary = SecondaryInk,
    onTertiary = OledBlack,
    tertiaryContainer = CharcoalElevated,
    onTertiaryContainer = SilverInk,
    background = OledBlack,
    onBackground = PureWhite,
    surface = ObsidianSurface,
    onSurface = PureWhite,
    surfaceVariant = GraphiteCard,
    onSurfaceVariant = SecondaryInk,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = GraphiteCard,
    surfaceContainerHigh = CharcoalElevated,
    surfaceContainerHighest = HairlineBorder,
    outline = StrongBorder,
    outlineVariant = HairlineBorder,
    error = PureWhite,
    onError = OledBlack,
    errorContainer = CharcoalElevated,
    onErrorContainer = PureWhite,
    inverseSurface = PureWhite,
    inverseOnSurface = OledBlack,
    inversePrimary = OledBlack,
)

private val VaultShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun PasswordVaultTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = MonochromeOledColorScheme,
        typography = VaultTypography,
        shapes = VaultShapes,
        content = content,
    )
}
