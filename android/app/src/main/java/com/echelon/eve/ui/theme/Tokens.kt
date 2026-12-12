package com.echelon.eve.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Echelon design tokens: the "Hull instrument" identity. A gray hull ground; colour only for state, and always with a
// shape or a word beside it, never colour alone (ISA-101 / FAA AC 25-11B). Steel marks what is selected; green, amber
// and red are normal, caution and warning. Every colour, size, radius and motion value of the app lives here; screens
// read them through EchelonTheme, never as literals. Text colours pass WCAG AA (4.5:1) on every surface: the weakest
// are textFaint on surface3 (4.6:1) and ok on surface3 (4.8:1). ColorContrastTest checks them all.

/** The palette. Dark-first; [Echelon.colors] is the one in use (the OLED option swaps the grounds). */
@Immutable
data class EchelonColors(
    // ground and surfaces: neutral hull grays, each step a little lighter
    val bg: Color = Color(0xFF1D2125),
    /** The old plotting grid: transparent on the hull, so no backdrop draws one. */
    val bgGrid: Color = Color(0x00000000),
    val surface1: Color = Color(0xFF262B30),
    val surface2: Color = Color(0xFF2C3237),
    val surface3: Color = Color(0xFF333A40),
    val surfaceSunk: Color = Color(0xFF171A1D),
    val scrim: Color = Color(0xC40B0D0F),
    // lines
    val line: Color = Color(0xFF3A4249),
    val lineStrong: Color = Color(0xFF4A545C),
    val tick: Color = Color(0xFF5E6A73),
    // text
    val text: Color = Color(0xFFE4EAEE),
    val textMuted: Color = Color(0xFFC9D1D6),
    val textFaint: Color = Color(0xFF9AA5AC),
    val textOnAccent: Color = Color(0xFF10161A),
    // selected: the one UI accent, a light steel, for what is chosen or in focus (never a state). It has almost no hue,
    // so it never reads as a pilot (Fiofka amber, Decxus cyan) or as a state colour.
    val accent: Color = Color(0xFFD7DEE3),
    val accentStrong: Color = Color(0xFFF2F5F7),
    val accentSoft: Color = Color(0x1FD7DEE3),
    val accentLine: Color = Color(0x66D7DEE3),
    // states: normal, caution, warning (lifted from #F2625F so it reads 4.5:1 on surface3), and advisory
    val ok: Color = Color(0xFF5DBB72),
    val okSoft: Color = Color(0x215DBB72),
    val warn: Color = Color(0xFFE8A33D),
    val warnSoft: Color = Color(0x21E8A33D),
    val danger: Color = Color(0xFFFF8F87),
    val dangerSoft: Color = Color(0x21FF8F87),
    val info: Color = Color(0xFF8DB2E6),
    /** No second brand hue any more: kept for callers, equal to [accent]. */
    val flare: Color = Color(0xFFD7DEE3),
    /** No glows on the hull: transparent, kept for callers. */
    val glow: Color = Color(0x00000000),
) {
    /** Kept for callers: a flat two-stop of the accent, so a "brand" fill draws as plain steel. */
    val brand: List<Color> get() = listOf(accent, accent)

    companion object {
        val Space = EchelonColors()
        /** True black ground for OLED screens; surfaces step through dark grays so panels still separate. */
        val Oled = EchelonColors(bg = Color.Black, surfaceSunk = Color.Black, surface1 = Color(0xFF101214), surface2 = Color(0xFF181B1E), surface3 = Color(0xFF202428))
    }
}

/** Pilot identity colours: who, never good or bad. Amber and cyan sit opposite each other. */
@Immutable
data class PilotColors(val color: Color, val soft: Color) {
    companion object {
        val Fiofka = PilotColors(Color(0xFFF0BB5C), Color(0x24F0BB5C))
        val Decxus = PilotColors(Color(0xFF5CD3DE), Color(0x245CD3DE))
        /** No pilot chosen yet: the selected steel stands in, as --pilot does on the web. */
        val None = PilotColors(Color(0xFFD7DEE3), Color(0x1FD7DEE3))
        private val byId = mapOf(2124810474L to Fiofka, 2124815118L to Decxus)
        private val byName = mapOf("fiofka" to Fiofka, "decxus" to Decxus)
        fun of(id: Long?): PilotColors = byId[id] ?: None
        fun of(name: String?): PilotColors = byName[name?.lowercase()] ?: None
    }
}

/** Activity colours (the crew map branches). */
object ActivityColors {
    val Mining = Color(0xFFE8956A)
    val Industry = Color(0xFF8FB2FF)
    val Exploration = Color(0xFF6FE3C1)
    val Hauling = Color(0xFFF2D16B)
    val Combat = Color(0xFFFF8A8A)
    val Trade = Color(0xFFC3CEDF)
    val Wormholes = Color(0xFFD08CFF)
    val Pvp = Color(0xFFFF6FAE)
}

/** Spacing on a 4 dp grid; [gutter] is the page side margin. Raw steps: screens prefer the semantic [Layout] tokens. */
object Spacing {
    /** Title to supporting text inside a row. */
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    @Deprecated("Off the layout scale: use Spacing.lg (16) or Spacing.xxl (24), or a Layout token", ReplaceWith("Spacing.lg"))
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val gutter = 16.dp
    /** The smallest touch target (Material asks 48 dp). */
    val touch = 48.dp
    /** The widest a column of content grows on tablets and in landscape; the rest is ground. */
    val maxContent = 720.dp
}

