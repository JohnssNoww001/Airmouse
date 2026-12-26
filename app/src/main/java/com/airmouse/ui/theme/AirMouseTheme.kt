package com.airmouse.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LocalIsNothingTheme = staticCompositionLocalOf { false }

private val MaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val NothingShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

private val MaterialTypography = Typography(
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
)

private val NothingTypography = Typography(
    titleLarge = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = 2.0.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 1.4.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 1.2.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 1.8.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 1.1.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.8.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.8.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.4.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.5.sp)
)

data class ColorPresetOption(
    val id: String,
    val label: String,
    val swatch: Color
)

val ColorPresets = listOf(
    ColorPresetOption("dynamic", "You", Color(0xFF4285F4)),
    ColorPresetOption("nothing", "Nothing", Color(0xFFD71921)),
    ColorPresetOption("blue", "Blue", Color(0xFF0B57D0)),
    ColorPresetOption("green", "Forest", Color(0xFF146C2E)),
    ColorPresetOption("coral", "Coral", Color(0xFFC74736)),
    ColorPresetOption("purple", "Iris", Color(0xFF6750A4)),
    ColorPresetOption("slate", "Slate", Color(0xFF455A64))
)

private val BlueLight = lightColorScheme(
    primary = Color(0xFF0B57D0), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E3FD), onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF00639B), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC2E7FF), onSecondaryContainer = Color(0xFF001D35),
    tertiary = Color(0xFF146C2E), tertiaryContainer = Color(0xFFC4EED0), onTertiaryContainer = Color(0xFF072711),
    background = Color(0xFFF0F4F9), onBackground = Color(0xFF1F1F1F),
    surface = Color(0xFFF0F4F9), onSurface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFFE1E6EE), onSurfaceVariant = Color(0xFF444746),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = Color(0xFFEEF2F8), surfaceContainerHigh = Color(0xFFE7ECF4),
    outline = Color(0xFF747775), outlineVariant = Color(0xFFC4C7C5)
)

private val BlueDark = darkColorScheme(
    primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0), onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF7FCFFF), onSecondary = Color(0xFF003355),
    secondaryContainer = Color(0xFF004A77), onSecondaryContainer = Color(0xFFC2E7FF),
    tertiary = Color(0xFF6DD58C), tertiaryContainer = Color(0xFF0F5223), onTertiaryContainer = Color(0xFFC4EED0),
    background = Color(0xFF131314), onBackground = Color(0xFFE3E3E3),
    surface = Color(0xFF131314), onSurface = Color(0xFFE3E3E3),
    surfaceVariant = Color(0xFF282A2C), onSurfaceVariant = Color(0xFFC4C7C5),
    surfaceContainerLowest = Color(0xFF0E0E0F), surfaceContainerLow = Color(0xFF1B1C1E),
    surfaceContainer = Color(0xFF1E1F20), surfaceContainerHigh = Color(0xFF282A2C),
    outline = Color(0xFF8E918F), outlineVariant = Color(0xFF444746)
)

private val GreenLight = lightColorScheme(
    primary = Color(0xFF146C2E), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC4EED0), onPrimaryContainer = Color(0xFF072711),
    secondary = Color(0xFF3A6955), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFBCEBD4), onSecondaryContainer = Color(0xFF082016),
    tertiary = Color(0xFF0B57D0), tertiaryContainer = Color(0xFFD3E3FD), onTertiaryContainer = Color(0xFF041E49),
    background = Color(0xFFF2F7F3), onBackground = Color(0xFF191D1A),
    surface = Color(0xFFF2F7F3), onSurface = Color(0xFF191D1A),
    surfaceVariant = Color(0xFFDEE6DF), onSurfaceVariant = Color(0xFF414942),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7FBF8),
    surfaceContainer = Color(0xFFEDF3EE), surfaceContainerHigh = Color(0xFFE5EDE7),
    outline = Color(0xFF717972), outlineVariant = Color(0xFFC1C9C1)
)

private val GreenDark = darkColorScheme(
    primary = Color(0xFF6DD58C), onPrimary = Color(0xFF0A3818),
    primaryContainer = Color(0xFF0F5223), onPrimaryContainer = Color(0xFFC4EED0),
    secondary = Color(0xFFA0D0B9), onSecondary = Color(0xFF0E3828),
    secondaryContainer = Color(0xFF22503E), onSecondaryContainer = Color(0xFFBCEBD4),
    tertiary = Color(0xFFA8C7FA), tertiaryContainer = Color(0xFF0842A0), onTertiaryContainer = Color(0xFFD3E3FD),
    background = Color(0xFF111412), onBackground = Color(0xFFE1E4E1),
    surface = Color(0xFF111412), onSurface = Color(0xFFE1E4E1),
    surfaceVariant = Color(0xFF252A26), onSurfaceVariant = Color(0xFFC1C9C1),
    surfaceContainerLowest = Color(0xFF0C0F0D), surfaceContainerLow = Color(0xFF181C19),
    surfaceContainer = Color(0xFF1C211D), surfaceContainerHigh = Color(0xFF262C27),
    outline = Color(0xFF8B938C), outlineVariant = Color(0xFF414942)
)

