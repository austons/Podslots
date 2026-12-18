package com.austonstewart.podslots.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Material 3, light theme only for v1 (UD-1). A neutral purple/green scheme with crisp,
 * high-contrast typography.
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF5B5BD6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E1FF),
    onPrimaryContainer = Color(0xFF16164B),
    secondary = Color(0xFF2E6C5E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFB9F1DE),
    onSecondaryContainer = Color(0xFF00201A),
    tertiary = Color(0xFF8A5100),
    onTertiary = Color.White,
    surface = Color(0xFFFDF8FF),
    onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFE5E1EC),
    onSurfaceVariant = Color(0xFF47464F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF1ECF4),
    surfaceContainerHigh = Color(0xFFECE6EE),
    surfaceContainerHighest = Color(0xFFE6E1E9),
    outline = Color(0xFF777680),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

@Composable
fun PodslotsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content,
    )
}

/** Alternating row tint for zebra striping — subtle but visible on any card color (UD-2). */
@Composable
fun zebraColor(index: Int): androidx.compose.ui.graphics.Color =
    if (index % 2 == 0) {
        androidx.compose.ui.graphics.Color.Transparent
    } else {
        androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.055f)
    }
