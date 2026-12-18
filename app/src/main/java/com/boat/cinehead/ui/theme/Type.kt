package com.boat.cinehead.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.boat.cinehead.R

/**
 * boAt Klarheit Grotesk - the font of the boAt-Projector Figma (17 Dec 2026).
 * Book is weight 450 in the font files and in Figma.
 */
val Klarheit = FontFamily(
    Font(R.font.klarheit_light, FontWeight.Light),
    Font(R.font.klarheit_book, FontWeight.Book),
    Font(R.font.klarheit_medium, FontWeight.Medium),
    Font(R.font.klarheit_semibold, FontWeight.SemiBold),
)

/** Klarheit "Book" (450): between Normal (400) and Medium (500). */
val FontWeight.Companion.Book: FontWeight get() = FontWeight(450)

/** The Figma text styles, by their Figma names. Letter spacing in Figma is in % of the size. */
object FigmaType {
    private fun style(weight: FontWeight, size: Int, line: Int, spacingPercent: Float = 0f) = TextStyle(
        fontFamily = Klarheit,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = (spacingPercent / 100f).em,
    )

    /** Screen title in the page header ("Discover", "Settings"): Light 32 / 56, -4 %. */
    val PageTitle = style(FontWeight.Light, 32, 56, -4f)
    val HeadlineLarge = style(FontWeight.Book, 40, 44, -3f)
    val HeadlineMedium = style(FontWeight.Light, 28, 32, -2f)
    val Title = style(FontWeight.Medium, 20, 24)
    val BodyLarge = style(FontWeight.Book, 16, 20)
    val BodyLargeStrong = style(FontWeight.Medium, 16, 20)
    val BodyMedium = style(FontWeight.Book, 15, 22)
    val BodyMediumStrong = style(FontWeight.Medium, 15, 20)
    val Caption = style(FontWeight.Book, 13, 18)
    val Micro = style(FontWeight.Medium, 11, 14)
    val Overline = style(FontWeight.SemiBold, 12, 16, 6f)
    /** On-screen keyboard keys. */
    val Key = style(FontWeight.Book, 18, 22)
}

private val Base = Typography()

/** Material styles all in Klarheit, so every Text in the app uses the boAt font. */
val Typography = Typography(
    displayLarge = Base.displayLarge.copy(fontFamily = Klarheit),
    displayMedium = Base.displayMedium.copy(fontFamily = Klarheit),
    displaySmall = Base.displaySmall.copy(fontFamily = Klarheit),
    headlineLarge = FigmaType.HeadlineLarge,
    headlineMedium = FigmaType.HeadlineMedium,
    headlineSmall = Base.headlineSmall.copy(fontFamily = Klarheit),
    titleLarge = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
    titleMedium = FigmaType.Title,
    titleSmall = Base.titleSmall.copy(fontFamily = Klarheit),
    bodyLarge = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Book, fontSize = 16.sp),
    bodyMedium = FigmaType.BodyMedium,
    bodySmall = FigmaType.Caption,
    labelLarge = FigmaType.BodyLargeStrong,
    labelMedium = Base.labelMedium.copy(fontFamily = Klarheit),
    labelSmall = TextStyle(fontFamily = Klarheit, fontWeight = FontWeight.Medium, fontSize = 12.sp),
)