private val CoralLight = lightColorScheme(
    primary = Color(0xFFB33E2E), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDAD4), onPrimaryContainer = Color(0xFF3F0400),
    secondary = Color(0xFF775651), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDAD4), onSecondaryContainer = Color(0xFF2C1511),
    tertiary = Color(0xFF146C2E), tertiaryContainer = Color(0xFFC4EED0), onTertiaryContainer = Color(0xFF072711),
    background = Color(0xFFFAF2F0), onBackground = Color(0xFF231917),
    surface = Color(0xFFFAF2F0), onSurface = Color(0xFF231917),
    surfaceVariant = Color(0xFFF0DFDC), onSurfaceVariant = Color(0xFF534340),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFF8F6),
    surfaceContainer = Color(0xFFF7ECEA), surfaceContainerHigh = Color(0xFFF1E5E2),
    outline = Color(0xFF857370), outlineVariant = Color(0xFFD8C2BD)
)

private val CoralDark = darkColorScheme(
    primary = Color(0xFFFFB4A6), onPrimary = Color(0xFF641006),
    primaryContainer = Color(0xFF8C2518), onPrimaryContainer = Color(0xFFFFDAD4),
    secondary = Color(0xFFE7BDB6), onSecondary = Color(0xFF442925),
    secondaryContainer = Color(0xFF5D3F3A), onSecondaryContainer = Color(0xFFFFDAD4),
    tertiary = Color(0xFF6DD58C), tertiaryContainer = Color(0xFF0F5223), onTertiaryContainer = Color(0xFFC4EED0),
    background = Color(0xFF161211), onBackground = Color(0xFFEDE0DD),
    surface = Color(0xFF161211), onSurface = Color(0xFFEDE0DD),
    surfaceVariant = Color(0xFF2C2321), onSurfaceVariant = Color(0xFFD8C2BD),
    surfaceContainerLowest = Color(0xFF100C0B), surfaceContainerLow = Color(0xFF1E1817),
    surfaceContainer = Color(0xFF231C1B), surfaceContainerHigh = Color(0xFF2E2624),
    outline = Color(0xFFA08C89), outlineVariant = Color(0xFF534340)
)

private val PurpleLight = lightColorScheme(
    primary = Color(0xFF5E47B8), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5DEFF), onPrimaryContainer = Color(0xFF1B0063),
    secondary = Color(0xFF605B71), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6DFF9), onSecondaryContainer = Color(0xFF1C192B),
    tertiary = Color(0xFF146C2E), tertiaryContainer = Color(0xFFC4EED0), onTertiaryContainer = Color(0xFF072711),
    background = Color(0xFFF5F2FA), onBackground = Color(0xFF1C1B1F),
    surface = Color(0xFFF5F2FA), onSurface = Color(0xFF1C1B1F),
    surfaceVariant = Color(0xFFE5E0EE), onSurfaceVariant = Color(0xFF47454F),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFAF8FE),
    surfaceContainer = Color(0xFFF1EDF7), surfaceContainerHigh = Color(0xFFEAE5F2),
    outline = Color(0xFF787680), outlineVariant = Color(0xFFC9C5D0)
)

private val PurpleDark = darkColorScheme(
    primary = Color(0xFFC8BEFF), onPrimary = Color(0xFF2F1185),
    primaryContainer = Color(0xFF452E9E), onPrimaryContainer = Color(0xFFE5DEFF),
    secondary = Color(0xFFC9C3DC), onSecondary = Color(0xFF312E41),
    secondaryContainer = Color(0xFF484459), onSecondaryContainer = Color(0xFFE6DFF9),
    tertiary = Color(0xFF6DD58C), tertiaryContainer = Color(0xFF0F5223), onTertiaryContainer = Color(0xFFC4EED0),
    background = Color(0xFF131217), onBackground = Color(0xFFE5E1E8),
    surface = Color(0xFF131217), onSurface = Color(0xFFE5E1E8),
    surfaceVariant = Color(0xFF282630), onSurfaceVariant = Color(0xFFC9C5D0),
    surfaceContainerLowest = Color(0xFF0E0D11), surfaceContainerLow = Color(0xFF1B1A20),
    surfaceContainer = Color(0xFF201E25), surfaceContainerHigh = Color(0xFF2A2832),
    outline = Color(0xFF938F99), outlineVariant = Color(0xFF47454F)
)

