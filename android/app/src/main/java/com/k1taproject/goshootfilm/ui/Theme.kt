package com.k1taproject.goshootfilm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val GsfBg = Color(0xFF17181A)
val GsfSurface = Color(0xFF202124)
val GsfSurfaceRaised = Color(0xFF2B2C2E)
val GsfBorder = Color(0xFF363739)
val GsfText = Color(0xFFF6F4F0)
val GsfMuted = Color(0xFFB4B5B6)
val GsfAmber = Color(0xFFFFC356)
val GsfCyan = Color(0xFF85D5C0)
val GsfDanger = Color(0xFFF0A7AF)

private val scheme = darkColorScheme(
    primary = GsfAmber,
    onPrimary = Color(0xFF0C0E15),
    secondary = GsfCyan,
    onSecondary = Color(0xFF06201B),
    secondaryContainer = Color(0xFF383128),
    onSecondaryContainer = GsfAmber,
    background = GsfBg,
    onBackground = GsfText,
    surface = GsfSurface,
    onSurface = GsfText,
    surfaceVariant = GsfSurfaceRaised,
    onSurfaceVariant = GsfMuted,
    surfaceContainer = GsfSurface,
    surfaceContainerHigh = GsfSurfaceRaised,
    primaryContainer = Color(0xFF383128),
    onPrimaryContainer = GsfAmber,
    outline = GsfBorder,
    error = GsfDanger,
)

@Composable
fun GsfTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = scheme,
        typography = MaterialTheme.typography,
        content = content,
    )
}
