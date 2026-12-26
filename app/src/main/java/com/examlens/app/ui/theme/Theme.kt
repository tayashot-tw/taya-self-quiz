package com.examlens.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BrandBlue = Color(0xFF2563EB)
val BrandBlueDark = Color(0xFF1E40AF)
val BrandBlueLight = Color(0xFFEFF6FF)
val SurfaceBg = Color(0xFFF8FAFC)
val CardBg = Color(0xFFFFFFFF)
val TextPrimary = Color(0xFF0F172A)
val TextSecondary = Color(0xFF475569)
val BorderLight = Color(0xFFE2E8F0)

val TfGreen = Color(0xFF059669)
val TfGreenBg = Color(0xFFECFDF5)
val McBlue = Color(0xFF2563EB)
val McBlueBg = Color(0xFFEFF6FF)
val MultiTeal = Color(0xFF0891B2)
val MultiTealBg = Color(0xFFECFEFF)
val FillAmber = Color(0xFFD97706)
val FillAmberBg = Color(0xFFFFFBEB)
val EssayPurple = Color(0xFF7C3AED)
val EssayPurpleBg = Color(0xFFF5F3FF)
val WrongRed = Color(0xFFDC2626)
val WrongRedBg = Color(0xFFFEF2F2)

private val LightColorScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = BrandBlueLight,
    onPrimaryContainer = BrandBlueDark,
    secondary = TfGreen,
    onSecondary = Color.White,
    secondaryContainer = TfGreenBg,
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = EssayPurple,
    onTertiary = Color.White,
    background = SurfaceBg,
    onBackground = TextPrimary,
    surface = CardBg,
    onSurface = TextPrimary,
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = TextSecondary,
    outline = BorderLight,
    error = WrongRed,
    errorContainer = WrongRedBg,
    onErrorContainer = Color(0xFF991B1B)
)

private val FriendlyTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimary
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = TextSecondary
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    )
)

@Composable
fun ExamLensTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        typography = FriendlyTypography,
        content = content
    )
}