private val SlateLight = lightColorScheme(
    primary = Color(0xFF3B5566), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDE5F7), onPrimaryContainer = Color(0xFF001E2E),
    secondary = Color(0xFF51606B), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5E4F0), onSecondaryContainer = Color(0xFF0E1D26),
    tertiary = Color(0xFF146C2E), tertiaryContainer = Color(0xFFC4EED0), onTertiaryContainer = Color(0xFF072711),
    background = Color(0xFFF1F4F6), onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFF1F4F6), onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFDDE3E8), onSurfaceVariant = Color(0xFF41474C),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7F9FB),
    surfaceContainer = Color(0xFFECEFF2), surfaceContainerHigh = Color(0xFFE5E9ED),
    outline = Color(0xFF72787D), outlineVariant = Color(0xFFC1C7CC)
)

private val SlateDark = darkColorScheme(
    primary = Color(0xFF9BCBE8), onPrimary = Color(0xFF07344A),
    primaryContainer = Color(0xFF224153), onPrimaryContainer = Color(0xFFCDE5F7),
    secondary = Color(0xFFB9C8D4), onSecondary = Color(0xFF23323C),
    secondaryContainer = Color(0xFF3A4953), onSecondaryContainer = Color(0xFFD5E4F0),
    tertiary = Color(0xFF6DD58C), tertiaryContainer = Color(0xFF0F5223), onTertiaryContainer = Color(0xFFC4EED0),
    background = Color(0xFF121416), onBackground = Color(0xFFE1E3E5),
    surface = Color(0xFF121416), onSurface = Color(0xFFE1E3E5),
    surfaceVariant = Color(0xFF25292C), onSurfaceVariant = Color(0xFFC1C7CC),
    surfaceContainerLowest = Color(0xFF0D0F10), surfaceContainerLow = Color(0xFF191C1E),
    surfaceContainer = Color(0xFF1D2023), surfaceContainerHigh = Color(0xFF272B2E),
    outline = Color(0xFF8B9196), outlineVariant = Color(0xFF41474C)
)

private val NothingLight = lightColorScheme(
    primary = Color(0xFFD71921), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF1B1B1D), onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFF1B1B1D), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E6E8), onSecondaryContainer = Color(0xFF111113),
    tertiary = Color(0xFFD71921), tertiaryContainer = Color(0xFFFFDAD6), onTertiaryContainer = Color(0xFF410002),
    background = Color(0xFFF5F5F7), onBackground = Color(0xFF0E0E10),
    surface = Color(0xFFF5F5F7), onSurface = Color(0xFF0E0E10),
    surfaceVariant = Color(0xFFEAEAEF), onSurfaceVariant = Color(0xFF4E4E54),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFAFAFC),
    surfaceContainer = Color(0xFFF0F0F3), surfaceContainerHigh = Color(0xFFE6E6EB),
    outline = Color(0xFF76767C), outlineVariant = Color(0xFFCDCDD2)
)

private val NothingDark = darkColorScheme(
    primary = Color(0xFFD71921), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF232326), onPrimaryContainer = Color(0xFFF5F5F5),
    secondary = Color(0xFFE5E5E7), onSecondary = Color(0xFF121214),
    secondaryContainer = Color(0xFF1C1C1E), onSecondaryContainer = Color(0xFFF2F2F4),
    tertiary = Color(0xFFFF4D55), tertiaryContainer = Color(0xFF3E0A0E), onTertiaryContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0A0A0B), onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF0A0A0B), onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF1C1C1F), onSurfaceVariant = Color(0xFFB5B5BC),
    surfaceContainerLowest = Color(0xFF000000), surfaceContainerLow = Color(0xFF111113),
    surfaceContainer = Color(0xFF161618), surfaceContainerHigh = Color(0xFF1F1F22),
    outline = Color(0xFF6B6B73), outlineVariant = Color(0xFF2F2F34)
)

@Composable
fun AirMouseTheme(
    themeMode: String = "system",
    colorPreset: String = "dynamic",
    amoledDark: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    val baseScheme = when {
        colorPreset == "dynamic" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        colorPreset == "nothing" -> if (darkTheme) NothingDark else NothingLight
        colorPreset == "green" -> if (darkTheme) GreenDark else GreenLight
        colorPreset == "coral" -> if (darkTheme) CoralDark else CoralLight
        colorPreset == "purple" -> if (darkTheme) PurpleDark else PurpleLight
        colorPreset == "slate" -> if (darkTheme) SlateDark else SlateLight
        else -> if (darkTheme) BlueDark else BlueLight
    }

    val isNothing = colorPreset == "nothing"
    val colorScheme = if (darkTheme && amoledDark) {
        baseScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0A0A0C),
            surfaceContainer = Color(0xFF121215),
            surfaceContainerHigh = Color(0xFF1B1B1F)
        )
    } else {
        baseScheme
    }

    CompositionLocalProvider(LocalIsNothingTheme provides isNothing) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = if (isNothing) NothingTypography else MaterialTypography,
            shapes = if (isNothing) NothingShapes else MaterialShapes,
            content = content
        )
    }
}
