package gr.hypertransit.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import gr.hypertransit.app.R

/**
 * Inter stands in for SF, which Apple only licenses for its own platforms: nearly the same widths and
 * shapes, with full Greek. Sizes and leading are the iOS text styles at the default size.
 */
@OptIn(ExperimentalTextApi::class)
val Inter = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).map {
        Font(R.font.inter_variable, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

/** The wordmark's face: Allo Variable, wght 500, opsz 32, ROND 40. */
@OptIn(ExperimentalTextApi::class)
val Allo = FontFamily(
    Font(
        R.font.allo_variable, FontWeight.Medium,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(500), FontVariation.Setting("opsz", 32f), FontVariation.Setting("ROND", 40f),
        ),
    ),
)

object HTType {
    private fun style(size: Int, leading: Int, weight: FontWeight = FontWeight.Normal, tracking: TextUnit = 0.sp) =
        TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = leading.sp, fontWeight = weight, letterSpacing = tracking)

    val largeTitle = style(34, 41, tracking = (-0.6).sp)
    val title = style(28, 34, tracking = (-0.45).sp)
    val title2 = style(22, 28, tracking = (-0.35).sp)
    val title3 = style(20, 25, tracking = (-0.3).sp)
    val headline = style(17, 22, FontWeight.SemiBold, (-0.25).sp)
    val body = style(17, 22, tracking = (-0.25).sp)
    val subheadline = style(15, 20, tracking = (-0.15).sp)
    val footnote = style(13, 18, tracking = (-0.05).sp)
    val caption = style(12, 16)
    val caption2 = style(11, 13)

    val material = Typography().run {
        copy(
            bodyLarge = body, bodyMedium = subheadline, bodySmall = caption, titleLarge = title2, titleMedium = headline,
            titleSmall = subheadline, labelLarge = subheadline, labelMedium = caption, labelSmall = caption2,
            displayLarge = displayLarge.copy(fontFamily = Inter), displayMedium = displayMedium.copy(fontFamily = Inter),
            headlineLarge = headlineLarge.copy(fontFamily = Inter),
        )
    }
}

fun TextStyle.weight(w: FontWeight): TextStyle = copy(fontWeight = w)
val TextStyle.semibold: TextStyle get() = weight(FontWeight.SemiBold)
val TextStyle.bold: TextStyle get() = weight(FontWeight.Bold)

/** Digits of equal width, for clocks and countdowns. */
val TextStyle.monospacedDigit: TextStyle get() = copy(fontFeatureSettings = "tnum")
