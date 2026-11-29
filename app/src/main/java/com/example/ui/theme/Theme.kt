package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val KasaDarkColorScheme = darkColorScheme(
    primary = SovereignGold,
    onPrimary = Color(0xFF1E1807),
    primaryContainer = SovereignGoldContainer,
    onPrimaryContainer = SovereignGoldOnContainer,
    secondary = UsdEmerald,
    onSecondary = Color(0xFF092418),
    secondaryContainer = UsdEmeraldContainer,
    onSecondaryContainer = Color(0xFFC5EBD9),
    tertiary = CdfCobalt,
    onTertiary = Color(0xFF0A202E),
    tertiaryContainer = CdfCobaltContainer,
    onTertiaryContainer = Color(0xFFC7E4F5),
    background = ForestBg,
    onBackground = TextPrimaryDark,
    surface = ForestSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ForestSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLow = ForestSurface,
    surfaceContainer = ForestSurfaceHigh,
    surfaceContainerHigh = ForestSurfaceHighest,
    outline = ForestOutline,
    error = OverdueCrimson,
    onError = Color(0xFF2B1012),
    errorContainer = OverdueCrimsonContainer,
    onErrorContainer = Color(0xFFF5D0D0)
)

private val KasaLightColorScheme = lightColorScheme(
    primary = SovereignGoldDark,
    onPrimary = Color(0xFFFAF9F5),
    primaryContainer = Color(0xFFF3E9CC),
    onPrimaryContainer = Color(0xFF3A2D0B),
    secondary = UsdEmeraldDark,
    onSecondary = Color(0xFFF6FAF7),
    secondaryContainer = Color(0xFFDCEEE4),
    onSecondaryContainer = Color(0xFF13452D),
    tertiary = CdfCobaltDark,
    onTertiary = Color(0xFFF5F9FC),
    tertiaryContainer = Color(0xFFDBEAF4),
    onTertiaryContainer = Color(0xFF123F5C),
    background = IvoryBg,
    onBackground = TextPrimaryLight,
    surface = IvorySurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = IvorySurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLow = IvorySurface,
    surfaceContainer = IvorySurfaceVariant,
    surfaceContainerHigh = Color(0xFFD6E2DA),
    outline = IvoryOutline,
    error = Color(0xFFB84242),
    onError = Color(0xFFFCF7F7),
    errorContainer = Color(0xFFF5DCDC),
    onErrorContainer = Color(0xFF6B1D1D)
)

val KasaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

fun kasaAmbientBackgroundBrush(darkTheme: Boolean): Brush {
    return if (darkTheme) {
        Brush.verticalGradient(
            colors = listOf(ForestBgDeep, ForestBg, ForestBgBottom)
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(IvoryBg, Color(0xFFE7EDE9), IvoryBg)
        )
    }
}

@Composable
fun KasaNovaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) KasaDarkColorScheme else KasaLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = KasaShapes,
        content = content
    )
}
