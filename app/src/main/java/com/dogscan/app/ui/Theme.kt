package com.dogscan.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/**
 * A quiet palette of ink and white, light or [night]. Pages of documents are paper: they stay white, and what is drawn on
 * them uses [OnPaper]. The camera and crop screens are dark in both, with the colors named Dark.
 * [Yellow] is kept for the scan button, the shutter and, at night, the mark of what is chosen.
 */
object DogColors {
    /** Set by [DogScanTheme]. A state, so that everything drawn with these colors is drawn again. */
    var night by mutableStateOf(false)
        internal set

    private fun pick(light: Long, dark: Long) = Color(if (night) dark else light)

    /** Text and icons, and the fill of the main button with [OnInk] on it. */
    val Ink get() = pick(0xFF14181F, 0xFFE9ECF0)
    val OnInk get() = pick(0xFFFFFFFF, 0xFF14181F)
    val Background get() = pick(0xFFF6F7F8, 0xFF101318)
    /** Bars, rows, cards and sheets. */
    val Surface get() = pick(0xFFFFFFFF, 0xFF1A1F26)
    val ViewerBackground get() = pick(0xFFECEEF1, 0xFF0B0D11)
    val Muted get() = pick(0xFF5C6570, 0xFF9CA6B2)
    val Line get() = pick(0xFFE3E6EA, 0xFF2B323B)
    val Border get() = pick(0xFFCDD3D9, 0xFF434C57)
    val Outline get() = pick(0xFF8C95A1, 0xFF717B87)
    val Segment get() = pick(0xFFEAEDF0, 0xFF252C35)
    /** The chosen part of a [Segment]. */
    val Raised get() = pick(0xFFFFFFFF, 0xFF434D5A)
    /** The mark on a chosen page, which is white in both. */
    val Chosen get() = pick(0xFF14181F, 0xFFFFD12E)
    val OnChosen get() = pick(0xFFFFFFFF, 0xFF14181F)

    val OnPaper = Color(0xFF14181F)
    val PaperMuted = Color(0xFF5C6570)
    val Yellow = Color(0xFFFFD12E)
    val Dark = Color(0xFF0E1116)
    val DarkPanel = Color(0xFF232A33)
    val DarkButton = Color(0xFF2A313B)
    val DarkSelected = Color(0xFF4A5462)
    val DarkMuted = Color(0xFFB8C0CA)

    val Word get() = pick(0xFF1F5FBF, 0xFF8AB4F2)
    val WordTint get() = pick(0xFFE3EAF4, 0xFF1D2A3E)
    val Excel get() = pick(0xFF176B3E, 0xFF7CCB9C)
    val ExcelTint get() = pick(0xFFE1EDE6, 0xFF1B3125)
    val PowerPoint get() = pick(0xFFAD450B, 0xFFF0A67E)
    val PowerPointTint get() = pick(0xFFF5E8E0, 0xFF3A271D)
    val Pdf get() = pick(0xFFB3261E, 0xFFF2938C)
    val PdfTint get() = pick(0xFFF3E4E3, 0xFF3B2221)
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
fun DogScanTheme(night: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    DogColors.night = night
    val base = if (night) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = DogColors.Ink, onPrimary = DogColors.OnInk,
            secondary = DogColors.Yellow, onSecondary = DogColors.OnPaper,
            secondaryContainer = DogColors.Segment, onSecondaryContainer = DogColors.Ink,
            background = DogColors.Background, onBackground = DogColors.Ink,
            surface = DogColors.Surface, onSurface = DogColors.Ink,
            surfaceContainer = DogColors.Surface, surfaceContainerHigh = DogColors.Surface, surfaceContainerLow = DogColors.Surface,
            surfaceContainerHighest = DogColors.Segment,
            surfaceVariant = DogColors.Segment, onSurfaceVariant = DogColors.Muted,
            outline = DogColors.Outline, outlineVariant = DogColors.Line,
            inverseSurface = DogColors.Ink, inverseOnSurface = DogColors.OnInk, inversePrimary = DogColors.OnInk,
            error = DogColors.Pdf,
        ),
        typography = DogTypography,
    ) {
        CompositionLocalProvider(LocalContentColor provides DogColors.Ink, content = content)
    }
}
