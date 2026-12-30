package com.dogscan.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.dogscan.app.R

/** Colors of the approved design. */
object DogColors {
    val Ink = Color(0xFF14181F)
    val Background = Color(0xFFF4F6F8)
    val ViewerBackground = Color(0xFFEDF0F3)
    val Muted = Color(0xFF545D69)
    val Line = Color(0xFFD9DEE4)
    val Yellow = Color(0xFFFFD12E)
    val Dark = Color(0xFF0E1116)
    val DarkPanel = Color(0xFF232A33)
    val DarkButton = Color(0xFF2A313B)
    val DarkSelected = Color(0xFF4A5462)
    val DarkMuted = Color(0xFFB8C0CA)
    val Segment = Color(0xFFE3E7EC)
    val Word = Color(0xFF1F5FBF)
    val WordTint = Color(0xFFE3EAF4)
    val Excel = Color(0xFF176B3E)
    val ExcelTint = Color(0xFFE1EDE6)
    val PowerPoint = Color(0xFFAD450B)
    val PowerPointTint = Color(0xFFF5E8E0)
    val Pdf = Color(0xFFB3261E)
    val PdfTint = Color(0xFFF3E4E3)
}

/** Corner rule: pages 0, filters and small buttons 8, main buttons, cards and inputs 12, sheets and dialogs 16. */
object DogShapes {
    val Small = RoundedCornerShape(8.dp)
    val Main = RoundedCornerShape(12.dp)
    val Dialog = RoundedCornerShape(16.dp)
    val Sheet = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
}

@OptIn(ExperimentalTextApi::class)
private fun jakarta(weight: Int) = Font(
    R.font.plus_jakarta_sans, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Jakarta = FontFamily(jakarta(400), jakarta(500), jakarta(600), jakarta(700), jakarta(800))

private fun style(size: Int, weight: Int, line: Float = 1.4f, spacing: Float = 0f) = TextStyle(
    fontFamily = Jakarta, fontSize = size.sp, fontWeight = FontWeight(weight),
    lineHeight = (size * line).sp, letterSpacing = spacing.em,
)

private val DogTypography = Typography(
    headlineMedium = style(28, 800, 1.2f, -0.03f), // app name
    titleLarge = style(17, 700, 1.3f), // screen title
    titleMedium = style(16, 700), // section title, main button
    titleSmall = style(14, 700),
    bodyLarge = style(15, 400),
    bodyMedium = style(14, 400),
    bodySmall = style(12, 400),
    labelLarge = style(14, 600), // chips and small buttons
    labelMedium = style(12, 600), // bottom bar
    labelSmall = style(12, 700),
)

@Composable
fun DogScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = DogColors.Ink, onPrimary = Color.White,
            secondary = DogColors.Yellow, onSecondary = DogColors.Ink,
            background = DogColors.Background, onBackground = DogColors.Ink,
            surface = Color.White, onSurface = DogColors.Ink,
            surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerLow = Color.White,
            surfaceVariant = DogColors.Segment, onSurfaceVariant = DogColors.Muted,
            outline = Color(0xFF8C95A1), outlineVariant = DogColors.Line,
            error = DogColors.Pdf,
        ),
        typography = DogTypography,
        content = content,
    )
}
