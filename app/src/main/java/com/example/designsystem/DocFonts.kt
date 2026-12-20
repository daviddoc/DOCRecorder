package com.example.designsystem

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.R

enum class DocFontChoice(val label: String) {
    PUBLIC_SANS("Public Sans"),
    SPACE_GROTESK("Space Grotesk"),
    MERRIWEATHER("Merriweather")
}

object DocFonts {
    val PublicSans = FontFamily(
        Font(R.font.publicsans, FontWeight.Normal),
        Font(R.font.publicsans, FontWeight.Medium),
        Font(R.font.publicsans, FontWeight.SemiBold),
        Font(R.font.publicsans, FontWeight.Bold)
    )

    val SpaceGrotesk = FontFamily(
        Font(R.font.spacegrotesk, FontWeight.Normal),
        Font(R.font.spacegrotesk, FontWeight.Medium),
        Font(R.font.spacegrotesk, FontWeight.Bold)
    )

    val Merriweather = FontFamily(
        Font(R.font.merriweather, FontWeight.Normal),
        Font(R.font.merriweather, FontWeight.Bold)
    )

    val Mono = FontFamily(
        Font(R.font.iosevka, FontWeight.Normal),
        Font(R.font.iosevka, FontWeight.Medium),
        Font(R.font.iosevka, FontWeight.Bold)
    )

    fun familyFor(choice: DocFontChoice): FontFamily = when (choice) {
        DocFontChoice.PUBLIC_SANS -> PublicSans
        DocFontChoice.SPACE_GROTESK -> SpaceGrotesk
        DocFontChoice.MERRIWEATHER -> Merriweather
    }
}
