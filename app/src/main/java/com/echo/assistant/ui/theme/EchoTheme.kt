package com.echo.assistant.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.echo.assistant.data.repository.ThemePreference

val EchoNavyBg = Color(0xFF070B14)
val EchoNavySurface = Color(0xFF0E1526)
val EchoNavySurfaceVariant = Color(0xFF172038)
val EchoLightBg = Color(0xFFF6F7FB)
val EchoLightSurface = Color(0xFFFFFFFF)

fun parseHexColor(hex: String, fallback: Color = Color(0xFF7C3AED)): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex.trim()))
    }.getOrDefault(fallback)
}

fun shiftHue(color: Color, degrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(
        android.graphics.Color.rgb(
            (color.red * 255).toInt(),
            (color.green * 255).toInt(),
            (color.blue * 255).toInt()
        ),
        hsv
    )
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
fun EchoTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    accentColorHex: String = "#7C3AED",
    highContrast: Boolean = false,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val primary = parseHexColor(accentColorHex)
    val secondary = shiftHue(primary, 38f)
    val onPrimary = if (primary.luminance() > 0.52f) Color(0xFF090D16) else Color.White
    val onSecondary = if (secondary.luminance() > 0.52f) Color(0xFF090D16) else Color.White

    val context = LocalContext.current
    val colorScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            background = if (highContrast) Color.Black else EchoNavyBg,
            onBackground = if (highContrast) Color.White else Color(0xFFF1F5F9),
            surface = if (highContrast) Color(0xFF090D16) else EchoNavySurface,
            onSurface = if (highContrast) Color.White else Color(0xFFF1F5F9),
            surfaceVariant = EchoNavySurfaceVariant,
            onSurfaceVariant = Color(0xFF94A3B8),
            outline = if (highContrast) Color(0xFF64748B) else Color(0xFF263352),
            error = Color(0xFFF87171)
        )
        else -> lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            background = EchoLightBg,
            onBackground = Color(0xFF0F172A),
            surface = EchoLightSurface,
            onSurface = Color(0xFF0F172A),
            surfaceVariant = Color(0xFFE8ECF4),
            onSurfaceVariant = Color(0xFF475569),
            outline = Color(0xFFCBD5E1)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
