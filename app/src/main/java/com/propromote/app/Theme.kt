package com.propromote.app

import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal fun appColors(name: String, dark: Boolean): ColorScheme {
    val (primary, container, onContainer) = when (name) {
        "蓝色" -> Triple(Color(0xFF315DA8), Color(0xFFD9E2FF), Color(0xFF001A43))
        "绿色" -> Triple(Color(0xFF386A40), Color(0xFFB9F0BD), Color(0xFF00210A))
        "红色" -> Triple(Color(0xFFAD3940), Color(0xFFFFDAD9), Color(0xFF410009))
        "粉色" -> Triple(Color(0xFF98446B), Color(0xFFFFD8E7), Color(0xFF3F0021))
        "青色" -> Triple(Color(0xFF006A6A), Color(0xFF6FF7F4), Color(0xFF002020))
        "靛色" -> Triple(Color(0xFF4A55A8), Color(0xFFDFE0FF), Color(0xFF070F60))
        "棕色" -> Triple(Color(0xFF79563E), Color(0xFFFFDCC3), Color(0xFF2C1607))
        "橙色" -> Triple(Color(0xFF8D4D20), Color(0xFFFFDCC4), Color(0xFF301400))
        else -> Triple(Color(0xFF6750A4), Color(0xFFEADDFF), Color(0xFF21005D))
    }
    return if (dark) darkColorScheme(
        primary = container, onPrimary = onContainer, primaryContainer = primary, onPrimaryContainer = container,
        secondary = container, onSecondary = onContainer, secondaryContainer = primary, onSecondaryContainer = container,
        tertiary = container, onTertiary = onContainer, tertiaryContainer = primary, onTertiaryContainer = container,
        surface = Color(0xFF141414), surfaceContainerLow = Color(0xFF1D1D1D), surfaceContainer = Color(0xFF222222), surfaceContainerHighest = Color(0xFF353535))
    else lightColorScheme(
        primary = primary, onPrimary = Color.White, primaryContainer = container, onPrimaryContainer = onContainer,
        secondary = primary, onSecondary = Color.White, secondaryContainer = container, onSecondaryContainer = onContainer,
        tertiary = primary, onTertiary = Color.White, tertiaryContainer = container, onTertiaryContainer = onContainer,
        surface = lerp(Color.White, container, .22f), background = lerp(Color.White, container, .22f),
        surfaceContainerLow = lerp(Color.White, container, .34f), surfaceContainer = lerp(Color.White, container, .43f), surfaceContainerHighest = lerp(Color.White, container, .55f))
}
internal fun swatchColor(name: String): Color = when (name) {
    "紫色" -> Color(0xFF8B3DFF)
    "蓝色" -> Color(0xFF1976F3)
    "绿色" -> Color(0xFF19A44A)
    "橙色" -> Color(0xFFF27612)
    "红色" -> Color(0xFFE83343)
    "粉色" -> Color(0xFFE83F91)
    "青色" -> Color(0xFF008F98)
    "靛色" -> Color(0xFF4F55DD)
    "棕色" -> Color(0xFFA35C28)
    else -> Color(0xFF8B3DFF)
}
