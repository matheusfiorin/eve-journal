package com.echelon.eve.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.echelon.eve.R

// The Hull type system: one variable family, Archivo (google/fonts, SIL Open Font License; licence in assets/licenses),
// set on its width axis. Titles condense a little (width 88), the interface reads at width 98, and figures sit at width
// 85 with tabular, slashed-zero numerals, so columns of numbers line up without a monospace face. Labels are sentence
// case: no tracked capitals. Nothing is smaller than 12 sp (TypeScale.xs): numSmall, chip and overline sit at that floor.

private const val DISPLAY_WIDTH = 88f
private const val UI_WIDTH = 98f
private const val FIGURE_WIDTH = 85f

private fun archivo(weight: FontWeight, width: Float) =
    Font(R.font.archivo, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight), FontVariation.width(width)))
private fun archivoFamily(width: Float) = FontFamily(archivo(FontWeight.Normal, width), archivo(FontWeight.Medium, width), archivo(FontWeight.SemiBold, width), archivo(FontWeight.Bold, width))

/** Archivo at interface width: body, titles, labels and chips. */
val Archivo = archivoFamily(UI_WIDTH)
/** Archivo condensed a little for display: heroes, screen and tab titles, Material's display and headline slots. */
val ArchivoDisplay = archivoFamily(DISPLAY_WIDTH)
/** Archivo condensed for figures (always with "tnum"). */
val ArchivoFigures = archivoFamily(FIGURE_WIDTH)

/** The Formation display family; now condensed Archivo. */
@Deprecated("One family now: use ArchivoDisplay", ReplaceWith("ArchivoDisplay")) val Oxanium: FontFamily get() = ArchivoDisplay
/** The Formation UI family; now Archivo. */
@Deprecated("One family now: use Archivo", ReplaceWith("Archivo")) val Saira: FontFamily get() = Archivo
/** The Formation figures family; now Archivo figures (pair with fontFeatureSettings = "tnum"). */
@Deprecated("No mono: use ArchivoFigures with tnum", ReplaceWith("ArchivoFigures")) val JetBrainsMono: FontFamily get() = ArchivoFigures
/** The display family before Formation. */
@Deprecated("One family now: use ArchivoDisplay", ReplaceWith("ArchivoDisplay")) val Michroma: FontFamily get() = ArchivoDisplay
/** The UI family before Formation. */
@Deprecated("One family now: use Archivo", ReplaceWith("Archivo")) val Barlow: FontFamily get() = Archivo
/** The figures family before Formation. */
@Deprecated("No mono: use ArchivoFigures with tnum", ReplaceWith("ArchivoFigures")) val MartianMono: FontFamily get() = ArchivoFigures

private const val FIGURES = "tnum, zero"

/** Styles Material's typography has no slot for. Numbers are always tabular Archivo figures. */
@Immutable
data class EchelonType(
    val hero: TextStyle = TextStyle(fontFamily = ArchivoDisplay, fontWeight = FontWeight.Bold, fontSize = TypeScale.hero, lineHeight = 44.sp, letterSpacing = 0.em),
    /** A tab's title in the top bar of its hub. */
    val tabTitle: TextStyle = TextStyle(fontFamily = ArchivoDisplay, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.em),
    val screenTitle: TextStyle = TextStyle(fontFamily = ArchivoDisplay, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = 0.em),
    /** The one figure read at a glance (the Cockpit's countdown). */
    val numHero: TextStyle = TextStyle(fontFamily = ArchivoFigures, fontWeight = FontWeight.SemiBold, fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-.01).em, fontFeatureSettings = FIGURES),
    val numLarge: TextStyle = TextStyle(fontFamily = ArchivoFigures, fontWeight = FontWeight.SemiBold, fontSize = TypeScale.xl, lineHeight = 26.sp, letterSpacing = 0.em, fontFeatureSettings = FIGURES),
    /** A figure in a stat strip, or a row's highlighted trailing value. */
    val numStrip: TextStyle = TextStyle(fontFamily = ArchivoFigures, fontWeight = FontWeight.SemiBold, fontSize = TypeScale.lg, lineHeight = 22.sp, letterSpacing = 0.em, fontFeatureSettings = FIGURES),
    val num: TextStyle = TextStyle(fontFamily = ArchivoFigures, fontWeight = FontWeight.SemiBold, fontSize = TypeScale.md, lineHeight = 20.sp, letterSpacing = 0.em, fontFeatureSettings = FIGURES),
    val numSmall: TextStyle = TextStyle(fontFamily = ArchivoFigures, fontWeight = FontWeight.Medium, fontSize = TypeScale.xs, lineHeight = 16.sp, letterSpacing = 0.em, fontFeatureSettings = FIGURES),
    val label: TextStyle = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Medium, fontSize = TypeScale.xs, lineHeight = 16.sp, letterSpacing = .01.em),
    val chip: TextStyle = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.SemiBold, fontSize = TypeScale.xs, lineHeight = 16.sp, letterSpacing = .01.em),
    /** A short label over a section or a hero ("Formation · Fiofka"): sentence case, not tracked capitals. */
    val overline: TextStyle = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Medium, fontSize = TypeScale.xs, lineHeight = 16.sp, letterSpacing = .01.em),
    /** Dense body text: compact key-value rows and detail cells. Running text stays in bodyMedium (15/21). */
    val bodyDense: TextStyle = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
)

private fun ui(weight: FontWeight, size: Float, line: Float) = TextStyle(fontFamily = Archivo, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)
private fun display(size: Float, line: Float) = TextStyle(fontFamily = ArchivoDisplay, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp)

/** Material slots: display and headline in condensed Archivo, the rest in Archivo at interface width. */
val EchelonTypography = Typography(
    displayLarge = display(40f, 46f),
    displayMedium = display(34f, 40f),
    displaySmall = display(28f, 32f),
    headlineLarge = display(28f, 32f),
    headlineMedium = display(22f, 28f),
    headlineSmall = display(18f, 24f),
    titleLarge = ui(FontWeight.SemiBold, 22f, 28f),
    titleMedium = ui(FontWeight.SemiBold, 18f, 22f),
    titleSmall = ui(FontWeight.SemiBold, 15f, 20f),
    bodyLarge = ui(FontWeight.Normal, 16f, 23f),
    bodyMedium = ui(FontWeight.Normal, 15f, 21f),
    bodySmall = ui(FontWeight.Normal, 13f, 18f),
    labelLarge = ui(FontWeight.SemiBold, 14f, 18f),
    labelMedium = ui(FontWeight.Medium, 13f, 16f),
    labelSmall = ui(FontWeight.Medium, 12f, 16f),
)
