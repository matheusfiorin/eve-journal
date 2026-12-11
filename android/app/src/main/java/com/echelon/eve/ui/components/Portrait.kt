package com.echelon.eve.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.PilotColors
import com.echelon.eve.ui.theme.Radii

/**
 * Which picture of an item type the image server has. Most types have an `icon`; blueprints and reaction formulas
 * (category 9) have none, only `bp` for an original and `bpc` for a copy; ancient relics (category 34) have `relic`.
 */
enum class TypeArt(val variation: String) {
    Icon("icon"), Original("bp"), Copy("bpc"), Relic("relic");

    /** The variation to try when this one fails: a type we guessed wrong about is usually a blueprint or an item. */
    val fallback: TypeArt get() = when (this) { Icon -> Original; Original, Relic -> Icon; Copy -> Original }

    companion object {
        const val BLUEPRINT_CATEGORY = 9
        const val RELIC_CATEGORY = 34

        /** From the type's SDE/ESI category: the reliable signal, where a screen has it. */
        fun ofCategory(categoryId: Int?, copy: Boolean = false): TypeArt = when (categoryId) {
            BLUEPRINT_CATEGORY -> if (copy) Copy else Original
            RELIC_CATEGORY -> Relic
            else -> Icon
        }

        /** From the type's name alone, for screens that know nothing else: "… Blueprint" and "… Reaction Formula". */
        fun guess(name: String?, copy: Boolean = false): TypeArt {
            val n = name?.trim().orEmpty()
            val blueprint = n.endsWith(" Blueprint", ignoreCase = true) || n.endsWith(" Reaction Formula", ignoreCase = true)
            return if (!blueprint) Icon else if (copy) Copy else Original
        }
    }
}

/** EVE's image server. Sizes are powers of two from 32 to 1024; ask for twice the drawn size for sharp pixels. */
object EveImages {
    private const val BASE = com.echelon.eve.BuildConfig.IMAGES_BASE
    private fun px(dp: Dp) = listOf(32, 64, 128, 256, 512, 1024).first { it >= dp.value * 2 || it == 1024 }
    fun portrait(characterId: Long, size: Dp = 40.dp) = "$BASE/characters/$characterId/portrait?size=${px(size)}"
    /** A type's flat picture: [art] picks the icon, a blueprint original or copy, or a relic (all 64 px at most). */
    fun typeIcon(typeId: Long, size: Dp = 32.dp, art: TypeArt = TypeArt.Icon) = "$BASE/types/$typeId/${art.variation}?size=${px(size).coerceAtMost(64)}"
    /** The pictures to try in order: [art], then its [TypeArt.fallback]. */
    fun typeIcons(typeId: Long, size: Dp = 32.dp, art: TypeArt = TypeArt.Icon) = listOf(typeIcon(typeId, size, art), typeIcon(typeId, size, art.fallback))
    fun typeRender(typeId: Long, size: Dp = 128.dp) = "$BASE/types/$typeId/render?size=${px(size)}"
    fun corpLogo(corporationId: Long, size: Dp = 32.dp) = "$BASE/corporations/$corporationId/logo?size=${px(size)}"
    fun allianceLogo(allianceId: Long, size: Dp = 32.dp) = "$BASE/alliances/$allianceId/logo?size=${px(size)}"
}

/**
 * A pilot portrait (.portrait): a square crop on surface-2, ringed in the pilot's colour with a gap, so who is who
 * reads at a glance. Shows the ring alone until the image loads (or when offline).
 */
@Composable
fun Portrait(characterId: Long?, pilot: PilotColors, modifier: Modifier = Modifier, size: Dp = 40.dp, contentDescription: String? = null) {
    val c = Echelon.colors
    val ring = if (size < 32.dp) 1.dp else 2.dp
    Box(modifier.size(size).border(ring, pilot.color, RoundedCornerShape(Radii.control)).padding(ring + 1.dp), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(Radii.chip)
        Box(Modifier.matchParentSize().clip(shape).background(c.surface2))
        // The initial in the pilot's colour until the image arrives (and when offline).
        val initial = com.echelon.eve.core.model.Pilot.of(characterId)?.displayName?.take(1)
        if (initial != null) androidx.compose.material3.Text(initial, style = Echelon.type.hero.copy(fontSize = androidx.compose.ui.unit.TextUnit(size.value * .42f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified), color = pilot.color.copy(alpha = .8f))
        if (characterId != null) AsyncImage(EveImages.portrait(characterId, size), contentDescription, Modifier.matchParentSize().clip(shape), contentScale = ContentScale.Crop)
    }
}

/**
 * An item type's picture from the image server, on a sunk tile. [art] says which picture the type has (a blueprint has
 * `bp`/`bpc`, not `icon`); by default it is guessed from [name]. If that picture fails, its fallback is tried; until one
 * loads (and when none exists, or offline) the tile shows the name's initial, or a cube glyph with no name, in faint text.
 */
@Composable
fun TypeIcon(
    typeId: Long,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    contentDescription: String? = null,
    name: String? = contentDescription,
    art: TypeArt = TypeArt.guess(name),
) {
    val c = Echelon.colors
    val shape = RoundedCornerShape(Radii.control)
    val urls = remember(typeId, size, art) { EveImages.typeIcons(typeId, size, art) }
    var attempt by remember(urls) { mutableIntStateOf(0) }
    var loaded by remember(urls) { mutableStateOf(false) }
    // One focus stop: the fallback initial is drawing, not text to read out.
    val described = Modifier.clearAndSetSemantics { if (contentDescription != null) this.contentDescription = contentDescription }
    Box(modifier.size(size).clip(shape).background(c.surfaceSunk).then(described), contentAlignment = Alignment.Center) {
        if (!loaded) TypeGlyph(name, size, c.textFaint)
        urls.getOrNull(attempt)?.let { url ->
            AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Fit, onState = { state ->
                when (state) {
                    is AsyncImagePainter.State.Success -> loaded = true
                    is AsyncImagePainter.State.Error -> { loaded = false; attempt++ }
                    else -> Unit
                }
            })
        }
    }
}

/**
 * The letter a type tile shows without its picture: the name's initial, or null for a line cube when the name isn't
 * known yet, is only the "Type 123" placeholder screens use for an unresolved name, or starts with a figure ("150mm …"
 * would read as a count).
 */
internal fun typeGlyphInitial(name: String?): Char? =
    name?.trim()?.takeUnless { PLACEHOLDER.matches(it) }?.firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar()

private val PLACEHOLDER = Regex("""Type \d+""")

/** What a type tile shows without its picture: [typeGlyphInitial], or a line cube. */
@Composable
private fun TypeGlyph(name: String?, size: Dp, color: Color) {
    val initial = typeGlyphInitial(name)
    if (initial != null) {
        Text(initial.toString(), style = Echelon.type.label.copy(fontSize = TextUnit(size.value * .4f, TextUnitType.Sp), lineHeight = TextUnit.Unspecified), color = color)
    } else {
        Canvas(Modifier.size(size * .5f)) {
            val k = this.size.minDimension / 20f
            scale(k, k, pivot = Offset.Zero) { drawPath(CUBE, color, style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}

/** A line cube on the icon set's 20-unit grid. */
private val CUBE: Path = PathParser().parsePathString("M10 2.5l6.5 3.75v7.5L10 17.5l-6.5-3.75v-7.5ZM3.5 6.25L10 10l6.5-3.75M10 10v7.5").toPath()
