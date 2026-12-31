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

/** A quiet palette of ink and white. [Yellow] is kept for the scan button, the shutter and the mark of what is chosen. */
object DogColors {
    val Ink = Color(0xFF14181F)
    val Background = Color(0xFFF6F7F8)
    val ViewerBackground = Color(0xFFECEEF1)
    val Muted = Color(0xFF5C6570)
    val Line = Color(0xFFE3E6EA)
    val Border = Color(0xFFCDD3D9)
    val Yellow = Color(0xFFFFD12E)
    val Dark = Color(0xFF0E1116)
    val DarkPanel = Color(0xFF232A33)
    val DarkButton = Color(0xFF2A313B)
    val DarkSelected = Color(0xFF4A5462)
    val DarkMuted = Color(0xFFB8C0CA)
    val Segment = Color(0xFFEAEDF0)
    val Word = Color(0xFF1F5FBF)
    val WordTint = Color(0xFFE3EAF4)
    val Excel = Color(0xFF176B3E)
    val ExcelTint = Color(0xFFE1EDE6)
    val PowerPoint = Color(0xFFAD450B)
    val PowerPointTint = Color(0xFFF5E8E0)
    val Pdf = Color(0xFFB3261E)
    val PdfTint = Color(0xFFF3E4E3)
}

/** Corner rule: pages 0, small things 6, buttons, cards and inputs 8, sheets and dialogs 12. */
object DogShapes {
    val Small = RoundedCornerShape(6.dp)
    val Main = RoundedCornerShape(8.dp)
    val Dialog = RoundedCornerShape(12.dp)
    val Sheet = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
}

@OptIn(ExperimentalTextApi::class)
private fun inter(weight: Int) = Font(
    R.font.inter, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Inter = FontFamily(inter(400), inter(500), inter(600))

private fun style(size: Int, weight: Int, line: Float = 1.4f, spacing: Float = 0f) = TextStyle(
    fontFamily = Inter, fontSize = size.sp, fontWeight = FontWeight(weight),
    lineHeight = (size * line).sp, letterSpacing = spacing.em,
)

private val DogTypography = Typography(
    headlineMedium = style(22, 600, 1.25f, -0.015f), // app name and tab titles
    titleLarge = style(17, 600, 1.3f, -0.01f), // screen title
    titleMedium = style(15, 600), // section title
    titleSmall = style(14, 500), // buttons, names in lists
    bodyLarge = style(15, 400),
    bodyMedium = style(14, 400),
    bodySmall = style(12, 400),
    labelLarge = style(13, 500), // chips and small buttons
    labelMedium = style(11, 400, 1.3f), // under icons
    labelSmall = style(11, 500, 1.3f), // under the chosen icon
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