/**
 * Page rhythm: what a gap means, not how big it is. Screens use these (through EchelonPage and PageSection) rather than
 * one spacedBy over a whole page: sections sit [sectionGap] apart, blocks of a section [blockGap], a section's header
 * [headerGap] above its content.
 */
object Layout {
    /** The page side margin. */
    val gutter = 16.dp
    /** The side margin under 360 dp of width. */
    val gutterNarrow = 12.dp
    /** Between sections: the direct children of a page. */
    val sectionGap = 24.dp
    /** Between blocks of one section. */
    val blockGap = 12.dp
    /** A section's header to its content. */
    val headerGap = 8.dp
    /** Chips, tiles and buttons side by side. */
    val itemGap = 8.dp
    val pageTop = 12.dp
    /** The page's own bottom space. The shell's Scaffold already adds the bottom bar and the system insets, so a page never adds navigationBarsPadding(). */
    val pageBottom = 24.dp
    /** A row inside a surface (16 when the list is edge to edge, with no card). */
    val rowPaddingH = 12.dp
    val rowPaddingV = 8.dp
    val cardPadding = 16.dp
    val cardPaddingCompact = 12.dp
    /** PrimaryPanel sides and bottom. */
    val panelPadding = 16.dp
    /** PrimaryPanel top: the 8 dp tick ruler plus air. */
    val panelPaddingTop = 20.dp
    /** The widest running text grows. */
    val readingWidth = 600.dp
}

/**
 * Minimum sizes. Apply them with heightIn(min = …), never height(), so they grow with the font scale. (Not "Size": that
 * would clash with androidx.compose.ui.geometry.Size.)
 */
object Dimens {
    val touch = 48.dp
    val topBar = 56.dp
    val bottomBar = 64.dp
    val navRail = 80.dp
    val rowOneLine = 48.dp
    val rowTwoLine = 56.dp
    /** A two-line row with a 40 dp avatar or a two-line trailing (killmail, mail). */
    val rowTwoLineMedia = 64.dp
    val rowThreeLine = 72.dp
    val navRow = 56.dp
    /** A section header; [touch] when it carries an action. */
    val sectionHeader = 32.dp
    val statStrip = 52.dp
    val searchField = 48.dp
    /** A chip as drawn; its touch target is [touch]. */
    val chip = 32.dp
    val tag = 20.dp
    val banner = 56.dp
    val cockpitAction = 64.dp
    val fab = 56.dp
    val tabIndicatorWidth = 56.dp
    val tabIndicatorHeight = 32.dp
    val icon = 24.dp
    val iconSmall = 18.dp
    val avatar = 36.dp
    val avatarLarge = 40.dp
    val navTile = 32.dp
    /** A fuel or progress bar inside a row. */
    val gauge = 4.dp
}

/** Radii: near-square instrument panels. 2 dp for panels, cards, controls and chips; 4 dp for pop-ups, sheets and dialogs. */
object Radii {
    val chip = 2.dp
    val control = 2.dp
    val panel = 2.dp
    val pop = 4.dp
    /** The 45° chamfer of primary panels, hub cards and the tab pill: a state cue, not decoration; don't add more. */
    val cut = 14.dp
}

/** The type scale in sp. */
object TypeScale {
    val xs = 12.sp
    val sm = 13.sp
    val md = 15.sp
    val lg = 18.sp
    val xl = 22.sp
    val xxl = 28.sp
    val hero = 40.sp
}

/** Motion durations (ms). Everything answers an action; nothing loops but live things and the backdrop. */
object Durations {
    const val quick = 120
    const val short = 200
    const val medium = 320
    const val long = 560
    const val boot = 1100
    /** Between two items of a staggered entrance. */
    const val stagger = 40
    /** A celebration burst (timer done, goal reached), first spark to last fade. */
    const val celebrate = 1100
    /** The warp between destinations: streaks out, the new screen settling. */
    const val warp = 460
    /** One scan sweep revealing results (Explore, the Jump radar). */
    const val scan = 1100
    /** A wingmate's comet trail after their status changes. */
    const val trail = 720
    /** A ping or acknowledgement's ripple. */
    const val ripple = 900
    /** The skeleton developing into content. */
    const val develop = 420
    /** Fade-through between tabs: the old screen out, then the new one in. */
    const val tabOut = 90
    const val tabIn = 150
    /** How long an "Undo" snackbar stays. */
    const val undo = 5000
}

/** The first-visit entrance budget: page sections only, never list rows. */
object Stagger {
    const val windowMs = 400L
    const val maxSlots = 5
    val distance = 8.dp
}

/** The one press feedback for cards and rows. */
object Press {
    const val scale = .97f
}

object Easings {
    val out = CubicBezierEasing(.2f, .8f, .2f, 1f)
    val into = CubicBezierEasing(.6f, 0f, .8f, .2f)
    val inOut = CubicBezierEasing(.6f, 0f, .2f, 1f)
    /** The "lock-on" overshoot used when something settles into place. */
    val lock = CubicBezierEasing(.2f, 1.25f, .4f, 1f)
    /** Emphasised deceleration, for things arriving (entrances, the splash hand-off). */
    val emphasized = CubicBezierEasing(.05f, .7f, .1f, 1f)
}
