package com.example.mattermost

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

// KITCTF's red, from its logo, with white on it, on neutral greys. Every role is set: the Material defaults for the
// rest are purple, and a surface tint other than the surface would turn every raised surface pink.
private val light = lightColorScheme(
    primary = Color(0xFFBD1421),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDAD8),
    onPrimaryContainer = Color(0xFF410008),
    inversePrimary = Color(0xFFFFB3AE),
    secondary = Color(0xFF5F5E5E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5E2E1),
    onSecondaryContainer = Color(0xFF1C1B1B),
    tertiary = Color(0xFF745B00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE08B),
    onTertiaryContainer = Color(0xFF241A00),
    background = Color(0xFFFAF9F9),
    onBackground = Color(0xFF1C1B1B),
    surface = Color(0xFFFAF9F9),
    onSurface = Color(0xFF1C1B1B),
    surfaceVariant = Color(0xFFE3E1E1),
    onSurfaceVariant = Color(0xFF5C5858),
    surfaceTint = Color(0xFFFAF9F9),
    inverseSurface = Color(0xFF313030),
    inverseOnSurface = Color(0xFFF4F0EF),
    outline = Color(0xFF8E8A8A),
    outlineVariant = Color(0xFFD4D0D0),
    surfaceBright = Color(0xFFFAF9F9),
    surfaceDim = Color(0xFFDBD9D9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F3F3),
    surfaceContainer = Color(0xFFEFEDED),
    surfaceContainerHigh = Color(0xFFE9E7E7),
    surfaceContainerHighest = Color(0xFFE3E1E1),
)

// Material's dark schemes use a pale primary, which made buttons light red with dark or, worse, white on them.
// This red is still KITCTF's, a little brighter than the logo so that it reads as text on the dark greys too, with
// white on it like in the light scheme; links in messages use a paler one (see ColorScheme.link).
private val dark = darkColorScheme(
    primary = Color(0xFFE53940),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFBD1421),
    onPrimaryContainer = Color(0xFFFFFFFF),
    inversePrimary = Color(0xFFBD1421),
    secondary = Color(0xFFC9C6C5),
    onSecondary = Color(0xFF313030),
    secondaryContainer = Color(0xFF474646),
    onSecondaryContainer = Color(0xFFE5E2E1),
    tertiary = Color(0xFFE9C349),
    onTertiary = Color(0xFF3D2F00),
    tertiaryContainer = Color(0xFF574400),
    onTertiaryContainer = Color(0xFFFFE08B),
    background = Color(0xFF141313),
    onBackground = Color(0xFFE6E1E1),
    surface = Color(0xFF141313),
    onSurface = Color(0xFFE6E1E1),
    surfaceVariant = Color(0xFF363434),
    onSurfaceVariant = Color(0xFFC9C4C4),
    surfaceTint = Color(0xFF141313),
    inverseSurface = Color(0xFFE6E1E1),
    inverseOnSurface = Color(0xFF313030),
    outline = Color(0xFF938F8F),
    outlineVariant = Color(0xFF474444),
    surfaceBright = Color(0xFF3A3939),
    surfaceDim = Color(0xFF141313),
    surfaceContainerLowest = Color(0xFF0F0E0E),
    surfaceContainerLow = Color(0xFF1C1B1B),
    surfaceContainer = Color(0xFF201F1F),
    surfaceContainerHigh = Color(0xFF2B2A2A),
    surfaceContainerHighest = Color(0xFF363434),
)

private val typography = Typography().let { base ->
    base.copy(bodyLarge = base.bodyLarge.copy(lineHeight = 22.sp))
}

@Composable
internal fun KitctfTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, typography = typography, content = content)
}
